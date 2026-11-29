"""End-to-end job: input (video / images) -> result.json + points.ply + scene.glb + preview.jpg.

Split in two halves so the geometry part can be iterated offline:
  run_model(...)   -> pred dict (depth, conf, cameras, images, metric outputs)   [GPU]
  postprocess(...) -> result dict + files                                          [CPU]
"""

from __future__ import annotations

import json
import os
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable, Optional

import cv2
import numpy as np

from . import frames as F
from .da3 import DA3, AnyViewResult, MetricResult, metric_scale_factor
from .export import render_preview, write_frames_strip, write_glb, write_ply
from .fit import Box, Floor, fit_scene
from .recon import Cloud, camera_centers_axes, mv_consistency, remove_outliers, subset, unproject, voxel_downsample

ProgressCB = Optional[Callable[[str, float, str], None]]

STAGES = ["frames", "recon", "metric", "fit", "export"]
SAVE_PRED = os.environ.get("EITSCAN_SAVE_PRED", "1") != "0"


def _now_iso() -> str:
    return datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds")


# ============================================================================ GPU half
def run_model(input_path: str | Path, out_dir: str | Path, model: DA3, n_frames: int = 20,
              process_res: int = 504, use_metric: bool = True, drop_blurry: bool = True,
              progress: ProgressCB = None) -> dict:
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    warnings = []
    timing = {}

    def prog(stage, frac, msg=""):
        if progress:
            progress(stage, frac, msg)

    prog("frames", 0.02, "extracting frames")
    t0 = time.time()
    kind, files = F.collect_inputs(input_path)
    frames_dir = out / "frames"
    if kind == "video":
        frame_paths = F.extract_frames(files[0], frames_dir, n_frames=n_frames)
        if drop_blurry:
            kept = F.drop_blurry(frame_paths, keep_min=max(8, n_frames // 2))
            if len(kept) < len(frame_paths):
                warnings.append(f"dropped {len(frame_paths)-len(kept)} blurry frame(s)")
            frame_paths = kept
        input_name = Path(files[0]).name
    else:
        frames_dir.mkdir(parents=True, exist_ok=True)
        for old in frames_dir.glob("*.jpg"):
            old.unlink()
        sel = F.pick_evenly(files, n_frames)
        frame_paths = []
        for i, f in enumerate(sel):
            img = F.load_image_rgb(f, max_side=1024)
            p = frames_dir / f"{i:03d}.jpg"
            cv2.imwrite(str(p), img[:, :, ::-1], [cv2.IMWRITE_JPEG_QUALITY, 92])
            frame_paths.append(p)
        input_name = Path(files[0]).parent.name if len(files) > 1 else Path(files[0]).name
    if len(frame_paths) < 2:
        warnings.append("only one view: depth from a single image, box is one-sided")
    timing["frames"] = round(time.time() - t0, 2)

    prog("recon", 0.15, f"reconstructing from {len(frame_paths)} frames")
    t0 = time.time()
    imgs = [str(p) for p in frame_paths]
    av = model.run_anyview(imgs, process_res=process_res,
                           ref_view_strategy="middle" if len(imgs) >= 3 else "first")
    timing["recon_model"] = round(time.time() - t0, 2)

    pred = {"depth": av.depth, "conf": av.conf, "w2c": av.w2c, "K": av.K, "images": av.images,
            "kind": kind, "input_name": input_name, "n_frames": len(frame_paths),
            "process_res": process_res, "timing": timing, "warnings": warnings}

    prog("metric", 0.5, "estimating metric scale")
    t0 = time.time()
    if use_metric and model.metric is not None:
        idx = sorted(set(np.linspace(0, len(imgs) - 1, min(3, len(imgs))).round().astype(int).tolist()))
        mr = model.run_metric([imgs[i] for i in idx], process_res=process_res)
        pred.update({"metric_idx": np.array(idx), "metric_raw": mr.depth_raw, "metric_sky": mr.sky})
    timing["metric_model"] = round(time.time() - t0, 2)
    return pred


def save_pred(pred: dict, path: str | Path) -> None:
    arrays = {k: v for k, v in pred.items() if isinstance(v, np.ndarray)}
    meta = {k: v for k, v in pred.items() if not isinstance(v, np.ndarray)}
    np.savez_compressed(path, meta=json.dumps(meta), **arrays)


def load_pred(path: str | Path) -> dict:
    z = np.load(path, allow_pickle=False)
    pred = {k: z[k] for k in z.files if k != "meta"}
    pred.update(json.loads(str(z["meta"])))
    return pred


# ============================================================================ CPU half
def postprocess(pred: dict, out_dir: str | Path, job_id: str | None = None, known_height_cm: float | None = None,
                label: str | None = None, gt_dims_cm: dict | None = None, progress: ProgressCB = None,
                max_points: int = 300_000, remove_walls: bool = True, write_files: bool = True,
                params: dict | None = None) -> dict:
    P = {"conf_percentile": 30.0, "work_conf_percentile": 50.0, "work_voxel": 0.015, "full_voxel": 0.006,
         "mv_rel": 0.08, "mv_rel_full": 0.12, "mv_support": 2, "edge_rel": 0.05, "edge_dilate": 1}
    if params:
        P.update(params)
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    job_id = job_id or out.name
    t_all = time.time()
    timing = dict(pred.get("timing", {}))
    warnings = list(pred.get("warnings", []))

    def prog(stage, frac, msg=""):
        if progress:
            progress(stage, frac, msg)

    av = AnyViewResult(pred["depth"], pred["conf"], pred["w2c"], pred["K"], pred["images"])

    # ------------------------------------------------------------------ metric
    t0 = time.time()
    scale, scale_source, metric_info = 1.0, "none", {}
    if "metric_raw" in pred:
        mr = MetricResult(pred["metric_raw"], pred["metric_sky"])
        s, metric_info = metric_scale_factor(av, mr, [int(i) for i in pred["metric_idx"]])
        if metric_info.get("ok"):
            scale, scale_source = float(s), "da3-metric"
            pf = np.array(metric_info["per_frame_ls"])
            spread = float(np.std(pf) / max(np.mean(pf), 1e-9))
            metric_info["spread"] = round(spread, 4)
            if spread > 0.15:
                warnings.append(f"metric scale varies {spread*100:.0f}% between frames - dimensions uncertain")
        else:
            warnings.append("metric scale failed: " + str(metric_info.get("reason")))
    timing["metric"] = round(timing.get("metric_model", 0.0) + time.time() - t0, 2)

    # --------------------------------------------------------- point cloud
    t0 = time.time()
    cloud = unproject(av.depth, av.conf, av.w2c, av.K, av.images, scale=scale, conf_percentile=P["conf_percentile"],
                      edge_rel_thresh=P["edge_rel"], edge_dilate=P["edge_dilate"])
    n_raw = cloud.xyz.shape[0]
    if n_raw == 0:
        raise ValueError("no valid 3D points (all depth pixels filtered) - video too dark, blurry or featureless?")
    scale_known = scale_source != "none"
    unit = 1.0 if scale_known else max(float(np.linalg.norm(
        np.percentile(cloud.xyz, 95, 0) - np.percentile(cloud.xyz, 5, 0))) / 3.0, 1e-6)
    full = voxel_downsample(cloud, voxel=P["full_voxel"] * unit, max_points=max_points)
    if P["work_conf_percentile"] > P["conf_percentile"]:
        wcloud = unproject(av.depth, av.conf, av.w2c, av.K, av.images, scale=scale,
                           conf_percentile=P["work_conf_percentile"], edge_rel_thresh=P["edge_rel"],
                           edge_dilate=P["edge_dilate"])
    else:
        wcloud = cloud
    work = voxel_downsample(wcloud, voxel=P["work_voxel"] * unit, max_points=120_000)
    mv_stats = {}
    if P.get("mv_rel") and av.depth.shape[0] >= 3:
        km, mv_stats = mv_consistency(work, av.depth, av.w2c, av.K, scale, rel_thr=P["mv_rel"],
                                      min_support=P["mv_support"])
        if km.sum() >= 500:
            work = subset(work, km)
        kf, mv_full = mv_consistency(full, av.depth, av.w2c, av.K, scale, rel_thr=P.get("mv_rel_full", P["mv_rel"]),
                                     min_support=P["mv_support"])
        if kf.sum() >= 500:
            full = subset(full, kf)
        mv_stats = {"work": mv_stats, "full": mv_full}
    work = remove_outliers(work, nb_neighbors=12, std_ratio=2.5)
    del cloud, wcloud
    timing["cloud"] = round(time.time() - t0, 2)

    # --------------------------------------------------------------------- fit
    prog("fit", 0.7, "finding floor and fitting box")
    t0 = time.time()
    centers, axes, ups = camera_centers_axes(av.w2c, scale=scale)
    fit = fit_scene(work, centers, axes, ups, scale_known=scale_known, remove_walls_flag=remove_walls,
                    params={k: v for k, v in P.items() if k in fit_scene_param_keys()})
    warnings += fit.warnings
    box, floor = fit.box, fit.floor
    if known_height_cm and np.isfinite(known_height_cm) and known_height_cm > 0 and box.size[2] > 1e-6:
        k = (known_height_cm / 100.0) / float(box.size[2])
        full = Cloud(full.xyz * k, full.rgb, full.frame)
        work = Cloud(work.xyz * k, work.rgb, work.frame)
        centers = centers * k
        box = Box(box.center * k, box.size * k, box.R, box.corners * k, box.yaw_deg)
        q = None
        if floor.quad is not None:
            a, b, c, d, e, f = floor.quad          # h' = k*h, x' = k*x: a*k, b, c, d/k, e/k, f/k
            q = np.array([a * k, b, c, d / k, e / k, f / k])
        floor = Floor(floor.normal, floor.offset * k, floor.n_inliers, floor.method, q, floor.quad_R, floor.quad_clip * k)
        fit.focus = fit.focus * k
        scale *= k
        scale_source = "known-height"
    timing["fit"] = round(time.time() - t0, 2)

    # ------------------------------------------------------------------ export
    prog("export", 0.88, "writing outputs")
    t0 = time.time()
    dims_cm = {"w": round(float(box.size[0]) * 100, 1), "d": round(float(box.size[1]) * 100, 1),
               "h": round(float(box.size[2]) * 100, 1)}
    obj_mask_full = _points_in_box(full.xyz, box, margin=0.02 * (1.0 if scale_source != "none" else unit))
    glb_ok = False
    if write_files:
        write_ply(out / "points.ply", full)
        write_ply(out / "object.ply", subset(full, obj_mask_full))
        glb_ok = write_glb(out / "scene.glb", full, box)
        render_preview(out / "preview.jpg", full, box, floor, np.flatnonzero(obj_mask_full), dims_cm)
        write_frames_strip(out / "frames.jpg", av.images)
    timing["export"] = round(time.time() - t0, 2)
    timing["total"] = round(timing.get("frames", 0) + timing.get("recon_model", 0) + timing.get("metric_model", 0)
                            + (time.time() - t_all), 2)

    cams = [{"w2c": _w2c_scaled(w, scale).tolist(), "K": k.round(3).tolist()} for w, k in zip(av.w2c, av.K)]
    result = {
        "job_id": job_id,
        "status": "done",
        "created": _now_iso(),
        "label": label,
        "input": {"type": pred.get("kind"), "name": pred.get("input_name"), "n_frames_used": int(pred.get("n_frames", av.depth.shape[0])),
                  "frame_size": [int(av.images.shape[2]), int(av.images.shape[1])]},
        "dims_cm": dims_cm,
        "scale_source": scale_source,
        "scale_factor": float(scale),
        "metric_info": metric_info,
        "box": {"center": box.center.round(5).tolist(), "size_m": box.size.round(5).tolist(),
                "rotation": box.R.round(6).tolist(), "corners": box.corners.round(5).tolist(),
                "yaw_deg": round(float(box.yaw_deg), 2)},
        "floor": {"normal": floor.normal.round(6).tolist(), "offset": round(float(floor.offset), 5),
                  "method": floor.method},
        "focus": fit.focus.round(4).tolist(),
        "cameras": cams,
        "n_points": int(full.xyz.shape[0]),
        "n_points_raw": int(n_raw),
        "n_object_points": int(obj_mask_full.sum()),
        "timing_s": {"frames": timing.get("frames", 0), "recon": round(timing.get("recon_model", 0) + timing["cloud"], 2),
                     "metric": timing["metric"], "fit": timing["fit"], "export": timing["export"],
                     "total": timing["total"]},
        "gt_dims_cm": gt_dims_cm,
        "files": {"ply": "points.ply", "object_ply": "object.ply", "glb": "scene.glb" if glb_ok else None,
                  "preview": "preview.jpg", "frames": "frames.jpg"},
        "fit_stats": _jsonable({**fit.stats, "mv_consistency": mv_stats}),
        "warnings": warnings,
    }
    if gt_dims_cm:
        result["gt_error_pct"] = {k: round((dims_cm[k] - gt_dims_cm[k]) / gt_dims_cm[k] * 100, 1)
                                  for k in ("w", "d", "h") if gt_dims_cm.get(k)}
    if write_files:
        with open(out / "result.json", "w") as f:
            json.dump(result, f, indent=1)
    prog("done", 1.0, "done")
    return result


def process(input_path: str | Path, out_dir: str | Path, model: DA3, job_id: str | None = None,
            known_height_cm: float | None = None, n_frames: int = 20, process_res: int = 504,
            use_metric: bool = True, label: str | None = None, gt_dims_cm: dict | None = None,
            progress: ProgressCB = None, max_points: int = 300_000, drop_blurry: bool = True,
            remove_walls: bool = True) -> dict:
    """Run the whole pipeline; writes files into out_dir and returns the result dict."""
    pred = run_model(input_path, out_dir, model, n_frames=n_frames, process_res=process_res,
                     use_metric=use_metric, drop_blurry=drop_blurry, progress=progress)
    if SAVE_PRED:
        save_pred(pred, Path(out_dir) / "pred.npz")
    return postprocess(pred, out_dir, job_id=job_id, known_height_cm=known_height_cm, label=label,
                       gt_dims_cm=gt_dims_cm, progress=progress, max_points=max_points, remove_walls=remove_walls)


def fit_scene_param_keys():
    from .fit import DEFAULT_PARAMS

    return set(DEFAULT_PARAMS)


def _w2c_scaled(w2c: np.ndarray, scale: float) -> np.ndarray:
    m = w2c.astype(np.float64).copy()
    m[:3, 3] *= scale
    return m[:3, :4].round(6)


def _points_in_box(xyz: np.ndarray, box, margin: float = 0.02) -> np.ndarray:
    local = (xyz - box.center) @ box.R
    half = box.size / 2 + margin
    return np.all(np.abs(local) <= half, axis=1)


def _jsonable(o):
    if isinstance(o, dict):
        return {k: _jsonable(v) for k, v in o.items()}
    if isinstance(o, (list, tuple)):
        return [_jsonable(v) for v in o]
    if isinstance(o, np.ndarray):
        return o.tolist()
    if isinstance(o, (np.integer,)):
        return int(o)
    if isinstance(o, (np.floating,)):
        return float(o)
    return o

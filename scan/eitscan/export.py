"""Writers: binary PLY, GLB (points + box lines), preview image."""

from __future__ import annotations

from pathlib import Path

import cv2
import numpy as np

from .fit import Box, Floor, gravity_rotation
from .recon import Cloud

BOX_EDGES = [(0, 1), (1, 3), (3, 2), (2, 0), (4, 5), (5, 7), (7, 6), (6, 4), (0, 4), (1, 5), (2, 6), (3, 7)]


def write_ply(path: str | Path, cloud: Cloud) -> None:
    n = cloud.xyz.shape[0]
    header = (
        "ply\nformat binary_little_endian 1.0\n"
        f"element vertex {n}\n"
        "property float x\nproperty float y\nproperty float z\n"
        "property uchar red\nproperty uchar green\nproperty uchar blue\n"
        "end_header\n"
    )
    arr = np.empty(n, dtype=[("x", "<f4"), ("y", "<f4"), ("z", "<f4"), ("r", "u1"), ("g", "u1"), ("b", "u1")])
    arr["x"], arr["y"], arr["z"] = cloud.xyz[:, 0], cloud.xyz[:, 1], cloud.xyz[:, 2]
    arr["r"], arr["g"], arr["b"] = cloud.rgb[:, 0], cloud.rgb[:, 1], cloud.rgb[:, 2]
    with open(path, "wb") as f:
        f.write(header.encode("ascii"))
        f.write(arr.tobytes())


def write_glb(path: str | Path, cloud: Cloud, box: Box | None) -> bool:
    """Points as a POINTS primitive + box as LINES. Returns False if trimesh export fails."""
    try:
        import trimesh

        scene = trimesh.Scene()
        pc = trimesh.PointCloud(cloud.xyz.astype(np.float32),
                                colors=np.concatenate([cloud.rgb, np.full((cloud.rgb.shape[0], 1), 255, np.uint8)], 1))
        scene.add_geometry(pc, node_name="points")
        if box is not None:
            segs = np.array([[box.corners[a], box.corners[b]] for a, b in BOX_EDGES], dtype=np.float32)
            path3d = trimesh.load_path(segs)
            try:
                path3d.colors = np.tile(np.array([[255, 40, 40, 255]], np.uint8), (len(path3d.entities), 1))
            except Exception:
                pass
            scene.add_geometry(path3d, node_name="box")
        scene.export(str(path))
        return True
    except Exception as e:  # pragma: no cover
        print("[export] glb failed:", e, flush=True)
        return False


def render_preview(path: str | Path, cloud: Cloud, box: Box, floor: Floor, obj_idx: np.ndarray | None,
                   dims_cm: dict | None, size: int = 900) -> None:
    """Top view (gravity frame) + side view, points coloured, box in red."""
    R = gravity_rotation(floor.normal, box.R[:, 0])
    p0 = -floor.offset * floor.normal
    g = (cloud.xyz - p0) @ R
    gc = (box.corners - p0) @ R
    views = [("top view", (0, 1)), ("front view", (0, 2))]
    canvases = []
    for title, (a, b) in views:
        img = np.full((size, size, 3), 250, np.uint8)
        pts = g[:, [a, b]]
        lo = np.percentile(pts, 1, axis=0)
        hi = np.percentile(pts, 99, axis=0)
        lo = np.minimum(lo, gc[:, [a, b]].min(0) - 0.1)
        hi = np.maximum(hi, gc[:, [a, b]].max(0) + 0.1)
        span = max(float((hi - lo).max()), 1e-3)
        s = (size - 40) / span
        off = (size - (hi - lo) * s) / 2 - lo * s

        def to_px(p):
            x = (p[:, 0] * s + off[0]).astype(int)
            y = (size - (p[:, 1] * s + off[1])).astype(int)
            return x, y

        if pts.shape[0] > 150_000:
            sel = np.random.default_rng(0).choice(pts.shape[0], 150_000, replace=False)
        else:
            sel = np.arange(pts.shape[0])
        x, y = to_px(pts[sel])
        m = (x >= 0) & (x < size) & (y >= 0) & (y < size)
        col = cloud.rgb[sel][m][:, ::-1]  # BGR
        if obj_idx is not None:
            is_obj = np.zeros(cloud.xyz.shape[0], bool)
            is_obj[obj_idx] = True
            dim = ~is_obj[sel][m]
            col = col.copy()
            col[dim] = (col[dim] * 0.35 + 250 * 0.65).astype(np.uint8)
        img[y[m], x[m]] = col
        # box edges
        bx, by = to_px(gc[:, [a, b]])
        for i, j in BOX_EDGES:
            cv2.line(img, (int(bx[i]), int(by[i])), (int(bx[j]), int(by[j])), (40, 40, 230), 2, cv2.LINE_AA)
        cv2.putText(img, title, (12, 28), cv2.FONT_HERSHEY_SIMPLEX, 0.8, (30, 30, 30), 2, cv2.LINE_AA)
        canvases.append(img)
    out = np.concatenate(canvases, axis=1)
    if dims_cm:
        txt = f"W {dims_cm['w']:.1f} x D {dims_cm['d']:.1f} x H {dims_cm['h']:.1f} cm"
        cv2.putText(out, txt, (12, out.shape[0] - 18), cv2.FONT_HERSHEY_SIMPLEX, 0.9, (40, 40, 230), 2, cv2.LINE_AA)
    cv2.imwrite(str(path), out, [cv2.IMWRITE_JPEG_QUALITY, 85])


def write_frames_strip(path: str | Path, images: np.ndarray, max_n: int = 8, h: int = 140) -> None:
    sel = np.linspace(0, images.shape[0] - 1, min(max_n, images.shape[0])).round().astype(int)
    tiles = []
    for i in sel:
        im = images[i]
        w = int(im.shape[1] * h / im.shape[0])
        tiles.append(cv2.resize(im[:, :, ::-1], (w, h)))
    cv2.imwrite(str(path), np.concatenate(tiles, axis=1), [cv2.IMWRITE_JPEG_QUALITY, 80])

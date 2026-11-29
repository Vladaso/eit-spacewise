"""Smoke test: real DA3 inference on frames of a video; prints shapes, VRAM, RSS, metric scale.

usage: .venv/bin/python scripts/dev/dev_da3_smoke.py <video_or_imagedir> [n_frames]
Saves tmp/smoke/pred.npz for offline pipeline development.
"""
import sys, time, os
from pathlib import Path

PROJ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJ))
os.environ.setdefault("HF_HOME", str(PROJ / "models"))

import numpy as np
import torch

from eitscan import frames as F
from eitscan.da3 import DA3, metric_scale_factor, rss_mb, vram_mb

src = sys.argv[1] if len(sys.argv) > 1 else str(PROJ / "third_party/Depth-Anything-3/assets/examples/robot_unitree.mp4")
n = int(sys.argv[2]) if len(sys.argv) > 2 else 12
out = PROJ / "tmp" / "smoke"
out.mkdir(parents=True, exist_ok=True)

kind, files = F.collect_inputs(src)
t0 = time.time()
if kind == "video":
    frames = F.extract_frames(files[0], out / "frames", n_frames=n)
else:
    frames = F.pick_evenly(files, n)
print(f"[smoke] {kind}: {len(frames)} frames in {time.time()-t0:.2f}s; rss={rss_mb():.0f}MB")

t0 = time.time()
model = DA3("cuda", load_metric=True)
print(f"[smoke] models loaded in {time.time()-t0:.1f}s vram={vram_mb()} rss={rss_mb():.0f}MB")

imgs = [str(f) for f in frames]
av = model.run_anyview(imgs, process_res=504, ref_view_strategy="middle")
print("[smoke] depth", av.depth.shape, av.depth.dtype, "min/med/max", np.round([av.depth.min(), np.median(av.depth), av.depth.max()], 3))
print("[smoke] conf  ", av.conf.shape, "min/med/max", np.round([av.conf.min(), np.median(av.conf), av.conf.max()], 3))
print("[smoke] w2c[0]\n", np.round(av.w2c[0], 3))
print("[smoke] w2c[-1]\n", np.round(av.w2c[-1], 3))
print("[smoke] K[0]\n", np.round(av.K[0], 1))
print("[smoke] images", av.images.shape, av.images.dtype)

# metric on 3 reference frames
idx = sorted(set(np.linspace(0, len(imgs) - 1, 3).round().astype(int).tolist()))
mr = model.run_metric([imgs[i] for i in idx], process_res=504)
print("[smoke] metric raw", mr.depth_raw.shape, "min/med/max", np.round([mr.depth_raw.min(), np.median(mr.depth_raw), mr.depth_raw.max()], 3), "sky frac", mr.sky.mean().round(3))
s, info = metric_scale_factor(av, mr, idx)
print("[smoke] metric scale", round(s, 4), info)
focal = 0.5 * (av.K[idx[0]][0, 0] + av.K[idx[0]][1, 1])
print("[smoke] metric depth (m) frame", idx[0], "median", np.median(mr.depth_raw[0] * focal / 300.0).round(3))
print("[smoke] scaled anyview depth median (m)", np.median(av.depth * s).round(3))
cam_pos = np.array([np.linalg.inv(w)[:3, 3] for w in av.w2c]) * s
print("[smoke] camera path length (m)", np.linalg.norm(np.diff(cam_pos, axis=0), axis=1).sum().round(3))

a, p = vram_mb()
print(f"[smoke] VRAM now={a:.0f}MB peak={p:.0f}MB  RSS={rss_mb():.0f}MB")
np.savez_compressed(out / "pred.npz", depth=av.depth, conf=av.conf, w2c=av.w2c, K=av.K, images=av.images,
                    metric_idx=np.array(idx), metric_raw=mr.depth_raw, metric_sky=mr.sky, scale=s)
print("[smoke] saved", out / "pred.npz")

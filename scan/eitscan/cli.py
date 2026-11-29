"""CLI: uv run python -m eitscan.cli process <video_or_dir> --out runs/x [--known-height-cm N]"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
from pathlib import Path

PROJ = Path(__file__).resolve().parent.parent
os.environ.setdefault("HF_HOME", str(PROJ / "models"))


def main(argv=None):
    ap = argparse.ArgumentParser(prog="eitscan", description="Furniture dimensions from a video scan (DA3).")
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("process", help="process a video file or a directory of photos")
    p.add_argument("input")
    p.add_argument("--out", default=None, help="output dir (default runs/cli-<timestamp>)")
    p.add_argument("--known-height-cm", type=float, default=None, help="override scale with a known height")
    p.add_argument("--frames", type=int, default=20, help="frames to sample from the video (default 20)")
    p.add_argument("--res", type=int, default=504, help="DA3 processing resolution (default 504)")
    p.add_argument("--no-metric", action="store_true", help="skip DA3-metric (scale-free result)")
    p.add_argument("--no-walls", action="store_true", help="disable wall removal")
    p.add_argument("--keep-blurry", action="store_true", help="do not drop blurry frames")
    p.add_argument("--gt", default=None, help="ground truth dims as w,d,h in cm (for error report)")
    p.add_argument("--label", default=None)
    a = ap.parse_args(argv)

    if a.cmd == "process":
        from .da3 import DA3
        from .pipeline import process

        out = Path(a.out) if a.out else PROJ / "runs" / f"cli-{time.strftime('%Y%m%d-%H%M%S')}"
        gt = None
        if a.gt:
            w, d, h = [float(x) for x in a.gt.split(",")]
            gt = {"w": w, "d": d, "h": h}
        t0 = time.time()
        model = DA3("cuda", load_metric=not a.no_metric)
        print(f"[cli] models ready in {time.time()-t0:.1f}s", flush=True)

        def prog(stage, frac, msg):
            print(f"[cli] {stage:7s} {frac*100:5.1f}%  {msg}", flush=True)

        r = process(a.input, out, model, known_height_cm=a.known_height_cm, n_frames=a.frames,
                    process_res=a.res, use_metric=not a.no_metric, label=a.label, gt_dims_cm=gt,
                    progress=prog, drop_blurry=not a.keep_blurry, remove_walls=not a.no_walls)
        d = r["dims_cm"]
        print()
        print(f"  W x D x H = {d['w']:.1f} x {d['d']:.1f} x {d['h']:.1f} cm   (scale: {r['scale_source']})")
        if r.get("gt_error_pct"):
            print(f"  GT error %: {r['gt_error_pct']}")
        print(f"  points: {r['n_points']}  frames: {r['input']['n_frames_used']}  total {r['timing_s']['total']}s")
        if r["warnings"]:
            print("  warnings:", *r["warnings"], sep="\n   - ")
        print(f"  outputs: {out}/result.json, points.ply, scene.glb, preview.jpg")
        return 0


if __name__ == "__main__":
    sys.exit(main())

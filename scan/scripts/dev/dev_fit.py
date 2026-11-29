"""Re-run the CPU half (cloud + floor + box + export) from a saved runs/<id>/pred.npz.

usage: .venv/bin/python scripts/dev/dev_fit.py runs/test-chair1 [--gt 86,70,81] [--no-walls] [--known-height-cm N]
"""
import argparse, json, sys, time
from pathlib import Path

PROJ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJ))

from eitscan.pipeline import load_pred, postprocess

ap = argparse.ArgumentParser()
ap.add_argument("run_dir")
ap.add_argument("--gt", default=None)
ap.add_argument("--no-walls", action="store_true")
ap.add_argument("--known-height-cm", type=float, default=None)
ap.add_argument("--out", default=None, help="write outputs to this dir instead of run_dir")
a = ap.parse_args()

run = Path(a.run_dir)
pred = load_pred(run / "pred.npz")
gt = None
if a.gt:
    w, d, h = [float(x) for x in a.gt.split(",")]
    gt = {"w": w, "d": d, "h": h}
elif (run / "result.json").exists():
    gt = json.load(open(run / "result.json")).get("gt_dims_cm")
t0 = time.time()
r = postprocess(pred, a.out or run, gt_dims_cm=gt, remove_walls=not a.no_walls, known_height_cm=a.known_height_cm)
d = r["dims_cm"]
print(f"dims  W x D x H = {d['w']:.1f} x {d['d']:.1f} x {d['h']:.1f} cm  scale={r['scale_source']} x{r['scale_factor']:.3f}")
if gt:
    print(f"GT    {gt}  err% {r.get('gt_error_pct')}")
print("floor ", r["floor"])
print("focus ", r["focus"], " box center", r["box"]["center"], " yaw", r["box"]["yaw_deg"])
print("stats ", json.dumps(r["fit_stats"], indent=None)[:1500])
print("metric", r["metric_info"])
print("warnings:", *r["warnings"], sep="\n  - ")
print(f"points {r['n_points']} (raw {r['n_points_raw']}), object {r['n_object_points']}, postprocess {time.time()-t0:.1f}s")

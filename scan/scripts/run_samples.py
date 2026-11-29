"""Process every sample in samples/manifest.json (model loaded once) and compare with GT.

usage: .venv/bin/python scripts/run_samples.py [--frames 20] [--res 448] [--ids chair-1,chair-2] [--out-prefix sample-]
Outputs: runs/<prefix><id>/ (result.json, points.ply, ...) and a summary table on stdout.
"""
import argparse, json, sys, time
from pathlib import Path

PROJ = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(PROJ))

ap = argparse.ArgumentParser()
ap.add_argument("--frames", type=int, default=20)
ap.add_argument("--res", type=int, default=448)
ap.add_argument("--ids", default=None)
ap.add_argument("--out-prefix", default="sample-")
ap.add_argument("--no-walls", action="store_true")
a = ap.parse_args()

from eitscan.da3 import DA3
from eitscan.pipeline import process

man = json.load(open(PROJ / "samples" / "manifest.json"))["samples"]
if a.ids:
    want = set(a.ids.split(","))
    man = [s for s in man if s["id"] in want]
model = DA3("cuda", load_metric=True)
rows = []
for s in man:
    out = PROJ / "runs" / f"{a.out_prefix}{s['id']}"
    t0 = time.time()
    r = process(PROJ / "samples" / s["video"], out, model, job_id=out.name, n_frames=a.frames, process_res=a.res,
                label=s["title"], gt_dims_cm=s.get("gt_dims_cm"), remove_walls=not a.no_walls)
    d, g, e = r["dims_cm"], s.get("gt_dims_cm") or {}, r.get("gt_error_pct", {})
    rows.append((s["id"], d, g, e, r["scale_source"], r["timing_s"]["total"], r["warnings"]))
    print(f"[run] {s['id']}: {d['w']:.1f} x {d['d']:.1f} x {d['h']:.1f} cm  GT {g.get('w')} x {g.get('d')} x {g.get('h')}  "
          f"err% {e}  scale={r['scale_source']}  {time.time()-t0:.1f}s", flush=True)
    for w in r["warnings"]:
        print("       -", w)
print()
print(f"{'id':10s} {'W':>7s} {'D':>7s} {'H':>7s} | {'gtW':>6s} {'gtD':>6s} {'gtH':>6s} | {'eW%':>6s} {'eD%':>6s} {'eH%':>6s} | scale   time")
for sid, d, g, e, sc, t, _ in rows:
    print(f"{sid:10s} {d['w']:7.1f} {d['d']:7.1f} {d['h']:7.1f} | {g.get('w',0):6.1f} {g.get('d',0):6.1f} {g.get('h',0):6.1f} | "
          f"{e.get('w',0):6.1f} {e.get('d',0):6.1f} {e.get('h',0):6.1f} | {sc:9s} {t:5.1f}s")

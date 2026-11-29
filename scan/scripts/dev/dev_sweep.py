"""Sweep fit parameters over saved runs/sample-*/pred.npz (CPU only, no files written)."""
import json, sys, time
from pathlib import Path
PROJ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJ))
from eitscan.pipeline import load_pred, postprocess
man = {s["id"]: s for s in json.load(open(PROJ / "samples/manifest.json"))["samples"]}
ids = sys.argv[1].split(",") if len(sys.argv) > 1 else ["chair-1", "chair-2", "chair-3"]
preds = {i: load_pred(PROJ / "runs" / f"sample-{i}" / "pred.npz") for i in ids}
combos = {
 "B nomv":     {"mv_rel": None},
 "G mv.08s2":  {"mv_rel": 0.08, "mv_support": 2},
 "H mv.05s2":  {"mv_rel": 0.05, "mv_support": 2},
 "I mv.08s3":  {"mv_rel": 0.08, "mv_support": 3},
 "J mv.12s2":  {"mv_rel": 0.12, "mv_support": 2},
 "K mv.05s3":  {"mv_rel": 0.05, "mv_support": 3},
}
for name, params in combos.items():
    t0 = time.time()
    line = []
    errs = []
    for i in ids:
        g = man[i]["gt_dims_cm"]
        r = postprocess(preds[i], PROJ / "tmp" / "sweep", gt_dims_cm=g, write_files=False, params=params)
        d, e = r["dims_cm"], r["gt_error_pct"]
        errs += [abs(e["w"]), abs(e["d"]), abs(e["h"])]
        mv = r["fit_stats"].get("mv_consistency", {}).get("work", {})
        line.append(f"{i}: {d['w']:5.1f}x{d['d']:5.1f}x{d['h']:5.1f} ({e['w']:+5.0f},{e['d']:+5.0f},{e['h']:+5.0f})% keep={mv.get('n_keep','-')}/{mv.get('n_in','-')}")
    print(f"{name:10s} mean|err|={sum(errs)/len(errs):5.1f}%  " + " | ".join(line) + f"  [{time.time()-t0:.0f}s]", flush=True)

"""Does a smaller DPT-head chunk size lower the VRAM peak / speed up the forward with both models resident?"""
import sys, time, glob, functools
from pathlib import Path
PROJ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJ))
import torch
from eitscan.da3 import DA3
from eitscan.frames import pick_evenly
frames = pick_evenly(sorted(glob.glob(str(PROJ / "runs/sample-chair-2/frames/*.jpg"))), 16)
m = DA3("cuda", load_metric=True)
orig = m.anyview.head.forward
for chunk in [8, 4, 2, 1]:
    m.anyview.head.forward = functools.partial(orig, chunk_size=chunk)
    torch.cuda.empty_cache(); torch.cuda.reset_peak_memory_stats()
    ts = []
    for rep in range(2):
        t = time.time(); av = m.run_anyview(frames, process_res=448); ts.append(time.time() - t)
    print(f"[chunk] head chunk_size={chunk}: times {['%.2f' % t for t in ts]} s  peak {torch.cuda.max_memory_allocated()/2**20:.0f} MB  depth med {float(av.depth.mean()):.4f}", flush=True)

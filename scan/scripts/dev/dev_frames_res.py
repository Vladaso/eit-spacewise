"""With head chunk_size=4 and both models resident: VRAM peak / time for several (frames, res) settings."""
import sys, time, glob, functools
from pathlib import Path
PROJ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJ))
import torch
from eitscan.da3 import DA3
from eitscan.frames import pick_evenly
allf = sorted(glob.glob(str(PROJ / "runs/sample-chair-2/frames/*.jpg")))
m = DA3("cuda", load_metric=True)
m.anyview.head.forward = functools.partial(m.anyview.head.forward.func if isinstance(m.anyview.head.forward, functools.partial) else m.anyview.head.forward, chunk_size=4)
for n, res in [(16, 448), (20, 448), (16, 504), (20, 504), (24, 448), (24, 504)]:
    frames = pick_evenly(allf, n)
    torch.cuda.empty_cache(); torch.cuda.reset_peak_memory_stats()
    ts = []
    for rep in range(2):
        t = time.time(); av = m.run_anyview(frames, process_res=res); ts.append(time.time() - t)
    print(f"[fr] N={len(frames):2d} res={res}: times {['%.2f' % t for t in ts]} s  peak {torch.cuda.max_memory_allocated()/2**20:.0f} MB  shape {av.depth.shape}", flush=True)

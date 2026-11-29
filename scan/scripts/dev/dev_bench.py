"""Benchmark DA3 any-view forward time / VRAM vs number of frames and resolution."""
import sys, time, glob
from pathlib import Path
PROJ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJ))
import torch
from eitscan.da3 import DA3
from eitscan.frames import pick_evenly
frames = sorted(glob.glob(str(PROJ / "runs/test-chair1/frames/*.jpg")))
model = DA3("cuda", load_metric=False)
for n, res in [(12, 504), (16, 504), (20, 504), (20, 448), (24, 448), (16, 392)]:
    imgs = pick_evenly(frames, n)
    torch.cuda.reset_peak_memory_stats()
    t = time.time()
    av = model.run_anyview(imgs, process_res=res)
    print(f"[bench] N={n:2d} res={res} shape={av.depth.shape} total={time.time()-t:5.2f}s fwd={av.forward_s:5.2f}s peak={torch.cuda.max_memory_allocated()/2**20:.0f}MB", flush=True)

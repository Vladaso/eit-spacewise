"""Compare fp32 weights (+bf16 autocast) vs bf16 weights for both DA3 models: accuracy + VRAM."""
import sys, time, glob
from pathlib import Path
PROJ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJ))
import numpy as np, torch
from eitscan.da3 import DA3
from eitscan.frames import pick_evenly
frames = pick_evenly(sorted(glob.glob(str(PROJ / "runs/sample-chair-2/frames/*.jpg"))), 12)
m = DA3("cuda", load_metric=True)
print(f"[bf16] fp32 weights resident: {torch.cuda.memory_allocated()/2**20:.0f}MB")
torch.cuda.reset_peak_memory_stats()
a32 = m.run_anyview(frames, process_res=448); p32 = torch.cuda.max_memory_allocated()/2**20
mr32 = m.run_metric(frames[:3], process_res=448)
m.anyview.backbone.to(torch.bfloat16); m.metric.backbone.to(torch.bfloat16); torch.cuda.empty_cache()
print(f"[bf16] bf16 weights resident: {torch.cuda.memory_allocated()/2**20:.0f}MB")
torch.cuda.reset_peak_memory_stats()
a16 = m.run_anyview(frames, process_res=448); p16 = torch.cuda.max_memory_allocated()/2**20
mr16 = m.run_metric(frames[:3], process_res=448)
rel = np.abs(a16.depth - a32.depth) / np.maximum(a32.depth, 1e-6)
relm = np.abs(mr16.depth_raw - mr32.depth_raw) / np.maximum(mr32.depth_raw, 1e-6)
t32 = np.array([np.linalg.inv(w)[:3, 3] for w in a32.w2c]); t16 = np.array([np.linalg.inv(w)[:3, 3] for w in a16.w2c])
print(f"[bf16] anyview depth rel err: median {np.median(rel)*100:.2f}%  p95 {np.percentile(rel,95)*100:.2f}%   conf corr {np.corrcoef(a16.conf.ravel(), a32.conf.ravel())[0,1]:.4f}")
print(f"[bf16] cam centre diff: max {np.abs(t32-t16).max():.4f} (scene units), focal fp32 {a32.K[0,0,0]:.1f} bf16 {a16.K[0,0,0]:.1f}")
print(f"[bf16] metric depth rel err: median {np.median(relm)*100:.2f}%  p95 {np.percentile(relm,95)*100:.2f}%")
print(f"[bf16] peak VRAM fp32 {p32:.0f}MB  bf16 {p16:.0f}MB ; fwd fp32 {a32.forward_s:.2f}s bf16 {a16.forward_s:.2f}s")

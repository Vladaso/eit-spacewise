"""Thin wrapper around Depth Anything 3 networks.

We deliberately avoid ``depth_anything_3.api`` because it transitively imports
evo / moviepy / pycolmap / trimesh (heavy, not needed for inference).  Instead we
build ``DepthAnything3Net`` from the bundled yaml config, load the safetensors
checkpoint straight onto the GPU and drive the forward pass ourselves, mirroring
what ``DepthAnything3.inference`` does (autocast bf16, InputProcessor, etc.).

Checkpoints live in ``models/ckpt/<name>/model.safetensors`` (downloaded from
https://huggingface.co/depth-anything/DA3-LARGE-1.1 and .../DA3METRIC-LARGE).
"""

from __future__ import annotations

import os
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Optional, Sequence

import numpy as np
import torch

from depth_anything_3.cfg import create_object, load_config
from depth_anything_3.registry import MODEL_REGISTRY
from depth_anything_3.utils.io.input_processor import InputProcessor

PROJECT_DIR = Path(__file__).resolve().parent.parent
CKPT_DIR = Path(os.environ.get("EITSCAN_CKPT_DIR", PROJECT_DIR / "models" / "ckpt"))

HF_REPOS = {
    "da3-large": "depth-anything/DA3-LARGE-1.1",
    "da3metric-large": "depth-anything/DA3METRIC-LARGE",
}

# Metric model: metric_depth = net_output * focal_px / METRIC_SCALE_CONST
# (see depth_anything_3.utils.alignment.apply_metric_scaling)
METRIC_SCALE_CONST = 300.0


def log(*a):
    print("[da3]", *a, flush=True)


def rss_mb() -> float:
    try:
        with open("/proc/self/status") as f:
            for line in f:
                if line.startswith("VmRSS:"):
                    return int(line.split()[1]) / 1024.0
    except Exception:
        pass
    return float("nan")


def vram_mb() -> tuple[float, float]:
    if not torch.cuda.is_available():
        return 0.0, 0.0
    return (
        torch.cuda.memory_allocated() / 2**20,
        torch.cuda.max_memory_allocated() / 2**20,
    )


def ensure_checkpoint(name: str) -> Path:
    """Return the local safetensors path, downloading from HF if missing."""
    d = CKPT_DIR / name
    st = d / "model.safetensors"
    if st.exists() and st.stat().st_size > 1_000_000:
        return st
    d.mkdir(parents=True, exist_ok=True)
    from huggingface_hub import hf_hub_download

    repo = HF_REPOS[name]
    log(f"downloading {repo} -> {d}")
    for fn in ("config.json", "model.safetensors"):
        hf_hub_download(repo, fn, local_dir=str(d))
    return st


def build_net(name: str, device: str = "cuda") -> torch.nn.Module:
    """Build DepthAnything3Net for `name` and load weights directly on `device`.

    The module is first created on the ``meta`` device (zero host RAM), then the
    safetensors tensors are loaded straight to the GPU and assigned.  If any
    buffer is left on meta (non-persistent buffers) we fall back to a normal
    CPU construction.
    """
    from safetensors.torch import load_file

    assert name in MODEL_REGISTRY, f"unknown DA3 model {name}; have {list(MODEL_REGISTRY)}"
    ckpt = ensure_checkpoint(name)
    cfg = load_config(MODEL_REGISTRY[name])
    t0 = time.time()
    sd = load_file(str(ckpt), device=device)
    # HF checkpoints are saved from the DepthAnything3 wrapper -> keys start with "model."
    sd = {(k[6:] if k.startswith("model.") else k): v for k, v in sd.items()}

    net = None
    try:
        with torch.device("meta"):
            net = create_object(cfg)
        missing, unexpected = net.load_state_dict(sd, strict=False, assign=True)
        meta_left = [n for n, p in list(net.named_parameters()) + list(net.named_buffers())
                     if p.device.type == "meta"]
        if meta_left:
            raise RuntimeError(f"meta tensors left after assign: {meta_left[:5]}")
    except Exception as e:  # pragma: no cover - fallback path
        log(f"meta-device load failed ({e}); falling back to CPU construction")
        net = create_object(cfg)
        missing, unexpected = net.load_state_dict(sd, strict=False)
        net = net.to(device)
    if missing:
        log(f"WARNING missing keys ({len(missing)}): {missing[:8]}")
    if unexpected:
        log(f"WARNING unexpected keys ({len(unexpected)}): {unexpected[:8]}")
    del sd
    net.eval()
    for p in net.parameters():
        p.requires_grad_(False)
    # The DPT heads run in fp32 and process `chunk_size` frames at a time (default 8): with 16 frames at 448 px
    # that is the VRAM peak (5.7 GB with both models resident -> the WSL driver starts paging and the forward
    # takes 7-9 s). chunk_size=4 gives identical outputs, a 4.7 GB peak and a ~2 s forward.
    head_chunk = int(os.environ.get("EITSCAN_HEAD_CHUNK", "4"))
    if head_chunk > 0 and hasattr(net, "head"):
        import functools

        net.head.forward = functools.partial(net.head.forward, chunk_size=head_chunk)
    torch.cuda.empty_cache()
    log(f"loaded {name} in {time.time()-t0:.1f}s  vram={vram_mb()[0]:.0f}MB rss={rss_mb():.0f}MB")
    return net


@dataclass
class AnyViewResult:
    depth: np.ndarray          # (N,H,W) float32, scale-free
    conf: np.ndarray           # (N,H,W) float32
    w2c: np.ndarray            # (N,4,4) float32 OpenCV world->camera
    K: np.ndarray              # (N,3,3) float32 at processed resolution
    images: np.ndarray         # (N,H,W,3) uint8 processed RGB
    forward_s: float = 0.0


@dataclass
class MetricResult:
    depth_raw: np.ndarray      # (N,H,W) network output; metric = raw * focal / 300
    sky: np.ndarray            # (N,H,W) bool (True = sky)
    forward_s: float = 0.0


class DA3:
    """Holds the any-view model and (lazily) the metric model on the GPU."""

    def __init__(self, device: str = "cuda", load_metric: bool = True):
        self.device = device
        self.autocast_dtype = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
        self.input_processor = InputProcessor()
        self.anyview = build_net("da3-large", device)
        self.metric = build_net("da3metric-large", device) if load_metric else None

    # ------------------------------------------------------------------ utils
    def preprocess(self, images: Sequence, process_res: int = 504) -> tuple[torch.Tensor, np.ndarray]:
        """Returns (tensor (N,3,H,W) normalised on CPU, uint8 RGB (N,H,W,3))."""
        imgs, _, _ = self.input_processor(
            list(images), None, None, process_res, "upper_bound_resize", num_workers=4
        )
        arr = imgs.permute(0, 2, 3, 1).numpy()
        mean = np.array([0.485, 0.456, 0.406], dtype=np.float32)
        std = np.array([0.229, 0.224, 0.225], dtype=np.float32)
        u8 = np.clip((arr * std + mean) * 255.0, 0, 255).astype(np.uint8)
        return imgs, u8

    @torch.inference_mode()
    def _forward(self, net, imgs_cpu: torch.Tensor, **kw):
        x = imgs_cpu.to(self.device, non_blocking=True)[None].float()
        torch.cuda.synchronize()
        t0 = time.time()
        with torch.autocast(device_type="cuda", dtype=self.autocast_dtype):
            out = net(x, None, None, [], False, False, kw.get("ref_view_strategy", "saddle_balanced"))
        torch.cuda.synchronize()
        return out, time.time() - t0

    # --------------------------------------------------------------- any-view
    def run_anyview(self, images: Sequence, process_res: int = 504,
                    ref_view_strategy: str = "middle") -> AnyViewResult:
        imgs, u8 = self.preprocess(images, process_res)
        out, dt = self._forward(self.anyview, imgs, ref_view_strategy=ref_view_strategy)
        depth = out["depth"].squeeze(0).float().cpu().numpy()
        conf = out["depth_conf"].squeeze(0).float().cpu().numpy()
        w2c = out["extrinsics"].squeeze(0).float().cpu().numpy()
        K = out["intrinsics"].squeeze(0).float().cpu().numpy()
        if w2c.shape[-2] == 3:
            pad = np.tile(np.array([[0, 0, 0, 1.0]], dtype=w2c.dtype), (w2c.shape[0], 1, 1))
            w2c = np.concatenate([w2c, pad], axis=1)
        del out
        torch.cuda.empty_cache()
        log(f"anyview N={len(images)} {depth.shape[1:]} fwd={dt:.2f}s vram_peak={vram_mb()[1]:.0f}MB rss={rss_mb():.0f}MB")
        return AnyViewResult(depth.astype(np.float32), conf.astype(np.float32),
                             w2c.astype(np.float32), K.astype(np.float32), u8, dt)

    # ----------------------------------------------------------------- metric
    def run_metric(self, images: Sequence, process_res: int = 504) -> MetricResult:
        assert self.metric is not None, "metric model not loaded"
        imgs, _ = self.preprocess(images, process_res)
        out, dt = self._forward(self.metric, imgs)
        depth = out["depth"].squeeze(0).float().cpu().numpy()
        sky = out["sky"].squeeze(0).float().cpu().numpy() >= 0.5 if "sky" in out else np.zeros_like(depth, bool)
        del out
        torch.cuda.empty_cache()
        log(f"metric N={len(images)} fwd={dt:.2f}s vram_peak={vram_mb()[1]:.0f}MB rss={rss_mb():.0f}MB")
        return MetricResult(depth.astype(np.float32), sky, dt)


def metric_scale_factor(av: AnyViewResult, mr: MetricResult, idx: Sequence[int]) -> tuple[float, dict]:
    """Replicates NestedDepthAnything3Net._apply_depth_alignment for a subset of frames.

    `idx` are the any-view frame indices that the metric result corresponds to.
    Returns (scale, info).  scale multiplies any-view depth / translations to metres.
    """
    scales = []
    n_used = 0
    for j, i in enumerate(idx):
        K = av.K[i]
        focal = 0.5 * (K[0, 0] + K[1, 1])
        metric = mr.depth_raw[j] * (focal / METRIC_SCALE_CONST)
        d = av.depth[i]
        c = av.conf[i]
        non_sky = ~mr.sky[j]
        if non_sky.sum() < 10:
            continue
        med_conf = np.median(c[non_sky])
        m = (c >= med_conf) & non_sky & (metric > 1e-2) & (d > 1e-3)
        if m.sum() < 100:
            continue
        a = metric[m].astype(np.float64)
        b = d[m].astype(np.float64)
        s_ls = float(np.dot(a, b) / max(np.dot(b, b), 1e-12))
        s_med = float(np.median(a / b))
        scales.append((s_ls, s_med))
        n_used += int(m.sum())
    if not scales:
        return 1.0, {"ok": False, "reason": "no valid pixels"}
    arr = np.array(scales)
    s = float(np.median(arr[:, 0]))
    info = {"ok": True, "per_frame_ls": arr[:, 0].round(4).tolist(),
            "per_frame_median": arr[:, 1].round(4).tolist(), "n_pixels": n_used}
    return s, info

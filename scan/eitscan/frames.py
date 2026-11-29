"""Frame extraction from videos (bundled static ffmpeg via imageio-ffmpeg) and image loading."""

from __future__ import annotations

import os
import re
import subprocess
from pathlib import Path
from typing import Iterable, List, Sequence

import cv2
import numpy as np

from .validate import IMAGE_EXT, VIDEO_EXT


def ffmpeg_exe() -> str:
    import imageio_ffmpeg

    return imageio_ffmpeg.get_ffmpeg_exe()


def probe_duration(video: str | Path) -> float:
    """Duration in seconds parsed from `ffmpeg -i` (no ffprobe in the wheel)."""
    p = subprocess.run([ffmpeg_exe(), "-hide_banner", "-i", str(video)],
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, timeout=60)
    m = re.search(r"Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)", p.stderr)
    if not m:
        raise RuntimeError(f"cannot read duration of {video}: {p.stderr[-800:]}")
    h, mi, s = int(m.group(1)), int(m.group(2)), float(m.group(3))
    return h * 3600 + mi * 60 + s


def extract_frames(video: str | Path, out_dir: str | Path, n_frames: int = 20,
                   max_side: int = 1024, trim_ends_s: float = 0.15) -> List[Path]:
    """Extract `n_frames` evenly spaced frames (ffmpeg autorotates using the rotation metadata).

    Frames are downscaled so the long side <= max_side and written as JPEG q=2.
    Returns the sorted list of frame paths.
    """
    video = Path(video)
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    for old in out_dir.glob("*.jpg"):
        old.unlink()
    dur = probe_duration(video)
    usable = max(dur - 2 * trim_ends_s, 0.2)
    fps = n_frames / usable
    # scale: long side <= max_side, keep aspect, even dims
    scale = (f"scale='if(gt(iw,ih),min({max_side},iw),-2)':'if(gt(iw,ih),-2,min({max_side},ih))'")
    cmd = [ffmpeg_exe(), "-hide_banner", "-loglevel", "error", "-y",
           "-ss", f"{trim_ends_s:.3f}", "-i", str(video),
           "-vf", f"fps={fps:.6f},{scale}",
           "-frames:v", str(n_frames), "-q:v", "2", str(out_dir / "%03d.jpg")]
    p = subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True, timeout=300)
    if p.returncode != 0:
        raise RuntimeError(f"ffmpeg could not decode the video: {p.stderr.strip()[-400:]}")
    frames = sorted(out_dir.glob("*.jpg"))
    if not frames:
        raise RuntimeError("ffmpeg produced no frames")
    return frames


def laplacian_var(img_bgr: np.ndarray) -> float:
    g = cv2.cvtColor(img_bgr, cv2.COLOR_BGR2GRAY)
    g = cv2.resize(g, (min(640, g.shape[1]), int(g.shape[0] * min(640, g.shape[1]) / g.shape[1])))
    return float(cv2.Laplacian(g, cv2.CV_64F).var())


def drop_blurry(frames: Sequence[Path], keep_min: int = 8, rel_thresh: float = 0.35) -> List[Path]:
    """Drop frames whose sharpness is < rel_thresh * median sharpness (keeps at least keep_min)."""
    if len(frames) <= keep_min:
        return list(frames)
    scores = []
    for f in frames:
        img = cv2.imread(str(f))
        scores.append(laplacian_var(img) if img is not None else 0.0)
    scores = np.array(scores)
    med = np.median(scores)
    keep = [f for f, s in zip(frames, scores) if s >= rel_thresh * med]
    if len(keep) < keep_min:
        order = np.argsort(-scores)[:keep_min]
        keep = [frames[i] for i in sorted(order)]
    return keep


def load_image_rgb(path: str | Path, max_side: int = 1024) -> np.ndarray:
    """Load an image as RGB uint8 (EXIF-rotated, HEIC supported if pillow-heif present), long side <= max_side."""
    from PIL import Image, ImageOps

    p = str(path)
    if p.lower().endswith((".heic", ".heif")):
        try:
            import pillow_heif  # type: ignore

            pillow_heif.register_heif_opener()
        except Exception:
            pass
    im = Image.open(p)
    im = ImageOps.exif_transpose(im).convert("RGB")
    w, h = im.size
    s = max_side / float(max(w, h))
    if s < 1.0:
        im = im.resize((max(1, round(w * s)), max(1, round(h * s))), Image.LANCZOS)
    return np.asarray(im)


def collect_inputs(path: str | Path) -> tuple[str, List[Path]]:
    """Return ("video", [file]) or ("images", [files...]) for a path (file or directory)."""
    p = Path(path)
    if p.is_dir():
        imgs = sorted([f for f in p.iterdir() if f.suffix.lower() in IMAGE_EXT])
        vids = sorted([f for f in p.iterdir() if f.suffix.lower() in VIDEO_EXT])
        if imgs:
            return "images", imgs
        if vids:
            return "video", [vids[0]]
        raise FileNotFoundError(f"no images or videos in {p}")
    if p.suffix.lower() in VIDEO_EXT:
        return "video", [p]
    if p.suffix.lower() in IMAGE_EXT:
        return "images", [p]
    # unknown extension (e.g. phone upload without ext): try as video
    return "video", [p]


def pick_evenly(items: Sequence, n: int) -> list:
    if len(items) <= n:
        return list(items)
    idx = np.linspace(0, len(items) - 1, n).round().astype(int)
    return [items[i] for i in sorted(set(idx.tolist()))]

"""Request validation helpers for the server (stdlib only: unit-testable without torch / the model)."""

from __future__ import annotations

import math
import re
import unicodedata
from pathlib import Path

VIDEO_EXT = {".mp4", ".mov", ".m4v", ".webm", ".3gp", ".mkv", ".avi", ".mpg", ".mpeg", ".ts", ".hevc"}
IMAGE_EXT = {".jpg", ".jpeg", ".png", ".webp", ".bmp", ".tif", ".tiff", ".heic", ".heif"}

MIME_EXT = {
    "video/mp4": ".mp4", "video/quicktime": ".mov", "video/webm": ".webm", "video/3gpp": ".3gp",
    "video/x-matroska": ".mkv", "video/x-m4v": ".m4v", "video/mpeg": ".mpg", "video/x-msvideo": ".avi",
    "image/jpeg": ".jpg", "image/png": ".png", "image/webp": ".webp", "image/heic": ".heic", "image/heif": ".heif",
    "image/bmp": ".bmp", "image/tiff": ".tif",
}

RUN_FILES = {"points.ply", "object.ply", "scene.glb", "preview.jpg", "frames.jpg", "result.json", "pred.npz"}

_JOB_ID_RE = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,79}")
_FRAME_RE = re.compile(r"frames/[A-Za-z0-9_-]{1,40}\.jpg")
_UNSAFE_CHARS = re.compile(r"[^A-Za-z0-9._-]+")

MIN_KNOWN_HEIGHT_CM = 1.0
MAX_KNOWN_HEIGHT_CM = 1000.0


def valid_job_id(jid) -> bool:
    """Job ids are run directory names: timestamp ids, sample-*, cli-*; never a path."""
    return isinstance(jid, str) and _JOB_ID_RE.fullmatch(jid) is not None and ".." not in jid


def run_file_path(runs_dir: Path, jid: str, name: str) -> Path | None:
    """Path of an allowed file inside runs/<jid>/, or None if the id or the name is not allowed."""
    if not valid_job_id(jid):
        return None
    if name not in RUN_FILES and _FRAME_RE.fullmatch(name) is None:
        return None
    base = (Path(runs_dir) / jid).resolve()
    p = (base / name).resolve()
    if base not in p.parents:
        return None
    return p


def clean_label(label, max_len: int = 80) -> str | None:
    """Drop control/format characters, collapse whitespace, truncate; empty -> None."""
    if label is None:
        return None
    s = "".join(" " if unicodedata.category(ch).startswith("C") else ch for ch in str(label))
    s = " ".join(s.split())[:max_len].strip()
    return s or None


def parse_known_height(value) -> float | None:
    """'82' / '82,5' / 82.5 -> float cm; None / '' / 'null' -> None; ValueError if not a sane height."""
    if value is None or (isinstance(value, str) and value.strip() in ("", "null")):
        return None
    try:
        kh = float(str(value).strip().replace(",", "."))
    except ValueError:
        raise ValueError("known_height_cm must be a number") from None
    if not math.isfinite(kh) or not (MIN_KNOWN_HEIGHT_CM <= kh <= MAX_KNOWN_HEIGHT_CM):
        raise ValueError(f"known_height_cm must be between {MIN_KNOWN_HEIGHT_CM:g} and {MAX_KNOWN_HEIGHT_CM:g} cm")
    return kh


def upload_name(filename, content_type, kind: str, default_stem: str) -> str:
    """Safe file name for an uploaded file of `kind` ("video" or "image").

    The extension must be a known video/image extension, or the content type must be video/* resp. image/*
    (then the extension is derived from it).  Raises ValueError for anything else.
    """
    allowed, prefix, fallback = (VIDEO_EXT, "video/", ".mp4") if kind == "video" else (IMAGE_EXT, "image/", ".jpg")
    base = re.split(r"[\\/]", str(filename or ""))[-1]
    stem, dot, ext = base.rpartition(".")
    if not dot:
        stem, ext = base, ""
    ext = "." + ext.lower() if ext else ""
    ctype = (content_type or "").split(";")[0].strip().lower()
    if ext not in allowed:
        if not ctype.startswith(prefix):
            raise ValueError(f"unsupported {kind} file: {base[:60]!r} ({ctype or 'no content type'})")
        ext = MIME_EXT.get(ctype, fallback)
        stem = base
    stem = _UNSAFE_CHARS.sub("_", stem).strip("._-")[:60] or default_stem
    return stem + ext

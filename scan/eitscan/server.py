"""FastAPI server: upload a video/photos -> background job -> result.json + files; serves the web UI.

Run:  .venv/bin/uvicorn eitscan.server:app --host 127.0.0.1 --port 8787
(scripts/start.sh does this detached and waits for /health)
"""

from __future__ import annotations

import io
import json
import os
import queue
import shutil
import threading
import time
import traceback
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import List, Optional

from fastapi import FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse, Response
from fastapi.staticfiles import StaticFiles

from . import PROJECT_DIR
from .da3 import rss_mb, vram_mb
from .validate import clean_label, parse_known_height, run_file_path, upload_name, valid_job_id

RUNS_DIR = Path(os.environ.get("EITSCAN_RUNS_DIR", PROJECT_DIR / "runs"))
SAMPLES_DIR = PROJECT_DIR / "samples"
WEB_DIR = PROJECT_DIR / "web"
PUBLIC_URL = os.environ.get("EITSCAN_PUBLIC_URL", "")
N_FRAMES = int(os.environ.get("EITSCAN_FRAMES", "16"))
PROCESS_RES = int(os.environ.get("EITSCAN_RES", "448"))
LOAD_MODEL = os.environ.get("EITSCAN_NO_MODEL", "0") != "1"   # for UI-only testing
MAX_UPLOAD_BYTES = int(float(os.environ.get("EITSCAN_MAX_UPLOAD_MB", "500")) * 1024 * 1024)

app = FastAPI(title="EiT Furniture Scan", docs_url="/api/docs")


@app.middleware("http")
async def _limit_upload_size(request: Request, call_next):
    # reject oversized uploads before the multipart body is read (chunked uploads are capped in _save_upload)
    if request.method == "POST" and request.url.path == "/api/scan":
        try:
            n = int(request.headers.get("content-length", "0"))
        except ValueError:
            n = 0
        if n > MAX_UPLOAD_BYTES + 1024 * 1024:
            return JSONResponse({"detail": f"upload too large (limit {MAX_UPLOAD_BYTES // 2**20} MB)"}, status_code=413)
    return await call_next(request)

_jobs: dict[str, dict] = {}
_jobs_lock = threading.Lock()
_queue: "queue.Queue[str]" = queue.Queue()
_model = None
_model_err: Optional[str] = None
_worker_started = False
_n_done = 0


def log(*a):
    print(time.strftime("[%H:%M:%S]"), "[server]", *a, flush=True)


def _now_iso():
    return datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds")


def _new_job_id():
    return time.strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:4]


def _public(job: dict) -> dict:
    j = {k: v for k, v in job.items() if k not in ("input_path",)}
    return j


def _load_results_from_disk():
    n = 0
    if not RUNS_DIR.exists():
        return 0
    for rj in RUNS_DIR.glob("*/result.json"):
        jid = rj.parent.name
        if not valid_job_id(jid):
            continue
        try:
            r = json.loads(rj.read_text())
        except Exception:
            continue
        if r.get("status") != "done":
            continue
        with _jobs_lock:
            if jid not in _jobs:
                _jobs[jid] = {"job_id": jid, "status": "done", "stage": "done", "progress": 1.0, "message": "done",
                              "created": r.get("created"), "label": r.get("label"), "dims_cm": r.get("dims_cm"),
                              "gt_dims_cm": r.get("gt_dims_cm"), "scale_source": r.get("scale_source"),
                              "input": r.get("input"), "sample_id": r.get("sample_id"), "result": r}
                n += 1
    return n


def _worker():
    global _model, _model_err, _n_done
    try:
        if LOAD_MODEL:
            from .da3 import DA3

            t0 = time.time()
            _model = DA3("cuda", load_metric=True)
            a, p = vram_mb()
            log(f"model loaded in {time.time()-t0:.1f}s  vram={a:.0f}MB rss={rss_mb():.0f}MB")
            # warm-up (cudnn / allocator) on a tiny synthetic batch; pre-import the slow exporters
            try:
                import numpy as np
                import trimesh  # noqa: F401  (1 s import, pay it now instead of in the first job)

                dummy = [np.full((336, 448, 3), 127, np.uint8)] * 2
                _model.run_anyview(dummy, process_res=224, ref_view_strategy="first")
                log("warm-up done")
            except Exception as e:  # pragma: no cover
                log("warm-up failed:", e)
    except Exception as e:
        _model_err = f"{type(e).__name__}: {e}"
        log("MODEL LOAD FAILED:", _model_err)
        traceback.print_exc()
    from .pipeline import process

    while True:
        jid = _queue.get()
        with _jobs_lock:
            job = _jobs.get(jid)
        if job is None:
            continue
        if _model is None:
            job.update(status="error", error="model not loaded: " + str(_model_err), stage="error")
            continue
        out = RUNS_DIR / jid
        job.update(status="running", stage="frames", progress=0.01, message="starting", started=_now_iso())

        def cb(stage, frac, msg, _job=job):
            _job.update(stage=stage, progress=float(frac), message=msg)

        t0 = time.time()
        try:
            r = process(job["input_path"], out, _model, job_id=jid, known_height_cm=job.get("known_height_cm"),
                        n_frames=N_FRAMES, process_res=PROCESS_RES, label=job.get("label"),
                        gt_dims_cm=job.get("gt_dims_cm"), progress=cb)
            if job.get("sample_id"):
                r["sample_id"] = job["sample_id"]
                (out / "result.json").write_text(json.dumps(r, indent=1))
            job.update(status="done", stage="done", progress=1.0, message="done", result=r, dims_cm=r["dims_cm"],
                       scale_source=r["scale_source"], input=r["input"], finished=_now_iso())
            _n_done += 1
            d = r["dims_cm"]
            log(f"job {jid} done in {time.time()-t0:.1f}s: {d['w']} x {d['d']} x {d['h']} cm ({r['scale_source']})")
        except Exception as e:
            tb = traceback.format_exc()
            log(f"job {jid} FAILED: {e}\n{tb}")
            job.update(status="error", stage="error", error=f"{type(e).__name__}: {e}", message=str(e),
                       finished=_now_iso())
            try:
                (out / "error.txt").write_text(tb)
            except Exception:
                pass
        finally:
            try:
                import torch

                torch.cuda.empty_cache()
            except Exception:
                pass


@app.on_event("startup")
def _startup():
    global _worker_started
    RUNS_DIR.mkdir(parents=True, exist_ok=True)
    n = _load_results_from_disk()
    log(f"loaded {n} past results from {RUNS_DIR}")
    if not _worker_started:
        threading.Thread(target=_worker, name="eitscan-worker", daemon=True).start()
        _worker_started = True


# --------------------------------------------------------------------------- UI / static
@app.get("/", response_class=HTMLResponse)
def index():
    return (WEB_DIR / "index.html").read_text(encoding="utf-8")


@app.get("/health")
def health():
    import torch

    a, p = vram_mb()
    with _jobs_lock:
        running = [j["job_id"] for j in _jobs.values() if j["status"] == "running"]
    return {"ok": True, "gpu": torch.cuda.is_available(), "gpu_name": torch.cuda.get_device_name(0) if torch.cuda.is_available() else None,
            "model_loaded": _model is not None, "model_error": _model_err, "queue": _queue.qsize(),
            "running": running,
            "jobs_done": _n_done, "vram_mb": round(a), "vram_peak_mb": round(p), "rss_mb": round(rss_mb()),
            "frames": N_FRAMES, "process_res": PROCESS_RES, "public_url": PUBLIC_URL, "time": _now_iso()}


@app.get("/qr.png")
def qr_png(url: Optional[str] = None):
    import segno

    url = url or PUBLIC_URL
    if not url or len(url) > 1000:
        raise HTTPException(404, "no public URL configured (EITSCAN_PUBLIC_URL)")
    buf = io.BytesIO()
    segno.make(url, error="m").save(buf, kind="png", scale=10, border=2)
    return Response(buf.getvalue(), media_type="image/png")


# --------------------------------------------------------------------------- API
def _enqueue(job: dict) -> dict:
    with _jobs_lock:
        _jobs[job["job_id"]] = job
    _queue.put(job["job_id"])
    job["queue_position"] = _queue.qsize()
    return {"job_id": job["job_id"], "status": job["status"], "queue": _queue.qsize()}


async def _save_upload(up: UploadFile, dest: Path, budget: int) -> int:
    n = 0
    with open(dest, "wb") as f:
        while True:
            chunk = await up.read(4 * 1024 * 1024)
            if not chunk:
                break
            n += len(chunk)
            if n > budget:
                raise HTTPException(413, f"upload too large (limit {MAX_UPLOAD_BYTES // 2**20} MB)")
            f.write(chunk)
    return n


@app.post("/api/scan")
async def api_scan(video: Optional[UploadFile] = File(None), images: Optional[List[UploadFile]] = File(None),
                   known_height_cm: Optional[str] = Form(None), label: Optional[str] = Form(None)):
    try:
        kh = parse_known_height(known_height_cm)
    except ValueError as e:
        raise HTTPException(400, str(e))
    label = clean_label(label)
    has_video = video is not None and bool(video.filename)
    has_images = bool(images) and any(im.filename for im in images)
    if not (has_video or has_images):
        raise HTTPException(400, "send a 'video' file or 'images' files")
    try:
        if has_video:
            names = [upload_name(video.filename, video.content_type, "video", "video")]
        else:
            imgs = [im for im in images if im.filename]
            names = [f"{i:03d}" + Path(upload_name(im.filename, im.content_type, "image", "image")).suffix
                     for i, im in enumerate(imgs)]
    except ValueError as e:
        raise HTTPException(415, str(e))
    jid = _new_job_id()
    out = RUNS_DIR / jid
    (out / "input").mkdir(parents=True, exist_ok=True)
    size = 0
    try:
        if has_video:
            dest = out / "input" / names[0]
            size = await _save_upload(video, dest, MAX_UPLOAD_BYTES)
            input_path = dest
            kind = "video"
        else:
            for im, name in zip(imgs, names):
                size += await _save_upload(im, out / "input" / name, MAX_UPLOAD_BYTES - size)
            input_path = out / "input"
            kind = "images"
    except BaseException:
        shutil.rmtree(out, ignore_errors=True)
        raise
    if size == 0:
        shutil.rmtree(out, ignore_errors=True)
        raise HTTPException(400, "empty upload")
    job = {"job_id": jid, "status": "queued", "stage": "queued", "progress": 0.0, "message": "waiting",
           "created": _now_iso(), "label": label, "known_height_cm": kh, "input_path": str(input_path),
           "input": {"type": kind, "name": Path(input_path).name, "bytes": size}, "sample_id": None, "gt_dims_cm": None}
    log(f"job {jid} queued: {kind} {size/1e6:.1f} MB label={label!r} known_h={kh}")
    return _enqueue(job)


def _read_manifest() -> list:
    mf = SAMPLES_DIR / "manifest.json"
    if not mf.exists():
        return []
    try:
        return json.loads(mf.read_text()).get("samples", [])
    except Exception as e:
        log("manifest unreadable:", e)
        return []


@app.get("/api/samples")
def api_samples():
    out = []
    for s in _read_manifest():
        s = dict(s)
        s["thumb_url"] = f"/samples/{s['thumb']}" if s.get("thumb") else None
        s["video_url"] = f"/samples/{s['video']}" if s.get("video") else None
        out.append(s)
    return {"samples": out}


@app.post("/api/scan/sample")
async def api_scan_sample(request: Request):
    body = {}
    try:
        body = await request.json()
    except Exception:
        form = await request.form()
        body = dict(form)
    if not isinstance(body, dict):
        raise HTTPException(400, "expected {\"sample_id\": ...}")
    sid = body.get("sample_id")
    s = next((x for x in _read_manifest() if x["id"] == sid), None)
    if s is None:
        raise HTTPException(404, f"unknown sample {sid!r}")
    src = SAMPLES_DIR / s["video"]
    if not src.exists():
        raise HTTPException(404, f"sample file missing: {s['video']}")
    try:
        kh = parse_known_height(body.get("known_height_cm"))
    except ValueError as e:
        raise HTTPException(400, str(e))
    jid = _new_job_id()
    job = {"job_id": jid, "status": "queued", "stage": "queued", "progress": 0.0, "message": "waiting",
           "created": _now_iso(), "label": s.get("title"), "known_height_cm": kh, "input_path": str(src),
           "input": {"type": "video", "name": Path(s["video"]).name}, "sample_id": sid, "gt_dims_cm": s.get("gt_dims_cm")}
    log(f"job {jid} queued: sample {sid}")
    return _enqueue(job)


@app.get("/api/jobs")
def api_jobs(limit: int = 30):
    limit = max(1, min(limit, 500))
    with _jobs_lock:
        jobs = sorted(_jobs.values(), key=lambda j: j.get("created") or "", reverse=True)[:limit]
    return {"jobs": [{k: v for k, v in _public(j).items() if k != "result"} for j in jobs]}


@app.get("/api/jobs/{jid}")
def api_job(jid: str):
    if not valid_job_id(jid):
        raise HTTPException(404, "no such job")
    with _jobs_lock:
        job = _jobs.get(jid)
    if job is None:
        rj = RUNS_DIR / jid / "result.json"
        if rj.exists():
            r = json.loads(rj.read_text())
            return {"job_id": jid, "status": "done", "stage": "done", "progress": 1.0, "result": r, "dims_cm": r.get("dims_cm")}
        raise HTTPException(404, "no such job")
    return _public(job)


@app.get("/api/jobs/{jid}/files/{name:path}")
def api_job_file(jid: str, name: str):
    p = run_file_path(RUNS_DIR, jid, name)
    if p is None:
        raise HTTPException(404, "file not allowed")
    if not p.is_file():
        raise HTTPException(404, "not found")
    media = {"ply": "application/octet-stream", "glb": "model/gltf-binary", "jpg": "image/jpeg",
             "json": "application/json", "npz": "application/octet-stream"}.get(p.suffix[1:], "application/octet-stream")
    return FileResponse(str(p), media_type=media, filename=p.name if p.suffix in (".ply", ".glb", ".json") else None)


if SAMPLES_DIR.exists():
    app.mount("/samples", StaticFiles(directory=str(SAMPLES_DIR)), name="samples")
if WEB_DIR.exists():
    app.mount("/static", StaticFiles(directory=str(WEB_DIR)), name="static")

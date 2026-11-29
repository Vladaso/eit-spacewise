# eit-scan — furniture dimensions from a phone video (EiT group 7, web scan)

Phone/PC browser → short video of a piece of furniture → Depth Anything 3 on the laptop GPU → coloured point
cloud → floor removed → gravity-aligned bounding box → **W × D × H in cm** in an interactive three.js viewer.
Works on any phone with a browser (iOS Safari, Android Chrome); nothing to install on the phone.

More: design, pipeline thresholds, numbers, decisions and gotchas in `../docs/web-scan-notes.md`; the demo
script in `../docs/demo-script.md`; the survey of existing solutions in `../docs/existing-solutions.md`; the
original 9 Nov task brief in `../docs/history/web-scan-brief-2026-11-09.md`.

## Requirements

- Linux or WSL2 (Ubuntu), NVIDIA GPU with ≥ 8 GB VRAM, CUDA 12.x driver, Python 3.12, `uv`.
- Disk ≈ 11 GB for the Python env (~8 GB) and the two model checkpoints (~3 GB).
- RAM: the server needs ~2.2–2.7 GB RSS (+1.4 GB briefly while the models load).

## Setup

```bash
scripts/setup.sh            # not run end-to-end in this repo state (11 GB of downloads); syntax-checked only
```

It creates `.venv` with `uv venv --python 3.12`, installs the pinned `requirements.txt` (torch 2.11 cu128 from the
PyTorch index, the rest from PyPI), clones Depth Anything 3 at a pinned commit into `third_party/` and installs
it with `--no-deps`, downloads `DA3-LARGE-1.1` and `DA3METRIC-LARGE` into `models/ckpt/` and copies
`config.example.sh` to `config.local.sh`. Re-running skips finished steps. Needs `git`, `curl` and an NVIDIA
driver; `ffmpeg` comes with the `imageio-ffmpeg` wheel and `libusb` for open3d is bundled in `lib/`.

On Windows, the server runs in WSL2 from a runtime folder that `..\demo\start-server.cmd` keeps in sync with this
folder (see `../demo/README.md`).

## Run

```bash
scripts/start.sh            # idempotent; starts uvicorn on 127.0.0.1:8787 detached, waits for the model (~15 s)
scripts/status.sh           # health JSON, GPU memory, RAM, last log lines, phone route check
scripts/stop.sh
scripts/process.sh samples/chair-3/video.mp4 --gt 49,47,71          # CLI, prints W x D x H
scripts/process.sh my.mp4 --known-height-cm 82 --out runs/mine      # with a known height (overrides the scale)
```

The CLI loads its own copy of the models; stop the server first if RAM is tight.

- PC: http://localhost:8787 (WSL2 forwards localhost to Windows).
- Phone: needs HTTPS and a route to the PC, e.g. Tailscale Serve
  (`tailscale serve --bg --https=8443 http://127.0.0.1:8787`) → `https://<pc-name>.<tailnet>.ts.net:8443/`.
  The UI shows that URL as a QR code ("Show QR for phone") when `EITSCAN_PUBLIC_URL` is set.
- In the page: **Scan (record video)** on a phone, **Pick a video or photos…**, or **Try a demo sample**.

## Configuration

Local, git-ignored settings go into `config.local.sh` (sourced by the scripts).

| variable | default | meaning |
|---|---|---|
| `EITSCAN_HOST` | `127.0.0.1` | listen address |
| `EITSCAN_PORT` | `8787` | listen port |
| `EITSCAN_PUBLIC_URL` | — | public phone URL (QR code, status check), e.g. `https://<pc-name>.<tailnet>.ts.net:8443/` |
| `EITSCAN_PUBLIC_RESOLVE_IP` | — | IP for `curl --resolve` in the route check when the host has no MagicDNS |
| `EITSCAN_FRAMES` | `16` | frames per job on the server |
| `EITSCAN_RES` | `448` | DA3 processing resolution on the server |
| `EITSCAN_HEAD_CHUNK` | `4` | frames per chunk in DA3's DPT head (VRAM peak) |
| `EITSCAN_NO_MODEL` | — | `1` = start without the models (UI-only) |
| `EITSCAN_MAX_UPLOAD_MB` | `500` | upload size limit per job (HTTP 413 above it) |
| `EITSCAN_RUNS_DIR` | `runs/` | where job folders are written |
| `EITSCAN_CKPT_DIR` | `models/ckpt/` | model checkpoints |
| `EITSCAN_SAVE_PRED` | `1` | `0` = do not save the raw DA3 prediction `pred.npz` per job (used by `scripts/dev/dev_fit.py`) |

Template: `config.example.sh`.

## API

| endpoint | what |
|---|---|
| `GET /` | the UI (`web/index.html`) |
| `GET /health` | `{ok, gpu, model_loaded, queue, public_url, …}` |
| `POST /api/scan` | multipart `video` or `images[]`, optional `known_height_cm`, `label` → `{job_id}` |
| `POST /api/scan/sample` | `{sample_id}` → `{job_id}` |
| `GET /api/jobs` | recent jobs |
| `GET /api/jobs/{id}` | status / stage / progress / result |
| `GET /api/jobs/{id}/files/{name}` | job files (`points.ply`, `scene.glb`, `preview.jpg`, …) |
| `GET /api/samples` | `samples/manifest.json` (read on every request) |
| `GET /qr.png` | QR code of the public URL |
| `/samples/*`, `/static/*` | sample media, vendored three.js |

Uploads are streamed to disk in 4 MB chunks, limited to `EITSCAN_MAX_UPLOAD_MB`; only video/image types are accepted. One worker thread, jobs run sequentially.
Example: `curl -s -F video=@chair.mp4 -F known_height_cm=82 http://localhost:8787/api/scan`.

`result.json` (the UI and the evaluator depend on this schema; the pipeline adds `fit_stats`, `metric_info`,
`focus`):

```json
{"job_id":"…","status":"done","created":"ISO","input":{"type":"video","name":"…","n_frames_used":16},
 "dims_cm":{"w":48.2,"d":51.0,"h":88.7},"scale_source":"da3-metric|known-height|none",
 "box":{"center":[x,y,z],"size_m":[w,d,h],"rotation":[[…3x3…]],"corners":[[x,y,z]×8]},
 "floor":{"normal":[x,y,z],"offset":0.0},"cameras":[{"w2c":[[…3x4…]],"K":[[…3x3…]]}],
 "n_points":123456,"timing_s":{"frames":1.2,"recon":6.5,"metric":1.1,"fit":0.4,"total":9.8},
 "gt_dims_cm":{"w":…,"d":…,"h":…} or null,"files":{"ply":"points.ply","glb":"scene.glb","preview":"preview.jpg"},
 "warnings":["…"]}
```

## Tests and evaluation

```bash
.venv/bin/python scripts/run_samples.py      # all manifest samples vs GT (one model load)
.venv/bin/python scripts/eval_samples.py     # compare runs with ground truth -> samples/eval.md (git-ignored)
.venv/bin/python scripts/dev/dev_fit.py runs/<id>   # re-run the CPU half from pred.npz (not run here)
```

UI smoke test (`scripts/uitest.mjs`, jsdom, no WebGL) against a running server: set up once with
`mkdir -p tmp/uitest && cd tmp/uitest && echo '{"type":"module"}' > package.json && npm install jsdom@25`, then
from `tmp/uitest` run `node ../../scripts/uitest.mjs http://127.0.0.1:8787` (the script loads `jsdom` from the
working directory). It runs a demo sample, uploads `samples/chair-3/video.mp4` with a known height and checks
the result card, links, gallery and QR modal (18/18 on 29 Nov).

Unit tests (stdlib `unittest`, no GPU, no model; validation and box fit on synthetic data):

```bash
.venv/bin/python -m unittest discover -s tests -v
```

## Samples and fallback

- `samples/` — three Objectron chair clips with ground truth (`samples/README.md`); "Try a demo sample" in the UI.
- `fallback/runs/sample-chair-N/` — pre-computed `preview.jpg`, `frames.jpg`, `result.json` for when the GPU
  server cannot run (`fallback/README.md`).

## Licences

Depth Anything 3 code and `DA3METRIC-LARGE` weights: Apache-2.0; `DA3-LARGE-1.1` weights: **CC BY-NC 4.0**
(non-commercial). three.js: MIT. Objectron samples: C-UDA-1.0 (`samples/README.md`). `lib/libusb-1.0.so.0`:
LGPL-2.1.

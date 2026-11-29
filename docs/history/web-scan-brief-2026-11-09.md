# BRIEF — EiT furniture scan demo ("eit-scan")

Written 2026-11-09 01:58 by the owner's orchestrator agent for the Claude Code build agents. Owner: Vladimír Jakabovič.

> Historical document: the task brief for the 9 Nov 2026 web-scan build (was `scan/BRIEF.md`). Machine-specific
> values (host names, user, paths) are replaced by placeholders such as `<wsl-runtime-dir>`. The current docs
> are `scan/README.md` and `docs/web-scan-notes.md`.

## The ask (verbatim from Vladimír, 01:50 today)
"our project is in simplicity trying to make 3d models of furniture from a simple video scan (ideally getting
their dimensions, for now just fitting a bounding box would suffice). We want this to work for both ios and
android, I want a quick demo for tomorrow use whatever means necessary ... a simple demo I could run and
showcase tomorrow, would be great if (with some manual setup ofc) I could run it on my phone, work hard!"

## Hard facts
- Demo is at the EiT (Experts in Teams, SDU) group-7 supervision meeting **today Mon 9 Nov 13:00, room M401**.
  Everything must be finished, tested, committed and documented **by 08:00**. A rough but working end-to-end
  path must exist (and be committed) by **05:30** at the latest; polish only after that.
- Phone: OnePlus 12R (CPH2609), Android, Chrome. Teammates have iPhones. Cross-platform requirement is met by a
  **mobile web app** (browser only): `<input type="file" accept="video/*" capture="environment">` opens the
  native camera on both iOS Safari and Android Chrome. No native app work.
- Network: the phone reaches this machine only over Tailscale. **The orchestrator already configured Tailscale Serve:
  `https://<pc-name>.<tailnet>.ts.net:8443/` → `http://127.0.0.1:8787`** (tailnet only, valid TLS cert).
  The server therefore MUST listen on `127.0.0.1:8787` with the app at the root path `/`, using only
  relative URLs. On the PC itself: `http://localhost:8787`. Do NOT run any `tailscale` command.
  (The phone's Tailscale is currently offline; Vladimír turns it on before the demo — not our problem.)
- Machine: WSL2 Ubuntu, unprivileged user, **no sudo / no apt**, 4 CPUs, **only 5 GB RAM + 2 GB swap**,
  950 GB disk, download ~20 MB/s. GPU works inside WSL: **RTX 4060 Laptop 8 GB**, driver 577 / CUDA 12.9
  (`/usr/lib/wsl/lib/nvidia-smi`, not on PATH). System python3 = 3.12.3 without pip. **Use `uv`**
  (`~/.local/bin/uv`, v0.13.7): `uv venv .venv --python 3.12`, `uv pip install ...`, `uv run ...`.
  Torch: `uv pip install torch torchvision --index-url https://download.pytorch.org/whl/cu128`.
  ffmpeg is NOT installed: use the `imageio-ffmpeg` wheel (bundles a static ffmpeg binary; call
  `imageio_ffmpeg.get_ffmpeg_exe()`) or a static build in `bin/`.
- Other services run on this same WSL and must not be disturbed: never touch files outside the project dir or
  their ports, never restart anything, never run `wsl`/`shutdown`. Never use TTS / audio anywhere.
- Project dir: `<wsl-runtime-dir>/` (this file). Git root is the
  orchestrator's workspace, which has unrelated uncommitted changes — commit ONLY paths under
  `projects/eit-scan/` (`git add projects/eit-scan`), never `git add -A`. Add a `.gitignore` for `.venv/`,
  `models/`, `runs/`, `samples/**/*.mp4|*.MOV`, `web/vendor/` is fine to commit.
- Keep the Hugging Face cache inside the project: `export HF_HOME=<wsl-runtime-dir>/models`.

## Chosen approach (after a quick existing-solutions check)
Server-side feed-forward 3D reconstruction on the laptop GPU; phone/PC browser for capture + viewing.

Model choice (RAM-driven — 5 GB RAM rules out the big ones):
1. **Depth Anything 3** (ByteDance-Seed/Depth-Anything-3, Nov 2025; `pip install -e .` of the repo, needs
   `torch>=2`, xformers optional). Use **`depth-anything/DA3-LARGE-1.1`** (1.64 GB safetensors, any-view model:
   consistent multi-view depth + camera poses/intrinsics from N frames, scale-free) and
   **`depth-anything/DA3METRIC-LARGE`** (1.34 GB, monocular metric depth: `metric_depth = focal * net_output / 300`,
   focal in px) to recover real-world scale: run the metric model on 2–3 reference frames, use the any-view
   intrinsics for `focal`, scale = median(metric_depth / anyview_depth) over confident pixels (this is what
   their `DA3NESTED-*` models do — read `src/depth_anything_3/` to replicate the nesting; the nested
   GIANT-LARGE checkpoint is 6.8 GB → NOT loadable here). The CLI `da3 auto|video` and the Python API
   (`DepthAnything3.from_pretrained(...).inference(images)` → `depth`, `conf`, `extrinsics` (w2c OpenCV),
   `intrinsics`, `processed_images`) are documented in the repo README and `docs/CLI.md`.
   Both models are ungated on Hugging Face (checked 01:57).
2. Fallbacks if DA3 fails to install/run within ~45 min: `facebook/map-anything-apache` (metric out of the box
   but 4.9 GB fp32 → must be loaded tensor-by-tensor straight to GPU via `safetensors` with the model built on
   the `meta` device, then bf16), or `depth-anything/DA3METRIC-LARGE` alone on the single best frame
   (metric point cloud of one view → box from one side; worse but demo-able).
- Rejected: COLMAP/OpenMVS/Meshroom (slow, scale-free, no apt), nerfstudio/gsplat (hours), native ARCore/ARKit
  (platform-specific, exists separately as a bonus APK), VGGT-1B (5 GB, scale-free).

## Pipeline (CLI first, then wrap in the server)
1. Input: a video (mp4/mov/webm/3gp; HEVC from iPhones must decode — ffmpeg's built-in hevc decoder does) or a
   set of photos. Frames: ~16–24 evenly spaced over the clip (`ffmpeg -i in -vf fps=…`), respect rotation
   metadata (ffmpeg autorotates by default), downscale so the long side ≤ 1024 before the model's own resize
   (DA3 default ~504 px). Optionally drop blurry frames (Laplacian variance).
2. DA3-LARGE any-view inference → per-frame depth, conf, poses, intrinsics → unproject with colours → merge →
   confidence filter, depth-edge filter, voxel downsample (Open3D or numpy) to ≤ 300k points.
3. Metric scale via DA3METRIC-LARGE as above; also allow a user-supplied known dimension
   (`known_height_cm`) which overrides the scale (and report which scale source was used).
4. Floor + object: the world frame is the first camera (OpenCV: +y down). Camera "up" ≈ −(mean of the cameras'
   y axes in world). RANSAC plane fit (Open3D `segment_plane`), take the plane with most inliers whose normal is
   within ~35° of camera-up → floor; flip the normal to point toward the cameras. Remove floor points (±2 cm)
   and everything below. Remove large vertical planes far from the scene centre (walls) if needed. DBSCAN
   cluster the rest; the object = the cluster nearest the point where the camera optical axes converge (least
   squares intersection of the viewing rays; when you circle furniture the rays meet at it), tie-break by size.
5. Gravity-aligned oriented box: rotate so floor normal = +Z, project the object cluster to XY, OpenCV
   `minAreaRect` (use the 1–99 % extents / drop outliers) → width, depth, yaw; height = 99th percentile of Z
   above the floor. Report W × D × H in cm (W = longer footprint side), the 8 corners in world coords, the floor
   plane, cameras, point count, timings, scale source, and confidence notes.
6. Outputs per job in `runs/<job_id>/`: `frames/*.jpg`, `points.ply` (binary, RGB), `scene.glb` (points as
   POINTS primitive + box as lines, if easy), `result.json` (schema below), `preview.jpg` (top view or render).
7. Also a pure CLI: `uv run python -m eitscan.cli process <video_or_dir> --out runs/x [--known-height-cm N]`
   printing the dims — this is the PC fallback demo.

`result.json` (keep this schema; the UI and the sample evaluation depend on it):
```json
{"job_id":"…","status":"done","created":"ISO","input":{"type":"video","name":"…","n_frames_used":20},
 "dims_cm":{"w":48.2,"d":51.0,"h":88.7},"scale_source":"da3-metric|known-height|none",
 "box":{"center":[x,y,z],"size_m":[w,d,h],"rotation":[[…3x3…]],"corners":[[x,y,z]×8]},
 "floor":{"normal":[x,y,z],"offset":0.0},"cameras":[{"w2c":[[…3x4…]],"K":[[…3x3…]]}],
 "n_points":123456,"timing_s":{"frames":1.2,"recon":6.5,"metric":1.1,"fit":0.4,"total":9.8},
 "gt_dims_cm":{"w":…,"d":…,"h":…} or null,"files":{"ply":"points.ply","glb":"scene.glb","preview":"preview.jpg"},
 "warnings":["…"]}
```

## Server + web UI
- FastAPI + uvicorn on `127.0.0.1:8787`, model loaded once at startup and kept on the GPU (log VRAM/RSS;
  stay well under 5 GB RSS), one background worker (queue; jobs run sequentially), job state in memory +
  `runs/<id>/result.json` on disk so restarts keep the gallery.
- Endpoints: `GET /` (UI), `GET /health` ({ok, gpu, model_loaded, queue}), `POST /api/scan` (multipart
  `video` or several `images`, optional `known_height_cm`, `label`) → `{job_id}`; `POST /api/scan/sample`
  `{sample_id}`; `GET /api/jobs` (recent), `GET /api/jobs/{id}` (status/stage/progress/result),
  `GET /api/jobs/{id}/files/{name}`; `GET /api/samples` (from `samples/manifest.json`, see below);
  `GET /qr.png` (QR code of `https://<pc-name>.<tailnet>.ts.net:8443/` using the pure-python `segno`
  package) so the PC screen can show a QR for phones. Max upload ≥ 500 MB. CORS not needed (same origin).
- UI (mobile-first, no build step, vanilla JS + three.js ES modules vendored under `web/vendor/` with an
  importmap — download `three.module.js`, `OrbitControls.js`, `PLYLoader.js` from jsdelivr for one pinned
  version; keep a CDN fallback): one page: title "EiT Furniture Scan (group 7)", big **Scan** button (file input
  with `capture="environment"`, also accepts picking an existing video or photos), optional "known height (cm)"
  field, upload progress, then stage text with a spinner (extracting frames → reconstructing → scale →
  fitting box), then the result: **W × D × H in cm** large, the three.js viewer (coloured point cloud, box
  wireframe, floor grid, dimension labels as sprites, touch orbit/zoom, auto-fit camera), the input frames
  strip, GT comparison if the sample has `gt_dims_cm` (per-dim error %), download links (PLY/GLB/JSON),
  a "Try a demo sample" section listing `samples/manifest.json` entries (thumbnail + run button), a gallery of
  past scans, and a "Show QR for phone" link. Must work on iOS Safari and Android Chrome (test what you can
  with curl + a headless check of the JS at least syntactically; keep the JS simple).
- Scripts: `scripts/start.sh` (idempotent: starts uvicorn detached with `setsid nohup`, logs to
  `logs/server.log`, waits for `/health`), `scripts/stop.sh`, `scripts/status.sh`, `scripts/process.sh <video>`.
  Vladimír opens the demo from Windows: `http://localhost:8787` (WSL2 localhost forwarding) — document it.

## Samples (contract with the data agent, which fills `samples/`)
`samples/manifest.json`:
```json
{"samples":[{"id":"chair-1","title":"Chair (Objectron chair/batch-24/14)","video":"chair-1/video.mp4",
  "thumb":"chair-1/thumb.jpg","gt_dims_cm":{"w":…,"d":…,"h":…},"source":"Google Objectron, CC-BY 4.0",
  "notes":"…"}]}
```
Paths are relative to `samples/`. If the manifest does not exist yet, test with any short clip you can make or
download (e.g. frames from the DA3 repo's `assets/examples`), and re-check for the manifest later; the sample
runner must work as soon as the file appears (read it on each request, no restart).

## Working rules
- Verify, don't assume: run every step for real (`nvidia-smi`, a real DA3 inference, a real HTTP upload with
  curl, a real result.json). Read the DA3 README/docs/source before coding against it.
- Write `STATUS.md` in the project every ~30 min (time, what works, what's next, blockers) — the orchestrator polls it.
  Keep `NOTES.md` (how it works, how to run, gotchas) current; write `DEMO.md` (showcase script: phone steps,
  PC steps, fallback steps, talking points, known limits). Commit small and often (`projects/eit-scan` only).
- Do not message Vladimír or any channel; report to the orchestrator in your final answer (what works, how to run,
  what's unverified, open risks). No TTS/audio. No `git add -A`. Do not touch other projects.

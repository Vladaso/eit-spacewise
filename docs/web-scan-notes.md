# Web scan (`scan\`) — design, pipeline, numbers, decisions, gotchas

Technical notes on the cross-platform web scan ("eit-scan"), for the technical implementation report. How to
set it up and run it: `scan/README.md`. Demo script: `docs/demo-script.md`. Survey of alternatives:
`docs/existing-solutions.md`. Original task brief: `docs/history/web-scan-brief-2026-11-09.md`.

Built in the night of 8–9 Nov 2026 by a Claude Code build agent (plus a data agent for the samples) for the
EiT group-7 supervision demo. This file merges the former `scan/NOTES.md` (how it works, gotchas) and
`scan/STATUS.md` (the build log, §8).

## 1. What it does

Phone/PC browser uploads a short video (or photos) of a piece of furniture → the server reconstructs a coloured
3D point cloud with **Depth Anything 3** on the laptop GPU → finds the floor, isolates the object, fits a
gravity-aligned oriented bounding box → shows **W × D × H in cm** with an interactive three.js viewer.
Also a CLI (`scripts/process.sh`) and a "run demo sample" button (Objectron chairs with ground truth).

## 2. Design

- **Capture in the browser, compute on our GPU.** The cross-platform requirement (iOS and Android) is met by a
  mobile web page: `<input type="file" accept="video/*" capture="environment">` opens the native camera on both
  iOS Safari and Android Chrome. No app install, one code base. The phone only needs a browser.
- **Feed-forward reconstruction.** DA3 takes all frames at once and returns per-frame depth, confidence, camera
  poses and intrinsics in one pass (no COLMAP/SfM, no per-scene optimisation).
- **Scale from a second model.** The any-view model has no metric scale; the monocular metric model
  `DA3METRIC-LARGE` provides it, exactly the way DA3's own "nested" model does; or the user types a known height.
- **Plain geometry for the box.** Floor by RANSAC (gravity), object = the cluster where the camera axes converge,
  box = minimum-area rectangle of the footprint + height above the floor.
- **One server process, one GPU worker.** Both models stay resident on the GPU; jobs run sequentially from a
  queue; results are files on disk so a restart keeps the gallery.
- **Source vs runtime.** `scan\` in the repo is the source of truth. The server runs from a copy in a WSL2
  runtime folder that also holds `.venv`, `models/`, `runs/`, `logs/` and `third_party/` (synced by
  `demo\start-server.cmd`).

## 3. Layout

```
eitscan/            python package
  da3.py            thin DA3 wrapper (builds DepthAnything3Net from the yaml config, loads safetensors to the GPU,
                    runs any-view + metric forward passes, computes the metric scale like DA3NESTED does)
  frames.py         ffmpeg (imageio-ffmpeg static binary) frame extraction, blur filter, image loading
  recon.py          unprojection, confidence/edge filtering, voxel downsampling, multi-view consistency
  fit.py            floor RANSAC, focus (ray convergence), focus band, DBSCAN object pick, density trim, box fit
  export.py         binary PLY, GLB (trimesh), preview.jpg (top + front view), frames strip
  pipeline.py       run_model() [GPU half] + postprocess() [CPU half] + process(); result.json writer
  cli.py            python -m eitscan.cli process <video|dir> --out runs/x [--known-height-cm N] [--gt w,d,h]
  server.py         FastAPI app (one background worker thread, model kept on the GPU)
web/index.html      the whole UI (vanilla JS module + importmap); web/vendor/ = three.js 0.170.0 (pinned)
scripts/            start.sh stop.sh status.sh process.sh (+ dev_*.py diagnostics, run_samples.py, eval_samples.py)
samples/            manifest.json + chair-1..3 (from the data agent; GT from Objectron annotations)
fallback/runs/      pre-computed results for the three samples (the always-works demo)
lib/libusb-1.0.so.0 needed by the open3d wheel (not installed system-wide, no sudo) — preloaded via ctypes

runtime folder only (git-ignored):
models/ckpt/        da3-large/ and da3metric-large/ model.safetensors + config.json (3 GB)
third_party/Depth-Anything-3   upstream repo (re-clone + `uv pip install --no-deps -e` if missing)
runs/<job_id>/      frames/, pred.npz, points.ply, object.ply, scene.glb, preview.jpg, frames.jpg, result.json
logs/server.log     uvicorn + pipeline log
```

## 4. Environment

`uv venv .venv --python 3.12`; torch cu128 from the PyTorch index; everything else from PyPI (`numpy<2`,
open3d 0.20, opencv-python-headless, fastapi, uvicorn, python-multipart, imageio-ffmpeg, segno, trimesh, einops,
omegaconf, addict, safetensors, huggingface_hub, scipy). DA3 installed with
`uv pip install --no-deps -e third_party/Depth-Anything-3` — its declared deps (evo, moviepy, pycolmap,
xformers…) are NOT needed because we never import `depth_anything_3.api`; `eitscan/da3.py` talks to
`DepthAnything3Net` directly. `HF_HOME` = `models/`.

Build machine: WSL2 Ubuntu, no sudo/apt, 4 CPUs, 5 GB RAM + 2 GB swap, RTX 4060 Laptop 8 GB, driver 577 /
CUDA 12.9, Python 3.12.3, uv; torch 2.11.0+cu128. ffmpeg comes from the `imageio-ffmpeg` wheel.

## 5. Pipeline details

1. **Frames**: `ffmpeg -ss 0.15 -i video -vf fps=N/duration,scale(long side ≤ 1024) -frames:v N -q:v 2` → N=16
   (server) / 20 (CLI) JPEGs; ffmpeg auto-rotates by the display matrix (phone portrait videos are upright);
   HEVC/VP9/AV1 decoders are built into the imageio-ffmpeg binary. Blurry frames (Laplacian variance < 35 % of the
   median) are dropped (keeps ≥ 8). Photos: EXIF-rotated, long side ≤ 1024.
2. **DA3 any-view** (`depth-anything/DA3-LARGE-1.1`, 0.35 B): all frames in one forward pass at 448 px (server) /
   504 px (CLI), bf16 autocast, `ref_view_strategy="middle"`. Output per frame: depth (scale-free), confidence,
   w2c extrinsics (OpenCV, +y down), intrinsics at the processed resolution. View order is restored by the backbone.
3. **Metric scale** (`depth-anything/DA3METRIC-LARGE` on 3 frames, first/middle/last): metric depth =
   `net_output * focal_px / 300` with the any-view focal (exactly `apply_metric_scaling` in DA3), then the
   least-squares scalar `s = <metric, anyview> / <anyview, anyview>` over pixels with conf ≥ median, non-sky, as in
   `NestedDepthAnything3Net._apply_depth_alignment`; we take the median over the 3 frames and report the per-frame
   spread (a warning is added if > 15 %). `known_height_cm` rescales the final result instead (`scale_source`).
4. **Point cloud**: unproject with K⁻¹ and c2w, scaled by `s`; drop conf < 30th percentile (50th for the fitting
   cloud), depth-edge pixels (relative Sobel gradient > 5 %/px, dilated), and depth > 4× median; voxel-downsample
   (6 mm → ≤ 300 k points for display, 15 mm → ≤ 120 k for fitting), statistical outlier removal, multi-view
   consistency (a point must agree within 8 % with the depth maps of ≥ 2 other frames).
5. **Floor**: iterative RANSAC planes (open3d `segment_plane`, 2 cm). Candidate = normal within 60° of camera-up
   (−y of the cameras; phones pitch down 20–50°, so 35° was too strict) and cameras above it → the largest one; else
   the most horizontal within 78°; else a fallback plane ⟂ camera-up at the 2nd-percentile height. Refined by SVD,
   then a **trimmed quadratic surface** `h_plane ≈ q(x, y)` is fit on the points within ±12 cm of the plane: DA3's
   floors are slightly curved (up to ±8 cm over 2 m on sample chair-2) and with a flat plane the bulging floor
   survived the removal and glued the chair to the whole room. Heights are measured relative to that surface.
6. **Object**: remove points < max(6 cm, 3.5 × floor residual σ) above the floor surface; remove big vertical
   planes far from the focus (walls);
   **focus** = least-squares intersection of the optical axes (fallback: mean ray at median depth); radial crop
   1.6 m around the focus; **focus band** = the object's extent along the mean viewing direction measured on the
   points horizontally within 0.3 m of the focus, padded by 30 % (cuts walls behind / clutter in front); DBSCAN
   (eps 4.5 cm, min 15) → cluster nearest the focus (ties → bigger) + fragments inside its footprint; statistical
   outlier removal; 2-D density trim (3 cm cells, connected component of the densest cell).
7. **Box**: rotate so the floor normal is +Z; `cv2.minAreaRect` on the footprint (after dropping the 1 % farthest
   points) gives the yaw; W/D = 1–99 % extents along the rect axes (W = longer); H = 99th percentile of height above
   the floor; corners/centre/rotation reported in world coordinates (`box.rotation` columns = W axis, D axis, up).
8. **Outputs** (`runs/<id>/`): `result.json` (schema in `scan/README.md` + `fit_stats`, `metric_info`, `focus`),
   `points.ply` (binary, RGB), `object.ply` (points inside the box), `scene.glb` (POINTS + box LINES, trimesh),
   `preview.jpg` (top + front view with the box), `frames.jpg` (strip), `frames/*.jpg`, `pred.npz` (model outputs —
   lets you re-run the CPU half offline: `scripts/dev/dev_fit.py runs/<id>`).

Server internals: one worker thread loads both models at startup (≈ 10 s, 2.85 GB VRAM resident, RSS ≈ 2.2 GB)
and processes jobs sequentially from a queue. Jobs live in memory + `runs/<id>/`; on restart all
`runs/*/result.json` are reloaded into the gallery. Uploads are streamed to disk in 4 MB chunks (no size limit).
The app uses only relative URLs, so it works behind any reverse proxy at the root path.

## 6. Measurements and numbers

Ground truth = human-annotated Objectron boxes, treat as ±2–5 cm (`scan/samples/README.md`). Server path
(16 frames @ 448 px, metric-model scale), final code of 9 Nov:

| sample | ours W × D × H (cm) | ground truth (cm) | error W / D / H | mean |
|---|---|---|---|---|
| chair-1, beige tub armchair | 77.8 × 61.5 × 70.2 | 86 × 70 × 81 (IKEA spec 79 × 69 × 78) | −9.5 / −12.1 / −13.3 % | 11.7 % |
| chair-2, red bar chair | 47.7 × 41.2 × 98.2 (final run 47.8 × 41.3 × 98.2) | 51 × 47 × 102 | −6.5 / −12.3 / −3.7 % | 7.5 % |
| chair-3, wooden T-back chair | 44.0 × 39.5 × 68.2 | 49 × 47 × 71 | −10.2 / −16.0 / −3.9 % | 10.0 % |

- Mean absolute error ≈ **9.6 %** (38 % before the curved-floor fix). `scripts/eval_samples.py` reported 8.5 %
  for "latest run per sample", which counted a chair-3 run with the known height (45.9 × 41.1 × 71.0).
- Heights within 4 % except chair-1 (scale); footprints ≈ −10 % because the clips cover only 70–134° of arc.
- chair-1 against IKEA's published spec (79 × 69 × 78): −1.5 / −10.9 / −10.0 %; the Objectron box is 1–7 cm loose.
- CLI path (20 frames @ 504 px): chair-1 77.2 × 62.0 × 70.0 cm, 8.6 s pipeline, 35 s incl. model load. The
  shipped fallback results (`scan/fallback/README.md`, run at 02:52): 77.6 × 61.1 × 69.8, 48.2 × 42.0 × 98.6,
  43.7 × 39.1 × 68.7.
- Time per job on the server: 5–7 s for a 10 s clip after the VRAM fix (8–11 s before it); DA3 forward ≈ 2–3 s
  (was 7–9 s). Model load ≈ 10–20 s.
- Models: `DA3-LARGE-1.1` 1.64 GB + `DA3METRIC-LARGE` 1.34 GB safetensors, 0.35 B parameters each.
- VRAM: 2.85 GB resident (both models fp32); peak 4.7 GB (16 @ 448), 4.9 GB (20 @ 448), 5.3 GB (16 @ 504),
  5.6 GB (20 @ 504) with the head patched to `chunk_size=4`; 5.7 GB peak for 16 @ 448 before. RSS 2.2–2.7 GB.
- Point cloud: up to 300 k points displayed, ≤ 120 k for fitting.
- Sample clips: 8.1–9.9 s, 540 × 720, 30 fps; camera arcs ~70° / ~134° / ~86°.
- Also verified on 9 Nov: an 18 MB original Objectron .MOV (1920×1440 + rotation metadata) uploaded through the
  phone URL → upright frames, 77.7 × 62.2 × 70.0 cm (same as the sample); known-height override (H = 71.0
  exactly); photo upload (10 JPEGs); 400 on empty upload; 404 on path traversal; UI smoke test 18/18.

## 7. Decisions

| Decision | Why |
|---|---|
| Web page + laptop GPU instead of a native app | iOS + Android with zero install and one code base; the native ARCore app (FurniScan) never ran on a phone and the owner's phone is not on the ARCore list. |
| Depth Anything 3 (any-view LARGE-1.1 + METRIC-LARGE) | RAM-driven: 5 GB RAM rules out VGGT (~1.2 B, 5 GB, scale-free), MapAnything (4.9 GB fp32) and DA3's nested GIANT-LARGE (6.8 GB). DA3's 0.35 B models fit. |
| Scale = median over 3 frames of the least-squares alignment to the metric model | Replicates DA3NESTED without loading it; the per-frame spread gives a warning signal (> 15 %). |
| Known height overrides the scale | One tape measurement gives an exact scale (`scale_source: known-height`). |
| 16 frames @ 448 px on the server | Keeps the VRAM peak below the ~5.5 GB threshold where WSL starts paging. The CLI uses 20 @ 504. |
| DPT head `chunk_size=4` (patched in `da3.py`, env `EITSCAN_HEAD_CHUNK`) | Identical outputs, peak 5.7 → 4.7 GB, forward 7–9 s → 2–3 s. |
| fp32 weights, not bf16 | DA3 runs its heads with autocast disabled and mixes dtypes → RuntimeError. |
| Floor candidate within 60° of camera-up (not 35° as briefed) | Phones pitch down 20–50°. |
| Quadratic floor surface + adaptive clearance | DA3 floors bend ±3–8 cm; a flat plane glued chair-2 to the room. Mean error 38 % → 9.6 %. |
| Object = cluster nearest the ray-convergence focus, plus focus band and density trim | Circling an object keeps pointing at it; the band cuts walls behind and clutter in front. No semantic segmentation. |
| Point cloud + box, not a mesh | The brief asked for dimensions first; TSDF fusion of the same depth maps is the straightforward next step. |
| three.js vendored (0.170.0, CDN fallback), no build step | Works offline at the demo; one HTML file. |
| iOS-style UI, light by default (11 Dec 2026) | User feedback: the page looked technical. Light theme with iOS system colours, large title, filled/tinted buttons, segmented control and grouped lists; dark mode is a switch in the "•••" settings menu (saved in `localStorage`); the 3D viewer is white (dark grey in dark mode). The page shows the size, the 3D view and plain-language progress; frames, points, timings, scale source, warnings, the 2D preview and downloads sit under "View more details", known height and name under "Options". Element ids are unchanged except the viewer toggle (`#seg-scene` / `#seg-obj` replace `#btn-obj`); `scripts/uitest.mjs` was updated to the new wording (18/18). Second pass the same day: one large round black record button (white in dark mode) with small grey "Upload file / Options / Tips" chips below it; the examples fold away under "Try an example"; recent scans moved to a "History" sheet in the "•••" menu; all text uses Onest (variable 400–700, an SF-Pro-like neo-grotesque that is less common than Inter; vendored in `web/vendor/fonts/` with its SIL OFL 1.1 licence, so the page needs no internet). The title is the group's SpaceWise logo: `web/brand/` holds the source PNG and two alpha masks cut from it ("Space" and the blue chair-"W" + "ise", 906 × 160), which CSS colours with `--fg` and `--brand` (#038DFE) so the logo follows light/dark mode; the chair alone is `chair.png`, the favicon and the iOS home-screen icon. Note: each `uitest.mjs` run leaves a "jsdom-upload" job in History. |
| 3D viewer in its own module, shared with the Android app (11 Dec 2026) | The viewer code moved from `index.html` into `web/viewer.js` (`createViewer(el, {dark})` → `show`, `setObjOnly`, `fit`, `setDark`); `index.html` imports it on first use and keeps the "3D viewer unavailable" fallback. `web/viewer.html?job=<id>&theme=light|dark` is a full-screen viewer for one job; the SpaceWise Android app shows it in a WebView and drives it through `window.spacewise` (ADR-010 in `decisions.md`). uitest 18/18. |
| "Developer mode" switch in the "•••" menu (14 Dec 2026), web page and Android app | Off by default. The actual (Objectron ground-truth) size of the examples and the "Actual X cm · ±N %" lines in the result tiles are shown only in developer mode, so demos and the product video show a normal user's view. Stored in `localStorage` `dev` (web) / SharedPreferences `dev` (app). The orange "This measurement may be less accurate" notice (pipeline warnings) is also developer-only; the "couldn't work out the real size" notice (no scale) is always shown. `uitest.mjs` checks both states (20/20). |

## 8. Build log (9 Nov 2026, from the former `scan/STATUS.md`)

- **02:45 — end-to-end path works (CLI + server + UI served).** Env `.venv` py3.12, torch 2.11.0+cu128 (bf16 OK),
  DA3 editable (`--no-deps`), checkpoints in `models/ckpt/`; open3d needs `libusb-1.0.so.0` → shipped in `lib/`.
  VRAM then 2.85 GB resident, peak ~5.5–5.9 GB with 16–20 frames @448; peaks > ~6 GB made the forward 5–10× slower.
  Upload via curl: job done in 6.3 s. Health answered on the phone URL. UI JS syntax-checked with node, not yet in a
  browser. Results: chair-1 78 × 61 × 70, chair-3 44 × 40 × 69, chair-2 ~130 × 62–72 × 99 cm (the textureless
  orange wall right behind the chair was reconstructed as a smooth "dome" that merged with it).
- **02:55 — fit fixed (curved floor).** Root cause of chair-2: curved DA3 floor (±3–8 cm). Fix: trimmed quadratic
  floor + adaptive clearance (`fit.py: refine_floor_quadratic`). Mean |error| 38 % → 9.6 %. Server path 8–11 s per
  job. UI: iOS-safe hidden file inputs.
- **03:12 — VRAM peak fixed.** DPT head chunk 8 → 4: 4.7 GB peak, ~2 s forward. API edge cases tested (§6). Stale
  pre-fix runs refreshed; `eval_samples.py` 8.5 % (see §6 for why it differs from 9.6 %).
- **Final entry (stamped 03:05) — done.** CLI and server re-verified, `scripts/uitest.mjs` 18/18 (sample run, XHR
  upload with known height, result card, GT %, links, gallery, QR, viewer fallback). Per-job 5–7 s. Gallery pruned.
  Open risks: first real-browser run of the viewer, footprints ~10 % small, wall merging, phone must be on the
  tailnet. `[CHECK: the "DONE" entry is stamped 03:05 but reports post-03:12 numbers; the timestamp is probably off.]`
- **Later, 9 Nov 11:34** — the three.js viewer was verified in headless Chrome (software WebGL): point cloud, red
  box, dimension labels and floor grid render (`docs/images/scan-result-chrome-2026-11-09.png`).

## 9. Gotchas / lessons

- **VRAM pressure on the 8 GB laptop GPU under WSL**: once a forward pass peaks above ~5.5 GB the driver starts
  paging and the pass runs 4–10× slower. The peak was the fp32 DPT head, which processes `chunk_size=8` frames at
  a time. See §7.
- **RAM (5 GB + 2 GB swap)**: the server sits at ~2.2–2.7 GB RSS. Model construction briefly needs +1.4 GB on the
  CPU (meta-device loading fails because DA3 calls `.item()` during construction). Don't run a second model process
  while the server is up (the CLI loads its own copy → use the server or stop it first).
- open3d wheel → `ImportError: libusb-1.0.so.0`: shipped in `lib/` (from the Ubuntu noble .deb) and preloaded in
  `eitscan/__init__.py` with `ctypes.CDLL(..., RTLD_GLOBAL)`, no `LD_LIBRARY_PATH` needed.
- DA3's checkpoint lacks 6 `head.scratch.output_conv2_aux.{1,2,3}` tensors (the ray-pose aux head levels) — only
  used with `use_ray_pose=True`; harmless warning.
- The any-view world frame is NOT exactly the first camera (the reference view is the middle frame); everything in
  the pipeline is derived from the cameras and the floor plane, nothing assumes identity for camera 0.
- The far side of the object is never seen in a 70–130° arc → the footprint is under-estimated by ~10 % on the
  Objectron samples; a full 180°+ orbit fixes that. Monocular metric scale is typically within ±10 %.
- **Curved floors**: the reconstructed floor is not a plane (±3–8 cm bending). Symptom: the object cluster
  contains "the whole room" (chair-2 gave 130 × 100 cm). Fixed by the quadratic floor surface + adaptive clearance
  (`fit_stats.floor_quad` in result.json shows the correction range and the clearance used). If an object still
  merges with the surroundings, look at the "object only" toggle / preview.jpg and re-film with more floor visible.
- Objects touching walls or other furniture can still merge with them (no semantic segmentation). Mitigations:
  focus band (cuts far behind / in front), radial crop, density trim.
- Textureless, reflective or glass surfaces reconstruct poorly; thin legs and wire frames give sparse points.
- WSL2 forwards `localhost` to Windows, so the PC browser uses http://localhost:8787. If the Tailscale node is the
  WSL distro (not Windows), check the phone route from inside WSL; WSL may lack MagicDNS, hence `curl --resolve`
  in `scripts/status.sh`.

## 10. iOS and phone notes

- The capture path is a plain file input: `accept="video/*" capture="environment"` opens the native camera on
  iOS Safari and Android Chrome; it also lets the user pick an existing video or 8–20 photos. The hidden file
  inputs are written in an iOS-safe way (9 Nov, 02:55).
- iPhone videos are usually HEVC (`.MOV`) with rotation metadata: the imageio-ffmpeg binary decodes HEVC/VP9/AV1
  and auto-rotates, verified with an original 1920×1440 Objectron `.MOV`.
- The phone reaches the laptop over Tailscale: Tailscale Serve publishes `https://<pc-name>.<tailnet>.ts.net:8443/`
  → `http://127.0.0.1:8787` with a valid TLS certificate (tailnet only). Phones must be on the tailnet; otherwise
  film normally and upload from the laptop. Upload speed over Tailscale ≈ 20 MB/s; 10 s of 1080p ≈ 20 MB.
  `[CHECK: whether iOS Safari needs HTTPS for the capture input itself; the HTTPS route is used either way.]`
- `GET /qr.png` renders the public URL as a QR code ("Show QR for phone").
- Not yet tested on a real iPhone. The viewer is WebGL (three.js); if it fails on a phone, the result card's
  "2D preview (top / front view)" is the fallback.

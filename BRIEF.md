# BRIEF — EiT group 7: furniture dimensions from a phone scan

Written Mon 9 Nov 2026 (late morning) by a Claude Code session on this PC, task `tasks\2026-11-09-brief.md`.
For Vladimír, to read before the supervision meeting **today 13:00–13:30, room M401** (Su-Hyun and Matthias).
Every statement comes from a file in this repo or from the facts Kowalski put in the task file.
`[CHECK: …]` marks what could not be verified from this session. Five minutes only? Read §1, §5, §6 and §7.3.

> **Snapshot of 9 Nov 2026.** The 29 Nov clean-up moved files; the current repo map is in `README.md`. Moves:
> `scan\DEMO.md` → `docs\demo-script.md`; `scan\NOTES.md` + `scan\STATUS.md` → `docs\web-scan-notes.md`;
> `scan\BRIEF.md` → `docs\history\web-scan-brief-2026-11-09.md`; `scan\docs\EXISTING-SOLUTIONS.md` →
> `docs\existing-solutions.md`; `docs\furniscan-brief-2026-10-22.md`, `DONE.md` and `milestones\` →
> `docs\history\`; `scan\scripts\dev_*.py` → `scan\scripts\dev\`; `launch-claude.cmd` and `scan\bonus\` removed.
> Machine-specific values (WSL distro, user, folders, the phone URL) now live in git-ignored local configs
> (`demo\config.local.cmd`, `scan\config.local.sh`).
> **16 Dec 2026:** the ARCore app described below (FurniScan: `ar\`, `measure\`, `data\`, `ui\`, Google's sample
> renderer, its 39 tests and `tools\` except `install.cmd`) was removed; `app\` is now the SpaceWise client of the
> scan server (`docs\architecture.md`, ADR-010/011). The FurniScan code is in git history before that commit.

## 1. What this project is

Group 7's idea is an AR room planner that uses **your own** furniture: scan furniture and rooms with a phone,
then move the furniture around in AR. The first step, and the only one built so far, is: film one piece of
furniture for a few seconds and get its **width × depth × height in cm** as a bounding box. This repo holds two
implementations of that step: **FurniScan**, a native Android app (ARCore depth, on-device; it builds but has
never run on a real phone), and **`scan\`**, a web page plus a laptop-GPU server (any phone with a browser; it
runs end to end on sample videos).

Course: Experts in Teams — Exploring Entrepreneurship (EXS-EE, E26), SDU Sønderborg. Group 7: Vladimír
Jakabovič, Morten Ren Lins, Viktor Barabás, Ryan Ayoob, Oliwier Oleksin-Kodz. The goal in Vladimír's words
(9 Nov, 01:50): *"make 3D models of furniture from a simple video scan, ideally getting their dimensions, for
now just fitting a bounding box would suffice; must work for both iOS and Android; a simple demo I could run
and showcase, ideally on my phone."*

### The 2-minute pitch (say it out loud)

> Everyone who buys, sells or moves furniture asks the same thing: will it fit? Today the answer is a tape
> measure and a guess. Second-hand listings say "approx. 180 cm" and nobody checked.
>
> Our long-term idea is an AR room planner that uses your own furniture instead of a catalogue. That is
> impossible until you can capture real furniture. So we started there.
>
> What we show today: you film a piece of furniture with your phone for about ten seconds, walking in an arc
> around it. There is no app to install. It is a web page, so it works on iPhone and Android. The video goes
> to our laptop. A neural network, Depth Anything 3, turns sixteen frames into a 3D point cloud and also works
> out where the camera was. A second model gives the real-world scale. The rest is plain geometry: find the
> floor, cut out the object, fit a box. About ten seconds later you see width, depth and height in
> centimetres, and a 3D view you can rotate.
>
> How good is it? We tested on three public videos of chairs with known sizes. Height is within 4 % on two of
> the three. The footprint comes out about 10 % too small, because those clips never show the back of the
> chair. The mean error is just under 10 %. Everything runs on the laptop. Nothing goes to the cloud.
>
> We also have a native Android app, FurniScan. It uses ARCore depth and measures on the phone itself. It
> builds, but it has not yet run on a real phone.
>
> What we need from you: is a box with dimensions enough for now, how will accuracy be judged, and may the
> demo run on a laptop GPU at the Test-Center and the TEK Expo?

## 2. Repo map — what every part is and does

### 2.1 Top level

| Entry | What it is |
|---|---|
| `BRIEF.md` | This file: the project brief. |
| `README.md` | Index of the repo: the two code bases and how to run each. |
| `CLAUDE.md` | Rules for Claude Code sessions that work in this folder. |
| `DONE.md` | Hand-over of the 22 Oct FurniScan session: what is done, the phone checklist for milestone 4, failure table. |
| `app\` | FurniScan Android project (one Gradle module; Kotlin, Compose, ARCore). |
| `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradle\`, `gradlew`, `gradlew.bat` | Root Gradle files and the Gradle 8.13 wrapper for `app\`. |
| `docs\` | FurniScan documentation for the technical report, plus the 22 Oct task brief. |
| `milestones\` | One file per reached FurniScan milestone (01–03). `*.reported` = harness markers, git-ignored. |
| `tools\` | FurniScan helper scripts for the phone (adb) and an offline point-cloud check. |
| `sources\` | Course material from itslearning. Read-only. |
| `FurniScan-debug.apk` | Debug build of FurniScan, 13.0 MB. Git-ignored: it exists only on this laptop. |
| `launch-claude.cmd` | Opens Claude Code in this folder for the FurniScan work (effort xhigh, auto permission mode). |
| `scan\` | The cross-platform web scan demo ("eit-scan"). |
| `demo\` | Windows one-click launchers for the scan server. |
| `tasks\` | Task briefs for Claude Code sessions, and their launchers. |
| `.gitignore` | Ignore rules (build output, the APK, harness markers). |
| `.gradle\`, `.kotlin\`, `build\` | Local build caches and output. Git-ignored. |

### 2.2 FurniScan — the native Android app (22 Oct 2026)

What it does: point an Android phone at a piece of furniture, tap it, walk a half circle for ~8 s, read
W × D × H in cm, see the box in AR, save it with a photo. App id `dk.sdu.eit.furnituremeasure`, version 0.1.

State: milestones 1–3 done (docs, app builds, full measure flow, 13 JVM unit tests green, emulator start
verified). Milestone 4 (≥ 3 real objects against a tape measure) is open: **no phone was ever connected**.

| Path | What it is |
|---|---|
| `app\src\main\java\dk\sdu\eit\furnituremeasure\ar\ArSessionHelper.kt` | ARCore session: camera permission, install prompt, config (depth mode AUTOMATIC → RAW_DEPTH_ONLY → off; horizontal planes). |
| `…\ar\ArRenderer.kt` | Per-frame drawing: camera image, depth colour view, floor planes, tap hit-test, points, marker, box. |
| `…\ar\DepthFrameSampler.kt` | Raw depth + confidence image → 3D world points. |
| `…\measure\VoxelAccumulator.kt` | Merges points from all frames into a 1.5 cm voxel grid (running mean + hit count). |
| `…\measure\ObjectSegmenter.kt` | Floor removal, flood fill from the tapped point, outlier filter. |
| `…\measure\OrientedBox.kt` | Convex hull + rotating calipers on the floor projection → oriented box, 1–99 % extents. |
| `…\measure\Measurement.kt`, `Coverage.kt`, `Stats.kt` | Result + confidence label (good / ok / low); camera coverage in 10° bins; small helpers. |
| `…\data\ScanRepository.kt` | Saves `index.json` + `<id>.jpg` + `<id>.ply` in app-private storage (no database). |
| `…\ui\MainActivity.kt`, `ScanScreen.kt`, `ScanViewModel.kt`, `SavedScansActivity.kt` | Compose UI, the state machine (Searching → Ready → Collecting → Processing → Result → Saved), saved list. |
| `app\src\main\java\com\google\ar\core\examples\…` | Google's sample renderer (Apache 2.0), reused. |
| `app\src\test\…\OrientedBoxTest.kt`, `ObjectSegmenterTest.kt` | The 13 unit tests (7 + 6) on synthetic boxes and clouds. |
| `docs\furniscan-brief-2026-10-22.md` | The original task brief Kowalski gave Claude Code on 22 Oct (idea, course dates, MVP definition, milestones). |
| `docs\scoping.md` | Problem → vision → MVP scope, alternatives rejected, target phone and ARCore support, risks, timeline. |
| `docs\technical-requirements.md` | Use cases, 14 functional + 9 non-functional requirements, each with a validation column. |
| `docs\architecture.md` | Modules, per-frame data flow, ARCore config, the measuring algorithm, state machine (Mermaid diagrams). |
| `docs\decisions.md` | Decision log ADR-001 … ADR-009 (why ARCore, toolchain, storage, voxels, segmentation, box fit). |
| `docs\validation.md` | Test protocol and results table. The table is **empty on purpose**: only real runs go in. |
| `docs\demo-script.md`, `docs\images\` | Storyboard for the 60–90 s product video and a live-demo checklist; three emulator screenshots. |
| `milestones\01-scoping.md`, `02-app-skeleton.md`, `03-measure-mvp.md` | What was reached, how to try it, open `[CHECK]` items per milestone. |
| `tools\check_arcore.cmd`, `install.cmd`, `logcat.cmd` | Run first: phone model, and is Google Play Services for AR installed. Then: build if needed + `adb install -r` + launch. Filtered phone log (tag `FurniScan`). |
| `tools\pull_scans.cmd`, `analyze_cloud.py` | Copy saved scans (JSON, photos, PLY) from the phone to `validation\pulled\`. Re-run the box fit on a PLY on the PC. |
| `sources\` | Group list, intro plenary (PDF + `text\`), supervision plans, `Assignment_3.txt`, TEK Expo invitations, order template, supplier list. |
| `README.md`, `DONE.md`, `FurniScan-debug.apk`, `launch-claude.cmd`, `CLAUDE.md` | See §2.1. `DONE.md` is the phone checklist (≈ 1 hour of work for Vladimír). APK install notes and SHA-256: `scan\bonus\README.md`. |

`[CHECK: launch-claude.cmd uses "claude -c" = continue the most recent session in this folder. After today
that is this brief-writing session, not the 22 Oct FurniScan session.]`

### 2.3 `scan\` — the cross-platform web scan (9 Nov 2026)

What it does: phone or PC browser uploads a short video (or photos) → Depth Anything 3 on the laptop GPU →
coloured point cloud → floor removed → gravity-aligned box → **W × D × H in cm** in a 3D viewer.

Documents:

| File | What it is |
|---|---|
| `scan\README.md` | 12-line intro and quick start. |
| `scan\DEMO.md` | Showcase script: before leaving home, live scan, PC fallback, samples, talking points, limits, "if something breaks". |
| `scan\NOTES.md` | How it works: layout, how to run, environment, every pipeline threshold, server endpoints, testing, gotchas. |
| `scan\STATUS.md` | Build log of the night (entries 02:45–03:12): what worked, what broke, results after each fix. |
| `scan\BRIEF.md` | The task contract Kowalski wrote at 01:58: the ask, machine facts, chosen approach, pipeline, `result.json` schema, server and UI spec. |
| `scan\docs\EXISTING-SOLUTIONS.md` | Survey: 6 commercial apps, 8 open-source reconstruction projects, native AR, 4 cross-platform options, why DA3 + web, trade-offs, links. |
| `scan\samples\README.md` | The three Objectron chair samples: source, licence, how the ground truth was derived, how to add a sample. |
| `scan\samples\eval.md` | Output of `scripts\eval_samples.py`: every run against ground truth, errors in %. Git-ignored. |
| `scan\bonus\README.md` | Notes for showing the FurniScan APK: build status, SHA-256, caveats, install steps. |

Code (`scan\eitscan\` is the Python package):

| File | What it does |
|---|---|
| `__init__.py` | Package start; preloads `lib\libusb-1.0.so.0`, which the open3d library needs (no sudo in WSL). |
| `da3.py` | Thin wrapper around Depth Anything 3: builds the network, loads the weights to the GPU, runs the any-view and metric passes, computes the metric scale. |
| `frames.py` | Cuts frames out of the video with the bundled ffmpeg, drops blurry frames, loads photos. |
| `recon.py` | Depth maps + cameras → coloured 3D point cloud: unprojection, confidence and edge filters, voxel downsampling, outlier removal, multi-view consistency. |
| `fit.py` | Floor (RANSAC + quadratic refinement), focus point, wall removal, DBSCAN object pick, density trim, box fit. |
| `export.py` | Writes `points.ply`, `scene.glb`, `preview.jpg` (top + front view with the box), `frames.jpg`. |
| `pipeline.py` | The whole job: `run_model()` (GPU half) + `postprocess()` (CPU half); writes `result.json`. |
| `cli.py` | Command line: `python -m eitscan.cli process <video or folder> --out runs/x [--known-height-cm N] [--gt w,d,h]`. |
| `server.py` | FastAPI server on `127.0.0.1:8787`: upload → queue → one worker thread with the models on the GPU → results. Also serves the UI, samples and the QR code. |
| `scan\web\index.html` | The whole UI in one file (plain JavaScript): "1 · Scan", "2 · Processing", "3 · Result", "Try a demo sample", "Past scans", "Show QR for phone". |
| `scan\web\vendor\` | three.js 0.170.0 (`three.module.js`, `OrbitControls.js`, `PLYLoader.js`), with a CDN fallback in the page. |
| `scan\scripts\start.sh`, `stop.sh`, `status.sh`, `common.sh` | Start the server detached and wait for "model loaded"; stop it; show health, GPU, RAM and the last log lines; shared settings. |
| `scan\scripts\process.sh` | CLI wrapper: `scripts/process.sh video.mp4 --gt 49,47,71`. |
| `scan\scripts\run_samples.py`, `eval_samples.py` | Run all samples with one model load; compare results with ground truth → `samples\eval.md`. |
| `scan\scripts\uitest.mjs` | Headless smoke test of the UI with jsdom (18/18 checks passed on 9 Nov; no WebGL). |
| `scan\scripts\dev_*.py` | Diagnostics from the build night: DA3 smoke test, re-run the CPU half from `pred.npz`, VRAM/timing benchmarks, parameter sweep. |

Data and the rest:

| Path | What it is |
|---|---|
| `scan\samples\manifest.json` | List of demo samples (id, title, video, thumbnail, ground truth, source). The server reads it on every request. |
| `scan\samples\chair-1…3\` | `video.mp4` (git-ignored), `thumb.jpg`, `gt.json`, `gt_overlay.jpg` (the ground-truth box drawn on a frame). |
| `scan\samples\_tools\` | `objectron_gt.py` (parses the Objectron annotation into `gt.json`), `build_samples.sh` (re-downloads and re-encodes the clips). |
| `scan\fallback\` | `README.md` + `runs\sample-chair-1…3\`: pre-computed results (`preview.jpg`, `frames.jpg`, `result.json`, `points.ply`, `object.ply`, `scene.glb`). |
| `scan\lib\`, `scan\.gitignore`, `scan\.gitattributes` | `libusb-1.0.so.0` for open3d; ignore rules; LF line endings for scripts (they run in WSL). |
| not in this folder | The 8 GB Python env (`.venv`), the 3 GB model checkpoints (`models\`), `third_party\Depth-Anything-3`, `runs\`, `logs\` live only in the WSL runtime folder (§9). |

### 2.4 `demo\` and `tasks\`

| File | What it does |
|---|---|
| `demo\README.md` | Why the server runs in WSL, and the table of launchers. |
| `demo\start-server.cmd` | Copies `scan\` into the WSL runtime folder (robocopy), runs `scripts/start.sh` there, opens http://localhost:8787. |
| `demo\status.cmd` | Health JSON, GPU memory, last log lines, and a check of the phone URL from inside WSL. |
| `demo\restart-server.cmd` | Stop + start. Use when a job hangs or the model never loads. |
| `demo\stop-server.cmd` | Stops the server (frees ~3 GB VRAM / 2 GB RAM). |
| `demo\upload-video.cmd` | Fallback: drag a video onto it (or `upload-video.cmd video.mp4 [known_height_cm]`). Uploads to the local server and opens the result. |
| `tasks\2026-11-09-brief.md` | The task contract for this brief. |
| `tasks\run-brief.cmd`, `run-brief-print.cmd` | Launchers for this session (interactive / non-interactive; model `claude-fable-5-1`, effort max). |
| `tasks\brief-run.log`, `2026-11-09-brief.DONE` | Output stream of this session; the "finished" marker for Kowalski. Neither is committed. |

## 3. How it was built — the story and the decisions

### 3.1 Timeline

| When | What happened |
|---|---|
| 22 Oct 2026, evening | Kowalski ran Claude Code on this PC (`launch-claude.cmd`) against the brief now at `docs\furniscan-brief-2026-10-22.md`. Result: milestones 1–3, the FurniScan app. Four commits, 22:10–22:36. |
| 9 Nov, 01:50 | Vladimír asked for a cross-platform demo for today. |
| 9 Nov, 01:58 | Kowalski wrote `scan\BRIEF.md` after a quick existing-solutions check. |
| 9 Nov, 02:06 | FurniScan build verified again: `BUILD SUCCESSFUL in 28s`. |
| 9 Nov, 02:09–03:01 | A Claude Code build agent in WSL built all of `scan\`. A data agent prepared the three chair samples with ground truth. Kowalski set up the Tailscale Serve route. Commits: samples 02:15, DA3 wrapper 02:17, survey 02:19, working end-to-end path 02:41, curved-floor fix 02:51, VRAM fix 02:57, final verification 03:01. |
| 9 Nov, ~03:15 | The build session was cut short by the Claude usage limit, after everything was committed and documented. |
| 9 Nov, 11:00–11:20 | Kowalski merged `scan\` into this repo with `git subtree add`, added `demo\`, `scan\fallback\` and this task. |
| 9 Nov, 13:00 | Supervision meeting, M401. |
| Coming | A5 roll-up 13 Nov · Test-Center 30 Nov · TEK Expo 17 Dec · final deliverables incl. technical report 23 Dec · oral exam Jan 2027. |

### 3.2 Who built what, and with which tools

| Part | Built by |
|---|---|
| FurniScan app, `docs\`, `milestones\`, `tools\` | One Claude Code session on this PC (22 Oct, effort xhigh, auto permission mode), started by Kowalski. |
| `scan\` code, `NOTES.md`, `DEMO.md`, `STATUS.md` | Claude Code build agent in WSL (model Fable 5.1, max effort), 9 Nov night. |
| `scan\samples\` and the evaluator | A data agent, same night. |
| `scan\BRIEF.md`, Tailscale Serve route, the merge, `demo\`, `scan\fallback\`, `tasks\` | Kowalski (Vladimír's OpenClaw build agent). |
| `BRIEF.md`, root `README.md`, `CLAUDE.md` | This Claude Code session (9 Nov, late morning). |

Tool chain:

- **FurniScan:** Kotlin 2.3.21, Jetpack Compose (BOM 2026.06.01), ARCore 1.57.0, Gradle 8.13 wrapper, AGP 8.13.2,
  JDK 17, Android SDK platform 36, no Android Studio. Google's `hello_ar_kotlin` sample renderer (Apache 2.0).
- **`scan\` server:** Python 3.12 via `uv`, PyTorch 2.11 (CUDA build), Depth Anything 3, open3d 0.20 (RANSAC,
  DBSCAN, outlier removal), OpenCV (`minAreaRect`, blur test), numpy, scipy, FastAPI + uvicorn, imageio-ffmpeg
  (bundled ffmpeg), trimesh (GLB), segno (QR code), safetensors, huggingface_hub.
- **`scan\` UI:** one HTML file, plain JavaScript, three.js 0.170.0. No build step. jsdom for the smoke test.
- **Infrastructure:** WSL2 Ubuntu, RTX 4060 Laptop (8 GB) via CUDA, Tailscale Serve, git (`git subtree`), robocopy.

### 3.3 The existing-solutions survey (`scan\docs\EXISTING-SOLUTIONS.md`)

- **Commercial apps** (Polycam, Scaniverse, KIRI Engine, Luma, RealityScan, Magiscan): all reconstruct objects
  or rooms. Only Magiscan advertises automatic object W × H × D, and only with LiDAR. None outputs furniture
  bounding boxes as a product. Only Polycam and KIRI have developer APIs; both are cloud-based and paid.
- **Open source:** feed-forward models (Depth Anything 3, MapAnything, VGGT, MASt3R/DUSt3R) return geometry and
  camera poses from plain frames in seconds. Classical pipelines (COLMAP + OpenMVS, Meshroom) take minutes and
  give no absolute scale. nerfstudio/gsplat are renderers; they need poses first.
- **Native AR:** ARCore Depth (Android), ARKit depth (LiDAR iPhones), Apple RoomPlan, Apple Object Capture.
  RoomPlan is the closest existing API to our goal (object category + dimensions) but is LiDAR-only, iOS-only
  and scans a whole room.
- **Cross-platform options:** (a) mobile web app + server, (b) Unity AR Foundation, (c) Flutter / React Native
  wrappers, (d) Capacitor / Expo with our own native modules.

### 3.4 Why Depth Anything 3 + browser upload won for the demo

Both paths are kept. The honest trade-off:

| | FurniScan (native ARCore) | Web scan (`scan\`) |
|---|---|---|
| Computes on | the phone | the laptop GPU |
| Phones | Android only, and the phone must support ARCore + the Depth API | any phone with a browser (iOS Safari, Android Chrome) |
| Install | APK + Google Play Services for AR | none |
| Scale (cm) | metric, from ARCore's tracking | from a monocular metric model, typically ±10 %; exact if you type a known height |
| Live feedback | box drawn in AR | none; result after the upload |
| Needs | nothing else (the app has no network permission) | the laptop with its GPU running, and Tailscale between phone and laptop |
| Privacy | data stays on the phone | video goes to our laptop; no cloud |
| Status today | builds; never run on a real device | runs end to end on sample videos |

Why the web path for today:

- The requirement is iOS **and** Android. Teammates have iPhones. A web page is the only route with zero
  install and one code base: `<input type="file" accept="video/*" capture="environment">` opens the native
  camera on both iOS Safari and Android Chrome.
- The OnePlus 12R is not on Google's ARCore supported-device list, and FurniScan had never run on a phone.
  Too risky for a demo the next day.
- The model choice was driven by RAM: WSL has only 5 GB. DA3's 0.35 B-parameter models fit. VGGT (~1.2 B)
  and MapAnything did not fit the loading path. DA3's own any-view + metric "nested" checkpoint is 6.8 GB.
- Note the reversal: on 22 Oct, ADR-001 rejected ML monocular depth because it has "no metric scale". The
  9 Nov demo gets scale from DA3's separate metric model. That scale is approximate, which is the price.
- Rejected on 9 Nov (`scan\BRIEF.md`): COLMAP/OpenMVS/Meshroom (slow, scale-free), nerfstudio/gsplat (hours),
  native ARCore/ARKit (platform-specific), VGGT-1B (5 GB, scale-free).

### 3.5 The pipeline, step by step (details and thresholds: `scan\NOTES.md`)

1. **Frames.** ffmpeg cuts the video into 16 evenly spaced JPEGs (20 in the CLI), long side ≤ 1024 px, turned
   upright. Blurry frames are dropped (at least 8 are kept).
2. **Depth + camera poses (DA3 any-view).** All frames go through `DA3-LARGE-1.1` in one pass at 448 px. Per
   frame it returns a depth map, a confidence map, the camera pose and the camera intrinsics. The depth has no
   real-world scale yet.
3. **Metric scale.** `DA3METRIC-LARGE` runs on 3 frames (first, middle, last) and predicts depth in metres
   (`depth = net output × focal / 300`). One scale factor aligns the any-view depth to it (least squares over
   confident pixels, median of the 3 frames). A warning is added if the 3 frames disagree by more than 15 %.
   If the user typed a known height, the result is rescaled to that instead.
4. **Point cloud.** Every depth pixel is unprojected into 3D with its camera pose. Low-confidence pixels, depth
   edges and far points (> 4× the median depth) are dropped. Voxel downsampling: 6 mm for display (≤ 300 k
   points), 15 mm for fitting (≤ 120 k). Outliers go. A point must agree with at least 2 other frames.
5. **Floor.** RANSAC finds planes (2 cm tolerance). The floor is the largest plane that faces up (within 60° of
   camera-up) with the cameras above it. Then a **quadratic surface** is fitted to the points within ±12 cm,
   because DA3's floors come out slightly curved (up to ±8 cm over 2 m on chair-2). Heights are measured from
   that surface.
6. **Object.** Remove everything lower than max(6 cm, 3.5 × floor noise) above the floor, and big vertical
   planes far away (walls). The **focus** is the point where the cameras' viewing axes meet: when you circle an
   object you keep pointing at it. Crop 1.6 m around the focus, cut what lies behind or in front of the object,
   cluster with DBSCAN (4.5 cm, min 15 points), keep the cluster nearest the focus, trim sparse fringes.
7. **Oriented box.** Rotate so the floor normal points up. `cv2.minAreaRect` on the footprint gives the
   rotation. W and D are the 1–99 % extents along the rectangle (W = the longer side). H = the 99th percentile
   of height above the floor.
8. **Outputs** in `runs\<job>\`: `result.json`, `points.ply`, `object.ply`, `scene.glb`, `preview.jpg`,
   `frames.jpg`, and `pred.npz` (raw model output, so the CPU half can be re-run offline).

FurniScan's pipeline for comparison (`docs\architecture.md`): ARCore raw depth (confidence ≥ 0.3, 0.3–4 m) →
world points → 1.5 cm voxels within 1.5 m of the tap → remove floor (ARCore plane + 3 cm) → flood fill from the
tap (5 cm cells) → outlier filter → convex hull + rotating calipers → W × D × H.

### 3.6 Measured results against ground truth

Ground truth = human-annotated 3D boxes from Google Objectron; treat it as accurate to about ±2–5 cm
(`scan\samples\README.md`). The per-sample table is in §6: server path, 16 frames at 448 px, scale from the
metric model. What it shows:

- Mean absolute error per dimension ≈ 9.6 % (`scan\STATUS.md`). All three dimensions within 20 % on 3/3
  samples, within 10 % on 0/3 (`scan\samples\eval.md`). Its headline "8.5 %" counts a chair-3 run that used
  the known height (45.9 × 41.1 × 71.0).
- chair-1 is an IKEA TULLSTA; IKEA's spec is 79 × 69 × 78 cm. Against that spec our errors are −1.5 / −10.9 /
  −10.0 % (computed for this brief). The Objectron box is 1–7 cm loose.
- Footprints are ~10 % small because the clips cover only 70–134° of arc: the far side is never filmed.
- Before the curved-floor fix chair-2 came out as ~130 × 62–72 × 99 cm: the chair was glued to the room.
  The fix took the mean error from 38 % to 9.6 %.
- Also verified that night: an 18 MB original Objectron .MOV uploaded through the phone URL (same result as
  the sample), the known-height override, photo upload (10 JPEGs), error handling.
- FurniScan has **no measured results**. `docs\validation.md` is empty on purpose. Its target is ±5 cm.

## 4. Glossary

| Term | One line |
|---|---|
| Depth Anything 3 (DA3) | Neural network from ByteDance (Nov 2025). Takes plain frames, returns depth, confidence, camera poses and intrinsics in one pass. |
| Any-view model | The DA3 variant we use for geometry (`DA3-LARGE-1.1`): consistent depth + poses from N frames, but no real-world scale. |
| Metric model | `DA3METRIC-LARGE`: depth in metres from a single image. We use it only to find the scale factor, the way DA3's combined "nested" model (6.8 GB, too big for this machine) does. |
| Monocular depth | Depth estimated from one ordinary camera image, no depth sensor. Scale is the weak point. |
| Feed-forward reconstruction | One network pass gives 3D geometry and camera poses. Seconds, no per-scene optimisation. |
| SfM / COLMAP / photogrammetry | Structure from Motion: the classical way to get 3D from many overlapping photos. Match features, solve for cameras and points. Minutes, no absolute scale. COLMAP is the standard tool; Polycam, KIRI and RealityScan work this way. |
| Depth map / confidence map | Per-pixel distance from the camera / per-pixel trust in that distance. |
| Camera pose / intrinsics | Where the camera was and where it pointed, per frame (extrinsics) / its internal geometry such as the focal length. |
| Unprojection | Pixel + depth + camera pose + intrinsics → 3D point. |
| Point cloud | A set of 3D points with colours. Our main 3D output (`points.ply`). Not a surface. |
| Voxel downsampling | Lay a 3D grid over the cloud and keep one point per cell. Fewer points, even density. |
| Outlier removal / multi-view consistency | Drop points whose neighbours are unusually far away / keep a point only if other frames' depth maps agree with it. |
| RANSAC | Fit a model (here a plane) by trying random samples and keeping the one most points agree with. Robust to clutter. Finds the floor. |
| Quadratic floor refinement | Our fix for DA3's slightly curved floors: fit a gently curved surface instead of a flat plane. |
| Focus (ray convergence) | The point where the cameras' viewing axes meet. That is where the object is. |
| DBSCAN | Clustering by density: points close together form a cluster; no need to know the number of clusters. Picks the object. |
| Oriented bounding box (OBB) | A box rotated to fit the object, not aligned to arbitrary axes. Ours rotates only around the vertical. |
| minAreaRect | OpenCV function: the smallest rotated rectangle around 2D points. Gives the footprint and its rotation. FurniScan does the same by hand in Kotlin (convex hull + rotating calipers). |
| Gravity alignment | Making "up" in the 3D data match real up. ARCore gets it from the phone's sensors; the web scan gets it from the floor normal. |
| W × D × H | W = longer footprint side, D = shorter, H = height above the floor. Same convention in both code bases and in the ground truth. |
| Ground truth (GT) | The reference value we compare against (annotated box, tape measure, manufacturer spec). |
| Objectron | Google dataset (CVPR 2021) of phone videos with human-annotated 3D boxes. Source of our three chair clips. |
| Known height | Optional input: the user types the real height and the model is rescaled to it (`scale_source: known-height`). |
| Tailscale / tailnet | A private VPN between your own devices; the tailnet is your set of devices. |
| Tailscale Serve | Publishes a local port to the tailnet with HTTPS: `https://<pc-name>.<tailnet>.ts.net:8443/` → `127.0.0.1:8787`. |
| WSL | Windows Subsystem for Linux. The server runs in a WSL2 Linux distro. |
| CUDA / VRAM | NVIDIA's GPU computing layer / the GPU's memory (8 GB here). |
| FastAPI / uvicorn | Python web framework / the server process that runs it. |
| three.js | JavaScript 3D library that draws the point cloud and box in the browser (WebGL). |
| PLY / GLB | File formats: PLY = point cloud; GLB = 3D scene (here points + box lines). |
| ffmpeg | Video tool; extracts the frames. |
| ARCore | Google's AR framework for Android: tracking, planes, depth. |
| ARCore Raw Depth | ARCore's unsmoothed depth image with a confidence image. Sparser but more accurate; meant for measurement. Computed from the moving camera; a time-of-flight (ToF) sensor is optional. |
| ARKit / LiDAR / RoomPlan | Apple's AR framework / the depth sensor on iPhone Pro / Apple's room-scanning API that returns furniture boxes. |
| Flood fill | Grow a region from a seed through neighbouring occupied cells. FurniScan's way to pick the object from the tap. |
| TSDF / Poisson mesh | Two ways to turn depth maps or points into a surface mesh. Not built; the stated next step toward a 3D model. |
| NeRF / Gaussian splatting | Learned scene representations for photo-realistic views. Used by Luma, Scaniverse, Polycam. Not used here. |
| APK / adb / sideload | Android app file / the USB debug tool / installing an app without the Play Store. |
| git subtree | Git command that merges another repo into a subfolder and keeps its history. |
| ADR | Architecture Decision Record: context → decision → consequences (`docs\decisions.md`). |

## 5. Demo script for the meeting — step by step

### 5.1 Before leaving home (10 min)

1. Laptop **on power**. Double-click `demo\start-server.cmd`. It syncs `scan\` into WSL, starts the server
   (the model loads in ~20 s) and opens http://localhost:8787. The window should print `model loaded`.
2. The page header must say **"GPU ready"**.
3. Phone: Tailscale **on**. Open the phone URL (`EITSCAN_PUBLIC_URL`, e.g. `https://<pc-name>.<tailnet>.ts.net:8443/`) once (or scan the QR code
   from "Show QR for phone").
4. Run one demo sample: "Try a demo sample" → wooden chair (chair-3) → "Run demo sample". Expect about
   44 × 40 × 69 cm (ground truth 49 × 47 × 71). The gallery now has a result to show.
5. Double-click `demo\status.cmd`: health JSON, GPU memory, and the phone URL route check.
6. Do **one real phone scan** of a chair at home and look at the 3D viewer on the phone and on the laptop.
   The 3D viewer was verified in a real browser at 11:34 (Kowalski, headless Chrome on this laptop, software WebGL:
   point cloud, red box, dimension labels and floor grid render; screenshot `docs\images\scan-result-chrome-2026-11-09.png`).
   `[CHECK: the phone browser and a scan of real furniture are still untested.]`
7. Take the charger and a tape measure (measure one chair in M401: W, D, H).

`[CHECK: in M401 both the laptop and the phone need a network connection so Tailscale can connect them.]`

### 5.2 The live phone scan (~1 min)

1. Phone → the site → **Scan (record video)**. The phone's own camera opens.
2. Film **6–12 s**. Walk slowly in an arc of **at least 90°** (180° is better) at 0.7–1.5 m. Keep the **whole
   object and some floor** in the frame. Put the object **~1 m from walls**. Avoid windows and mirrors.
3. Stop → "Use video" → **Upload & reconstruct**. The bar shows the upload, then the stages: extracting
   frames → reconstructing 3D → metric scale → floor / object / box.
4. Result: big **W × D × H** in cm, the 3D viewer (drag = orbit, pinch = zoom), the "object only" toggle, the
   frames strip, download links (PLY / GLB / JSON).
5. Optional: type the real height into **Known height (cm)** before uploading. It shows how one tape
   measurement fixes the scale.

### 5.3 What the audience sees on the laptop

Open http://localhost:8787 → "Past scans" → the newest one. Same result card, on the big screen, with the
mouse-driven viewer. Toggle "object only" to show what was taken as the object. `?job=<id>` links to a result.
For the samples the card shows the ground truth next to each dimension with the error in %.

### 5.4 PC-only fallback (no phone, or no Tailscale)

- Film with the phone's normal camera, copy the file to the laptop, then drag it onto `demo\upload-video.cmd`
  (or `demo\upload-video.cmd C:\path\video.mp4 82` with a known height). It opens the result page.
- Or in the browser on the laptop: **Pick a video or photos…** (a video, or 8–20 photos around the object).

### 5.5 Always-works fallback (prepared results)

- Server up: "Try a demo sample" → any of the three chairs. They have ground truth.
- Server down: open `scan\fallback\runs\sample-chair-2\preview.jpg` (top + front view with the box) and
  `result.json` next to it. Same for `sample-chair-1` and `sample-chair-3`. Table: `scan\fallback\README.md`.

### 5.6 If something breaks

| Symptom | Fix |
|---|---|
| Header says "server offline" | `demo\status.cmd`, then `demo\start-server.cmd`. |
| "loading model…" for more than 1 min | `demo\restart-server.cmd`. The log is in WSL: `logs/server.log` (`status.cmd` prints the last lines). |
| `start-server.cmd` prints "robocopy FAILED - is WSL running?" | Run `wsl -d <distro> -u <user> -- echo ok` (values from `demo\config.local.cmd`), then start again. |
| `start-server.cmd` prints "server did not come up" | `demo\status.cmd`, read the log lines, then `demo\restart-server.cmd`. |
| A job fails with an error | The gallery shows "error". In WSL: `cat runs/<job>/error.txt`. Retry with a shorter clip. |
| Phone cannot open the URL | Tailscale off on the phone or laptop. `demo\status.cmd` prints "ROUTE DOWN" plus the repair command if the route is gone. Meanwhile use §5.4. |
| Result looks wrong (box too big) | "object only" shows what was taken as the object. Re-film farther from walls, with more arc and more floor. |
| GPU out of memory, or very slow | `demo\restart-server.cmd`. Nothing else should use the GPU. |
| Nothing works | §5.5: the prepared `preview.jpg` files and the tables in §6. |

## 6. Numbers to remember

| Sample | Ours W × D × H (cm) | Ground truth (cm) | Error W / D / H | Mean |
|---|---|---|---|---|
| chair-1, beige tub armchair | 77.8 × 61.5 × 70.2 | 86 × 70 × 81 (IKEA spec 79 × 69 × 78) | −9.5 / −12.1 / −13.3 % | 11.7 % |
| chair-2, red bar chair | 47.7 × 41.2 × 98.2 | 51 × 47 × 102 | −6.5 / −12.3 / −3.7 % | 7.5 % |
| chair-3, wooden T-back chair | 44.0 × 39.5 × 68.2 | 49 × 47 × 71 | −10.2 / −16.0 / −3.9 % | 10.0 % |

| What | Number |
|---|---|
| Mean absolute error, 3 samples | ≈ 9.6 % (was 38 % before the curved-floor fix) |
| Typical pattern | height within ~4 % (2 of 3); footprint ~10 % too small |
| Scale from the metric model | typically within ±10 % |
| Time per scan on the server | 5–7 s for a 10 s clip (`STATUS.md`); `DEMO.md` promises the audience 8–15 s |
| DA3 forward pass | ≈ 2–3 s (was 7–9 s before the VRAM fix) |
| Frames and resolution | 16 frames at 448 px (server); 20 at 504 px (CLI) |
| Models | `DA3-LARGE-1.1` 1.64 GB + `DA3METRIC-LARGE` 1.34 GB; 0.35 B parameters each; ≈ 3 GB on disk |
| VRAM | 2.85 GB resident, 4.7 GB peak, of 8 GB (RTX 4060 Laptop) |
| Point cloud | up to 300 k points shown |
| Sample clips | 8.1–9.9 s, 540 × 720, 30 fps; arcs 70° / 134° / 86° |
| Ground-truth accuracy | ±2–5 cm |
| FurniScan | 13 unit tests green, APK 13.0 MB, target ±5 cm, 0 real measurements |

## 7. Known limits and honest caveats

### 7.1 Web scan

- Needs **floor visible** and an **arc around the object**. A straight pass or a single viewpoint gives a
  one-sided box.
- **Far side unseen → footprint about −10 %.** A full 180°+ orbit fixes that.
- **Objects touching walls or other furniture can merge** with them → box too big. There is no semantic
  segmentation. Keep ~1 m clearance for the demo. Thin legs and wire frames give few points.
- **Scale:** monocular metric depth is typically within ±10 %. Use "Known height" for an exact scale.
- Textureless, reflective or glass surfaces reconstruct poorly.
- One job at a time on the GPU. 8 GB VRAM is the limit: 16 frames at 448 px. Above ~5.5 GB peak the pass
  gets 4–10× slower.
- **The phone must be on the tailnet.** Teammates' iPhones either join the tailnet, or they film normally and
  the video is uploaded from the laptop.
- It is a point cloud and a box, **not a mesh** and not a textured 3D model.
- Licences: the any-view weights `DA3-LARGE-1.1` are **CC BY-NC 4.0** (non-commercial). `DA3METRIC-LARGE` and
  the DA3 code are Apache-2.0. A commercial version must switch to DA3-BASE/SMALL (weaker) or
  `map-anything-apache` (`scan\docs\EXISTING-SOLUTIONS.md` §5). The sample clips: "Objectron is released under
  Computational Use of Data Agreement 1.0 (C-UDA-1.0)" (`scan\samples\README.md`, which corrects the CC-BY 4.0
  assumed in `scan\BRIEF.md`). `EXISTING-SOLUTIONS.md` itself does not mention the Objectron licence.
- Nothing uses the cloud. Models run locally. But the video does leave the phone (to our laptop).

### 7.2 FurniScan

- **Never run on a real device.** Only the build, 13 JVM unit tests and an emulator start are verified.
  Treat the first device run as a test, not a demo.
- **OnePlus 12R (CPH2609) is not on Google's ARCore supported-device list.** If Google Play Services for AR
  refuses to install, or the app says the phone does not support ARCore / the Depth API, it cannot run there.
- Android only. All thresholds (confidence 0.3, voxel 1.5 cm, radius 1.5 m, …) are untested on real data.

### 7.3 Not verified by this session — check before the meeting

- Server, phone route, `demo\start-server.cmd`, `demo\status.cmd` and `demo\upload-video.cmd` were all run by Kowalski
  at 11:00–11:10 (server up, route answers 200, a Windows upload took 3.4 s). Still run `demo\status.cmd` before leaving.
- The three.js viewer renders in a real browser (verified 11:34 in headless Chrome on this laptop, §5.1 step 6).
  If it fails on a phone, the "2D preview (top / front view)" in the result card is the fallback.
- `scan\fallback\runs\` (previews, frame strips, results) and the three sample videos are tracked since commit
  bfdda4c (`!runs/` in `scan\fallback\.gitignore`); PLY/GLB/NPZ stay git-ignored. A fresh clone can run the demo samples.
- `scan\fallback\README.md` now quotes the numbers of the files it ships (20-frame run at 02:52: 77.6 × 61.1 × 69.8,
  48.2 × 42.0 × 98.6, 43.7 × 39.1 × 68.7); the 16-frame server path differs by less than 1 cm.
- `[CHECK: supervisors. The task facts say Su-Hyun and Matthias; docs\furniscan-brief-2026-10-22.md says
  group 7 is supervised by Tim & Silke, and lists a sixth group member as "+1".]`

## 8. Questions to ask the supervisors

**Scope and ambition**
1. Is "W × D × H plus a bounding box" enough as the MVP this semester, or do you expect a textured 3D model
   (mesh) or AR placement to be shown?
2. If we can do only one next step — better accuracy, a mesh, or placing the box in a room in AR — which one
   counts most?

**Evaluation**
3. What accuracy counts as success? Our own target for FurniScan was ±5 cm. The web demo is at about 10 %,
   i.e. 3–11 cm per dimension on the three sample chairs.
4. What evaluation protocol do you want in the report: how many objects, which types, how many repeats?
5. Are public benchmark clips (Google Objectron) acceptable evidence, or must it be our own furniture?

**iOS strategy**
6. "Works on iOS and Android": is a web page in the phone's browser acceptable, or is a native app expected
   (ARKit on iOS, ARCore on Android)?
7. Should we keep both tracks (native FurniScan and the web scan) or commit to one now?

**Where it runs**
8. Is a laptop GPU acceptable for the Test-Center (30 Nov) and the TEK Expo (17 Dec), or must it run on the
   phone or in the cloud by then?
9. What network can we count on at those events? The phone has to reach the laptop.

**Licensing and business case**
10. The model we use is licensed non-commercial (CC BY-NC 4.0) and the sample videos are under C-UDA 1.0. Is
    that fine for a student product, and how should the business case (Assignment 3) handle it?

**The technical report (23 Dec)**
11. What exactly must the technical implementation report contain, and how deep? We have use-case diagrams,
    requirements with a validation column, architecture and a decision log for FurniScan. Is that the right
    shape, and should the web scan get the same?
12. Most of the code was written by AI coding agents. How should we declare that in the report and at the
    oral exam?

**Group, data, privacy**
13. Group roles and time plan: do you expect a written plan for 13 Nov, 30 Nov, 17 Dec and 23 Dec?
14. Do you want a real-furniture dataset with tape-measure ground truth? How many objects is enough?
15. Is there a privacy or offline requirement? May videos of people's homes go to a server we run, or must
    everything stay on the phone?

## 9. How the repo was done (process)

- **Kowalski** is Vladimír's OpenClaw build agent. It orchestrates: writes the briefs, starts Claude Code
  sessions, polls their status files, merges the results.
- **Claude Code sessions** do the building: 22 Oct on this PC (FurniScan); 9 Nov night in WSL (the `scan\`
  build agent, plus a data agent for the samples); 9 Nov late morning on this PC (this brief).
- **Briefs are the task contracts:** `docs\furniscan-brief-2026-10-22.md`, `scan\BRIEF.md`,
  `tasks\2026-11-09-brief.md`. Each gives the goal, the hard facts about the machine, the deliverables and the
  rules: work autonomously, mark unknowns `[CHECK: …]`, do not fabricate results, explicit `git add` paths.
- **Progress signals:** `milestones\0N-*.md`, `scan\STATUS.md` (written during the build, polled by Kowalski),
  `DONE.md`, `tasks\2026-11-09-brief.DONE`.
- **Git:** FurniScan has one commit per milestone. `scan\` was developed in Kowalski's WSL workspace and merged
  here with `git subtree add`, so its history is kept: 9 commits from the night plus one `.gitattributes`
  commit made just before the merge (`git log` shows them with the prefix `eit-scan`).
- **Where the runtime lives, and why:** the scan server runs inside a WSL2 distro (Ubuntu,
  no sudo, 5 GB RAM cap, RTX 4060 Laptop 8 GB via CUDA), because the PyTorch/CUDA wheels are
  Linux-only. That WSL cannot see `C:`, but Windows can see `\\wsl$\…`. So the source of truth is `scan\` here,
  and `demo\start-server.cmd` copies it (robocopy; never touching `.venv`, `models`, `runs`, `logs`) into
  the WSL runtime folder (`EIT_WSL_UNC` in `demo\config.local.cmd`) before starting the server. PC URL:
  http://localhost:8787. Phone URL: `https://<pc-name>.<tailnet>.ts.net:8443/` (Tailscale Serve; the phone must
  be on the same tailnet).

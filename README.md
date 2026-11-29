# EiT group 7 — furniture dimensions from a phone scan

Film a piece of furniture with a phone for a few seconds and get its **width × depth × height in cm** as a
3D bounding box. This is the measuring step of group 7's idea (working name SPACEWISE): an AR room planner that
uses *your own* furniture — scan it, then place it in AR. Course: Experts in Teams — Exploring Entrepreneurship
(EXS-EE, E26), SDU Sønderborg.

## Two tracks, and why both exist

| | Web scan (`scan\`) | FurniScan (`app\` + root Gradle files) |
|---|---|---|
| What | Web page + GPU server: Depth Anything 3, FastAPI, three.js viewer | Native Android app: Kotlin, Jetpack Compose, ARCore Raw Depth |
| Phones | Any phone with a browser (iOS Safari, Android Chrome) — **the iOS route** | Android phones with ARCore + Depth API |
| Needs | A PC with an NVIDIA GPU (≥ 8 GB) reachable over HTTPS | Nothing but the phone (on-device, offline) |
| State | Runs end to end; 3 Objectron chairs with ground truth, mean error ≈ 9.6 % | Builds, 39 JVM unit tests green; never run on a real ARCore phone (validation open) |

FurniScan was the first plan (22 Oct): measure on the phone with ARCore depth. ARCore depth is Android-only and
the technical lead's phone is not on Google's ARCore device list, so the web scan (9 Nov) moves the reconstruction to a
laptop GPU and works from any phone browser, including iPhones.

## Architecture

```mermaid
flowchart LR
  P[Phone browser<br/>records 5–15 s video] -->|HTTPS upload| S[FastAPI server<br/>eitscan.server]
  S --> F[16 frames<br/>ffmpeg, blur filter]
  F --> D[Depth Anything 3<br/>DA3-LARGE-1.1 any-view<br/>+ DA3METRIC-LARGE scale]
  D --> C[coloured point cloud<br/>+ cameras]
  C --> FL[floor<br/>RANSAC + quadratic]
  FL --> O[object segmentation<br/>walls removed, DBSCAN]
  O --> B[gravity-aligned<br/>oriented box]
  B --> R[result.json, PLY, GLB,<br/>preview.jpg]
  R --> V[three.js viewer<br/>W × D × H in cm]
```

FurniScan does the same on the phone: ARCore raw depth frames → voxel accumulator → floor removal and flood fill
from the tapped point → convex hull + rotating calipers → box in AR (`docs\architecture.md`).

## Repository map

| Path | What |
|---|---|
| `app\`, `build.gradle.kts`, `settings.gradle.kts`, `gradle\`, `gradlew.bat` | FurniScan Android app (Google's ARCore sample renderer under `app\src\main\java\com\google\`, Apache-2.0) |
| `tools\` | FurniScan helpers: `check_arcore.cmd`, `install.cmd`, `logcat.cmd`, `pull_scans.cmd`, `analyze_cloud.py` |
| `scan\` | Web scan: Python package `eitscan`, `web\index.html`, `scripts\`, `tests\`, `samples\`, `fallback\` — see `scan\README.md` |
| `demo\` | Windows launchers that sync `scan\` into WSL2 and start/stop/check the server — see `demo\README.md` |
| `docs\` | Scoping, requirements, architecture, decisions, validation (FurniScan); `web-scan-notes.md`, `existing-solutions.md`, `demo-script.md`; `history\` = old task briefs, milestones, hand-over |
| `BRIEF.md` | Project brief written for the 9 Nov supervision meeting (snapshot; how it was built, glossary, numbers) |
| `CLAUDE.md` | Rules for AI coding-agent sessions in this repo |

## Requirements

- **App:** Windows 11 (or any OS with the Android toolchain), JDK 17, Android SDK with platform 36 (`compileSdk`/`targetSdk` 36, `minSdk` 24); Gradle comes with the wrapper. A phone with ARCore Depth support to actually measure.
- **Scan server:** Linux or WSL2 (Ubuntu), NVIDIA GPU with ≥ 8 GB VRAM, CUDA 12.x driver, Python 3.12, `uv`, `git`.
  Disk ≈ 11 GB (Python env ~8 GB, model checkpoints ~3 GB); RAM ≈ 3 GB for the server.
- **Phone access to the server:** the browser camera needs HTTPS, e.g. via Tailscale Serve.

## FurniScan — build, test, install

```bat
gradlew.bat assembleDebug testDebugUnitTest lintDebug
tools\check_arcore.cmd   :: not run here (no ARCore phone): phone model, Google Play Services for AR installed?
tools\install.cmd        :: not run here: build if needed, adb install -r, launch
```

The first line was run on 29 Nov 2026: build, 39 unit tests and lint green. The APK is
`app\build\outputs\apk\debug\app-debug.apk`. The validation protocol is `docs\validation.md` (table empty until
real measurements exist).

## Web scan — set up and run

Set up the environment once, on the Linux/WSL2 machine, in a copy of `scan\`:

```bash
scripts/setup.sh     # NOT run here (11 GB of downloads); syntax-checked. uv venv, pinned requirements.txt,
                     # Depth Anything 3 at a pinned commit, both checkpoints, config.local.sh from the example
```

Run (inside `scan\` on Linux/WSL2):

```bash
scripts/start.sh     # starts uvicorn on 127.0.0.1:8787 detached, waits until the model is loaded (~20 s)
scripts/status.sh    # health, GPU, RAM, last log lines, phone route check
scripts/stop.sh
```

On Windows with WSL2, the launchers do the sync and start (settings: copy `demo\config.example.cmd` to
`demo\config.local.cmd` and edit; see `demo\README.md`):

```bat
demo\start-server.cmd     :: robocopy scan\ into the WSL runtime folder, scripts/start.sh, open http://localhost:8787
demo\status.cmd
demo\stop-server.cmd
```

`start-server.cmd`, `status.cmd` and `stop-server.cmd` were run on 29 Nov 2026 (non-interactively,
`set EIT_NO_BROWSER=1` and `< nul`). `restart-server.cmd` and `upload-video.cmd` were not run in this clean-up.

Open the UI at http://localhost:8787 on the PC. In the page: **Scan (record video)** on a phone, **Pick a video or
photos…**, or **Try a demo sample**.

**Phone access.** Publish the server over HTTPS on your tailnet (not run here; example):

```bash
tailscale serve --bg --https=8443 http://127.0.0.1:8787
```

Then put `EITSCAN_PUBLIC_URL=https://<pc-name>.<tailnet>.ts.net:8443/` into `scan\config.local.sh`; the UI shows
it as a QR code ("Show QR for phone") and `status.sh` checks the route.

## Demo

Script with timings, talking points and "if something breaks": `docs\demo-script.md`. Short version: start the
server, run "Try a demo sample" (chair-3 gives about 44 × 40 × 68 cm, ground truth 49 × 47 × 71), then scan a
real chair with the phone. If the GPU server cannot run, the pre-computed results in
`scan\fallback\runs\sample-chair-N\` (`preview.jpg`, `frames.jpg`, `result.json`) can be shown in any viewer.

## Tests and evaluation

| What | Command | Last run |
|---|---|---|
| App unit tests + lint | `gradlew.bat testDebugUnitTest lintDebug` | 29 Nov: 39 tests, 0 failures |
| Scan unit tests (no GPU) | `.venv/bin/python -m unittest discover -s tests -v` (in `scan\`) | 29 Nov: 15 OK |
| UI smoke test (jsdom) | from `scan/tmp/uitest` with jsdom installed: `node ../../scripts/uitest.mjs http://127.0.0.1:8787` | 29 Nov: 18/18 |
| Samples vs ground truth | "Try a demo sample" ×3 via `POST /api/scan/sample`; or `.venv/bin/python scripts/run_samples.py` (not run here) | 29 Nov: mean error 9.66 % |

Results on 29 Nov 2026 (server path, 16 frames, RTX 4060 Laptop):

| sample | measured W × D × H (cm) | ground truth (cm) |
|---|---|---|
| chair-1 (tub armchair) | 77.8 × 61.5 × 70.2 | 86 × 70 × 81 |
| chair-2 (bar chair) | 47.9 × 41.3 × 98.2 | 51 × 47 × 102 |
| chair-3 (wooden chair) | 44.0 × 39.5 × 68.2 | 49 × 47 × 71 |

## Configuration

Scan server (environment variables, or `scan\config.local.sh`, template `scan\config.example.sh`):
`EITSCAN_HOST` (127.0.0.1), `EITSCAN_PORT` (8787), `EITSCAN_PUBLIC_URL` (phone URL, empty = none),
`EITSCAN_PUBLIC_RESOLVE_IP`, `EITSCAN_FRAMES` (16), `EITSCAN_RES` (448), `EITSCAN_MAX_UPLOAD_MB` (500),
`EITSCAN_NO_MODEL`, `EITSCAN_RUNS_DIR`, `EITSCAN_CKPT_DIR`, `EITSCAN_SAVE_PRED` — table in `scan\README.md`.
Windows launchers: `EIT_WSL_DISTRO`, `EIT_WSL_USER`, `EIT_WSL_DIR`, `EIT_WSL_UNC`, `EIT_PORT`, `EIT_NO_BROWSER`
(`demo\README.md`). Local config files are git-ignored.

## Limitations

- Web scan: dimensions are systematically 5–15 % small (point-cloud edges are trimmed); scale comes from a
  monocular metric model unless the user types a known height; one object per video; needs a visible floor;
  one GPU job at a time. Recording on iOS Safari is implemented but was not tested on a real iPhone.
- FurniScan: never run on a real ARCore device; accuracy unvalidated.
- The server is a demo: no authentication; publish it only on a private network (tailnet).

## Licences

Project code: no licence chosen yet (all rights reserved by the authors until the group decides). Third-party:
Depth Anything 3 code and `DA3METRIC-LARGE` weights Apache-2.0, **`DA3-LARGE-1.1` weights CC BY-NC 4.0
(non-commercial use only)**; Objectron sample clips: Computational Use of Data Agreement C-UDA-1.0
(`scan\samples\README.md`); three.js (vendored in `scan\web\vendor`) MIT; ARCore sample helpers Apache-2.0;
`scan\lib\libusb-1.0.so.0` LGPL-2.1+ (`scan\lib\README.md`).

## Team and how this was made

EiT 2026, group 7, SDU Sønderborg. Most of the code and documentation in this repository was written by AI
coding agents (Claude Code sessions orchestrated by the technical lead's own agent setup), directed, reviewed and
tested by the group's technical lead. Details: `BRIEF.md` §3 and `docs\history\`.

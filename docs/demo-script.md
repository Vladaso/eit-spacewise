# Demo script — product video and live demos (both tracks)

Audience: supervisors, investors / end users (final video), Test-Center pupils (30 Nov), TEK Expo visitors
(17 Dec). Two things can be shown:

- **Web scan** (`scan\`): phone browser → laptop GPU → W × D × H. Runs end to end; the main live demo (§2).
- **FurniScan** (`app\`): native Android/ARCore app. Builds, but has never run on a real phone (§3).

This file merges the former `scan/DEMO.md` (web-scan showcase script, 9 Nov) into the 22 Oct FurniScan demo
script. Numbers and background: `docs/web-scan-notes.md`, `BRIEF.md` §5–§7.

## 1. Product video (60–90 s)

Record on the phone with the built-in screen recorder (record audio off, 1080p). A second phone films the
person walking around the furniture for the "over the shoulder" shot. Keep every take under 20 s; cut in
CapCut/DaVinci. The storyboard below was written for FurniScan; for the web scan, shots 8–40 s become: open
the page → "Scan (record video)" → walk the arc → upload → result card + 3D viewer.

### Storyboard (target 75 s)

| t (s) | Shot                                             | Screen / action                                                             | Voice-over (draft)                                                              |
|------:|--------------------------------------------------|-----------------------------------------------------------------------------|---------------------------------------------------------------------------------|
| 0–8   | Problem: person with a tape measure and a sofa, frustrated; marketplace listing "approx 180 cm" | b-roll                                             | "Will it fit? Everyone who moves, buys or sells furniture has guessed — and been wrong." |
| 8–15  | App opens, camera view, floor dots appear        | screen recording: Searching → Ready banner                                  | "FurniScan uses the depth sensing already in your phone."                        |
| 15–20 | Tap the armchair                                 | marker appears, progress bar starts                                         | "Tap the furniture…"                                                             |
| 20–32 | Over-the-shoulder: walk a half circle            | second phone; screen shows cyan points growing on the chair                  | "…walk around it for a few seconds…"                                             |
| 32–40 | Result card + AR box                             | box drawn around the chair, W × D × H in cm, "good" confidence              | "…and get width, depth and height to within a few centimetres."                  |
| 40–48 | Compare with tape measure                        | tape on the chair width, same number                                        | (no voice; let the number speak)                                                 |
| 48–56 | Save, list of scans with photos                  | SavedScans screen                                                           | "Every piece you own, measured and saved."                                       |
| 56–70 | Vision mock-up: room with the saved chair moved around (slides/animation, clearly labelled "next step") | | "Next: scan your room and place your own furniture before you move a thing."     |
| 70–75 | Logo, group 7, SDU, QR                            |                                                                             | "FurniScan — measure once, fit everywhere."                                      |

## 2. Live demo — web scan

One-liner: *"Film a piece of furniture with your phone for ~10 s, the laptop turns it into a 3D point cloud and
tells you its width × depth × height — no app install, works on iPhone and Android."*

### 2.1 Before leaving (10 min)

1. Laptop **on power**, WSL running. Double-click `demo\start-server.cmd` (settings in `demo\config.local.cmd`,
   see `demo\README.md`). It syncs `scan\` into WSL, starts the server (the model loads in ~20 s) and opens
   http://localhost:8787. The window should print `model loaded`. In WSL directly: `scripts/start.sh`.
2. The page header must say **"GPU ready"**.
3. Phone: Tailscale **on**. Open the phone URL `https://<pc-name>.<tailnet>.ts.net:8443/` once (or scan the QR
   code from "Show QR for phone"). Teammates' iPhones need to be on the tailnet too (share the node / invite); if
   that is not possible, they record normally and the video is uploaded from the laptop via "Pick a video".
4. Run one demo sample: "Try a demo sample" → wooden chair (chair-3) → "Run demo sample". Expect about
   44 × 40 × 69 cm (ground truth 49 × 47 × 71). The gallery now has a result to show.
5. Double-click `demo\status.cmd`: health JSON, GPU memory, last log lines and the phone route check.
6. Do one real phone scan of a chair beforehand and look at the 3D viewer on the phone and on the laptop.
7. Take the charger and a tape measure (measure one real chair/table on site: W, D, H, to compare live).

Both the laptop and the phone need a network connection on site so Tailscale can connect them.

### 2.2 The live phone scan (the main act, ~1 min)

1. Phone → the site → tap **Scan (record video)** → the native camera opens (Android Chrome / iOS Safari).
2. Record **6–12 s**: walk slowly in an arc of **at least 90°** (ideally 180°+) around the object at 0.7–1.5 m,
   keep the **whole object and some floor** in the frame, put the object **~1 m from walls**, avoid pointing at
   windows/mirrors. Stop → "Use video".
3. **Upload & reconstruct.** The upload bar shows progress, then the stage text: *extracting frames →
   reconstructing 3D (Depth Anything 3) → metric scale → floor / object / box*. Typically 5–7 s of server time
   for a 10 s clip on the RTX 4060 (plus the upload); tell the audience 8–15 s.
4. Result: big **W × D × H** in cm, the 3D viewer (drag = orbit, pinch = zoom, two fingers = pan; "object only"
   toggles the isolated object; "re-centre"), the input frames strip, download links (PLY / GLB / JSON).
5. Optional: type the real height into **Known height (cm)** before uploading → the whole model is rescaled to
   that height (`scale_source: known-height`). Shows how one tape measurement fixes the scale.

### 2.3 What the audience sees on the laptop

Open http://localhost:8787 → "Past scans" → the newest one. Same result card on the big screen, with the
mouse-driven viewer. Toggle "object only" to show what was taken as the object. `?job=<id>` deep-links a result.
For the samples the card shows the ground truth next to each dimension with the error in %.

### 2.4 PC-only fallback (no phone, or no Tailscale)

- Film with the phone's normal camera, copy the file to the laptop (USB/cloud), then drag it onto
  `demo\upload-video.cmd` (or `demo\upload-video.cmd C:\path\video.mp4 82` with a known height). It opens the
  result page.
- Or in the browser on the laptop: **Pick a video or photos…** (any mp4/MOV, or 8–20 JPEGs around the object).
- Or the CLI in WSL (prints the dimensions, writes `runs/<name>/`; stop the server first if RAM is tight — the
  CLI loads its own copy of the models):
  `scripts/process.sh samples/chair-3/video.mp4 --gt 49,47,71`
  `scripts/process.sh /mnt/c/Users/<you>/Downloads/mychair.mp4 --out runs/mychair`

### 2.5 Demo samples (always work, have ground truth)

"Try a demo sample" lists three Objectron chair videos (Google, C-UDA licence) with human-annotated boxes:

| sample | scene | GT W × D × H | our result (16 frames) |
|---|---|---|---|
| chair-1 | beige tub armchair, showroom | 86 × 70 × 81 cm (IKEA spec 79 × 69 × 78) | ≈ 78 × 61 × 70 cm |
| chair-2 | red bar chair in a room corner | 51 × 47 × 102 cm | ≈ 48 × 42 × 99 cm |
| chair-3 | wooden T-back chair, white floor | 49 × 47 × 71 cm | ≈ 44 × 40 × 69 cm |

Expectation to set: height within a few %, footprint under-estimated ~10 % because these clips only cover a
70–130° arc (the far side is never filmed).

### 2.6 Always-works fallback (prepared results, server down)

Open `scan\fallback\runs\sample-chair-2\preview.jpg` (top + front view with the box) and `result.json` next to
it; same for `sample-chair-1` and `sample-chair-3`. Table: `scan\fallback\README.md`.

### 2.7 Talking points

- **Cross-platform without an app**: `<input type=file accept=video/* capture=environment>` opens the native camera
  on both iOS Safari and Android Chrome; everything else is plain HTML/JS + three.js; the phone only needs a browser.
- **Reconstruction**: Depth Anything 3 (ByteDance, Nov 2025) — one feed-forward transformer takes all frames at
  once and outputs per-frame depth, confidence, camera poses and intrinsics (no COLMAP/SfM, no training per
  scene). ~2–3 s for 16 frames on a laptop RTX 4060. Scale comes from the metric DA3 variant (monocular metric
  depth, `depth = net * focal / 300`) exactly like the official "nested" model does, or from a known dimension.
- **Geometry**: floor plane by RANSAC (gravity), the object = the cluster where the camera axes converge, box =
  minimum-area rectangle of the footprint + height above the floor → W × D × H and the 8 corners (JSON). Next
  step for the project: feed the box/point cloud into AR placement or a mesh (Poisson / TSDF) and compare with
  the native ARCore/ARKit measurement path.
- **Why point cloud + box, not a mesh yet**: the brief asked for dimensions first; a textured mesh is a
  follow-up (TSDF fusion of the same depth maps is straightforward).
- Everything runs locally (no cloud); the video leaves the phone only to our laptop, over the Tailscale VPN.

### 2.8 Known limits (say them before someone finds them)

- Needs some **floor visible** and an **arc around the object**; a straight pass or a single viewpoint gives a
  one-sided box. Full orbits give the best footprint.
- Objects **touching or very close to walls / other furniture** can merge with them → box too big. Keep ~1 m
  clearance and some floor visible all around. Thin legs/wire frames give sparse points.
- **Scale**: monocular metric depth is typically within ±10 %; use "Known height" for an exact scale.
- Textureless / reflective / glass surfaces reconstruct poorly (classic limitation of all vision methods).
- One job at a time on the GPU (queue); ~8 GB VRAM is the limit → 16 frames at 448 px.
- Phone must be on the tailnet; otherwise upload from the laptop. Large 4K videos upload slower (Tailscale
  ≈ 20 MB/s); 10 s of 1080p is ~20 MB — fine.

### 2.9 If something breaks

| symptom | fix |
|---|---|
| header says "server offline" | `demo\status.cmd`, then `demo\start-server.cmd` (WSL: `scripts/status.sh`, `scripts/start.sh`) |
| "loading model…" for > 1 min | `demo\restart-server.cmd`. The log is `logs/server.log` in the WSL runtime folder (`status.cmd` prints the last lines; WSL: `tail -50 logs/server.log`) |
| a launcher says `config.local.cmd not found` | `copy demo\config.example.cmd demo\config.local.cmd` and fill in the values (`demo\README.md`) |
| `start-server.cmd` prints "robocopy FAILED - is WSL running?" | run the `wsl -d … -- echo ok` command it prints, then start again |
| `start-server.cmd` prints "server did not come up" | `demo\status.cmd`, read the log lines, then `demo\restart-server.cmd` |
| a job fails with an error | the gallery shows "error"; in WSL `cat runs/<job>/error.txt`; retry with a shorter clip |
| phone can't open the URL | Tailscale off on the phone or laptop; `demo\status.cmd` shows whether the route answers. Meanwhile use §2.4 |
| result looks wrong (box too big) | "object only" toggle shows what was taken as the object; re-film farther from walls, more arc, more floor |
| GPU out of memory, or very slow | `demo\restart-server.cmd` (WSL: `scripts/stop.sh && scripts/start.sh`); nothing else should use the GPU |
| nothing works | §2.6: the prepared `preview.jpg` files and the numbers in §2.5 |

## 3. Live demo — FurniScan (Test-Center, TEK Expo)

FurniScan has never run on a real phone: treat the first device run as a test, not a demo
(`docs/history/furniscan-done-2026-10-22.md` has the phone checklist).

- Charge the phone; disable battery saver; brightness max; "Do not disturb".
- Bring a small, well-defined object (stool or side table, 40–60 cm) and a tape measure.
- Stand so the floor around the object is visible; ask the visitor to watch the box appear.
- If ARCore loses tracking: say "it needs texture and light", move slowly, rescan. Have a backup video.
- Show the saved list afterwards and let visitors read the PLY/CSV if they are technical.

## 4. Screenshots to capture for the roll-up (13 Nov) and the report

1. Ready state with floor planes; 2. Collecting with points; 3. Result card + box; 4. Saved list;
5. top-view plot from `tools/analyze_cloud.py` next to the tape-measured value;
6. web scan: result card with the 3D viewer (an example from headless Chrome:
   `docs/images/scan-result-chrome-2026-11-09.png`).

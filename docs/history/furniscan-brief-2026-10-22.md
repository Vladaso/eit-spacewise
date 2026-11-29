# EiT semester project — "scan furniture, get its dimensions" MVP

> Historical document: the task brief a Claude Code session worked from on 22 Oct 2026 (it was `BRIEF.md` in
> the repo root until 9 Nov). Paths refer to the layout of that day; the milestone files and `DONE.md` it asks
> for are now in `docs/history/`.

You are working for Vladimír Jakabovič (BSc Software Engineering, 5th semester, SDU Sønderborg), course
**Experts in Teams – Exploring Entrepreneurship: From Ideas to Impact (EXS-EE, E26)**, **group 7**
(Morten Ren Lins, Oliwier Oleksin-Kodz, Ryan Ayoob, Viktor Barabás, Vladimír Jakabovič, +1).
Supervised by the course's supervisor team.

Work autonomously end to end. Do not stop to ask; when something is unknown make the best assumption,
mark it `[CHECK: ...]`, and continue. This folder is the single workspace for the project.

## 1. The product idea (from Vladimír, 22 Oct 2026)

> "An app on your phone which can scan furniture and rooms, and then you can move that furniture in the room.
> Focus on a small MVP which scans the furniture and gets the dimensions using phone video."

So the long-term vision is an AR room planner with *your own* furniture. The **MVP for now is only step 1**:
point the phone at a piece of furniture, move around it for a few seconds, and get its **width × depth × height
in centimetres** (plus a bounding box overlaid in AR and a saved record). Rooms, moving furniture, UI polish
come later.

Target device: **Android** — Vladimír's phone is a **OnePlus CPH2609** (Android 14/15). No iOS for the MVP.

## 2. Course requirements that this work must serve (from itslearning, see `sources/`)

- Assignments 1 (problem/solution + market analysis) and 2 (technical requirements draft + user interviews)
  are submitted and approved. Read `sources/text/EXS-EE_2026_intro_plenary.txt` for the course flow:
  low-fidelity MVP → validation → high-fidelity MVP.
- Upcoming: **Assignment 3 speed-pitch deck** due Fri 23 Oct 23:59 (another task, not yours), **speed pitch
  Mon 26 Oct 12:30**, **Assignment 5 roll-up poster** due Fri 13 Nov, **TEK Expo 17 Dec**, **final group
  deliverables 23 Dec 2026** (digital exam): (1) executive summary 600–800 words, (2) Kickstarter / app-store
  launch preparation incl. investor-style pptx with speaker notes, (3) **product video pitch 60–90 s showing the
  product in action**, plus appendix: individual reflections, all assignments (roll-up PDF), a **technical
  implementation report** (use-case diagrams, drawings, technical-requirement validation) and "next steps and why
  not yet done". Also a Test-Center session with Business College Syd on 30 Nov (roll-up required). Oral exam
  Jan 2027: 10 min group presentation + 15 min individual Q&A, 2 internal examiners + 1 external censor.
- Consequence for you: everything you build must be **demonstrable** (video/screenshots) and **documented**
  so it can be dropped into the technical implementation report. Keep a `docs/` trail as you go.

## 3. Existing-solutions preflight (done 22 Oct 2026 — build on these, do not reinvent)

- **ARCore Depth API** (Google, closed-source SDK, free): per-frame depth image (`Frame.acquireDepthImage16Bits()`),
  **Raw Depth API** with confidence image, plane detection, hit tests, 6-DoF camera poses. Depth is computed
  from motion (ToF optional), accurate roughly 0.5–5 m. This gives metric scale for free — the key reason to
  use it instead of offline photogrammetry.
  Docs: https://developers.google.com/ar/develop/java/depth/developer-guide and
  https://developers.google.com/ar/develop/java/depth/raw-depth . Samples: https://github.com/google-ar/arcore-android-sdk
  (`samples/hello_ar_kotlin`, `samples/raw_depth_java`, `samples/computervision_java`).
- **StreetMeasure** (github.com/streetcomplete/StreetMeasure, Kotlin, permissive licence, maintained 2026):
  ARCore tape-measure app with a clean `ActivityResultContract` API. Good reference for AR measuring UX
  and ARCore session handling.
- **denseframe** (github.com/RandoTeam/denseframe, Kotlin, 2026): local-first Android 3D scanning with ARCore
  raw depth → point clouds. Reference for accumulating depth frames into a point cloud.
- **Rejected for the MVP**: offline photogrammetry/SfM (COLMAP, Meshroom, OpenMVG) — minutes of compute, scale
  ambiguity without a reference object; Apple RoomPlan/ARKit object capture — iOS only; Unity/ARFoundation —
  heavier toolchain than needed for a Kotlin MVP; ML monocular depth (MiDaS/Depth-Anything) — no metric scale.

## 4. MVP definition (what "done" means)

**Native Android app, Kotlin, ARCore, Jetpack Compose + OpenGL/Filament or Sceneform-style rendering (pick the
simplest that works; the official `hello_ar_kotlin` sample renderer is acceptable).**

User flow:
1. Open app → camera view with ARCore tracking; status hint ("move slowly around the object").
2. User taps the object (or the floor next to it) to mark the target; app then collects raw-depth points over
   ~5–10 s while the user walks a quarter/half circle around the furniture.
3. App isolates the object's points: remove the floor plane (ARCore horizontal plane), keep points within a radius
   of the tap, cluster/denoise (statistical outlier removal), then fit an **oriented bounding box on the ground plane**
   (2D convex hull + rotating calipers on the XZ projection; height = max Y above the floor).
4. Show the box in AR and a result card: **W × D × H in cm**, confidence/point count, "Rescan" and "Save".
5. Saved scans go to a local list (Room DB or JSON) with a photo and the dimensions.

Accuracy target: ±5 cm on a chair/table/sofa at 1–3 m distance in normal indoor light. Verify against a tape
measure (document your own test in `docs/validation.md` with a table: object, true W/D/H, measured, error).

Out of scope now: room scanning, moving furniture, 3D meshes, cloud sync, iOS.

## 5. Deliverables and folder layout

```
eit/
  README.md                    index, how to build/install/run, current status
  docs/
    scoping.md                 problem → solution → MVP scope, alternatives considered, risks, timeline to 23 Dec
    architecture.md            modules, data flow, ARCore session config, algorithm description (with Mermaid diagrams)
    technical-requirements.md  functional + non-functional requirements (feeds Assignment 2/validation)
    validation.md              test protocol + measured results vs tape measure
    demo-script.md             how to record the demo video for the pitch/TEK Expo
    decisions.md               ADR-style log of decisions
  app/                         Android project (Gradle, Kotlin). `./gradlew assembleDebug` must pass.
  tools/                       helper scripts (e.g. Python to analyse exported point clouds, adb install script)
  milestones/                  see §7
  sources/                     course files from itslearning (read-only)
```

## 6. How to build and test here

- Machine: Windows 11. Already installed: Android SDK at `%LOCALAPPDATA%\Android\Sdk` (cmdline-tools,
  platform-tools/adb, build-tools, ndk, emulator), **JDK 17** at `%JAVA_HOME%`, Git, Node, Python.
  **No Android Studio, no system Gradle** → generate the project with the Gradle wrapper (download the
  Gradle distribution via `gradle/wrapper/gradle-wrapper.properties`; if no wrapper jar exists, bootstrap one from
  a known-good template or install Gradle with `winget install Gradle.Gradle` and run `gradle wrapper`).
  Use `sdkmanager` from cmdline-tools to install any missing platform/build-tools; accept licences.
- Dependencies: `com.google.ar:core` (latest 1.4x), AndroidX, Compose, Kotlin coroutines. Min SDK 24+ (ARCore),
  target the latest stable SDK.
- Build: `gradlew.bat assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`. Fix every error until green.
- Device testing: the phone may or may not be plugged in. Check `adb devices`; if a device is present, install
  with `adb install -r` and pull logs with `adb logcat`. If no device, use the emulator only to smoke-test
  startup (ARCore in the emulator is limited; do not block on it). Write `tools/install.cmd` so Vladimír can
  install with one double-click when the phone is connected (USB debugging on).
- Check ARCore support for the OnePlus CPH2609: `adb shell pm list packages | findstr ar.core` and the
  supported-devices list (https://developers.google.com/ar/devices). Record the result in `docs/scoping.md`.

## 7. Milestones — write a file for each so another agent can report progress

Create `milestones/` and write these files when (and only when) the milestone is truly reached:

1. `milestones/01-scoping.md` — scoping done: `docs/scoping.md`, `docs/technical-requirements.md` and the
   architecture decision exist; include a 10-line summary and the plan for the next milestones.
2. `milestones/02-app-skeleton.md` — Android project builds (`assembleDebug` green), ARCore session runs,
   camera + plane detection + depth visualisation on screen.
3. `milestones/03-measure-mvp.md` — full flow works: tap → collect → bounding box → W×D×H shown and saved.
4. `milestones/04-validated.md` — validation table filled with at least 3 real objects (needs the phone; if no
   phone is connected, write what is needed from Vladimír and stop at milestone 3).

Each milestone file: what works, how to try it, what is next, open questions marked `[CHECK: ...]`.
Also write `DONE.md` at the very end (after milestone 3 or 4) with a summary and a precise list of what
Vladimír has to do (plug in phone, enable USB debugging, install, test objects).

## 8. Quality bar

- Small, readable Kotlin; one module; no unnecessary libraries. Comment the geometry (depth → world points →
  floor removal → clustering → OBB) so it can be explained in the technical report and the oral exam.
- Commit to a local git repo in this folder after each milestone with a clear message.
- Keep `README.md` and `docs/` current; they are the source for the technical implementation report.
- Do not fabricate validation results. Only report measurements you actually ran.

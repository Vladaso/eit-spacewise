# Scoping — "scan furniture, get its dimensions" MVP

> **Historical (original ARCore plan).** This document describes the on-device ARCore MVP ("FurniScan") planned on
> 22 Oct 2026. That app was removed on 16 Dec 2026 (ADR-011); SpaceWise now measures on the scan server
> (`docs/web-scan-notes.md`, `docs/architecture.md`).

EiT 2026 · EXS-EE · Group 7 · technical lead for this MVP: Vladimír Jakabovič
Written 22 Oct 2026. Feeds the technical implementation report (final deliverables 23 Dec 2026).

## 1. Problem

People buying, selling, moving or re-arranging furniture constantly need to know whether a piece fits:
through a door, into a corner, next to another piece, into a van. Today they use a tape measure, write
numbers on a note, and still get it wrong because width/depth/height are measured inconsistently
(armrests, overhangs, legs). Second-hand listings (DBA, Facebook Marketplace) are full of "approx. 180 cm"
dimensions that nobody verified. Group 7's long-term idea (group list, Sep 2026: *"Augmented Reality
Furniture Placement Application"*) is an AR room planner that uses **your own** furniture instead of a
catalogue — and that is impossible without first capturing the real furniture dimensions.

## 2. Solution (vision) and the MVP (now)

**Vision:** phone app that scans furniture *and* rooms, then lets you move your furniture around the room in AR.

**MVP (this work):** the first, indispensable step only — *point the phone at one piece of furniture, walk a
quarter/half circle around it for ~8 s, get W × D × H in centimetres*, see the box drawn over the object in AR,
and save the record (dimensions + photo). This is the "low-fidelity MVP" of the course flow
(low-fi MVP → validation → high-fi MVP; see `sources/text/EXS-EE_2026_intro_plenary.txt`).

| In scope (MVP)                                                | Out of scope (later)                                        |
|---------------------------------------------------------------|-------------------------------------------------------------|
| Android app (Kotlin, ARCore), single furniture piece per scan | iOS, web                                                    |
| Metric W × D × H from phone video (ARCore Raw Depth)          | Room scanning, floor plans                                  |
| AR overlay of the oriented bounding box                       | Moving furniture in AR, catalogue furniture                 |
| Local list of saved scans with a photo                        | Cloud sync, accounts, sharing                               |
| Accuracy ±5 cm on chair / table / sofa at 1–3 m, indoor light | 3D meshes / textured models, export to CAD                  |
| Export of the object point cloud (PLY) for engineering checks | Marketplace integration                                     |

## 3. Why depth-from-ARCore and not the alternatives

Preflight done 22 Oct 2026 (see `BRIEF.md §3` and `docs/decisions.md` ADR-001):

| Option                                       | Verdict | Reason                                                                                  |
|----------------------------------------------|---------|-----------------------------------------------------------------------------------------|
| **ARCore Depth / Raw Depth API** (chosen)     | ✅      | Per-frame metric depth + 6-DoF camera pose for free; runs on-device in real time; Kotlin |
| Offline photogrammetry (COLMAP, Meshroom)     | ❌      | Minutes of compute, scale ambiguity without reference object, not "phone-only"           |
| Apple RoomPlan / ARKit Object Capture         | ❌      | iOS only; target phone is Android                                                        |
| Unity + AR Foundation                         | ❌      | Heavier toolchain; a Kotlin MVP is smaller and easier to explain in the report           |
| ML monocular depth (MiDaS, Depth-Anything)    | ❌      | No metric scale; would need ARCore anyway for scale                                     |
| Reference-object scaling (A4 sheet, coin)     | ❌      | Extra user step; ARCore already gives metric scale                                       |

Existing open-source references we build on (not copied wholesale): Google's `hello_ar_kotlin` renderer
(Apache 2.0 — we reuse the small OpenGL helper classes), `raw_depth_java` (depth pixel → 3D point math),
StreetMeasure (AR measuring UX, session handling), denseframe (accumulating raw depth into a point cloud).

## 4. Target device and ARCore support

- Target phone: **OnePlus CPH2609 = OnePlus 12R (global/EU variant)**, Snapdragon 8 Gen 2, Android 14/15.
  Identified from retail listings and the EU quick guide for "OnePlus 12R CPH2609".
- ARCore supported-devices list (https://developers.google.com/ar/devices, fetched 22 Oct 2026) lists
  OnePlus 12, 13, 13R, Nord 4, Nord CE4 Lite … with "Supports Depth API", **but the OnePlus 12R does not
  appear by name**. `[CHECK: run tools/check_arcore.cmd with the phone connected: it prints the model and
  whether "com.google.ar.core" (Google Play Services for AR) is installed. If the Play Store refuses to
  install ARCore on the 12R, test on a listed device (e.g. a teammate's Pixel/Samsung) and record it here.]`
- The app checks at runtime: `ArCoreApk.requestInstall` → install prompt; `session.isDepthModeSupported
  (AUTOMATIC / RAW_DEPTH_ONLY)` → clear error message if depth is not available. Depth-from-motion works
  without a ToF sensor; a ToF sensor only improves quality.
- No phone was connected on 22 Oct 2026 (`adb devices` empty), so all device checks are deferred to
  milestone 4.

## 5. Risks

| # | Risk                                                             | Likelihood | Impact | Mitigation                                                                                  |
|---|------------------------------------------------------------------|-----------:|-------:|----------------------------------------------------------------------------------------------|
| 1 | OnePlus 12R not ARCore-certified → no depth                      | medium     | high   | Verify first thing (§4); fallback: teammate's phone; app degrades gracefully with a message  |
| 2 | Depth-from-motion noise/edge bleeding → > 5 cm error             | medium     | medium | Multi-frame voxel accumulation, confidence filter, 1st/99th percentile extents, user walks ½ circle |
| 3 | Floor plane not detected (dark carpet, low light)                | medium     | medium | Fallback floor height = lowest percentile of collected points; hint to tap the floor next to the object |
| 4 | Object merges with wall/other furniture in the cloud             | medium     | medium | Tap-seeded connected-component segmentation on a 3D grid; radius limit around the tap        |
| 5 | Thin/legged furniture (glass table, bar stool) gives few points  | high       | low    | Documented limitation; show point count + confidence; validation table records it            |
| 6 | Build toolchain without Android Studio                           | low        | high   | Gradle wrapper 8.13 already cached, AGP 8.13.2, platform 36 installed via sdkmanager         |
| 7 | Time: pitch 26 Oct, roll-up 13 Nov, Test-Center 30 Nov, Expo 17 Dec | —       | —      | Milestone plan below; MVP code complete before device validation starts                      |

## 6. Timeline to 23 Dec 2026

| When            | What                                                                                       |
|-----------------|--------------------------------------------------------------------------------------------|
| 22–23 Oct       | Scoping docs (M1), Android skeleton builds (M2), full measure flow implemented (M3) — this session |
| 23 Oct          | Assignment 3 speed-pitch deck (team; not part of this work) — can use app screenshots      |
| 26 Oct          | Speed pitch @ STEAR — show the AR box on a phone if ARCore install worked                   |
| 27 Oct – 6 Nov  | Device validation on ≥ 3 objects vs tape measure (M4), threshold tuning, bug fixes          |
| 13 Nov          | Assignment 5 roll-up — include app screenshot + accuracy table                              |
| 16 – 27 Nov     | Robustness + UX polish; rehearse live demo; record demo clips (`docs/demo-script.md`)       |
| 30 Nov          | Test-Center with Business College Syd — live demo on phone                                  |
| 1 – 11 Dec      | Feature freeze; technical implementation report; 60–90 s product video                      |
| 17 Dec          | TEK Expo — live demo + pitch deck + roll-up                                                 |
| 23 Dec          | Final group deliverables (digital exam)                                                     |

## 7. Success criteria for the MVP

1. `gradlew.bat assembleDebug` is green and the APK installs on the OnePlus 12R.
2. Open app → camera + plane detection + depth view within 10 s indoors.
3. Tap → ~8 s walk → box drawn over the furniture → W × D × H shown and saved with a photo.
4. Validation table (`docs/validation.md`) with ≥ 3 real objects; median absolute error ≤ 5 cm per axis.
5. Everything above is demonstrable on video and documented for the technical report.

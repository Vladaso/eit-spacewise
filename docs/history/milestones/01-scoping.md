# Milestone 1 — scoping done (22 Oct 2026)

## Summary (10 lines)

1. Product: Android app that measures one piece of furniture (W × D × H in cm) from ~8 s of phone video; first step of group 7's AR furniture-placement vision.
2. Technology decided: ARCore Depth/Raw Depth (metric depth + pose for free) over photogrammetry, ML depth, iOS RoomPlan, Unity — see `docs/decisions.md` ADR-001/002.
3. Toolchain fixed and verified on this PC: Gradle 8.13 (cached), AGP 8.13.2, Kotlin 2.3.21, compileSdk 36 (installed via sdkmanager), JDK 17, ARCore 1.57.0, Compose BOM 2026.06.01 (AAR minCompileSdk checked).
4. Target phone identified: OnePlus CPH2609 = OnePlus 12R; **not listed by name on the ARCore device list** → runtime check + `tools/check_arcore.cmd`; `[CHECK: ARCore installs on the 12R]`.
5. No phone connected today (`adb devices` empty); device validation deferred to milestone 4.
6. Algorithm designed and documented (`docs/architecture.md` §4): depth pixel → world point, 1.5 cm voxel accumulation, floor removal, tap-seeded flood fill, density outlier filter, hull + rotating calipers OBB, percentile extents.
7. Requirements written with validation column (`docs/technical-requirements.md`): 14 FR, 9 NFR, use-case diagram.
8. Risks and timeline to 23 Dec 2026 in `docs/scoping.md`; validation protocol in `docs/validation.md` (results table intentionally empty).
9. Demo storyboard for the 60–90 s video and live-demo checklist in `docs/demo-script.md`.
10. Everything is in a local git repo; this milestone is the first commit.

## What works / how to try it

Only documents so far: open `README.md` for the index. Nothing to run yet.

## Plan for the next milestones

- **M2 (next, same session):** Gradle project in `app/`, copy Google's Apache-2.0 sample renderer, ARCore session
  with `DepthMode.AUTOMATIC`, Compose overlay, plane rendering, depth-colour toggle, point cloud rendering.
  Gate: `gradlew.bat assembleDebug` green → `docs/history/milestones/02-app-skeleton.md`.
- **M3:** tap → collect (voxel accumulator) → segment → OBB → result card + box → save (JSON/JPG/PLY) → saved list.
  JVM unit tests for the geometry. `tools/analyze_cloud.py` reproduces the box offline.
- **M4 (needs Vladimír + phone):** install, `check_arcore`, 3 objects × 3 scans vs tape measure, fill `docs/validation.md`.

## Open questions

- `[CHECK: Does Google Play Services for AR install on the OnePlus 12R (CPH2609)? Run tools/check_arcore.cmd.]`
- `[CHECK: Business-case name for Assignment 3 — app currently called "FurniScan".]`
- `[CHECK: Is the 6th group member's name needed anywhere in the docs? The group list shows 5 names for group 7.]`
- `[CHECK: W/D convention — longer side = width (current) or side facing the user at the tap?]`

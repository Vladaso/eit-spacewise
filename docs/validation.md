# Validation — protocol and results

> **Historical (original ARCore plan).** This document describes the on-device ARCore MVP ("FurniScan") planned on
> 22 Oct 2026. That app was removed on 16 Dec 2026 (ADR-011); SpaceWise now measures on the scan server
> (`docs/web-scan-notes.md`, `docs/architecture.md`).

Target (NFR-1): median absolute error ≤ 5 cm per axis on chair / table / sofa at 1–3 m, normal indoor light.
**No measurements have been run yet** (no phone connected on 22 Oct 2026). The results table is empty on
purpose — only real runs go in here (BRIEF §8: do not fabricate validation results).

## 1. Test protocol (≈ 20 min for 3 objects)

Equipment: OnePlus 12R with the app installed (`tools/install.cmd`), steel tape measure, notebook.

1. **Ground truth first.** For each object measure with the tape, on the floor projection:
   - W = longest horizontal extent, D = horizontal extent perpendicular to W, H = floor to highest point.
   - Include armrests/overhangs (the app measures the outer envelope). Write the values before scanning.
2. **Scene.** Object at least 0.5 m from walls and other furniture, floor visible around it, daylight or
   ceiling light on, no direct sun on the camera. Start 1.5–2 m away.
3. **Scan.** Open the app, wait for floor planes, tap the object near its centre, walk a half circle
   (keep the whole object in view, ~1 step per second) until the progress bar completes. Read W × D × H and
   the confidence label. Save with a label (e.g. "office chair").
4. **Repeat** each object 3× (different start side) to see the spread. Note tracking losses.
5. **Pull the data** for the report: `tools\pull_scans.cmd` copies `index.json`, photos and PLY files to
   `validation\pulled\`. Run `python tools\analyze_cloud.py validation\pulled\<id>.ply` to cross-check the
   box offline and generate a top-view plot.
6. **Record** everything in §2; compute errors; fill §3.

Error = measured − true (cm). Report the median absolute error per axis and the worst case.

## 2. Results

| Date | Object | True W | True D | True H | Meas. W | Meas. D | Meas. H | ΔW | ΔD | ΔH | Points | Coverage | Conf. | Notes |
|------|--------|-------:|-------:|-------:|--------:|--------:|--------:|---:|---:|---:|-------:|---------:|-------|-------|
|      |        |        |        |        |         |         |         |    |    |    |        |          |       |       |

## 3. Summary

- Median |ΔW| / |ΔD| / |ΔH|: — / — / — cm (n = 0)
- Worst case: —
- Failure modes observed: —
- Threshold changes made after validation (confidence ≥, voxel size, radius, …): —

## 4. Unit tests (run on the PC, no phone needed)

`gradlew.bat testDebugUnitTest` runs JVM tests for the geometry in `app/src/test`. **Run 22 Oct 2026: 13 tests,
0 failures** (`app/build/test-results/testDebugUnitTest/`).

| Test class            | What it checks                                                                                   | Result |
|-----------------------|--------------------------------------------------------------------------------------------------|--------|
| `OrientedBoxTest`     | 92 × 58 × 78 cm synthetic box at 0°, 30°, 75°, −20° yaw with ±0.5 cm noise → sides within 1.5 cm, centre within 1 cm, yaw within 2°; 3 far outliers do not inflate a 50 cm box (ADR-009); hull of a square has 4 vertices; corner layout | 7/7 pass |
| `ObjectSegmenterTest` | floor removed; flood fill keeps the tapped cluster and drops a wall 70 cm away; seed next to the object still finds it; isolated points dropped; full pipeline on floor + table + sofa returns the table's 80 × 60 × 72 cm within 3 cm; floor estimate from points | 6/6 pass |

Offline cross-check: `tools/analyze_cloud.py` on a synthetic 92 × 58 × 78 cm cloud at 30° yaw with 2 stray points
returned 92.9 × 59.0 × 78.4 cm, yaw 30.0° (22 Oct 2026). The plot option needs `pip install matplotlib`.

## 5. Emulator smoke test (22 Oct 2026, no ARCore available)

AVD `gainz` (Android 15, x86_64, Google APIs, no Play Store): the app starts, the Compose overlay renders, ARCore's
"requires Google Play Services for AR" dialog appears, after "Continue" the app shows *"Could not start AR: Failed
to launch installer."* without crashing, and the Saved-scans screen opens (FR-13 partly verified; screenshots in
`docs/images/`). Camera, planes, depth and measuring cannot be tested in the emulator.

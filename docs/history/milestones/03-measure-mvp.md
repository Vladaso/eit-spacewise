# Milestone 3 — measuring flow implemented (22 Oct 2026)

## What works (verified on this PC)

The full flow tap → collect → segment → oriented box → W × D × H → save is implemented, compiles, and its
geometry is covered by JVM unit tests (**13 tests, 0 failures**, `gradlew.bat testDebugUnitTest`).

| Step                      | Code                                              | Verified by                                   |
|---------------------------|---------------------------------------------------|-----------------------------------------------|
| Tap → target + floor      | `ArRenderer.handleTap` (hit-test on plane / depth point), lowest floor plane | compiles; on device `[CHECK]` |
| Collect ~8 s              | `DepthFrameSampler` (raw depth + confidence → world points), `VoxelAccumulator` (1.5 cm voxels, hits per frame) | compiles; on device `[CHECK]` |
| Floor removal, flood fill, outliers | `ObjectSegmenter`                       | `ObjectSegmenterTest` 6/6                     |
| Oriented box              | `OrientedBox` (trimmed hull + rotating calipers + percentile extents) | `OrientedBoxTest` 7/7, `tools/analyze_cloud.py` on a synthetic cloud (92.9 × 59.0 × 78.4 cm for a 92 × 58 × 78 box at 30°) |
| Confidence                | `Measurement.confidence(points, coverage)`, `Coverage` (10° azimuth bins) | compiles; thresholds `[CHECK]` |
| Result card + AR box      | `ScanScreen.ResultPanel`, `ArRenderer.drawBox` (12 GL lines) | Compose compiles; emulator renders the overlay |
| Save                      | `ScanRepository` → `files/scans/index.json`, `<id>.jpg` (camera photo), `<id>.ply` | compiles; saved-list screen renders on emulator |
| Saved scans list + delete | `SavedScansActivity`                              | emulator screenshot                            |

State machine: Initializing → Searching → Ready → Collecting(progress) → Processing → Result → Saved, with
Unsupported for phones without ARCore/depth (see `docs/architecture.md` §5).

## How to try it (phone needed)

1. `tools\check_arcore.cmd`, then `tools\install.cmd`.
2. Point at a chair with the floor visible; wait for "Tap the furniture to measure it"; tap the chair.
3. Walk a half circle for 8 s (or press "Finish now" after 3 s). Cyan points should grow on the chair.
4. Read W × D × H, confidence, points, coverage; the yellow box is drawn in AR. Save with a label.
5. "Scans" shows the list; `tools\pull_scans.cmd` copies JSON/JPG/PLY to `validation\pulled\`;
   `python tools\analyze_cloud.py validation\pulled\<id>.ply` reproduces the box on the PC.

## Open questions / things to tune on the device

- `[CHECK: raw-depth confidence threshold 0.3 (DepthFrameSampler) — raise if walls/ghost points leak in, lower if too few points.]`
- `[CHECK: voxel size 1.5 cm, flood-fill cell 5 cm, radius 1.5 m, floor margin 3 cm — defaults from the design, untested on real clouds.]`
- `[CHECK: confidence thresholds (3 000 pts / 60° = good) — calibrate from the validation table.]`
- `[CHECK: GL line width is clamped to the GPU's supported range (often 1 px); corners are drawn as 14 px points so the box stays visible — if still too thin, draw edges as quads.]`
- `[CHECK: photo orientation — uses DisplayRotationHelper.getCameraSensorToDisplayRotation; verify portrait photos are upright.]`
- `[CHECK: objects touching a wall merge with it in the flood fill — tap the side away from the wall; document in validation notes.]`

## What is next

Milestone 4: install on the OnePlus 12R, run the protocol in `docs/validation.md` on ≥ 3 objects, fill the table,
tune the constants above, record the demo clips (`docs/demo-script.md`). Checklist for Vladimír in `docs/history/furniscan-done-2026-10-22.md`.

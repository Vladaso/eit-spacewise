# Decision log (ADR style)

Format: context → decision → consequences. Newest at the bottom. Dates are 2026.

## ADR-001 · 22 Oct · Use ARCore Depth / Raw Depth instead of photogrammetry or ML depth
- **Context.** We need metric W × D × H from phone video in seconds, on an Android phone, with no reference object.
- **Decision.** ARCore (Google Play Services for AR) with `Config.DepthMode.AUTOMATIC` when supported (gives
  both the smoothed depth image for visualisation and the raw depth + confidence image for measuring), else
  `RAW_DEPTH_ONLY`. Camera poses, gravity-aligned world frame and floor planes also come from ARCore.
- **Consequences.** Works only on ARCore-certified devices (risk for the OnePlus 12R, see `scoping.md §4`).
  No offline compute, no cloud. Accuracy is bounded by depth-from-motion quality (~1–2 % of distance plus
  edge bleeding); mitigated by multi-frame accumulation.

## ADR-002 · 22 Oct · Kotlin + Jetpack Compose UI over a GLSurfaceView with Google's sample renderer
- **Context.** Brief allows OpenGL/Filament/Sceneform; "pick the simplest that works".
- **Decision.** Reuse the Apache-2.0 `samplerender` helper classes from `hello_ar_kotlin` (SampleRender,
  Shader, Mesh, VertexBuffer, Texture, Framebuffer, BackgroundRenderer, PlaneRenderer) unchanged except for
  dropping the OBJ-loader dependency. All UI (status, progress, result card, saved list) is Compose, layered over
  the `GLSurfaceView` with `AndroidView`. No Filament/Sceneform (abandoned) and no Unity.
- **Consequences.** ~1 500 lines of well-known renderer code we do not have to explain in depth; our own
  rendering is only points, lines (box) and the tap marker. The dependency `de.javagl:obj` is not needed.

## ADR-003 · 22 Oct · Toolchain: Gradle 8.13 wrapper, AGP 8.13.2, Kotlin 2.3.21, compileSdk/targetSdk 36, minSdk 24
- **Context.** No Android Studio. Gradle 8.13 distribution was already in `~/.gradle/wrapper/dists`;
  platform 35 installed, 36 installable with `sdkmanager`; JDK 17. AGP 8.13 requires Gradle 8.13 and supports
  API ≤ 36.1; AGP 9.x needs Gradle 9.x (not cached) and changes the Kotlin plugin model. KGP 2.3.21 supports
  Gradle 7.6.3–9.3 and AGP 8.2.2–9.0.
- **Decision.** Stay on the 8.13 pair; Compose BOM 2026.06.01 (Compose UI 1.11.4, Material3 1.4.0,
  minCompileSdk 35), activity-compose 1.12.4 and core-ktx 1.18.0 (minCompileSdk 36 — verified by reading the
  AAR metadata), ARCore 1.57.0 (SDK released 15 Oct 2026). Newer `core-ktx 1.19.x` / Compose 1.12 require
  compileSdk 37 and AGP 9.1, deliberately avoided.
- **Consequences.** Reproducible build on this machine without new downloads apart from the AGP/Kotlin
  artifacts. `android-36` and `build-tools 36.0.0` were installed via `sdkmanager` on 22 Oct.

## ADR-004 · 22 Oct · Persistence: JSON file + JPEG + PLY in app-private storage (no Room)
- **Context.** "Room DB or JSON" allowed. Room needs the KSP/kapt plugin and schema handling — extra build risk
  without Android Studio.
- **Decision.** `filesDir/scans/index.json` (array of records via `org.json`, built into Android) plus
  `<id>.jpg` (photo from the ARCore CPU image) and `<id>.ply` (object points for offline checks).
- **Consequences.** Trivially inspectable with `adb pull`; no migrations; fine for tens of scans.

## ADR-005 · 22 Oct · Multi-frame voxel accumulation instead of per-frame measurement
- **Context.** A single raw-depth frame is sparse and noisy and only sees one side of the object.
- **Decision.** Every frame's raw-depth pixels with confidence ≥ 0.3 and 0.3 m ≤ depth ≤ 4 m are unprojected
  with the texture intrinsics, transformed by `camera.pose` into world space, pre-filtered by a 1.5 m radius
  around the tap, and merged into a 1.5 cm voxel grid (`HashMap<Long, Voxel>` with running mean and hit count).
  Processing uses only voxels hit in ≥ 2 frames.
- **Consequences.** Memory bounded (≤ 300 k voxels), natural denoising, hit count doubles as a per-voxel
  confidence. A single-frame approach would have been simpler but cannot reach ±5 cm.

## ADR-006 · 22 Oct · Segmentation: floor removal + tap-seeded 3-D connected component + density outlier filter
- **Context.** The radius around the tap often contains walls, neighbouring furniture and floor.
- **Decision.** (1) Drop points below `floorY + 3 cm` where `floorY` is the lowest large horizontal
  upward-facing ARCore plane (fallback: 2nd percentile of point heights). (2) Bin remaining points into a 5 cm
  grid and flood-fill (26-neighbourhood) from the cell containing the tap point (or nearest occupied cell within
  20 cm). (3) Drop points whose 3×3×3 neighbourhood holds fewer than 4 points.
- **Consequences.** Objects touching a wall may merge with it (documented limitation — tap on the side away
  from the wall). Everything is O(n) with hash maps, fast enough for 100 k points on the phone.

## ADR-007 · 22 Oct · Oriented bounding box via 2-D convex hull + rotating calipers on the XZ projection
- **Context.** Furniture stands upright on the floor, so the box only needs a yaw angle; full 3-D OBB (PCA)
  would tilt with noise.
- **Decision.** Andrew's monotone-chain hull of the XZ projection, then for each hull edge rotate the hull into
  the edge frame and take the axis-aligned rectangle; keep the minimum-area one (minimum-area rectangle
  theorem: one side is collinear with a hull edge). Extents are then recomputed in that frame with 1st/99th
  percentiles of *all* object points; height = 99th percentile of Y − floorY.
- **Consequences.** Robust to isolated outliers, exact for rectangular furniture, slightly over-estimates
  round objects (box of a round table = its diameter, which is what the user wants anyway).

## ADR-008 · 22 Oct · Confidence label from three measurable signals
- **Decision.** `points` (object points after filtering), `coverage` (angular span of camera positions around
  the tap during collection, degrees) and `density` (fraction of voxels hit ≥ 3 times). Label "good" if
  points ≥ 3 000 and coverage ≥ 60°, "ok" if points ≥ 1 000 and coverage ≥ 30°, else "low".
- **Consequences.** Honest UI; thresholds are constants to tune in milestone 4 `[CHECK]`.

## ADR-009 · 22 Oct · Build the convex hull from "core" points only
- **Context.** The first unit test with three stray points 2 m away made the minimum-area rectangle rotate towards
  an outlier edge and inflated a 50 cm box to 66 cm: the hull is extremely sensitive to single points.
- **Decision.** Before the hull, drop points outside the 0.5–99.5 % range on the x and z axes (axis-aligned
  percentile trim). Extents are still measured on *all* object points with the 1–99 % percentiles. The same trim
  is implemented in `tools/analyze_cloud.py`.
- **Consequences.** All 13 JVM tests pass (box within 1.5 cm at ±0.5 cm synthetic noise, yaw within 2°). Real
  outliers are mostly removed earlier by the density filter; this is a second safety net.

## ADR-010 · 11 Dec 2026 · The app becomes a native client of the web scan server; ARCore moves to "AR measure (beta)"
- **Context.** The web scan (`scan/`, Depth Anything 3 on the PC GPU) works end to end and got the iOS-style
  SpaceWise UI; the native app still showed the older, technical ARCore UI, which needs an ARCore phone and cannot
  run in the emulator (camera HAL id mismatch). The group wants one product that looks and behaves the same on
  the web and in the app.
- **Decision.** New launcher `spacewise.MainActivity`: Compose screens that copy the web page (logo, round record
  button, chips, ••• menu with dark mode / History, examples, result tiles with the error against the actual size)
  and use the same server API. Recording uses the system camera app (`ActivityResultContracts.CaptureVideo`,
  FileProvider), files come from the Photo Picker. Networking is HttpURLConnection + org.json (no new
  dependencies). The 3D view is the server's own three.js viewer in a WebView (`scan/web/viewer.html` +
  `viewer.js`, now shared with `index.html`) instead of a second native point-cloud renderer. The ARCore flow
  stays, renamed `ui.ArMeasureActivity`, under ••• → AR measure (beta); ARCore and the camera are no longer
  required features (`com.google.ar.core` = optional).
- **Consequences.** The app works in the emulator and on any phone, but only when the scan server is reachable
  (10.0.2.2 in the emulator, the Tailscale HTTPS address on a phone; set in ••• → Server address or
  `local.properties` `spacewise.serverUrl`). Measurements are identical to the web page because the server does
  them. Verified 11 Dec 2026 in the emulator: example "Bar chair" 48 × 42 × 98 cm (actual 51 × 47 × 102), the
  armchair sample video uploaded through the Photo Picker 78 × 62 × 70 cm, History, dark mode, Scene/Object.
  `[CHECK: record-and-upload on the Pixel 6a over Tailscale not yet tried]`

## ADR-011 · 16 Dec 2026 · Remove ARCore and the on-device measuring code
- **Context.** Since ADR-010 the app measures through the scan server; the ARCore flow ("AR measure (beta)")
  only remained as an extra menu item. It never ran on a phone (the development phone is not ARCore-certified,
  ARCore does not run in the emulator and does not exist on iPhones) and it kept a large amount of code and
  permissions in the app: Google's sample renderer, OpenGL shaders and assets, the voxel/segmentation/box code,
  local scan storage, the CAMERA permission and the ARCore dependency.
- **Decision.** Remove all of it: packages `ar`, `measure`, `data`, `ui`, `com.google.ar.core.examples`,
  `assets/`, their 39 unit tests, the ARCore dependency and manifest entries (camera.ar, GLES 3, CAMERA,
  `com.google.ar.core` meta-data, the two AR activities and their theme), and the ARCore-only tools
  (`check_arcore.cmd`, `logcat.cmd`, `pull_scans.cmd`, `analyze_cloud.py`). The app records with the system
  camera app, which needs no CAMERA permission when the app does not declare it, so the permission prompt is
  gone too. The Gradle project is renamed "SpaceWise"; the application id stays so existing installs update.
- **Consequences.** One measuring pipeline (the server's) for the web page and the app; the app only asks for
  INTERNET; the debug APK is 11 MB; 9 unit tests remain (`ApiJsonTest`). The on-device design and its rationale
  (ADR-001 … ADR-009) stay documented in `docs/history/furniscan-architecture.md` and in git history, should an
  offline/on-device mode be wanted again (it would remove server cost and privacy concerns, see the report's next
  steps).

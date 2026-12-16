# Architecture — furniture measuring MVP (Android, Kotlin, ARCore)

Single Gradle module `app`, application id `dk.sdu.eit.furnituremeasure`, app name "SpaceWise" (since 11 Dec 2026;
it was "FurniScan").

Since 11 Dec 2026 the app has two parts (ADR-010):

- **SpaceWise main screen** (package `spacewise`, launcher `spacewise.MainActivity`): the native version of the web
  scan page `scan/web/index.html`. It records a video with the system camera app (or picks a video/photos, or runs
  an example), uploads it to the web scan server (`scan/`, Depth Anything 3 on the PC GPU) and shows the measured
  size, the 3D view and the History. Same look as the web page (iOS style, light by default, ••• menu with dark
  mode). See §0.
- **AR measure (beta)** (`ui.ArMeasureActivity`, was `ui.MainActivity`): the on-device ARCore flow described in
  §1–§6, opened from ••• → AR measure (beta). Needs an ARCore phone; it does not run in the emulator.

## 0. SpaceWise main screen (server-based)

| File | Role |
|---|---|
| `spacewise/Api.kt` | Data model (`Health`, `Sample`, `JobSummary`, `ScanResult`) and `ApiJson` parsing with org.json; texts shared with the web page (stage texts, notices, error %). Unit-tested in `ApiJsonTest` against saved server responses (`src/test/resources/api`). |
| `spacewise/ScanClient.kt` | HttpURLConnection client: `/health`, `/api/samples`, `/api/jobs`, `/api/jobs/{id}`, `POST /api/scan` (hand-written multipart with upload progress), `POST /api/scan/sample`, images. No extra libraries. |
| `spacewise/SpaceWiseViewModel.kt` | State: server URL, dark flag (SharedPreferences), scanner health (polled every 10 s), samples, history (every 15 s), options, picked files, phase Idle → Working(text, fraction) → Done / Failed; job polling every 1 s. |
| `spacewise/SpaceWiseScreen.kt`, `Widgets.kt`, `Theme.kt` | Compose UI: logo, ••• menu (Dark mode, History, Server address, AR measure, scanner status), New scan card with the round record button and Upload file / Options / Tips chips, Measuring card, result card, Try an example, History bottom sheet. iOS colours and the Onest font (`res/font/onest_variable.ttf`, SIL OFL 1.1, licence text in `scan/web/vendor/fonts/OFL-Onest.txt`). |
| 3D view | A WebView showing the server's `/static/viewer.html?job=…` (three.js, `scan/web/viewer.js`, the same code the web page uses); Scene/Object and re-centre are native buttons that call `window.spacewise`. |

Server address: `BuildConfig.DEFAULT_SERVER_URL` from `local.properties` `spacewise.serverUrl` (git-ignored),
default `http://10.0.2.2:8787/` (the emulator's host PC); changeable in the app under ••• → Server address.
Cleartext HTTP is allowed only to 10.0.2.2 / localhost (`res/xml/network_security_config.xml`); a phone uses the
Tailscale HTTPS address.

## 1. Modules and packages

```mermaid
flowchart TB
    subgraph ui [ui — Jetpack Compose]
        MA[ArMeasureActivity]
        SS[ScanScreen: AndroidView GLSurfaceView + overlays]
        RC[ResultCard / StatusBanner]
        SL[SavedScansActivity + list]
        VM[ScanViewModel: state machine]
    end
    subgraph ar [ar — ARCore glue, GL thread]
        SH[ArSessionHelper: lifecycle, install, permission, config]
        RN[ArRenderer: background, planes, points, box, tap]
        DS[DepthFrameSampler: raw depth → world points]
    end
    subgraph measure [measure — pure Kotlin, unit-tested]
        VA[VoxelAccumulator]
        SG[ObjectSegmenter: floor removal, flood fill, outliers]
        OB[OrientedBox: hull + rotating calipers]
        MR[Measurement]
    end
    subgraph data [data]
        SR[ScanRepository: index.json, jpg, ply]
    end
    subgraph render [render — Google sample (Apache 2.0)]
        SRD[SampleRender, Shader, Mesh, VertexBuffer, Texture, Framebuffer]
        BG[BackgroundRenderer, PlaneRenderer]
    end
    MA --> SS --> VM
    SS --> RN
    RN --> SH
    RN --> DS --> VA
    VM --> SG --> OB --> MR
    VM --> SR
    RN --> SRD
    RN --> BG
```

| Package                          | Responsibility                                                                                  | Threads        |
|----------------------------------|-------------------------------------------------------------------------------------------------|----------------|
| `ui`                             | Compose screens, `ScanViewModel` holding `ScanState`, buttons, result card, saved list          | main           |
| `ar`                             | ARCore session lifecycle, per-frame rendering, tap hit-test, depth sampling into the accumulator | GL thread      |
| `measure`                        | Geometry, no Android imports → runnable in JVM unit tests and in `tools/analyze_cloud.py`      | Default dispatcher |
| `data`                           | Save/load scans as JSON + JPEG + PLY in `filesDir/scans`                                        | IO dispatcher  |
| `com.google.ar.core.examples…`   | Unmodified Google sample renderer helpers (kept in their package with licence headers)         | GL thread      |

## 2. ARCore session configuration

```kotlin
session.configure(session.config.apply {
    depthMode = when {
        session.isDepthModeSupported(Config.DepthMode.AUTOMATIC) -> Config.DepthMode.AUTOMATIC  // smoothed + raw
        session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY) -> Config.DepthMode.RAW_DEPTH_ONLY
        else -> Config.DepthMode.DISABLED  // app shows "depth not supported"
    }
    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL   // floor only
    focusMode = Config.FocusMode.AUTO
    lightEstimationMode = Config.LightEstimationMode.DISABLED
    updateMode = Config.UpdateMode.BLOCKING                 // render at camera rate
    instantPlacementMode = Config.InstantPlacementMode.DISABLED
})
```

Camera texture: `session.setCameraTextureNames(...)` once on the GL thread; `session.update()` once per
`onDrawFrame`; `DisplayRotationHelper` forwards rotation/size changes.

## 3. Data flow per frame (GL thread)

```mermaid
sequenceDiagram
    participant GL as GLSurfaceView thread
    participant S as ARCore Session
    participant R as ArRenderer
    participant D as DepthFrameSampler
    participant A as VoxelAccumulator
    participant VM as ScanViewModel (main)
    GL->>S: update()
    S-->>R: Frame (camera pose, planes, raw depth, confidence)
    R->>R: draw camera background (+ optional depth colour view)
    R->>R: draw floor planes, tap marker, accumulated points, result box
    alt state == Collecting
        R->>D: sample(frame, tapPoint, floorY)
        D->>A: add(world points with confidence ≥ 0.3, within 1.5 m of tap)
        R-->>VM: progress(pointCount, elapsed, cameraAzimuth)
    end
    alt tap polled && state == Ready
        R->>S: frame.hitTest(x, y)
        R-->>VM: targetMarked(point, floorY)
    end
    alt collection finished
        R-->>VM: collected(voxels, photo YUV)  → processing on Default dispatcher
    end
```

## 4. The measuring algorithm (what the report and the oral exam must explain)

### 4.1 Depth pixel → world point
Raw depth image `D` (uint16 mm) and confidence `C` (uint8) share the camera *texture* orientation. With the
texture intrinsics `(fx, fy, cx, cy)` scaled from the texture resolution to the depth resolution:

```
z = D[u,v] / 1000                       // metres
p_cam = ( z·(u − cx)/fx ,  z·(cy − v)/fy ,  −z )   // camera frame: X right, Y up, Z backwards (OpenGL)
p_world = T_camera · p_cam              // T_camera = frame.camera.pose (physical camera, world = gravity-aligned, Y up)
```
Pixels with `D = 0` (no estimate), `C/255 < 0.3`, `z < 0.3 m` or `z > 4 m` are skipped. Every k-th pixel is
sampled so a frame costs ≤ ~20 k unprojections.

### 4.2 Accumulation (`VoxelAccumulator`)
Key = `(⌊x/s⌋, ⌊y/s⌋, ⌊z/s⌋)` packed into a `Long`, `s = 1.5 cm`. Each voxel stores a running mean position
and a hit counter. Points farther than 1.5 m (horizontal) from the tap or outside `[floorY − 0.1, floorY + 2.5]` m
are dropped before insertion. Cap 300 k voxels. The camera position per frame is also logged to compute the
angular **coverage** around the tap.

### 4.3 Segmentation (`ObjectSegmenter`)
1. **Floor removal.** `floorY` = centre height of the lowest ARCore `HORIZONTAL_UPWARD_FACING` plane with extent
   ≥ 0.5 m (or the plane hit by the tap). Fallback: 2nd percentile of accumulated heights. Keep `y ≥ floorY + 0.03`.
2. **Voxel confidence.** Keep voxels with ≥ 2 hits (fallback to all if fewer than 500 remain).
3. **Flood fill.** Bin into a 5 cm grid; BFS with 26-connectivity from the tap cell (or nearest occupied cell
   within 20 cm). The visited component is the object.
4. **Outlier removal.** Drop points whose 3×3×3 cell neighbourhood holds fewer than 4 points
   (grid version of PCL's radius outlier removal).

### 4.4 Oriented bounding box (`OrientedBox`)
Project object points to the floor: `q = (x, z)`. Points outside the 0.5–99.5 % range on x or z are left out of
the hull (ADR-009); Andrew's monotone chain gives the convex hull `H` of the rest in O(n log n).
For every hull edge `e_i` with direction angle `θ_i`, rotate `H` by `−θ_i` and take the axis-aligned bounding
rectangle; the minimum-area rectangle has one side collinear with a hull edge (rotating calipers), so the best
`θ*` is among the `θ_i`. Then, in the frame of `θ*`, extents are the 1st–99th percentile spans of **all** object
points (robust to the few outliers that survive), and

```
width  = max(span_u, span_v)   depth = min(span_u, span_v)
height = P99(y) − floorY
centre = mid-points of the spans, yaw = θ*
```
Rendered as 12 line segments (`GL_LINES`) through the `point_cloud`-style unlit shader.

### 4.5 Confidence label
`good` ≥ 3 000 points ∧ coverage ≥ 60°; `ok` ≥ 1 000 points ∧ coverage ≥ 30°; else `low`.

## 5. State machine (`ScanViewModel`)

```mermaid
stateDiagram-v2
    [*] --> Initializing: app start
    Initializing --> Unsupported: ARCore/depth missing
    Initializing --> Searching: session resumed
    Searching --> Ready: floor plane tracked
    Ready --> Collecting: tap hit-test ok
    Collecting --> Collecting: frame sampled (progress)
    Collecting --> Processing: 8 s elapsed or "Finish"
    Processing --> Result: measurement ok
    Processing --> Ready: too few points (toast)
    Result --> Ready: Rescan
    Result --> Saved: Save (JSON + JPG + PLY)
    Saved --> Ready: New scan
```

## 6. Storage format

`filesDir/scans/index.json`:
```json
[{"id":"20261027-153012","createdAt":"2026-10-27T15:30:12+02:00","widthCm":92,"depthCm":88,"heightCm":78,
  "points":5412,"coverageDeg":95,"confidence":"good","photo":"20261027-153012.jpg","cloud":"20261027-153012.ply",
  "label":"armchair"}]
```
PLY is ASCII `x y z` in metres, world frame (Y up), floor at `floorY` stored in the header comment.

## 7. Build and runtime facts

| Item            | Value                                                                   |
|-----------------|-------------------------------------------------------------------------|
| Gradle / AGP    | 8.13 wrapper / 8.13.2                                                   |
| Kotlin / Compose| 2.3.21 (Compose compiler plugin) / BOM 2026.06.01, Material3 1.4.0      |
| ARCore          | `com.google.ar:core:1.57.0`, `<meta-data com.google.ar.core required>`  |
| SDK             | compileSdk 36, targetSdk 36, minSdk 24, JDK 17                          |
| Permissions     | CAMERA only; no INTERNET                                                |
| Rendering       | OpenGL ES 3.0 via Google sample renderer; GLSurfaceView inside Compose  |

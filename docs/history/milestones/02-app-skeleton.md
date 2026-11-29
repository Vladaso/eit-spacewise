# Milestone 2 — Android app skeleton builds (22 Oct 2026)

## What works (verified on this PC)

- `gradlew.bat assembleDebug` is **green** → `app/build/outputs/apk/debug/app-debug.apk` (12.5 MB).
  Toolchain: Gradle 8.13 wrapper, AGP 8.13.2, Kotlin 2.3.21 + Compose compiler, compileSdk/targetSdk 36,
  minSdk 24, ARCore 1.57.0, Compose BOM 2026.06.01, JDK 17. No Android Studio involved.
- Project layout: root Gradle project in `eit/`, single module `app/`, package `dk.sdu.eit.furnituremeasure`:
  - `ar/ArSessionHelper.kt` — ARCore session lifecycle: camera permission, Play-Services-for-AR install
    prompt, session config (`DepthMode.AUTOMATIC` → `RAW_DEPTH_ONLY` → DISABLED, horizontal planes, auto focus).
  - `ar/ArRenderer.kt` — per-frame GL work: camera background, **depth colour visualisation toggle**
    (`acquireDepthImage16Bits` → BackgroundRenderer), **plane rendering** (PlaneRenderer), tap hit-test,
    point cloud / marker / box drawing.
  - `com.google.ar.core.examples.java.common.*` — Google's sample renderer + helpers (Apache 2.0), unchanged
    except that the OBJ loader was removed from `Mesh.java` (no `de.javagl:obj` dependency).
  - Compose UI (`ui/ScanScreen.kt`) layered over the `GLSurfaceView` via `AndroidView`: status chip,
    Depth/Camera toggle, Scans button, bottom panels.
- **Emulator smoke test** (AVD `gainz`, Android 15 x86_64, no Play Store): app starts without crashing, the
  overlay renders, ARCore shows its install dialog, and after "Continue" the app shows a clear
  *"Could not start AR: Failed to launch installer."* message (FR-13). Screenshots: `docs/images/emulator-*.png`.

## What is NOT verified yet

- `[CHECK: on the OnePlus 12R — camera background, floor planes drawn, Depth toggle shows the colour-coded
  depth image.]` ARCore does not run in the emulator, so "ARCore session runs, camera + plane detection + depth
  visualisation on screen" is implemented and compiled but has not been seen on a real device.
  No phone was connected during this session (`adb devices` empty).

## How to try it

```bat
gradlew.bat assembleDebug
tools\check_arcore.cmd      :: phone connected, USB debugging on
tools\install.cmd           :: installs + launches; grant the camera permission
tools\logcat.cmd            :: tag FurniScan
```
Expected on the phone: camera view, "Move the phone slowly to find the floor" → white plane grid on the floor →
"Tap the furniture to measure it". The "Depth" button (only if `DepthMode.AUTOMATIC` is supported) switches the
background to the depth colour map.

## What is next

Milestone 3 (same session): the measuring flow — see `docs/history/milestones/03-measure-mvp.md`.

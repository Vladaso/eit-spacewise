# Architecture — SpaceWise Android app

Single Gradle module `app`, application id `dk.sdu.eit.furnituremeasure` (kept from the first app so installs
update in place), app name "SpaceWise". The app is a native client of the web scan server (`scan/`, FastAPI +
Depth Anything 3 on a PC GPU; `docs/web-scan-notes.md`) and mirrors the web page `scan/web/index.html`: it records
a video with the system camera app (or picks a video/photos, or runs an example), uploads it, follows the job and
shows the measured size, the 3D view and the History. Same look as the web page (iOS style, light by default,
••• menu with Dark mode and Developer mode). ADR-010 and ADR-011 in `decisions.md`.

The first app (22 Oct – 16 Dec 2026) measured on the phone with ARCore; it was removed and its design is in
`docs/history/furniscan-architecture.md`.

```mermaid
flowchart LR
    UI[SpaceWiseScreen<br/>Compose] --> VM[SpaceWiseViewModel<br/>state, polling]
    VM --> CL[ScanClient<br/>HttpURLConnection]
    CL --> J[ApiJson<br/>org.json parsing]
    CL -->|HTTPS / 10.0.2.2| S[Scan server<br/>scan/eitscan/server.py]
    UI --> WV[WebView<br/>/static/viewer.html]
    WV --> S
    MA[MainActivity<br/>camera + picker] --> VM
```

## 1. Files

| File | Role |
|---|---|
| `spacewise/Api.kt` | Data model (`Health`, `Sample`, `JobSummary`, `ScanResult`) and `ApiJson` parsing with org.json; texts shared with the web page (stage texts, notices, error %). Unit-tested in `ApiJsonTest` against saved server responses (`src/test/resources/api`). |
| `spacewise/ScanClient.kt` | HttpURLConnection client: `/health`, `/api/samples`, `/api/jobs`, `/api/jobs/{id}`, `POST /api/scan` (hand-written multipart with upload progress), `POST /api/scan/sample`, images. No extra libraries. |
| `spacewise/SpaceWiseViewModel.kt` | State: server URL, dark and developer-mode flags (SharedPreferences), scanner health (polled every 10 s), samples, history (every 15 s), options, picked files, phase Idle → Working(text, fraction) → Done / Failed; job polling every 1 s. |
| `spacewise/SpaceWiseScreen.kt`, `Widgets.kt`, `Theme.kt` | Compose UI: logo, ••• menu (Dark mode, Developer mode, History, Server address, scanner status), New scan card with the round record button and Upload file / Options / Tips chips, Measuring card, result card, Try an example, History bottom sheet. iOS colours and the Onest font (`res/font/onest_variable.ttf`, SIL OFL 1.1, licence text in `scan/web/vendor/fonts/OFL-Onest.txt`). |
| 3D view | A WebView showing the server's `/static/viewer.html?job=…` (three.js, `scan/web/viewer.js`, the same code the web page uses); Scene/Object and re-centre are native buttons that call `window.spacewise`. |

`spacewise/MainActivity.kt` records with the system camera app (`ActivityResultContracts.CaptureVideo` into a
cache file shared through a FileProvider, `res/xml/file_paths.xml`) and picks files with the Photo Picker
(`PickMultipleVisualMedia`). The app declares no CAMERA permission, so the camera intent needs no prompt.

## 2. Server address and network

Server address: `BuildConfig.DEFAULT_SERVER_URL` from `local.properties` `spacewise.serverUrl` (git-ignored),
default `http://10.0.2.2:8787/` (the emulator's host PC); changeable in the app under ••• → Server address.
Cleartext HTTP is allowed only to 10.0.2.2 / localhost (`res/xml/network_security_config.xml`); a phone uses the
Tailscale HTTPS address.


## 3. Build and runtime facts

| Item            | Value                                                                   |
|-----------------|-------------------------------------------------------------------------|
| Gradle / AGP    | 8.13 wrapper / 8.13.2                                                   |
| Kotlin / Compose| 2.3.21 (Compose compiler plugin) / BOM 2026.06.01, Material3            |
| Dependencies    | AndroidX Compose, Activity, Core, Lifecycle, kotlinx-coroutines; tests: JUnit 4, org.json |
| SDK             | compileSdk 36, targetSdk 36, minSdk 24, JDK 17                          |
| Permissions     | INTERNET only (camera via the system camera app)                        |
| Tests           | `ApiJsonTest` (9) against saved server responses in `src/test/resources/api` |

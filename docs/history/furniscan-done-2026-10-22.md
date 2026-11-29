# DONE — furniture measuring MVP, session of 22 Oct 2026

> Historical document: the hand-over written at the end of the 22 Oct 2026 FurniScan session (was `DONE.md` in
> the repo root). Milestone files referenced here are in `docs/history/milestones/`.

Milestones 1–3 are reached; milestone 4 (device validation) needs the phone and is handed over below.

## Summary

| What                                   | Where                                                           | State |
|----------------------------------------|-----------------------------------------------------------------|-------|
| Scoping, requirements, architecture, ADRs, validation protocol, demo script | `docs/`                       | ✅ written, ready for the technical implementation report |
| Android app (Kotlin, Compose, ARCore 1.57, Gradle 8.13 / AGP 8.13.2) | `app/`, root Gradle files                 | ✅ `gradlew.bat assembleDebug` green (13.0 MB APK) |
| Measuring pipeline: raw depth → voxels → floor removal → flood fill → outliers → oriented box | `app/src/main/java/dk/sdu/eit/furnituremeasure/{ar,measure}` | ✅ 13 JVM unit tests green |
| UI: AR view, depth toggle, tap → progress → result card → save, saved list | `…/ui`                             | ✅ compiles, emulator start verified |
| Local storage: JSON + photo + PLY                              | `…/data/ScanRepository.kt`                                      | ✅ |
| Helper scripts: check ARCore, install, logcat, pull scans, offline box analysis | `tools/`                     | ✅ (`analyze_cloud.py` verified on a synthetic cloud) |
| Git history: one commit per milestone                          | `git log`                                                       | ✅ |
| On-device run (camera, planes, depth, measuring)               | —                                                               | ⏳ no phone was connected |
| Validation table (≥ 3 objects vs tape measure)                 | `docs/validation.md` §2                                         | ⏳ empty on purpose — only real runs go in |

Known unknowns are marked `[CHECK: …]` in `docs/scoping.md` §4, `docs/history/milestones/01-scoping.md`, `docs/history/milestones/02-app-skeleton.md`
and `docs/history/milestones/03-measure-mvp.md`. The most important one: **the OnePlus 12R (CPH2609) is not listed by name on
Google's ARCore device list.** If Google Play Services for AR refuses to install, test on a listed phone
(OnePlus 12, Nord 4, any recent Pixel/Samsung) and note it in `docs/scoping.md`.

## What Vladimír has to do (≈ 1 hour)

1. **Phone setup.** Settings → About device → tap *Build number* 7× → Settings → Additional settings → Developer
   options → *USB debugging* on. Plug in the USB cable, choose "File transfer", accept the "Allow USB debugging"
   prompt on the phone.
2. **Check ARCore.** Double-click `tools\check_arcore.cmd`. It prints the model and whether `com.google.ar.core`
   is installed. If not, install "Google Play Services for AR" from the Play Store (or let the app prompt).
3. **Install the app.** Double-click `tools\install.cmd` (builds if the APK is missing, installs, launches).
   Grant the camera permission. Keep `tools\logcat.cmd` open in a second window if something looks wrong.
4. **First look (milestone 2 on device).** In a lit room, move the phone slowly: the floor should get a white grid
   within ~10 s and the hint changes to "Tap the furniture to measure it". Try the *Depth* button (if shown):
   the camera image becomes a colour-coded depth map. Take screenshots for the roll-up.
5. **Measure (milestone 3 on device).** Tap a chair, walk a half circle for 8 s, read W × D × H, save with a label.
   Open *Scans* to see the record. If the result is far off or "low" confidence, see the tuning notes in
   `docs/history/milestones/03-measure-mvp.md`.
6. **Validate (milestone 4).** Follow `docs/validation.md` §1: tape-measure 3 objects (chair, table, sofa), scan
   each 3×, fill the table in §2 and the summary in §3. Then `tools\pull_scans.cmd` and
   `python tools\analyze_cloud.py validation\pulled\<id>.ply --plot validation\pulled\<id>.png`
   (needs `pip install matplotlib` for the plot) to get top-view figures for the report.
7. **Record.** Follow `docs/demo-script.md` for the clips needed by the speed pitch (26 Oct), roll-up (13 Nov)
   and the 60–90 s product video (23 Dec).
8. **Close the loop.** Write `docs/history/milestones/04-validated.md` (what worked, numbers, what was tuned), update the
   status table in `README.md`, commit. If thresholds were changed, add an ADR in `docs/decisions.md`.

## If something fails

| Symptom                                              | Likely cause / fix                                                                 |
|------------------------------------------------------|------------------------------------------------------------------------------------|
| "This phone does not support ARCore"                 | Device not certified (see above) — use another phone                               |
| "…does not support the ARCore Depth API"             | ARCore installed but no depth-from-motion on this model — use another phone        |
| Floor never found                                    | More light, textured floor, move the phone sideways (parallax), avoid pure white floors |
| "Too few depth points"                               | Move closer (1–2 m), add light, keep the object in view while walking              |
| Box includes a wall or neighbouring furniture        | Tap the side away from the wall; keep 0.5 m clearance; raise confidence threshold  |
| Box much too small / only one side                   | Walk a longer arc (coverage shown on the card); the box uses the 1–99 % extents    |
| App crashes                                          | `tools\logcat.cmd`, copy the `AndroidRuntime` stack trace into the next session    |

## Re-running the agent

The session could be resumed with a launcher script (since removed). Next tasks for it, once the phone data exists: tune constants from
the validation results, fill `docs/history/milestones/04-validated.md`, generate report figures, and optionally draw box edges as
quads if 1-px lines are too thin on the OnePlus GPU.

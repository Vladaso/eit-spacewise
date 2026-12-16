# Technical requirements — furniture measuring MVP

> **Historical (original ARCore plan).** This document describes the on-device ARCore MVP ("FurniScan") planned on
> 22 Oct 2026. That app was removed on 16 Dec 2026 (ADR-011); SpaceWise now measures on the scan server
> (`docs/web-scan-notes.md`, `docs/architecture.md`).

Group 7 · EXS-EE 2026 · v1.0, 22 Oct 2026. Extends the Assignment 2 draft; the "Validation" column is what
`docs/validation.md` and `milestones/04-validated.md` have to prove. Status: ☐ open · ◐ implemented, not yet
validated on device · ☑ validated.

## 1. Use cases

```mermaid
flowchart LR
    U((User))
    U --> UC1[UC1 Measure a piece of furniture]
    U --> UC2[UC2 Review saved scans]
    U --> UC3[UC3 Export point cloud for checking]
    UC1 --> UC1a[Mark target by tapping]
    UC1 --> UC1b[Walk around the object]
    UC1 --> UC1c[Read W x D x H, see AR box]
    UC1 --> UC1d[Save with photo]
    UC1 -. requires .-> ARC[(ARCore depth + tracking)]
```

**UC1 — Measure a piece of furniture.** Precondition: ARCore installed, camera permission granted, indoor
light, object 1–3 m away, floor visible. Main flow: (1) app shows camera view and "move the phone slowly";
(2) floor plane detected; (3) user taps the furniture; (4) app collects raw-depth points for ~8 s while the
user walks a quarter/half circle; (5) app segments the object, fits an oriented box; (6) result card shows
W × D × H in cm, point count and confidence, box drawn in AR; (7) user saves or rescans. Alternative flows:
tracking lost → hint, collection pauses; too few points → "move closer / more light", rescan.

**UC2 — Review saved scans.** List of saved scans with photo thumbnail, dimensions and date; delete.

**UC3 — Export point cloud.** Each saved scan also stores the segmented object points (PLY) so the team can
check the fit offline with `tools/analyze_cloud.py` and put figures in the report.

## 2. Functional requirements

| ID    | Requirement                                                                                               | Priority | Validation                                               | Status |
|-------|-----------------------------------------------------------------------------------------------------------|----------|----------------------------------------------------------|--------|
| FR-1  | The app runs an ARCore session with camera background, 6-DoF tracking and horizontal plane detection.     | must     | Visual: planes drawn on the floor within 10 s             | ◐ |
| FR-2  | The app shows a live depth visualisation toggle (colour-coded depth image).                               | should   | Visual on device (milestone 2)                             | ◐ |
| FR-3  | A tap on the object (or on the floor next to it) marks the target and starts collection.                  | must     | Tap → state changes to "Collecting", marker drawn          | ◐ |
| FR-4  | During collection the app accumulates raw-depth points from every frame into a world-space voxel cloud.   | must     | Point count rises while walking; PLY export is non-empty   | ◐ |
| FR-5  | Collection lasts ~8 s (configurable) and can be stopped early by the user after 3 s.                      | must     | Timer/progress bar; "Finish" button                        | ◐ |
| FR-6  | The app removes the floor plane, keeps points within a radius of the tap, segments the connected object and removes outliers. | must | PLY of object contains no floor; visual check of box | ◐ |
| FR-7  | The app fits an oriented bounding box on the ground plane (2-D convex hull + rotating calipers on XZ) and height = top percentile − floor. | must | Unit tests on synthetic boxes; validation table | ◐ |
| FR-8  | The result card shows W × D × H in cm (integers), point count and a confidence label.                     | must     | Screenshot                                                 | ◐ |
| FR-9  | The oriented box is drawn in AR over the object and stays anchored while the user moves.                  | must     | Video                                                      | ◐ |
| FR-10 | "Save" stores dimensions, timestamp, point count, confidence, a camera photo and the object PLY locally.  | must     | Record appears in list after restart                       | ◐ |
| FR-11 | "Rescan" returns to the ready state without leaving the camera view.                                      | must     | Manual                                                     | ◐ |
| FR-12 | Saved scans are listed (photo, W × D × H, date) and can be deleted.                                       | should   | Manual                                                     | ◐ |
| FR-13 | If ARCore or depth is unsupported / not installed, the app shows a clear message and the install prompt.  | must     | Test on emulator (no ARCore) and on phone                  | ◐ emulator ✓ 22 Oct |
| FR-14 | Debug export: PLY files can be pulled with `adb pull` for offline analysis.                               | could    | `tools/analyze_cloud.py` reproduces the app's W × D × H    | ◐ |

## 3. Non-functional requirements

| ID    | Requirement                                                                                      | Target                                   | Validation                              | Status |
|-------|--------------------------------------------------------------------------------------------------|------------------------------------------|-----------------------------------------|--------|
| NFR-1 | Accuracy on chair / table / sofa, 1–3 m, normal indoor light                                     | ±5 cm per axis (median abs. error)        | `docs/validation.md` table vs tape       | ☐ |
| NFR-2 | Time from tap to result                                                                          | ≤ 10 s collection + ≤ 2 s processing     | Stopwatch / logcat timestamps            | ◐ |
| NFR-3 | Frame rate while collecting                                                                      | ≥ 20 fps on OnePlus 12R                  | logcat frame timing                      | ◐ |
| NFR-4 | Memory: voxel cloud bounded                                                                      | ≤ 300 k voxels, ≤ ~30 MB                 | Code limit + no OOM in 10 scans          | ◐ |
| NFR-5 | Platform                                                                                         | Android 7.0+ (minSdk 24), target SDK 36, ARCore 1.57 | Build config                 | ◐ |
| NFR-6 | Build reproducibility without Android Studio                                                     | `gradlew.bat assembleDebug` green on Windows 11, JDK 17 | CI-style run in this repo      | ◐ |
| NFR-7 | Privacy                                                                                          | All data stays on device; no network permission | Manifest has no INTERNET permission | ◐ |
| NFR-8 | Explainability (for the report / exam)                                                           | Every geometry step is a small, commented, pure-Kotlin function with unit tests | Code review | ◐ |
| NFR-9 | Demonstrability                                                                                  | Flow recordable as 60–90 s video         | `docs/demo-script.md`                    | ☐ |

## 4. Constraints and assumptions

- Only one object per scan; the object stands on a flat floor that ARCore can detect as a horizontal plane.
- Width = the longer horizontal side of the fitted box, depth = the shorter one `[CHECK: group may prefer
  "width = side facing the user at the tap"; trivial to change in OrientedBox.kt]`.
- Depth-from-motion needs the user to move; standing still gives no depth. The UI says so.
- Metric scale and gravity alignment come from ARCore; no reference object.
- Tap must be on the object or the floor directly next to it; the radius filter (1.5 m) discards the rest.

## 5. Traceability to course deliverables

| Deliverable (23 Dec 2026)                   | What from this project feeds it                                   |
|--------------------------------------------|-------------------------------------------------------------------|
| Technical implementation report            | This file (requirements), `architecture.md` (diagrams), `validation.md` (results), `decisions.md` |
| Product video pitch 60–90 s                | `demo-script.md`, the app itself                                   |
| Roll-up (13 Nov) / TEK Expo (17 Dec)       | Screenshots, accuracy numbers, live demo                           |
| "Next steps and why not yet done"          | `scoping.md` §2 out-of-scope table + `DONE.md`                     |

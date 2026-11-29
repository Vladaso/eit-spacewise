# Demo samples (phone videos of chairs with metric ground truth)

Three short phone videos of chairs, each with a human-annotated metric 3D bounding box, used by the
"Try a demo sample" section of the web app (`GET /api/samples` reads `manifest.json`) and by
`scripts/eval_samples.py`.

```
samples/
  manifest.json          contract with the server: id, title, video, thumb, gt_dims_cm{w,d,h}, source, notes
  chair-1/ chair-2/ chair-3/
    video.mp4            H.264, 540x720 portrait (long side 720), 30 fps, +faststart, no audio
    thumb.jpg            frame from the middle of video.mp4 (long side 480)
    gt.json              parsed ground truth + consistency checks (see "How GT was derived")
    gt_overlay.jpg       the GT box's 8 corners (Objectron per-frame 2D keypoints) drawn on the middle frame
  _tools/objectron_gt.py parser that produced gt.json (numpy + protobuf)
  _tools/build_samples.sh re-creates video.mp4 / thumb.jpg / gt.json from the Objectron URLs (mp4s are git-ignored)
  _raw/                  original .MOV + .pbdata downloads and the proto schema (git-ignored, re-downloadable)
  eval.md                written by scripts/eval_samples.py (git-ignored)
```

| id | Objectron sequence | Scene | Duration | Camera arc | GT W x D x H (cm) |
|---|---|---|---|---|---|
| chair-1 | chair/batch-24/14 | beige tub armchair, showroom | 8.5 s | ~70 deg, 0.7-1.0 m | 86 x 70 x 81 |
| chair-2 | chair/batch-7/10 | red bar-height chair, empty room | 8.1 s | ~134 deg, 0.8-1.1 m | 51 x 47 x 102 |
| chair-3 | chair/batch-13/44 | dark wooden T-back chair, white floor | 9.9 s | ~86 deg, 0.6-0.8 m | 49 x 47 x 71 |

## Where the data comes from

[Google Objectron](https://github.com/google-research-datasets/Objectron) (Ahmadyan et al., CVPR 2021):
object-centric phone videos recorded with ARKit, with camera poses and human-annotated 3D boxes.
We used three sequences from the public `chair` test split
(index: `https://storage.googleapis.com/objectron/v1/index/chair_annotations_test`):

- video: `https://storage.googleapis.com/objectron/videos/<class>/<batch>/<n>/video.MOV` (1920x1440 H.264 with a
  -90 deg display-matrix, i.e. portrait 1440x1920 when displayed, 30 fps, 6-10 s)
- annotation: `https://storage.googleapis.com/objectron/annotations/<class>/<batch>/<n>.pbdata`
  (protobuf `Sequence`, schema in `objectron/schema/{annotation_data,object,a_r_capture_metadata}.proto`)

**Licence.** The Objectron README states: "Objectron is released under Computational Use of Data Agreement 1.0
(C-UDA-1.0)" (not CC-BY 4.0 as the project brief assumed; corrected here). C-UDA permits computational use such
as this research demo; keep the attribution. Cite: Ahmadyan, Zhang, Ablavatski, Wei, Grundmann,
"Objectron: A Large Scale Dataset of Object-Centric Videos in the Wild with Pose Annotations", CVPR 2021.

The videos were re-encoded (orientation baked in, rotation metadata removed, long side 720 px) with the
static ffmpeg from the `imageio-ffmpeg` wheel:

```
ffmpeg -i video.MOV -vf "scale=w='if(gte(iw,ih),720,-2)':h='if(gte(iw,ih),-2,720)'" \
       -c:v libx264 -preset medium -crf 20 -pix_fmt yuv420p -movflags +faststart -an video.mp4
ffmpeg -ss <mid> -i video.mp4 -frames:v 1 -vf "scale=-2:480" -q:v 3 thumb.jpg
```

ffmpeg auto-rotates by the display matrix, so the mp4 frames are upright 540x720 (verified visually).

## How the ground truth was derived

Each Objectron `Object` carries `scale` (box size in metres along the box's own x/y/z axes), a 3x3 row-major
`rotation` (object -> world) and a `translation` in the ARKit world frame, which is gravity-aligned with **+y up**.
Box corners in world coordinates are `rotation @ (scale * unit_corner) + translation`.

`_tools/objectron_gt.py` does, per sequence:

1. Parse the `.pbdata` with protoc-generated classes (schema compiled with `grpcio-tools`).
2. Find the vertical box axis: column `i` of `rotation` is the world direction of local axis `i`; the vertical one is
   `argmax_i |rotation[1, i]|`. In all three samples it is the **y** axis with 0.0 deg tilt.
3. `h = scale[vertical]`; of the two remaining axes, `w` = the longer and `d` = the shorter (same convention as the
   pipeline's result: h = height above the floor, w = longer footprint side). Converted to cm, 1 decimal.
4. Consistency checks, written to `gt.json`: the world box corners transformed into every frame's camera
   (`camera.transform` is camera -> world) match the per-frame camera-space keypoints stored in the same file to
   <= 0.7 mm; the mean floor-plane normal in world coordinates is (0, 1, 0), confirming +y up; the camera-path
   statistics (angular span around the box centre, distance, path length) in the table above come from the same poses.

Accuracy caveats: these boxes were drawn by human annotators on the AR point cloud / video, so treat the GT as
roughly +-2-5 cm (the Objectron paper does not give a per-box error). Concretely, chair-1 is an IKEA TULLSTA (the
name is on its price tag) whose published size is 79 x 69 x 78 cm, while the Objectron box is 86 x 70 x 81 cm, i.e.
1-7 cm loose (recorded in `chair-1/gt.json` under `manufacturer_spec`; `manifest.json` keeps the Objectron box so all
samples share one GT method). `gt_overlay.jpg` shows the box projected into a frame for a visual sanity check. The box encloses the whole chair including
arm rests / back rest, exactly what the pipeline's gravity-aligned box should enclose. The per-frame `visibility`
field is 0 in all downloaded annotations (unpopulated), so it was not used. None of the Objectron clips circles the
chair fully: the arcs are 70-134 deg, so the far side of each chair is never seen (the pipeline has to infer it from
symmetry or it will under-estimate depth slightly).

## How to add a sample

1. Put a video under `samples/<id>/video.mp4` (H.264, long side <= 720, upright, `+faststart`) and a `thumb.jpg`.
   Keep originals in `samples/_raw/` (git-ignored).
2. Get the ground truth: for Objectron, re-create `_raw/schema/` from the repo and run
   `python -I samples/_tools/objectron_gt.py _raw/<seq>/annotation.pbdata --pb-dir <protoc output> --seq <class/batch/n> --out samples/<id>/gt.json`
   (compile the protos once with `python -m grpc_tools.protoc -I _raw/schema --python_out=<dir> annotation_data.proto object.proto a_r_capture_metadata.proto`).
   For your own furniture, measure W (longer footprint side), D and H with a tape measure and note the method.
3. Append an entry to `manifest.json` with exactly the keys `id, title, video, thumb, gt_dims_cm{w,d,h}, source, notes`
   (paths relative to `samples/`). The server reads the manifest on each request, no restart needed.
4. Run `python scripts/eval_samples.py` after processing to compare results with the GT (writes `samples/eval.md`).

Other downloaded but unused candidates (kept in `_raw/` if present): chair/batch-21/6 (white moulded chair, shelves
right behind it), chair/batch-6/34 (chair tucked against a large table), chair/batch-33/34 (cluttered store with a
glass desk, 5 annotated objects). They parse with the same tool if more samples are wanted.

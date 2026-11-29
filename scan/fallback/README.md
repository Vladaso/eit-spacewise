# fallback/ — pre-computed results (the always-works demo)

Copied from the WSL `runs/` folder on 9 Nov 2026 (`scripts/run_samples.py` run at 02:52, 20 frames @ 504 px, RTX 4060;
the 16-frame server path differs by < 1 cm). If the GPU server cannot run, show these instead. Each `runs/sample-chair-N/` has:

- `preview.jpg` — top + front view of the point cloud with the fitted box (open in any image viewer)
- `frames.jpg` — the input frames strip
- `result.json` — W × D × H in cm, ground truth, scale source, timings, box corners
- `points.ply` / `object.ply` / `scene.glb` — the 3D data (MeshLab / CloudCompare for PLY; the GLB is a POINTS
  primitive, e.g. https://gltf-viewer.donmccurdy.com/). `preview.jpg`, `frames.jpg` and `result.json` are in git; PLY/GLB/NPZ are git-ignored because of size;
  regenerate with the server ("Try a demo sample") or `scripts/process.sh`.

| sample | our result (W × D × H cm) | ground truth |
|---|---|---|
| chair-1 (beige tub armchair) | 77.6 × 61.1 × 69.8 | 86 × 70 × 81 (IKEA spec 79 × 69 × 78) |
| chair-2 (red bar chair) | 48.2 × 42.0 × 98.6 | 51 × 47 × 102 |
| chair-3 (wooden T-back chair) | 43.7 × 39.1 × 68.7 | 49 × 47 × 71 |

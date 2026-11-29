"""Where are the points relative to the focus? (diagnostic for object/background separation)"""
import json, sys
from pathlib import Path
import numpy as np
PROJ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJ))
from eitscan.pipeline import load_pred
from eitscan.da3 import AnyViewResult, MetricResult, metric_scale_factor
from eitscan.recon import unproject, voxel_downsample, camera_centers_axes
from eitscan.fit import find_floor, ray_convergence, gravity_rotation, _unit
for sid in (sys.argv[1].split(",") if len(sys.argv) > 1 else ["chair-1", "chair-2", "chair-3"]):
    p = load_pred(PROJ / "runs" / f"sample-{sid}" / "pred.npz")
    av = AnyViewResult(p["depth"], p["conf"], p["w2c"], p["K"], p["images"])
    s, _ = metric_scale_factor(av, MetricResult(p["metric_raw"], p["metric_sky"]), [int(i) for i in p["metric_idx"]])
    cloud = unproject(av.depth, av.conf, av.w2c, av.K, av.images, scale=s, conf_percentile=50)
    work = voxel_downsample(cloud, 0.015, 120000)
    xyz = work.xyz.astype(np.float64)
    centers, axes, ups = camera_centers_axes(av.w2c, s)
    up_cam = _unit(ups.mean(0))
    med_depth = float(np.median(np.linalg.norm(xyz - centers.mean(0), axis=1)))
    focus, fm = ray_convergence(centers, axes, med_depth)
    floor, _ = find_floor(xyz, up_cam, centers, 0.02)
    h = floor.height(xyz)
    above = h > 0.02
    R = gravity_rotation(floor.normal)
    g = xyz[above] @ R; gf = focus @ R
    dbar = _unit(axes.mean(0)); dbar_h = _unit(np.array([dbar @ R[:, 0], dbar @ R[:, 1], 0.0]))
    along = (g - gf) @ dbar_h            # + = away from cameras (behind the focus), horizontal
    radial = np.linalg.norm(g[:, :2] - gf[:2], axis=1)
    camd = np.linalg.norm(centers.mean(0) - focus)
    print(f"== {sid}: scale {s:.3f}, focus {focus.round(2)} ({fm}), cam-focus dist {camd:.2f} m, floor tilt {np.degrees(np.arccos(floor.normal@up_cam)):.0f} deg, {above.sum()} pts above floor")
    bins = np.arange(-1.0, 2.01, 0.1)
    hist, _ = np.histogram(along, bins)
    print("  along view axis (m from focus, + = farther):", " ".join(f"{b:+.1f}:{c}" for b, c in zip(bins[:-1], hist)))
    bins2 = np.arange(0, 2.01, 0.1)
    hist2, _ = np.histogram(radial, bins2)
    print("  radial from focus:", " ".join(f"{b:.1f}:{c}" for b, c in zip(bins2[:-1], hist2)))
    # per-camera depth band: fraction of frames in which |z_j(p)-z_j(f)| < r
    Xw = xyz[above] / s
    fw = focus / s
    cnt = np.zeros(Xw.shape[0]); seen = np.zeros(Xw.shape[0])
    for j in range(av.w2c.shape[0]):
        Rj, tj = av.w2c[j][:3, :3], av.w2c[j][:3, 3]
        z = (Xw @ Rj.T + tj)[:, 2] * s; zf = (Rj @ fw + tj)[2] * s
        seen += 1; cnt += (np.abs(z - zf) < 0.6)
    frac = cnt / seen
    hist3, _ = np.histogram(frac, np.linspace(0, 1, 11))
    print("  frac of frames within +-0.6 m depth band of focus (deciles):", hist3.tolist())

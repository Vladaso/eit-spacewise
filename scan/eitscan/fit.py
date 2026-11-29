"""Floor detection, object isolation and gravity-aligned oriented bounding box."""

from __future__ import annotations

import math
from dataclasses import dataclass, field

import cv2
import numpy as np
import open3d as o3d

from .recon import Cloud, subset


@dataclass
class Floor:
    normal: np.ndarray          # unit, pointing up (towards the cameras)
    offset: float               # plane: normal . x + offset = 0
    n_inliers: int = 0
    method: str = "ransac"
    quad: np.ndarray | None = None   # quadratic correction q(x,y) of the plane height (gravity-frame x,y)
    quad_R: np.ndarray | None = None
    quad_clip: float = 0.15

    def plane_height(self, xyz: np.ndarray) -> np.ndarray:
        return xyz @ self.normal + self.offset

    def quad_correction(self, xyz: np.ndarray) -> np.ndarray:
        if self.quad is None:
            return np.zeros(xyz.shape[0])
        g = xyz @ self.quad_R
        return np.clip(_quad_eval(self.quad, g[:, 0], g[:, 1]), -self.quad_clip, self.quad_clip)

    def height(self, xyz: np.ndarray) -> np.ndarray:
        """Height above the (possibly curved) floor surface."""
        return self.plane_height(xyz) - self.quad_correction(xyz)


def _quad_design(x, y):
    return np.stack([np.ones_like(x), x, y, x * x, x * y, y * y], axis=1)


def _quad_eval(coef, x, y):
    return _quad_design(x, y) @ coef


def refine_floor_quadratic(floor: Floor, xyz: np.ndarray, band: float = 0.12, min_pts: int = 300,
                           rounds: int = 3) -> tuple[Floor, dict]:
    """Fit h_plane ~ q(x, y) on points near the plane (trimmed least squares) to absorb the low-frequency
    bending of the reconstructed floor; heights are then measured relative to that surface."""
    R = gravity_rotation(floor.normal)
    hp = floor.plane_height(xyz)
    near = np.abs(hp) < band
    info = {"n_near": int(near.sum())}
    if near.sum() < min_pts:
        return floor, {**info, "applied": False}
    g = xyz[near] @ R
    x, y, h = g[:, 0], g[:, 1], hp[near]
    # centre/scale for conditioning
    cx, cy = x.mean(), y.mean()
    sc = max(np.std(x), np.std(y), 1e-3)
    xn, yn = (x - cx) / sc, (y - cy) / sc
    w = np.ones_like(h, bool)
    coef = np.zeros(6)
    for _ in range(rounds):
        A = _quad_design(xn[w], yn[w])
        coef, *_ = np.linalg.lstsq(A, h[w], rcond=None)
        res = h - _quad_eval(coef, xn, yn)
        mad = np.median(np.abs(res[w] - np.median(res[w]))) * 1.4826 + 1e-4
        w = np.abs(res) < 2.5 * mad
        if w.sum() < min_pts:
            break
    # convert the normalised polynomial back to raw gravity-frame coordinates:
    # q(x,y) = c0 + c1*xn + c2*yn + c3*xn^2 + c4*xn*yn + c5*yn^2 with xn=(x-cx)/sc, yn=(y-cy)/sc
    c0, c1, c2, c3, c4, c5 = coef
    a = c0 - c1 * cx / sc - c2 * cy / sc + c3 * cx * cx / sc**2 + c4 * cx * cy / sc**2 + c5 * cy * cy / sc**2
    b = c1 / sc - 2 * c3 * cx / sc**2 - c4 * cy / sc**2
    c = c2 / sc - 2 * c5 * cy / sc**2 - c4 * cx / sc**2
    d = c3 / sc**2
    e = c4 / sc**2
    f = c5 / sc**2
    quad = np.array([a, b, c, d, e, f])
    corr = _quad_eval(quad, x, y)
    new = Floor(floor.normal, floor.offset, floor.n_inliers, floor.method + "+quad", quad, R)
    info.update({"applied": True, "n_used": int(w.sum()), "corr_min_cm": round(float(corr.min()) * 100, 1),
                 "corr_max_cm": round(float(corr.max()) * 100, 1),
                 "resid_std_cm": round(float(np.std(h[w] - corr[w])) * 100, 2)})
    return new, info


@dataclass
class Box:
    center: np.ndarray          # (3,) world
    size: np.ndarray            # (3,) metres: (w, d, h) with w >= d
    R: np.ndarray               # (3,3) columns = box axes in world (w-axis, d-axis, up)
    corners: np.ndarray         # (8,3) world
    yaw_deg: float = 0.0


@dataclass
class FitResult:
    floor: Floor
    box: Box
    object_idx: np.ndarray      # indices into the working cloud belonging to the object
    focus: np.ndarray           # convergence point of the optical axes
    up_cam: np.ndarray
    warnings: list = field(default_factory=list)
    stats: dict = field(default_factory=dict)


# ----------------------------------------------------------------------------- helpers
def _unit(v):
    n = np.linalg.norm(v)
    return v / n if n > 0 else v


def ray_convergence(centers: np.ndarray, dirs: np.ndarray, median_depth: float) -> tuple[np.ndarray, str]:
    """Least-squares point closest to all optical axes; falls back to mean ray at median depth."""
    A = np.zeros((3, 3))
    b = np.zeros(3)
    for c, d in zip(centers, dirs):
        P = np.eye(3) - np.outer(d, d)
        A += P
        b += P @ c
    try:
        cond = np.linalg.cond(A)
    except Exception:
        cond = np.inf
    fallback = centers.mean(0) + _unit(dirs.mean(0)) * median_depth
    if not np.isfinite(cond) or cond > 1e4:
        return fallback, "fallback-parallel-rays"
    p = np.linalg.solve(A, b)
    # sanity: must be in front of most cameras and not absurdly far
    ahead = np.mean([(p - c) @ d > 0 for c, d in zip(centers, dirs)])
    dist = np.linalg.norm(p - centers.mean(0))
    if ahead < 0.6 or dist > 6 * median_depth or dist < 0.05 * median_depth:
        return fallback, "fallback-sanity"
    return p, "least-squares"


def _plane_fit_ransac(xyz: np.ndarray, dist_thr: float, iters: int = 1500):
    pcd = o3d.geometry.PointCloud(o3d.utility.Vector3dVector(xyz.astype(np.float64)))
    model, inl = pcd.segment_plane(distance_threshold=dist_thr, ransac_n=3, num_iterations=iters)
    return np.asarray(model, dtype=np.float64), np.asarray(inl, dtype=np.int64)


def find_floor(xyz: np.ndarray, up_cam: np.ndarray, cam_centers: np.ndarray, dist_thr: float,
               max_angle_deg: float = 60.0, relaxed_angle_deg: float = 78.0, max_tries: int = 6,
               min_frac: float = 0.03, debug: list | None = None) -> tuple[Floor, list]:
    """Iterative RANSAC plane extraction; the floor is the largest plane that is roughly horizontal.

    'Horizontal' is judged against the mean camera-up (-y of the OpenCV cameras).  Phones filming
    furniture pitch down by 20-50 deg, so the floor normal can be far from camera-up; walls are
    typically ~90 deg from it.  Candidates: normal within max_angle of camera-up and cameras above the
    plane -> pick the largest.  If none, relax the angle and pick the most horizontal one.
    """
    warnings = []
    remaining = np.arange(xyz.shape[0])
    cands = []
    for t in range(max_tries):
        if remaining.size < 200:
            break
        model, inl = _plane_fit_ransac(xyz[remaining], dist_thr)
        n = _unit(model[:3])
        d = float(model[3])
        if n @ up_cam < 0:          # orient normal along camera-up
            n, d = -n, -d
        frac = inl.size / max(xyz.shape[0], 1)
        angle = math.degrees(math.acos(float(np.clip(n @ up_cam, -1, 1))))
        above = float(np.mean(cam_centers @ n + d > 0)) if cam_centers.shape[0] else 1.0
        cands.append({"t": t, "n": n, "d": d, "frac": frac, "angle": angle, "above": above, "n_inl": int(inl.size)})
        remaining = np.delete(remaining, inl)
        if frac < min_frac:
            break
    if debug is not None:
        debug.extend([{k: (round(v, 3) if isinstance(v, float) else v) for k, v in c.items() if k not in ("n",)} for c in cands])
    ok = [c for c in cands if c["frac"] >= min_frac and c["above"] >= 0.6 and c["angle"] <= max_angle_deg]
    chosen = max(ok, key=lambda c: c["frac"]) if ok else None
    if chosen is None:
        relaxed = [c for c in cands if c["frac"] >= min_frac and c["above"] >= 0.6 and c["angle"] <= relaxed_angle_deg]
        if relaxed:
            chosen = min(relaxed, key=lambda c: c["angle"])
            warnings.append(f"floor: using a plane {chosen['angle']:.0f} deg from camera-up (relaxed criterion)")
    if chosen is not None:
        n, d = chosen["n"], chosen["d"]
        # refine with all points near the plane (not only on the remaining subset)
        h = xyz @ n + d
        near = np.abs(h) < dist_thr
        if near.sum() >= 50:
            pts = xyz[near]
            c = pts.mean(0)
            _, _, vt = np.linalg.svd(pts - c, full_matrices=False)
            n2 = _unit(vt[-1])
            if n2 @ n < 0:
                n2 = -n2
            n, d = n2, -float(n2 @ c)
        return Floor(n, float(d), int(near.sum() if near.sum() >= 50 else chosen["n_inl"]), "ransac"), warnings
    # fallback: plane perpendicular to camera-up through the 2nd percentile height
    h = xyz @ up_cam
    d = -float(np.percentile(h, 2.0))
    warnings.append("floor: RANSAC found no floor-like plane; using camera-up fallback plane")
    return Floor(_unit(up_cam), d, 0, "fallback-camera-up"), warnings


def remove_walls(xyz: np.ndarray, floor: Floor, focus: np.ndarray, dist_thr: float,
                 min_frac: float = 0.3, min_dist_to_focus: float = 0.5, max_tries: int = 2) -> tuple[np.ndarray, list]:
    """Remove big vertical planes far from the focus point (walls). Returns a keep-mask and notes."""
    keep = np.ones(xyz.shape[0], dtype=bool)
    notes = []
    for _ in range(max_tries):
        idx = np.flatnonzero(keep)
        if idx.size < 500:
            break
        model, inl = _plane_fit_ransac(xyz[idx], dist_thr * 1.5, iters=800)
        n = _unit(model[:3])
        vertical = abs(n @ floor.normal) < math.cos(math.radians(70))  # normal nearly perpendicular to up
        frac = inl.size / idx.size
        dist_focus = abs(focus @ n + model[3])
        if vertical and frac >= min_frac and dist_focus >= min_dist_to_focus:
            keep[idx[inl]] = False
            notes.append(f"removed vertical plane: {inl.size} pts, {dist_focus:.2f} m from focus")
        else:
            break
    return keep, notes


def pick_object(xyz: np.ndarray, focus: np.ndarray, floor: Floor, eps: float, min_points: int = 15,
                min_rel_size: float = 0.04) -> tuple[np.ndarray, dict]:
    """DBSCAN; choose cluster nearest the focus point (ties -> larger). Merge fragments inside its footprint."""
    pcd = o3d.geometry.PointCloud(o3d.utility.Vector3dVector(xyz.astype(np.float64)))
    labels = np.asarray(pcd.cluster_dbscan(eps=eps, min_points=min_points, print_progress=False))
    stats = {"n_clusters": int(labels.max() + 1) if labels.size else 0}
    if labels.size == 0 or labels.max() < 0:
        return np.arange(xyz.shape[0]), {**stats, "note": "no clusters; using all points"}
    sizes = np.bincount(labels[labels >= 0])
    biggest = sizes.max()
    cands = [l for l in range(sizes.size) if sizes[l] >= max(min_points, min_rel_size * biggest)]
    # gravity frame coordinates for footprints
    R = gravity_rotation(floor.normal)
    g = xyz @ R                     # columns: x, y (horizontal), z (up-ish)
    gf = focus @ R
    best, best_score = None, np.inf
    for l in cands:
        pts = g[labels == l]
        cen = pts.mean(0)
        # distance of focus to the cluster (horizontal distance to centroid, plus a bit of vertical)
        dxy = np.linalg.norm(cen[:2] - gf[:2])
        # nearest point distance (robust for elongated objects)
        dn = np.min(np.linalg.norm(pts - gf, axis=1))
        score = 0.5 * dxy + 0.5 * dn - 0.02 * math.log(sizes[l])
        if score < best_score:
            best, best_score = l, score
    main = labels == best
    # merge fragments whose centroid lies inside the main footprint (expanded by 5 cm)
    mn = g[main, :2].min(0) - 0.05
    mx = g[main, :2].max(0) + 0.05
    merged = [best]
    for l in range(sizes.size):
        if l == best or sizes[l] < min_points:
            continue
        cen = g[labels == l].mean(0)
        if np.all(cen[:2] >= mn) and np.all(cen[:2] <= mx):
            main |= labels == l
            merged.append(l)
    stats.update({"chosen": int(best), "chosen_size": int(sizes[best]), "biggest_size": int(biggest),
                  "merged": merged[1:], "n_candidates": len(cands)})
    return np.flatnonzero(main), stats


def gravity_rotation(up: np.ndarray, ref_x: np.ndarray | None = None) -> np.ndarray:
    """Rotation R (3x3) with columns [x, y, up]: world -> gravity frame is p @ R."""
    z = _unit(up)
    if ref_x is None or abs(_unit(ref_x) @ z) > 0.95:
        ref_x = np.array([1.0, 0, 0]) if abs(z[0]) < 0.9 else np.array([0, 1.0, 0])
    x = _unit(ref_x - (ref_x @ z) * z)
    y = np.cross(z, x)
    return np.stack([x, y, z], axis=1)


def fit_box(xyz_obj: np.ndarray, floor: Floor, lo_pct: float = 1.0, hi_pct: float = 99.0,
            ref_x: np.ndarray | None = None) -> Box:
    """Gravity-aligned oriented box: minAreaRect footprint (percentile-trimmed), height = hi_pct of z above floor."""
    if xyz_obj.shape[0] == 0:
        raise ValueError("no object points to fit a box")
    R = gravity_rotation(floor.normal, ref_x)
    # local floor height under the object (quadratic floor): shift the plane there
    local = float(np.median(floor.quad_correction(xyz_obj))) if floor.quad is not None else 0.0
    p0 = -(floor.offset - local) * floor.normal
    g = (xyz_obj - p0) @ R
    g[:, 2] = floor.height(xyz_obj)          # height above the curved floor
    xy = g[:, :2].astype(np.float32)
    # trim 2D outliers before minAreaRect (hull-based and sensitive)
    cen = np.median(xy, axis=0)
    r = np.linalg.norm(xy - cen, axis=1)
    keep = r <= np.percentile(r, 99.0) * 1.02
    (cx, cy), (rw, rh), ang = cv2.minAreaRect(xy[keep])
    ang_r = math.radians(ang)
    u = np.array([math.cos(ang_r), math.sin(ang_r)])
    v = np.array([-math.sin(ang_r), math.cos(ang_r)])
    pu = xy @ u
    pv = xy @ v
    u_lo, u_hi = np.percentile(pu, [lo_pct, hi_pct])
    v_lo, v_hi = np.percentile(pv, [lo_pct, hi_pct])
    w_u, w_v = float(u_hi - u_lo), float(v_hi - v_lo)
    h = float(np.percentile(g[:, 2], hi_pct))
    h = max(h, 0.0)
    # width = longer side
    if w_v > w_u:
        u, v = v, u
        u_lo, u_hi, v_lo, v_hi = v_lo, v_hi, u_lo, u_hi
        w_u, w_v = w_v, w_u
    cu, cv = 0.5 * (u_lo + u_hi), 0.5 * (v_lo + v_hi)
    center_g = np.array([cu * u[0] + cv * v[0], cu * u[1] + cv * v[1], 0.5 * h])
    # axes in gravity frame -> world
    ax_u = np.array([u[0], u[1], 0.0])
    ax_v = np.array([v[0], v[1], 0.0])
    ax_z = np.array([0.0, 0.0, 1.0])
    Rbox_g = np.stack([ax_u, ax_v, ax_z], axis=1)
    Rbox_w = R @ Rbox_g
    center_w = R @ center_g + p0
    size = np.array([w_u, w_v, h])
    corners = []
    for sz in (-1, 1):
        for sv in (-1, 1):
            for su in (-1, 1):
                c = center_w + Rbox_w @ (0.5 * size * np.array([su, sv, sz]))
                corners.append(c)
    yaw = math.degrees(math.atan2(u[1], u[0]))
    return Box(center_w, size, Rbox_w, np.array(corners), yaw)


def density_trim(xyz_obj: np.ndarray, floor: Floor, cell: float, min_count: int, ref_x=None) -> np.ndarray:
    """Keep points lying in occupied footprint cells (>= min_count points) of a 2D grid in the gravity
    frame, restricted to the connected component that contains the densest cell.  Removes low-density
    haze attached to the object which otherwise stretches the box."""
    R = gravity_rotation(floor.normal, ref_x)
    g = xyz_obj @ R
    xy = g[:, :2]
    mn = xy.min(0)
    ij = np.floor((xy - mn) / cell).astype(np.int64)
    shape = ij.max(0) + 1
    grid = np.zeros(shape, dtype=np.int32)
    np.add.at(grid, (ij[:, 0], ij[:, 1]), 1)
    occ = (grid >= min_count).astype(np.uint8)
    if occ.sum() == 0:
        return np.ones(xyz_obj.shape[0], bool)
    n_lab, labels = cv2.connectedComponents(occ, connectivity=8)
    seed = np.unravel_index(np.argmax(grid * occ), grid.shape)
    comp = labels[seed]
    # also merge components whose total count is >= 30% of the main one and that are within 2 cells
    main = labels == comp
    main_d = cv2.dilate(main.astype(np.uint8), np.ones((5, 5), np.uint8)) > 0
    main_cnt = grid[main].sum()
    for l in range(1, n_lab):
        if l == comp:
            continue
        m = labels == l
        if grid[m].sum() >= 0.3 * main_cnt and np.any(m & main_d):
            main |= m
    keep_cells = main
    return keep_cells[ij[:, 0], ij[:, 1]]


DEFAULT_PARAMS = {
    "dbscan_eps": 0.045,        # m
    "dbscan_min_points": 15,
    "radial_crop": 1.6,         # m, horizontal radius around the focus kept before clustering (None = off)
    "focus_band": True,         # cut points far behind/in front of the object along the viewing axis
    "focus_band_min_margin": 0.15,
    "focus_band_rel_margin": 0.3,
    "density_cell": 0.03,       # m
    "density_min_count": 3,     # points per cell (on the ~1.5 cm voxel work cloud)
    "trim_pct": (1.0, 99.0),
    "floor_dist": 0.02,
    "floor_clear": 0.06,        # m above the floor surface below which points are discarded (also adaptive)
    "floor_quad": True,         # quadratic refinement of the floor surface (DA3 floors are slightly curved)
    "floor_quad_band": 0.12,
}
MIN_FIT_POINTS = 50


# ----------------------------------------------------------------------------- main entry
def fit_scene(work: Cloud, cam_centers: np.ndarray, cam_axes: np.ndarray, cam_ups: np.ndarray,
              scale_known: bool, remove_walls_flag: bool = True, params: dict | None = None) -> FitResult:
    """work: downsampled cloud in metres (if scale_known) or arbitrary units."""
    P = dict(DEFAULT_PARAMS)
    if params:
        P.update(params)
    warnings = []
    xyz = work.xyz.astype(np.float64)
    if xyz.shape[0] < MIN_FIT_POINTS:
        raise ValueError(f"only {xyz.shape[0]} usable 3D points - not enough to find the floor and fit a box")
    # unit for thresholds: metres if scale known, else relative to scene size
    if scale_known:
        unit = 1.0
    else:
        ext = np.percentile(xyz, 95, axis=0) - np.percentile(xyz, 5, axis=0)
        unit = max(float(np.linalg.norm(ext)) / 3.0, 1e-6)   # pretend the scene diagonal is ~3 m
        warnings.append("scale unknown: thresholds derived from scene extent")
    up_cam = _unit(cam_ups.mean(0))
    med_depth = float(np.median(np.linalg.norm(xyz - cam_centers.mean(0), axis=1)))
    focus, focus_method = ray_convergence(cam_centers, cam_axes, med_depth)

    floor_dbg = []
    floor, w = find_floor(xyz, up_cam, cam_centers, dist_thr=P["floor_dist"] * unit, debug=floor_dbg)
    warnings += w
    quad_info = {}
    if P.get("floor_quad") and floor.method.startswith("ransac"):
        floor, quad_info = refine_floor_quadratic(floor, xyz, band=P["floor_quad_band"] * unit)
    h = floor.height(xyz)
    clear = P["floor_clear"] * unit
    if quad_info.get("applied"):
        # adaptive: the floor's residual roughness decides how much to clear (3.5 sigma, at least floor_clear)
        clear = max(clear, 3.5 * quad_info["resid_std_cm"] / 100.0 * unit)
    quad_info["clear_cm"] = round(clear * 100, 1)
    keep = h > clear
    notes = []
    if remove_walls_flag:
        wk, notes = remove_walls(xyz[keep], floor, focus, dist_thr=P["floor_dist"] * unit)
        idx_keep = np.flatnonzero(keep)
        keep[idx_keep[~wk]] = False
    # radial crop around the focus (horizontal distance in the gravity frame)
    n_crop = 0
    n_band = 0
    band_info = {}
    Rg = gravity_rotation(floor.normal)
    g = xyz @ Rg
    gf = focus @ Rg
    radial = np.linalg.norm(g[:, :2] - gf[:2], axis=1)
    if P.get("radial_crop"):
        far = radial > P["radial_crop"] * unit
        n_crop = int((keep & far).sum())
        keep &= ~far
    # focus band: the object's extent along the mean viewing axis, measured on the points that are
    # horizontally close to the focus (object-dominated); walls behind / clutter in front are outside.
    if P.get("focus_band"):
        dbar = _unit(cam_axes.mean(0)) @ Rg
        dbar_h = _unit(np.array([dbar[0], dbar[1], 0.0]))
        along = (g - gf) @ dbar_h
        cam_focus_dist = float(np.linalg.norm(cam_centers.mean(0) - focus))
        r_inner = max(0.3 * unit, 0.3 * cam_focus_dist)
        inner = keep & (radial < r_inner)
        if inner.sum() >= 200:
            lo, hi = np.percentile(along[inner], [2, 98])
            margin = max(P["focus_band_min_margin"] * unit, P["focus_band_rel_margin"] * (hi - lo))
            band = (along >= lo - margin) & (along <= hi + margin)
            n_band = int((keep & ~band).sum())
            keep &= band
            band_info = {"inner_r": round(r_inner, 3), "along_lo": round(float(lo), 3), "along_hi": round(float(hi), 3),
                         "margin": round(float(margin), 3), "removed": n_band}
    idx_nf = np.flatnonzero(keep)
    if idx_nf.size < 50:
        warnings.append("almost nothing above the floor; using all points")
        idx_nf = np.arange(xyz.shape[0])
    obj_local, cstats = pick_object(xyz[idx_nf], focus, floor, eps=P["dbscan_eps"] * unit,
                                    min_points=P["dbscan_min_points"])
    obj_idx = idx_nf[obj_local]
    # statistical outlier removal on the object
    if obj_idx.size > 100:
        pcd = o3d.geometry.PointCloud(o3d.utility.Vector3dVector(xyz[obj_idx]))
        _, ind = pcd.remove_statistical_outlier(nb_neighbors=16, std_ratio=2.0)
        obj_idx = obj_idx[np.asarray(ind)]
    ref_x = cam_axes.mean(0)
    n_before_trim = int(obj_idx.size)
    if P.get("density_cell") and obj_idx.size > 200:
        km = density_trim(xyz[obj_idx], floor, P["density_cell"] * unit, P["density_min_count"], ref_x)
        if km.sum() >= 100:
            obj_idx = obj_idx[km]
    lo, hi = P["trim_pct"]
    box = fit_box(xyz[obj_idx], floor, lo_pct=lo, hi_pct=hi, ref_x=ref_x)
    stats = {"focus_method": focus_method, "floor_inliers": floor.n_inliers, "floor_method": floor.method,
             "floor_candidates": floor_dbg, "floor_quad": quad_info,
             "n_work_points": int(xyz.shape[0]), "n_above_floor": int(idx_nf.size), "n_radial_cropped": n_crop,
             "focus_band": band_info,
             "n_object_before_trim": n_before_trim, "n_object": int(obj_idx.size),
             "wall_notes": notes, "cluster": cstats,
             "floor_tilt_vs_camera_up_deg": float(math.degrees(math.acos(np.clip(floor.normal @ up_cam, -1, 1))))}
    if obj_idx.size < 200:
        warnings.append(f"object cluster is small ({obj_idx.size} pts) - low confidence")
    return FitResult(floor, box, obj_idx, focus, up_cam, warnings, stats)

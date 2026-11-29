"""Depth maps + cameras -> coloured world point cloud (filtered, downsampled)."""

from __future__ import annotations

from dataclasses import dataclass

import cv2
import numpy as np
import open3d as o3d


@dataclass
class Cloud:
    xyz: np.ndarray      # (M,3) float32 world coords (metres if scaled)
    rgb: np.ndarray      # (M,3) uint8
    frame: np.ndarray    # (M,) int16 source frame index


def conf_threshold(conf: np.ndarray, percentile: float) -> float:
    sample = conf.reshape(-1)
    if sample.size > 2_000_000:
        sample = sample[:: sample.size // 2_000_000 + 1]
    return float(np.percentile(sample, percentile))


def edge_mask(depth: np.ndarray, rel_thresh: float = 0.05, dilate: int = 1) -> np.ndarray:
    """True where depth changes too fast (flying pixels at silhouettes)."""
    d = depth.astype(np.float32)
    gx = cv2.Sobel(d, cv2.CV_32F, 1, 0, ksize=3) / 8.0
    gy = cv2.Sobel(d, cv2.CV_32F, 0, 1, ksize=3) / 8.0
    rel = np.maximum(np.abs(gx), np.abs(gy)) / np.maximum(d, 1e-6)
    m = (rel > rel_thresh).astype(np.uint8)
    if dilate > 0:
        m = cv2.dilate(m, np.ones((3, 3), np.uint8), iterations=dilate)
    return m.astype(bool)


def unproject(depth: np.ndarray, conf: np.ndarray, w2c: np.ndarray, K: np.ndarray,
              images: np.ndarray, scale: float = 1.0, conf_percentile: float = 30.0,
              edge_rel_thresh: float = 0.05, max_depth_rel: float = 4.0, stride: int = 1,
              edge_dilate: int = 1) -> Cloud:
    """Unproject all frames into the world frame.

    scale multiplies the (scale-free) scene to metres: X_w_metric = scale * X_w.
    max_depth_rel drops points farther than max_depth_rel * median depth (background).
    """
    N, H, W = depth.shape
    thr = conf_threshold(conf, conf_percentile)
    med_depth = float(np.median(depth))
    us, vs = np.meshgrid(np.arange(W, dtype=np.float32), np.arange(H, dtype=np.float32))
    pix = np.stack([us, vs, np.ones_like(us)], axis=-1).reshape(-1, 3)
    pts, cols, fidx = [], [], []
    for i in range(N):
        d = depth[i]
        valid = np.isfinite(d) & (d > 1e-4) & (conf[i] >= thr) & (d < max_depth_rel * med_depth)
        valid &= ~edge_mask(d, edge_rel_thresh, edge_dilate)
        if stride > 1:
            sm = np.zeros_like(valid)
            sm[::stride, ::stride] = True
            valid &= sm
        vidx = np.flatnonzero(valid.reshape(-1))
        if vidx.size == 0:
            continue
        Kinv = np.linalg.inv(K[i].astype(np.float64))
        c2w = np.linalg.inv(w2c[i].astype(np.float64))
        rays = (Kinv @ pix[vidx].T)                      # (3,M)
        Xc = rays * d.reshape(-1)[vidx][None, :]
        Xw = (c2w[:3, :3] @ Xc + c2w[:3, 3:4]).T * scale  # (M,3)
        pts.append(Xw.astype(np.float32))
        cols.append(images[i].reshape(-1, 3)[vidx])
        fidx.append(np.full(vidx.size, i, dtype=np.int16))
    if not pts:
        return Cloud(np.zeros((0, 3), np.float32), np.zeros((0, 3), np.uint8), np.zeros((0,), np.int16))
    return Cloud(np.concatenate(pts), np.concatenate(cols), np.concatenate(fidx))


def voxel_downsample(cloud: Cloud, voxel: float, max_points: int | None = None) -> Cloud:
    """Voxel-grid downsample (open3d); if max_points is set, grow the voxel until under the limit."""
    if cloud.xyz.shape[0] == 0:
        return cloud
    pcd = o3d.geometry.PointCloud()
    pcd.points = o3d.utility.Vector3dVector(cloud.xyz.astype(np.float64))
    pcd.colors = o3d.utility.Vector3dVector(cloud.rgb.astype(np.float64) / 255.0)
    v = voxel
    for _ in range(8):
        ds, _, idx_lists = pcd.voxel_down_sample_and_trace(v, pcd.get_min_bound(), pcd.get_max_bound(), False)
        n = np.asarray(ds.points).shape[0]
        if max_points is None or n <= max_points:
            break
        v *= 1.3
    xyz = np.asarray(ds.points, dtype=np.float32)
    rgb = (np.asarray(ds.colors) * 255.0).round().clip(0, 255).astype(np.uint8)
    # frame index: take the first source point of each voxel
    first = np.array([lst[0] for lst in idx_lists], dtype=np.int64) if len(idx_lists) else np.zeros(0, np.int64)
    frame = cloud.frame[first] if first.size else np.zeros((0,), np.int16)
    return Cloud(xyz, rgb, frame)


def remove_outliers(cloud: Cloud, nb_neighbors: int = 16, std_ratio: float = 2.5) -> Cloud:
    if cloud.xyz.shape[0] < nb_neighbors * 2:
        return cloud
    pcd = o3d.geometry.PointCloud(o3d.utility.Vector3dVector(cloud.xyz.astype(np.float64)))
    _, ind = pcd.remove_statistical_outlier(nb_neighbors=nb_neighbors, std_ratio=std_ratio)
    ind = np.asarray(ind)
    return Cloud(cloud.xyz[ind], cloud.rgb[ind], cloud.frame[ind])


def subset(cloud: Cloud, mask_or_idx) -> Cloud:
    return Cloud(cloud.xyz[mask_or_idx], cloud.rgb[mask_or_idx], cloud.frame[mask_or_idx])


def mv_consistency(cloud: Cloud, depth: np.ndarray, w2c: np.ndarray, K: np.ndarray, scale: float,
                   rel_thr: float = 0.08, min_support: int = 2) -> tuple[np.ndarray, dict]:
    """Multi-view geometric consistency (MVS-fusion style).

    For every point (already in metres: world * scale), project into every *other* frame j and compare the
    point's depth in camera j with frame j's predicted depth at that pixel.  A point is 'supported' by j if
    |z - d_j| < rel_thr * d_j.  Points need >= min_support supporting frames (or all the frames that see
    them, when fewer).  Removes the depth 'haze' that textureless walls produce (each frame puts the wall at
    a different depth) while keeping surfaces that the frames agree on.
    Returns (keep_mask, stats).
    """
    M = cloud.xyz.shape[0]
    if M == 0:
        return np.ones(0, bool), {}
    N, H, W = depth.shape
    Xw = (cloud.xyz.astype(np.float64) / scale)        # back to model units
    support = np.zeros(M, np.int16)
    seen = np.zeros(M, np.int16)
    frame = cloud.frame.astype(np.int64)
    for j in range(N):
        R = w2c[j][:3, :3].astype(np.float64)
        t = w2c[j][:3, 3].astype(np.float64)
        P = Xw @ R.T + t
        z = P[:, 2]
        valid = z > 1e-6
        u = np.full(M, -1.0)
        v = np.full(M, -1.0)
        u[valid] = K[j][0, 0] * P[valid, 0] / z[valid] + K[j][0, 2]
        v[valid] = K[j][1, 1] * P[valid, 1] / z[valid] + K[j][1, 2]
        inside = valid & (u >= 0) & (u <= W - 1) & (v >= 0) & (v <= H - 1) & (frame != j)
        ui = np.clip(np.rint(u[inside]).astype(np.int64), 0, W - 1)
        vi = np.clip(np.rint(v[inside]).astype(np.int64), 0, H - 1)
        dj = depth[j][vi, ui]
        cons = np.abs(z[inside] - dj) < rel_thr * dj
        idx = np.flatnonzero(inside)
        seen[idx] += 1
        support[idx[cons]] += 1
    need = np.minimum(min_support, np.maximum(seen, 1))
    keep = support >= need
    stats = {"n_in": int(M), "n_keep": int(keep.sum()), "mean_support": float(support.mean()),
             "mean_seen": float(seen.mean())}
    return keep, stats


def camera_centers_axes(w2c: np.ndarray, scale: float = 1.0):
    """Returns camera centres (N,3), optical axes (N,3) and camera 'up' (N,3) = -y axis, all in world."""
    c2w = np.linalg.inv(w2c.astype(np.float64))
    centers = c2w[:, :3, 3] * scale
    z_axes = c2w[:, :3, 2]
    y_axes = c2w[:, :3, 1]
    return centers, z_axes / np.linalg.norm(z_axes, axis=1, keepdims=True), -y_axes

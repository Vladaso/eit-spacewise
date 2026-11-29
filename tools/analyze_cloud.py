#!/usr/bin/env python3
"""Offline cross-check of a FurniScan point cloud (PLY exported by the app).

Re-runs the same oriented-bounding-box fit as the app (2-D convex hull + rotating calipers on the floor
projection, 1st/99th-percentile extents) in pure Python and prints W x D x H, so the numbers in the
technical report can be reproduced on a PC. Optionally draws a top view with matplotlib.

    python tools/analyze_cloud.py validation/pulled/20261027-153012.ply [--floor -1.23] [--plot out.png]
"""
import argparse
import math
import sys


def read_ply(path):
    pts, header, n = [], {}, None
    with open(path, "r", encoding="utf8") as f:
        for line in f:
            line = line.strip()
            if line == "end_header":
                break
            if line.startswith("element vertex"):
                n = int(line.split()[-1])
            if line.startswith("comment floorY"):
                toks = line.split()[1:]
                header = {toks[i]: float(toks[i + 1]) for i in range(0, len(toks), 2)}
        for line in f:
            parts = line.split()
            if len(parts) >= 3:
                pts.append((float(parts[0]), float(parts[1]), float(parts[2])))
    if n is not None and n != len(pts):
        print(f"warning: header says {n} vertices, read {len(pts)}", file=sys.stderr)
    return pts, header


def percentile(values, p):
    s = sorted(values)
    pos = p * (len(s) - 1)
    lo = int(pos)
    hi = min(lo + 1, len(s) - 1)
    t = pos - lo
    return s[lo] * (1 - t) + s[hi] * t


def convex_hull(points):
    pts = sorted(set(points))
    if len(pts) < 3:
        return pts

    def cross(o, a, b):
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])

    lower = []
    for p in pts:
        while len(lower) >= 2 and cross(lower[-2], lower[-1], p) <= 0:
            lower.pop()
        lower.append(p)
    upper = []
    for p in reversed(pts):
        while len(upper) >= 2 and cross(upper[-2], upper[-1], p) <= 0:
            upper.pop()
        upper.append(p)
    return lower[:-1] + upper[:-1]


def fit_box(pts, floor_y, low=0.01, high=0.99):
    xz = [(x, z) for x, _, z in pts]
    # Hull from the "core" points only (0.5-99.5 % on both axes), as in the app, so stray points cannot rotate the box.
    xs_all, zs_all = [p[0] for p in xz], [p[1] for p in xz]
    x_lo, x_hi = percentile(xs_all, 0.005), percentile(xs_all, 0.995)
    z_lo, z_hi = percentile(zs_all, 0.005), percentile(zs_all, 0.995)
    hull = convex_hull([p for p in xz if x_lo <= p[0] <= x_hi and z_lo <= p[1] <= z_hi])
    if len(hull) < 3:
        hull = convex_hull(xz)
    best_theta, best_area = 0.0, float("inf")
    for i in range(len(hull)):
        (ax, az), (bx, bz) = hull[i], hull[(i + 1) % len(hull)]
        theta = math.atan2(bz - az, bx - ax)
        c, s = math.cos(theta), math.sin(theta)
        us = [x * c + z * s for x, z in hull]
        vs = [-x * s + z * c for x, z in hull]
        area = (max(us) - min(us)) * (max(vs) - min(vs))
        if area < best_area:
            best_area, best_theta = area, theta
    c, s = math.cos(best_theta), math.sin(best_theta)
    us = [x * c + z * s for x, z in xz]
    vs = [-x * s + z * c for x, z in xz]
    u_lo, u_hi = percentile(us, low), percentile(us, high)
    v_lo, v_hi = percentile(vs, low), percentile(vs, high)
    top = percentile([y for _, y, _ in pts], high)
    width, depth = u_hi - u_lo, v_hi - v_lo
    yaw = best_theta
    if depth > width:
        width, depth, yaw = depth, width, yaw + math.pi / 2
    yaw %= math.pi
    um, vm = (u_lo + u_hi) / 2, (v_lo + v_hi) / 2
    return {
        "width": width, "depth": depth, "height": top - floor_y, "yaw": yaw,
        "centerX": um * c - vm * s, "centerZ": um * s + vm * c, "floorY": floor_y, "hull": hull,
        "frame": (c, s, u_lo, u_hi, v_lo, v_hi),
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("ply")
    ap.add_argument("--floor", type=float, help="override floor height (metres, world Y)")
    ap.add_argument("--plot", help="write a top-view PNG (needs matplotlib)")
    args = ap.parse_args()

    pts, header = read_ply(args.ply)
    if not pts:
        sys.exit("no points in file")
    floor_y = args.floor if args.floor is not None else header.get("floorY", percentile([p[1] for p in pts], 0.02))
    box = fit_box(pts, floor_y)

    print(f"points: {len(pts)}   floorY: {floor_y:.3f} m")
    print(f"W x D x H = {box['width']*100:.1f} x {box['depth']*100:.1f} x {box['height']*100:.1f} cm   yaw {math.degrees(box['yaw']):.1f} deg")
    if header:
        print(f"app said:   {header['width']*100:.1f} x {header['depth']*100:.1f} x {header['height']*100:.1f} cm   yaw {math.degrees(header['yaw']):.1f} deg")

    if args.plot:
        try:
            import matplotlib
            matplotlib.use("Agg")
            import matplotlib.pyplot as plt
        except ImportError:
            sys.exit("matplotlib not installed: pip install matplotlib")
        c, s, u_lo, u_hi, v_lo, v_hi = box["frame"]
        corners = [(u_lo, v_lo), (u_hi, v_lo), (u_hi, v_hi), (u_lo, v_hi), (u_lo, v_lo)]
        cx = [u * c - v * s for u, v in corners]
        cz = [u * s + v * c for u, v in corners]
        fig, ax = plt.subplots(figsize=(6, 6))
        ax.scatter([p[0] for p in pts], [p[2] for p in pts], s=1, c=[p[1] for p in pts], cmap="viridis")
        hx = [h[0] for h in box["hull"]] + [box["hull"][0][0]]
        hz = [h[1] for h in box["hull"]] + [box["hull"][0][1]]
        ax.plot(hx, hz, "-", color="gray", lw=0.8, label="convex hull")
        ax.plot(cx, cz, "r-", lw=2, label=f"box {box['width']*100:.0f} x {box['depth']*100:.0f} cm")
        ax.set_aspect("equal")
        ax.set_xlabel("x [m]")
        ax.set_ylabel("z [m]")
        ax.legend()
        ax.set_title(f"top view, H = {box['height']*100:.0f} cm, {len(pts)} points")
        fig.savefig(args.plot, dpi=150, bbox_inches="tight")
        print(f"plot written to {args.plot}")


if __name__ == "__main__":
    main()

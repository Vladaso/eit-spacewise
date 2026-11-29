package dk.sdu.eit.furnituremeasure.measure

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * A box standing on the floor: centre on the floor projection, yaw of its width axis (radians, about +Y,
 * measured from +X towards +Z), width ≥ depth, height above floorY. Metres, ARCore world frame.
 */
data class BoxFit(
    val centerX: Float,
    val centerZ: Float,
    val yaw: Float,
    val width: Float,
    val depth: Float,
    val height: Float,
    val floorY: Float,
) {
    /** 8 corners as interleaved x,y,z: bottom ring (4, counter-clockwise seen from above) then top ring. */
    fun corners(): FloatArray {
        val c = cos(yaw); val s = sin(yaw)
        val hw = width / 2; val hd = depth / 2
        val local = arrayOf(floatArrayOf(-hw, -hd), floatArrayOf(hw, -hd), floatArrayOf(hw, hd), floatArrayOf(-hw, hd))
        val out = FloatArray(24)
        for (level in 0..1) for (i in 0..3) {
            val (u, v) = local[i]
            val o = (level * 4 + i) * 3
            out[o] = centerX + u * c - v * s
            out[o + 1] = floorY + level * height
            out[o + 2] = centerZ + u * s + v * c
        }
        return out
    }
}

/**
 * Fits the minimum-area rectangle around the floor projection of the object (2-D convex hull + rotating
 * calipers), then measures the extents robustly with percentiles. See docs/architecture.md §4.4.
 *
 * Why not 3-D PCA: furniture stands upright, so only the yaw is unknown; PCA would tilt with noise and does not
 * give the tight rectangle that a tape measure gives.
 */
object OrientedBox {
    const val LOW_PCT = 0.01f
    const val HIGH_PCT = 0.99f

    fun fit(points: FloatArray, floorY: Float, lowPct: Float = LOW_PCT, highPct: Float = HIGH_PCT): BoxFit? {
        val n = Stats.pointCount(points)
        if (n < 3) return null
        val xs = Stats.axis(points, 0)
        val ys = Stats.axis(points, 1)
        val zs = Stats.axis(points, 2)

        // The hull is very sensitive to isolated outliers (one stray point can rotate the best rectangle),
        // so it is built from the "core" points only: those inside the 0.5–99.5 % range on both axes.
        // With few points the trim can drop every extreme point (or leave a line); then use all points.
        val core = coreIndices(xs, zs)
        val hull = convexHull(xs, zs, core).takeIf { it.size >= 3 } ?: convexHull(xs, zs)
        var bestYaw = 0f
        var bestArea = Float.MAX_VALUE
        if (hull.size >= 2) {
            // Minimum-area rectangle theorem: one side is collinear with a hull edge, so only hull-edge
            // directions need to be tried (rotating calipers).
            for (e in hull.indices) {
                val a = hull[e]; val b = hull[(e + 1) % hull.size]
                val theta = atan2(zs[b] - zs[a], xs[b] - xs[a])
                val c = cos(theta); val s = sin(theta)
                var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE
                var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
                for (i in hull) {
                    val u = xs[i] * c + zs[i] * s
                    val v = -xs[i] * s + zs[i] * c
                    if (u < minU) minU = u; if (u > maxU) maxU = u
                    if (v < minV) minV = v; if (v > maxV) maxV = v
                }
                val area = (maxU - minU) * (maxV - minV)
                if (area < bestArea) { bestArea = area; bestYaw = theta }
            }
        }

        // Robust extents along the chosen axes using all object points, not only the hull.
        val c = cos(bestYaw); val s = sin(bestYaw)
        val us = FloatArray(n); val vs = FloatArray(n)
        for (i in 0 until n) {
            us[i] = xs[i] * c + zs[i] * s
            vs[i] = -xs[i] * s + zs[i] * c
        }
        val uLo = Stats.percentile(us, lowPct); val uHi = Stats.percentile(us, highPct)
        val vLo = Stats.percentile(vs, lowPct); val vHi = Stats.percentile(vs, highPct)
        val top = Stats.percentile(ys, highPct)
        val uMid = (uLo + uHi) / 2; val vMid = (vLo + vHi) / 2
        val centerX = uMid * c - vMid * s
        val centerZ = uMid * s + vMid * c

        var width = uHi - uLo
        var depth = vHi - vLo
        var yaw = bestYaw
        if (depth > width) { val t = width; width = depth; depth = t; yaw += (PI / 2).toFloat() }
        yaw = normalizeYaw(yaw)
        return BoxFit(centerX, centerZ, yaw, width, depth, top - floorY, floorY)
    }

    private fun coreIndices(xs: FloatArray, zs: FloatArray, trim: Float = 0.005f): IntArray {
        val xLo = Stats.percentile(xs, trim); val xHi = Stats.percentile(xs, 1 - trim)
        val zLo = Stats.percentile(zs, trim); val zHi = Stats.percentile(zs, 1 - trim)
        return xs.indices.filter { xs[it] in xLo..xHi && zs[it] in zLo..zHi }.toIntArray()
    }

    /** Andrew's monotone chain over [candidates] (default: all points). Returns indices of hull vertices in counter-clockwise order (x right, z up). */
    fun convexHull(xs: FloatArray, zs: FloatArray, candidates: IntArray = IntArray(xs.size) { it }): IntArray {
        val n = candidates.size
        if (n < 3) return candidates.copyOf()
        val idx = candidates.sortedWith(compareBy({ xs[it] }, { zs[it] }))
        val hull = IntArray(2 * n)
        var k = 0
        for (i in idx) {
            while (k >= 2 && cross(xs, zs, hull[k - 2], hull[k - 1], i) <= 0) k--
            hull[k++] = i
        }
        val lowerSize = k + 1
        for (j in idx.size - 2 downTo 0) {
            val i = idx[j]
            while (k >= lowerSize && cross(xs, zs, hull[k - 2], hull[k - 1], i) <= 0) k--
            hull[k++] = i
        }
        return hull.copyOf(k - 1)
    }

    private fun cross(xs: FloatArray, zs: FloatArray, o: Int, a: Int, b: Int): Float =
        (xs[a] - xs[o]) * (zs[b] - zs[o]) - (zs[a] - zs[o]) * (xs[b] - xs[o])

    /** Maps the yaw into [0, π): a box looks the same after a half turn. */
    private fun normalizeYaw(yaw: Float): Float {
        var y = yaw
        val pi = PI.toFloat()
        while (y < 0) y += pi
        while (y >= pi) y -= pi
        return y
    }
}

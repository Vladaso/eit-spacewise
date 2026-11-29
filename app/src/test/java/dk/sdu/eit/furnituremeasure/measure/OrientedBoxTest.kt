package dk.sdu.eit.furnituremeasure.measure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class OrientedBoxTest {

    /** Points on the 4 side faces and the top of a box, rotated by [yawDeg] about Y, with gaussian-ish noise. */
    private fun boxCloud(w: Float, d: Float, h: Float, yawDeg: Float, cx: Float, cz: Float, floorY: Float, noise: Float, seed: Int = 1): FloatArray {
        val rnd = Random(seed)
        val yaw = Math.toRadians(yawDeg.toDouble()).toFloat()
        val c = cos(yaw); val s = sin(yaw)
        val out = ArrayList<Float>()
        fun add(u: Float, v: Float, y: Float) {
            val n = { (rnd.nextFloat() - 0.5f) * 2 * noise }
            out.add(cx + u * c - v * s + n()); out.add(y + n()); out.add(cz + u * s + v * c + n())
        }
        val step = 0.02f
        var u = -w / 2
        while (u <= w / 2) {
            var y = 0f
            while (y <= h) { add(u, -d / 2, floorY + y); add(u, d / 2, floorY + y); y += step }
            var v = -d / 2
            while (v <= d / 2) { add(u, v, floorY + h); v += step }
            u += step
        }
        var v = -d / 2
        while (v <= d / 2) {
            var y = 0f
            while (y <= h) { add(-w / 2, v, floorY + y); add(w / 2, v, floorY + y); y += step }
            v += step
        }
        return out.toFloatArray()
    }

    private fun check(yawDeg: Float) {
        val floorY = -1.3f
        val cloud = boxCloud(w = 0.92f, d = 0.58f, h = 0.78f, yawDeg = yawDeg, cx = 0.4f, cz = -1.7f, floorY = floorY, noise = 0.005f)
        val fit = OrientedBox.fit(cloud, floorY)
        assertNotNull(fit)
        fit!!
        assertEquals("width @$yawDeg", 0.92f, fit.width, 0.015f)
        assertEquals("depth @$yawDeg", 0.58f, fit.depth, 0.015f)
        assertEquals("height @$yawDeg", 0.78f, fit.height, 0.015f)
        assertEquals("centerX @$yawDeg", 0.4f, fit.centerX, 0.01f)
        assertEquals("centerZ @$yawDeg", -1.7f, fit.centerZ, 0.01f)
        val expectedYaw = Math.toRadians(yawDeg.toDouble()).toFloat().let { var y = it; while (y < 0) y += PI.toFloat(); while (y >= PI) y -= PI.toFloat(); y }
        val dYaw = abs(fit.yaw - expectedYaw).let { minOf(it, PI.toFloat() - it) }
        assertEquals("yaw @$yawDeg", 0f, dYaw, Math.toRadians(2.0).toFloat())
    }

    @Test fun axisAlignedBox() = check(0f)
    @Test fun boxAt30Degrees() = check(30f)
    @Test fun boxAt75Degrees() = check(75f)
    @Test fun boxAtMinus20Degrees() = check(-20f)

    @Test
    fun outliersDoNotInflateTheBox() {
        val floorY = 0f
        val cloud = boxCloud(0.5f, 0.5f, 0.45f, 10f, 0f, 0f, floorY, 0.003f)
        val withOutliers = cloud + floatArrayOf(2f, 0.2f, 0f, -2f, 0.1f, 1f, 0f, 1.5f, 0f)
        val fit = OrientedBox.fit(withOutliers, floorY)!!
        assertEquals(0.5f, fit.width, 0.02f)
        assertEquals(0.5f, fit.depth, 0.02f)
        assertEquals(0.45f, fit.height, 0.02f)
    }

    @Test
    fun convexHullOfSquareHasFourVertices() {
        val xs = floatArrayOf(0f, 1f, 1f, 0f, 0.5f, 0.5f, 0.2f)
        val zs = floatArrayOf(0f, 0f, 1f, 1f, 0.5f, 0.1f, 0.9f)
        val hull = OrientedBox.convexHull(xs, zs)
        assertEquals(4, hull.size)
        assertEquals(setOf(0, 1, 2, 3), hull.toSet())
    }

    @Test
    fun fewerThanThreePointsGiveNoBox() {
        assertNull(OrientedBox.fit(FloatArray(0), 0f))
        assertNull(OrientedBox.fit(floatArrayOf(0f, 0f, 0f), 0f))
        assertNull(OrientedBox.fit(floatArrayOf(0f, 0f, 0f, 1f, 0f, 1f), 0f))
    }

    @Test
    fun fourCornersOfARotatedRectangle() {
        // The 0.5–99.5 % core trim drops every corner here; the fit must fall back to all points.
        val yaw = Math.toRadians(30.0).toFloat()
        val c = cos(yaw); val s = sin(yaw)
        val pts = ArrayList<Float>()
        for ((u, v) in listOf(-0.5f to -0.25f, 0.5f to -0.25f, 0.5f to 0.25f, -0.5f to 0.25f)) {
            pts += u * c - v * s; pts += 0.4f; pts += u * s + v * c
        }
        val fit = OrientedBox.fit(pts.toFloatArray(), 0f)!!
        assertEquals(1.0f, fit.width, 1e-3f)
        assertEquals(0.5f, fit.depth, 1e-3f)
        assertEquals(0.4f, fit.height, 1e-3f)
        assertEquals(yaw, fit.yaw, 1e-3f)
    }

    @Test
    fun collinearPointsGiveAThinBoxAlongTheLine() {
        val pts = FloatArray(10 * 3)
        for (i in 0 until 10) { pts[i * 3] = i / 9f; pts[i * 3 + 1] = 0.2f; pts[i * 3 + 2] = i / 9f }
        val fit = OrientedBox.fit(pts, 0f)!!
        assertEquals(0.98f * sqrt(2f), fit.width, 1e-3f)
        assertEquals(0f, fit.depth, 1e-4f)
        assertEquals(PI.toFloat() / 4, fit.yaw, 1e-3f)
    }

    @Test
    fun identicalPointsGiveAFiniteZeroFootprint() {
        val pts = FloatArray(5 * 3) { if (it % 3 == 1) 0.3f else 1f }
        val fit = OrientedBox.fit(pts, 0f)!!
        assertEquals(0f, fit.width, 1e-6f)
        assertEquals(0f, fit.depth, 1e-6f)
        assertEquals(0.3f, fit.height, 1e-6f)
        assertTrue(fit.corners().all { it.isFinite() })
    }

    @Test
    fun convexHullOfFewPointsReturnsThem() {
        assertEquals(0, OrientedBox.convexHull(FloatArray(0), FloatArray(0)).size)
        assertEquals(2, OrientedBox.convexHull(floatArrayOf(0f, 1f), floatArrayOf(0f, 1f)).size)
    }

    @Test
    fun cornersAreOnFloorAndTop() {
        val box = BoxFit(centerX = 1f, centerZ = 2f, yaw = 0f, width = 2f, depth = 1f, height = 0.5f, floorY = -1f)
        val c = box.corners()
        assertEquals(24, c.size)
        for (i in 0..3) assertEquals(-1f, c[i * 3 + 1], 1e-6f)
        for (i in 4..7) assertEquals(-0.5f, c[i * 3 + 1], 1e-6f)
        assertEquals(0f, c[0], 1e-6f); assertEquals(1.5f, c[2], 1e-6f)
        assertEquals(2f, c[3], 1e-6f); assertEquals(1.5f, c[5], 1e-6f)
    }
}

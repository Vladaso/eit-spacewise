package dk.sdu.eit.furnituremeasure.measure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectSegmenterTest {

    /** Dense grid of points filling an axis-aligned block. */
    private fun block(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, step: Float = 0.02f): FloatArray {
        val out = ArrayList<Float>()
        var x = x0
        while (x <= x1) { var y = y0; while (y <= y1) { var z = z0; while (z <= z1) { out.add(x); out.add(y); out.add(z); z += step }; y += step }; x += step }
        return out.toFloatArray()
    }

    @Test
    fun floorIsRemoved() {
        val floor = block(-1f, 1f, -0.005f, 0.005f, -1f, 1f, 0.05f)
        val obj = block(0f, 0.4f, 0f, 0.4f, 0f, 0.4f)
        val kept = ObjectSegmenter.removeFloor(floor + obj, floorY = 0f)
        assertTrue(Stats.axis(kept, 1).all { it >= 0.03f })
        assertTrue(Stats.pointCount(kept) > 0)
    }

    @Test
    fun floodFillKeepsOnlyTheTappedCluster() {
        val chair = block(0f, 0.5f, 0.05f, 0.9f, 0f, 0.5f)
        val wall = block(1.2f, 1.25f, 0.05f, 2f, -1f, 1f)
        val cloud = chair + wall
        val seg = ObjectSegmenter.floodFill(cloud, seed = floatArrayOf(0.25f, 0.4f, 0.25f))
        assertEquals(Stats.pointCount(chair), Stats.pointCount(seg))
        assertTrue(Stats.axis(seg, 0).all { it <= 0.5f })
    }

    @Test
    fun seedNextToObjectStillFindsIt() {
        val stool = block(0f, 0.3f, 0.05f, 0.45f, 0f, 0.3f)
        val seg = ObjectSegmenter.floodFill(stool, seed = floatArrayOf(-0.1f, 0.05f, 0.15f))
        assertEquals(Stats.pointCount(stool), Stats.pointCount(seg))
    }

    @Test
    fun isolatedPointsAreDropped() {
        val obj = block(0f, 0.3f, 0f, 0.3f, 0f, 0.3f)
        val strays = floatArrayOf(2f, 2f, 2f, -3f, 0.5f, 1f)
        val filtered = ObjectSegmenter.densityFilter(obj + strays)
        assertEquals(Stats.pointCount(obj), Stats.pointCount(filtered))
    }

    @Test
    fun fullPipelineGivesBoxOfTheObject() {
        val floorY = -1.2f
        val floor = block(-1.5f, 1.5f, floorY, floorY, -1.5f, 1.5f, 0.05f)
        val table = block(-0.4f, 0.4f, floorY + 0.02f, floorY + 0.72f, -0.3f, 0.3f, 0.03f)
        val sofa = block(1.0f, 1.9f, floorY + 0.02f, floorY + 0.8f, -0.5f, 0.5f, 0.03f)
        val obj = ObjectSegmenter.segment(floor + table + sofa, seed = floatArrayOf(0f, floorY + 0.5f, 0f), floorY = floorY)
        val fit = OrientedBox.fit(obj, floorY)!!
        assertEquals(0.8f, fit.width, 0.03f)
        assertEquals(0.6f, fit.depth, 0.03f)
        assertEquals(0.72f, fit.height, 0.03f)
    }

    @Test
    fun emptyCloudGivesEmptyResult() {
        assertEquals(0, ObjectSegmenter.segment(FloatArray(0), floatArrayOf(0f, 0f, 0f), 0f).size)
        assertEquals(0, ObjectSegmenter.densityFilter(FloatArray(0)).size)
    }

    @Test
    fun everythingBelowTheFloorMarginIsRemoved() {
        val floor = block(-0.5f, 0.5f, 0f, 0.02f, -0.5f, 0.5f, 0.05f)
        assertEquals(0, ObjectSegmenter.segment(floor, floatArrayOf(0f, 0f, 0f), floorY = 0f).size)
    }

    @Test
    fun seedFarFromAnyPointGivesNothing() {
        val stool = block(0f, 0.3f, 0.05f, 0.45f, 0f, 0.3f)
        assertEquals(0, ObjectSegmenter.floodFill(stool, seed = floatArrayOf(3f, 0.2f, 3f)).size)
    }

    @Test
    fun oneOrTwoPointsAreTooSparseToSurvive() {
        assertEquals(0, ObjectSegmenter.densityFilter(floatArrayOf(0f, 0f, 0f)).size)
        assertEquals(0, ObjectSegmenter.densityFilter(floatArrayOf(0f, 0f, 0f, 0.01f, 0f, 0f)).size)
    }

    @Test
    fun floorEstimateFromPointsIsNearLowestPoints() {
        val cloud = block(0f, 1f, -0.95f, 0f, 0f, 1f, 0.05f)
        assertEquals(-0.95f, ObjectSegmenter.estimateFloorY(cloud), 0.05f)
    }
}

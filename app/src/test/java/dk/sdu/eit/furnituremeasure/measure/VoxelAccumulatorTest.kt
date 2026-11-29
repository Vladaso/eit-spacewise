package dk.sdu.eit.furnituremeasure.measure

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class VoxelAccumulatorTest {

    @Test
    fun emptyAccumulator() {
        val acc = VoxelAccumulator()
        assertEquals(0, acc.size)
        assertEquals(0, acc.snapshot().size)
        assertEquals(0f, acc.consistency(), 0f)
    }

    @Test
    fun nonFinitePointsAreIgnored() {
        val acc = VoxelAccumulator()
        acc.add(Float.NaN, 0f, 0f, 1)
        acc.add(0f, Float.POSITIVE_INFINITY, 0f, 1)
        acc.add(0f, 0f, Float.NEGATIVE_INFINITY, 1)
        assertEquals(0, acc.size)
        acc.add(0.1f, 0.2f, 0.3f, 1)
        assertEquals(1, acc.size)
        assertArrayEquals(floatArrayOf(0.1f, 0.2f, 0.3f), acc.snapshot(), 1e-6f)
    }

    @Test
    fun pointsInOneVoxelAreAveragedAndFramesCountedOnce() {
        val acc = VoxelAccumulator(voxelSize = 0.1f)
        acc.add(0.01f, 0.01f, 0.01f, 1)
        acc.add(0.03f, 0.03f, 0.03f, 1)
        assertEquals(1, acc.size)
        assertEquals(0, acc.snapshot(minFrames = 2).size)
        acc.add(0.05f, 0.05f, 0.05f, 2)
        assertArrayEquals(floatArrayOf(0.03f, 0.03f, 0.03f), acc.snapshot(minFrames = 2), 1e-6f)
    }

    @Test
    fun capsAndLimitsAreRespected() {
        val acc = VoxelAccumulator(voxelSize = 0.1f, maxVoxels = 3)
        for (i in 0 until 10) acc.add(i * 0.5f, 0f, 0f, i)
        assertEquals(3, acc.size)
        assertEquals(2 * 3, acc.snapshot(maxPoints = 2).size)
        acc.clear()
        assertEquals(0, acc.size)
    }

    @Test
    fun consistencyIsTheShareOfMultiFrameVoxels() {
        val acc = VoxelAccumulator(voxelSize = 0.1f)
        for (f in 1..3) acc.add(0f, 0f, 0f, f)
        acc.add(1f, 1f, 1f, 1)
        assertEquals(0.5f, acc.consistency(3), 1e-6f)
    }
}

package dk.sdu.eit.furnituremeasure.measure

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class StatsTest {

    @Test(expected = IllegalArgumentException::class)
    fun percentileOfEmptyArrayIsRejected() {
        Stats.percentile(FloatArray(0), 0.5f)
    }

    @Test
    fun percentileOfOneValueIsThatValue() {
        assertEquals(7f, Stats.percentile(floatArrayOf(7f), 0f), 0f)
        assertEquals(7f, Stats.percentile(floatArrayOf(7f), 0.99f), 0f)
    }

    @Test
    fun percentileInterpolatesClampsAndDoesNotSortTheInput() {
        val values = floatArrayOf(3f, 1f, 2f, 0f)
        assertEquals(1.5f, Stats.percentile(values, 0.5f), 1e-6f)
        assertEquals(0f, Stats.percentile(values, -1f), 0f)
        assertEquals(3f, Stats.percentile(values, 2f), 0f)
        assertArrayEquals(floatArrayOf(3f, 1f, 2f, 0f), values, 0f)
    }

    @Test
    fun pointCountAndAxisIgnoreATrailingPartialPoint() {
        val pts = floatArrayOf(1f, 2f, 3f, 4f)
        assertEquals(1, Stats.pointCount(pts))
        assertArrayEquals(floatArrayOf(2f), Stats.axis(pts, 1), 0f)
        assertEquals(0, Stats.axis(FloatArray(0), 0).size)
    }
}

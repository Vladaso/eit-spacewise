package dk.sdu.eit.furnituremeasure.measure

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class CoverageTest {

    private fun arc(fromDeg: Int, toDeg: Int, r: Float = 1.5f): FloatArray {
        val out = ArrayList<Float>()
        for (d in fromDeg until toDeg) {
            val a = Math.toRadians(d + 0.5).toFloat()
            out += r * cos(a); out += r * sin(a)
        }
        return out.toFloatArray()
    }

    @Test
    fun noCameraPositionsMeanNoCoverage() {
        assertEquals(0, Coverage.degrees(FloatArray(0), 0f, 0f))
        assertEquals(0, Coverage.degrees(floatArrayOf(1f), 0f, 0f))
    }

    @Test
    fun cameraOnTopOfTheTargetAndNonFinitePositionsAreIgnored() {
        assertEquals(0, Coverage.degrees(floatArrayOf(0.05f, 0.05f, Float.NaN, 1f), 0f, 0f))
    }

    @Test
    fun halfAndFullCircles() {
        assertEquals(180, Coverage.degrees(arc(0, 180), 0f, 0f))
        assertEquals(360, Coverage.degrees(arc(0, 360), 0f, 0f))
        assertEquals(90, Coverage.degrees(arc(-40, 50).let { a -> FloatArray(a.size) { a[it] + if (it % 2 == 0) 2f else -1f } }, 2f, -1f))
    }
}

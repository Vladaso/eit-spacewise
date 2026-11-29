package dk.sdu.eit.furnituremeasure.measure

import org.junit.Assert.assertEquals
import org.junit.Test

class MeasurementTest {

    @Test
    fun confidenceThresholds() {
        assertEquals(Confidence.GOOD, Measurement.confidence(3000, 60))
        assertEquals(Confidence.OK, Measurement.confidence(2999, 60))
        assertEquals(Confidence.OK, Measurement.confidence(3000, 59))
        assertEquals(Confidence.OK, Measurement.confidence(1000, 30))
        assertEquals(Confidence.LOW, Measurement.confidence(999, 360))
        assertEquals(Confidence.LOW, Measurement.confidence(100_000, 29))
        assertEquals(Confidence.LOW, Measurement.confidence(0, 0))
    }

    @Test
    fun centimetresAreRoundedAndPointsCounted() {
        val box = BoxFit(centerX = 0f, centerZ = 0f, yaw = 0f, width = 0.904f, depth = 0.586f, height = 0f, floorY = 0f)
        val m = Measurement(box, FloatArray(6), coverageDeg = 0, consistency = 0f, confidence = Confidence.LOW)
        assertEquals(90, m.widthCm)
        assertEquals(59, m.depthCm)
        assertEquals(0, m.heightCm)
        assertEquals(2, m.pointCount)
    }
}

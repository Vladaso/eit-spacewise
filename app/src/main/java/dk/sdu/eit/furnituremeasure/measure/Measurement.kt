package dk.sdu.eit.furnituremeasure.measure

import kotlin.math.roundToInt

enum class Confidence { GOOD, OK, LOW }

/** Result of one scan. Dimensions in metres inside [box]; the cm accessors are what the UI shows. */
data class Measurement(
    val box: BoxFit,
    val objectPoints: FloatArray,
    val coverageDeg: Int,
    val consistency: Float,
    val confidence: Confidence,
) {
    val pointCount: Int get() = Stats.pointCount(objectPoints)
    val widthCm: Int get() = (box.width * 100).roundToInt()
    val depthCm: Int get() = (box.depth * 100).roundToInt()
    val heightCm: Int get() = (box.height * 100).roundToInt()

    companion object {
        const val GOOD_MIN_POINTS = 3000
        const val GOOD_MIN_COVERAGE_DEG = 60
        const val OK_MIN_POINTS = 1000
        const val OK_MIN_COVERAGE_DEG = 30

        fun confidence(points: Int, coverageDeg: Int): Confidence = when {
            points >= GOOD_MIN_POINTS && coverageDeg >= GOOD_MIN_COVERAGE_DEG -> Confidence.GOOD
            points >= OK_MIN_POINTS && coverageDeg >= OK_MIN_COVERAGE_DEG -> Confidence.OK
            else -> Confidence.LOW
        }
    }
}

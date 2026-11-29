package dk.sdu.eit.furnituremeasure.measure

import kotlin.math.atan2

/**
 * How much of a circle around the target the camera covered during collection, in degrees.
 * Camera positions are binned by their azimuth around the target (10° bins); coverage = occupied bins × 10.
 * One side only ≈ 0–20°, a quarter circle ≈ 90°, a half circle ≈ 180°.
 */
object Coverage {
    const val BIN_DEG = 10

    /** [cameraXZ] holds x,z pairs of camera positions; target is the tapped point. */
    fun degrees(cameraXZ: FloatArray, targetX: Float, targetZ: Float): Int {
        val bins = 360 / BIN_DEG
        val occupied = BooleanArray(bins)
        var i = 0
        while (i + 1 < cameraXZ.size) {
            val dx = cameraXZ[i] - targetX
            val dz = cameraXZ[i + 1] - targetZ
            if (dx * dx + dz * dz > 0.01f) {
                var deg = Math.toDegrees(atan2(dz, dx).toDouble())
                if (deg < 0) deg += 360.0
                occupied[(deg / BIN_DEG).toInt() % bins] = true
            }
            i += 2
        }
        return occupied.count { it } * BIN_DEG
    }
}

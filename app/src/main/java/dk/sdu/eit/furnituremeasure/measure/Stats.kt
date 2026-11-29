package dk.sdu.eit.furnituremeasure.measure

/** Small numeric helpers shared by the geometry code. Clouds are FloatArrays with x,y,z interleaved. */
object Stats {

    fun pointCount(points: FloatArray): Int = points.size / 3

    /** Linear-interpolated percentile (0..1) of the values; [values] is copied and sorted. */
    fun percentile(values: FloatArray, p: Float): Float {
        require(values.isNotEmpty()) { "percentile of empty array" }
        val sorted = values.copyOf()
        sorted.sort()
        val pos = p.coerceIn(0f, 1f) * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        val t = pos - lo
        return sorted[lo] * (1 - t) + sorted[hi] * t
    }

    /** Extracts one coordinate (0 = x, 1 = y, 2 = z) of every point. */
    fun axis(points: FloatArray, axis: Int): FloatArray {
        val n = pointCount(points)
        val out = FloatArray(n)
        for (i in 0 until n) out[i] = points[i * 3 + axis]
        return out
    }
}

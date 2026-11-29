package dk.sdu.eit.furnituremeasure.measure

import kotlin.math.floor

/**
 * Merges world-space depth points from many camera frames into a sparse voxel grid.
 *
 * Why: a single raw-depth frame is sparse, noisy and only sees one side of the furniture. Averaging every
 * point that falls into the same 1.5 cm cell over the ~8 s walk denoises the cloud, bounds memory, and the
 * number of distinct frames that hit a voxel is a cheap per-voxel confidence (a voxel seen from several
 * viewpoints is almost never a depth artefact).
 *
 * Thread-safety: the GL thread adds points, the UI/processing threads read snapshots; all public methods
 * are synchronized.
 */
class VoxelAccumulator(
    private val voxelSize: Float = 0.015f,
    private val maxVoxels: Int = 300_000,
) {
    private class Voxel(var sumX: Float, var sumY: Float, var sumZ: Float, var points: Int, var lastFrame: Int, var frames: Int)

    private val voxels = HashMap<Long, Voxel>()

    val size: Int
        @Synchronized get() = voxels.size

    /** Adds one world-space point observed in frame number [frame] (any monotonically increasing id). */
    @Synchronized
    fun add(x: Float, y: Float, z: Float, frame: Int) {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
        val key = key(x, y, z)
        val v = voxels[key]
        if (v == null) {
            if (voxels.size >= maxVoxels) return
            voxels[key] = Voxel(x, y, z, 1, frame, 1)
        } else {
            v.sumX += x; v.sumY += y; v.sumZ += z; v.points++
            if (v.lastFrame != frame) { v.lastFrame = frame; v.frames++ }
        }
    }

    /** Mean position of every voxel hit in at least [minFrames] distinct frames, as interleaved x,y,z. */
    @Synchronized
    fun snapshot(minFrames: Int = 1, maxPoints: Int = Int.MAX_VALUE): FloatArray {
        var n = 0
        for (v in voxels.values) if (v.frames >= minFrames) n++
        n = minOf(n, maxPoints)
        val out = FloatArray(n * 3)
        var i = 0
        for (v in voxels.values) {
            if (v.frames < minFrames) continue
            if (i >= n) break
            out[i * 3] = v.sumX / v.points
            out[i * 3 + 1] = v.sumY / v.points
            out[i * 3 + 2] = v.sumZ / v.points
            i++
        }
        return out
    }

    /** Fraction of voxels hit in at least [minFrames] frames; a cheap measure of multi-view consistency. */
    @Synchronized
    fun consistency(minFrames: Int = 3): Float {
        if (voxels.isEmpty()) return 0f
        var n = 0
        for (v in voxels.values) if (v.frames >= minFrames) n++
        return n.toFloat() / voxels.size
    }

    @Synchronized
    fun clear() = voxels.clear()

    private fun key(x: Float, y: Float, z: Float): Long {
        // 21 bits per axis with an offset of 2^20 cells: ±15.7 km at 1.5 cm, more than enough for a room.
        val ix = (floor(x / voxelSize).toLong() + OFFSET) and MASK
        val iy = (floor(y / voxelSize).toLong() + OFFSET) and MASK
        val iz = (floor(z / voxelSize).toLong() + OFFSET) and MASK
        return (ix shl 42) or (iy shl 21) or iz
    }

    private companion object {
        const val OFFSET = 1L shl 20
        const val MASK = (1L shl 21) - 1
    }
}

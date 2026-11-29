package dk.sdu.eit.furnituremeasure.measure

import kotlin.math.floor

/**
 * Isolates the furniture from the accumulated cloud in three steps (all O(n) with hash grids):
 *
 * 1. Floor removal: drop every point lower than floorY + 3 cm (floorY comes from the ARCore floor plane).
 * 2. Tap-seeded flood fill: bin points into 5 cm cells and grow a 26-connected component from the cell
 *    the user tapped. Walls and neighbouring furniture that do not touch the object are left out.
 * 3. Density filter: drop points whose 3×3×3 cell neighbourhood holds fewer than 4 other points
 *    (grid version of PCL's radius outlier removal); kills flying pixels at depth edges.
 *
 * Clouds are FloatArrays with x,y,z interleaved, metres, ARCore world frame (Y up).
 */
object ObjectSegmenter {
    const val FLOOR_MARGIN_M = 0.03f
    const val CELL_M = 0.05f
    const val SEED_SEARCH_RADIUS_M = 0.20f
    const val MIN_NEIGHBOURS = 4

    fun segment(points: FloatArray, seed: FloatArray, floorY: Float): FloatArray {
        val aboveFloor = removeFloor(points, floorY)
        val component = floodFill(aboveFloor, seed)
        return densityFilter(component)
    }

    /** Floor height estimate when ARCore gave no plane: 2nd percentile of all heights. */
    fun estimateFloorY(points: FloatArray): Float = Stats.percentile(Stats.axis(points, 1), 0.02f)

    fun removeFloor(points: FloatArray, floorY: Float, margin: Float = FLOOR_MARGIN_M): FloatArray {
        val n = Stats.pointCount(points)
        val keep = ArrayList<Int>(n)
        for (i in 0 until n) if (points[i * 3 + 1] >= floorY + margin) keep.add(i)
        return select(points, keep)
    }

    fun floodFill(points: FloatArray, seed: FloatArray, cell: Float = CELL_M): FloatArray {
        val n = Stats.pointCount(points)
        if (n == 0) return points
        val grid = HashMap<Long, MutableList<Int>>()
        for (i in 0 until n) {
            grid.getOrPut(key(points, i, cell)) { ArrayList(4) }.add(i)
        }
        val start = seedCell(grid, seed, cell) ?: return FloatArray(0)
        val visited = HashSet<Long>()
        val queue = ArrayDeque<Long>()
        val keep = ArrayList<Int>()
        visited.add(start); queue.add(start)
        while (queue.isNotEmpty()) {
            val k = queue.removeFirst()
            keep.addAll(grid[k] ?: continue)
            val (cx, cy, cz) = unpack(k)
            for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
                if (dx == 0 && dy == 0 && dz == 0) continue
                val nk = pack(cx + dx, cy + dy, cz + dz)
                if (grid.containsKey(nk) && visited.add(nk)) queue.add(nk)
            }
        }
        return select(points, keep)
    }

    fun densityFilter(points: FloatArray, cell: Float = CELL_M, minNeighbours: Int = MIN_NEIGHBOURS): FloatArray {
        val n = Stats.pointCount(points)
        val counts = HashMap<Long, Int>()
        for (i in 0 until n) counts.merge(key(points, i, cell), 1, Int::plus)
        val keep = ArrayList<Int>(n)
        for (i in 0 until n) {
            val (cx, cy, cz) = unpack(key(points, i, cell))
            var total = 0
            for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) total += counts[pack(cx + dx, cy + dy, cz + dz)] ?: 0
            if (total - 1 >= minNeighbours) keep.add(i)
        }
        return select(points, keep)
    }

    /** The tapped cell, or the nearest occupied cell within SEED_SEARCH_RADIUS_M (the tap may hit the floor next to the object). */
    private fun seedCell(grid: Map<Long, List<Int>>, seed: FloatArray, cell: Float): Long? {
        val sx = floor(seed[0] / cell).toInt()
        val sy = floor(seed[1] / cell).toInt()
        val sz = floor(seed[2] / cell).toInt()
        val direct = pack(sx, sy, sz)
        if (grid.containsKey(direct)) return direct
        val r = (SEED_SEARCH_RADIUS_M / cell).toInt() + 1
        var best: Long? = null
        var bestD = Long.MAX_VALUE
        for (dx in -r..r) for (dy in -r..r) for (dz in -r..r) {
            val d = (dx * dx + dy * dy + dz * dz).toLong()
            if (d >= bestD) continue
            val k = pack(sx + dx, sy + dy, sz + dz)
            if (grid.containsKey(k)) { best = k; bestD = d }
        }
        return best
    }

    private fun select(points: FloatArray, indices: List<Int>): FloatArray {
        val out = FloatArray(indices.size * 3)
        for ((j, i) in indices.withIndex()) {
            out[j * 3] = points[i * 3]; out[j * 3 + 1] = points[i * 3 + 1]; out[j * 3 + 2] = points[i * 3 + 2]
        }
        return out
    }

    private fun key(points: FloatArray, i: Int, cell: Float): Long = pack(
        floor(points[i * 3] / cell).toInt(), floor(points[i * 3 + 1] / cell).toInt(), floor(points[i * 3 + 2] / cell).toInt(),
    )

    private const val OFFSET = 1 shl 20
    private const val MASK = (1L shl 21) - 1

    private fun pack(x: Int, y: Int, z: Int): Long =
        (((x + OFFSET).toLong() and MASK) shl 42) or (((y + OFFSET).toLong() and MASK) shl 21) or ((z + OFFSET).toLong() and MASK)

    private fun unpack(k: Long): Triple<Int, Int, Int> =
        Triple(((k shr 42) and MASK).toInt() - OFFSET, ((k shr 21) and MASK).toInt() - OFFSET, (k and MASK).toInt() - OFFSET)
}

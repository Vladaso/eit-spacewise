package dk.sdu.eit.furnituremeasure.data

import dk.sdu.eit.furnituremeasure.measure.Measurement
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScanRecord(
    val id: String,
    val createdAt: String,
    val label: String,
    val widthCm: Int,
    val depthCm: Int,
    val heightCm: Int,
    val points: Int,
    val coverageDeg: Int,
    val confidence: String,
    val photoFile: File?,
    val cloudFile: File?,
)

/**
 * Local-only storage: filesDir/scans/index.json (array of records) + <id>.jpg (camera photo) + <id>.ply
 * (segmented object points, ASCII, metres, world frame) for offline checks with tools/analyze_cloud.py.
 */
class ScanRepository(filesDir: File) {
    private val dir = File(filesDir, "scans").apply { mkdirs() }
    private val index = File(dir, "index.json")

    /** Unreadable index or records are skipped rather than crashing the app. */
    fun loadAll(): List<ScanRecord> {
        synchronized(lock) {
            if (!index.exists()) return emptyList()
            val array = try { JSONArray(index.readText()) } catch (e: JSONException) { return emptyList() } catch (e: IOException) { return emptyList() }
            return (0 until array.length())
                .mapNotNull { try { fromJson(array.getJSONObject(it)) } catch (e: JSONException) { null } }
                .sortedByDescending { it.createdAt }
        }
    }

    fun save(measurement: Measurement, label: String, photoJpeg: ByteArray?): ScanRecord = synchronized(lock) { saveLocked(measurement, label, photoJpeg) }

    private fun saveLocked(measurement: Measurement, label: String, photoJpeg: ByteArray?): ScanRecord {
        val now = Date()
        val id = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)
        val photo = photoJpeg?.let { File(dir, "$id.jpg").apply { writeBytes(it) } }
        val cloud = File(dir, "$id.ply").apply { writeText(toPly(measurement)) }
        val record = ScanRecord(
            id = id,
            createdAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(now),
            label = label,
            widthCm = measurement.widthCm,
            depthCm = measurement.depthCm,
            heightCm = measurement.heightCm,
            points = measurement.pointCount,
            coverageDeg = measurement.coverageDeg,
            confidence = measurement.confidence.name.lowercase(),
            photoFile = photo,
            cloudFile = cloud,
        )
        val all = loadAll().filter { it.id != id } + record
        writeIndex(all)
        return record
    }

    fun delete(id: String) {
        synchronized(lock) {
            val all = loadAll()
            all.firstOrNull { it.id == id }?.let { it.photoFile?.delete(); it.cloudFile?.delete() }
            writeIndex(all.filter { it.id != id })
        }
    }

    private fun writeIndex(records: List<ScanRecord>) {
        val array = JSONArray()
        records.forEach { array.put(toJson(it)) }
        // Write-then-rename so a crash mid-write cannot leave a truncated index behind.
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(array.toString(2))
        if (!tmp.renameTo(index)) {
            index.delete()
            if (!tmp.renameTo(index)) throw IOException("could not replace $index")
        }
    }

    private fun toJson(r: ScanRecord) = JSONObject().apply {
        put("id", r.id); put("createdAt", r.createdAt); put("label", r.label)
        put("widthCm", r.widthCm); put("depthCm", r.depthCm); put("heightCm", r.heightCm)
        put("points", r.points); put("coverageDeg", r.coverageDeg); put("confidence", r.confidence)
        put("photo", r.photoFile?.name ?: JSONObject.NULL); put("cloud", r.cloudFile?.name ?: JSONObject.NULL)
    }

    private fun fromJson(o: JSONObject) = ScanRecord(
        id = o.getString("id"),
        createdAt = o.getString("createdAt"),
        label = o.optString("label", ""),
        widthCm = o.getInt("widthCm"),
        depthCm = o.getInt("depthCm"),
        heightCm = o.getInt("heightCm"),
        points = o.optInt("points"),
        coverageDeg = o.optInt("coverageDeg"),
        confidence = o.optString("confidence", "low"),
        photoFile = fileOrNull(o, "photo"),
        cloudFile = fileOrNull(o, "cloud"),
    )

    // Android's optString() returns the text "null" for a JSON null, so check isNull() first.
    private fun fileOrNull(o: JSONObject, key: String): File? =
        if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }?.let { File(dir, it) }

    private companion object {
        /** One lock for all instances: ArMeasureActivity and SavedScansActivity each create a repository. */
        val lock = Any()
    }

    private fun toPly(m: Measurement): String {
        val pts = m.objectPoints
        val n = pts.size / 3
        val b = m.box
        val sb = StringBuilder(n * 24 + 256)
        sb.append("ply\nformat ascii 1.0\n")
        sb.append("comment FurniScan object points, metres, ARCore world frame (Y up)\n")
        sb.append("comment floorY ${b.floorY} width ${b.width} depth ${b.depth} height ${b.height} yaw ${b.yaw} centerX ${b.centerX} centerZ ${b.centerZ}\n")
        sb.append("element vertex $n\nproperty float x\nproperty float y\nproperty float z\nend_header\n")
        for (i in 0 until n) sb.append(pts[i * 3]).append(' ').append(pts[i * 3 + 1]).append(' ').append(pts[i * 3 + 2]).append('\n')
        return sb.toString()
    }
}

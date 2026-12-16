package dk.sdu.eit.furnituremeasure.spacewise

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** One file chosen for upload (a recorded video, a picked video or photos). */
data class UploadItem(val uri: Uri, val name: String, val mime: String, val size: Long?) {
    val isVideo: Boolean get() = mime.startsWith("video/") || Regex("""\.(mp4|mov|m4v|webm|3gp|mkv)$""", RegexOption.IGNORE_CASE).containsMatchIn(name)
}

class HttpException(val code: Int, body: String) : IOException("HTTP $code ${body.take(200)}")

/**
 * Minimal HTTP client for the scan server: HttpURLConnection + org.json, no extra libraries.
 * Every call is blocking I/O moved to Dispatchers.IO.
 */
class ScanClient(baseUrl: String) {
    val base: String = normalizeServerUrl(baseUrl)

    fun url(path: String): String = base + path.removePrefix("/")
    fun jobFileUrl(jobId: String, name: String) = url("api/jobs/${enc(jobId)}/files/$name")
    fun viewerUrl(jobId: String, dark: Boolean) = url("static/viewer.html?job=${enc(jobId)}&theme=${if (dark) "dark" else "light"}")

    suspend fun health(): Health = ApiJson.health(get("health", timeoutMs = 4000))
    suspend fun samples(): List<Sample> = ApiJson.samples(get("api/samples"))
    suspend fun jobs(limit: Int = 25): List<JobSummary> = ApiJson.jobs(get("api/jobs?limit=$limit"))
    suspend fun job(id: String): Pair<JobSummary, ScanResult?> = ApiJson.job(get("api/jobs/${enc(id)}"))

    suspend fun startSample(sampleId: String): String = withContext(Dispatchers.IO) {
        val c = open("api/scan/sample", 15000)
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject().put("sample_id", sampleId).toString().toByteArray()
        c.setFixedLengthStreamingMode(body.size)
        c.outputStream.use { it.write(body) }
        ApiJson.jobId(readBody(c))
    }

    /**
     * POST /api/scan as multipart/form-data: one video, or several images, plus the optional fields.
     * [onProgress] gets 0..1 of the bytes sent (only when all sizes are known).
     */
    suspend fun upload(
        cr: ContentResolver, items: List<UploadItem>, knownHeightCm: String?, label: String?,
        onProgress: (Double) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val boundary = "----spacewise" + System.nanoTime()
        val video = items.firstOrNull { it.isVideo }
        val files = if (video != null) listOf("video" to video) else items.map { "images" to it }
        val fields = buildList {
            knownHeightCm?.trim()?.takeIf { it.isNotEmpty() }?.let { add("known_height_cm" to it) }
            label?.trim()?.takeIf { it.isNotEmpty() }?.let { add("label" to it) }
        }
        fun fieldPart(k: String, v: String) = "--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray()
        fun fileHead(k: String, f: UploadItem) = ("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"; filename=\"${f.name.replace("\"", "")}\"\r\n" +
            "Content-Type: ${f.mime}\r\n\r\n").toByteArray()
        val tail = "--$boundary--\r\n".toByteArray()
        val crlf = "\r\n".toByteArray()

        val known = files.all { it.second.size != null }
        val total: Long? = if (known) fields.sumOf { fieldPart(it.first, it.second).size.toLong() } +
            files.sumOf { (k, f) -> fileHead(k, f).size + f.size!! + crlf.size } + tail.size else null

        val c = open("api/scan", 30000)
        c.requestMethod = "POST"; c.doOutput = true; c.readTimeout = 120000
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        if (total != null) c.setFixedLengthStreamingMode(total) else c.setChunkedStreamingMode(64 * 1024)
        var sent = 0L
        c.outputStream.use { out ->
            fun w(b: ByteArray) { out.write(b); sent += b.size }
            fields.forEach { (k, v) -> w(fieldPart(k, v)) }
            files.forEach { (k, f) ->
                w(fileHead(k, f))
                cr.openInputStream(f.uri).use { input ->
                    input ?: throw IOException("Can't read ${f.name}")
                    copy(input, out) { n -> sent += n; total?.let { onProgress(sent.toDouble() / it) } }
                }
                w(crlf)
            }
            w(tail)
        }
        ApiJson.jobId(readBody(c))
    }

    /** Small image from the server (thumbnails, preview, frames strip). */
    suspend fun bitmap(fullUrl: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(fullUrl).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 15000
            try { if (c.responseCode in 200..299) c.inputStream.use { BitmapFactory.decodeStream(it) } else null } finally { c.disconnect() }
        }.getOrNull()
    }

    private suspend fun get(path: String, timeoutMs: Int = 10000): String = withContext(Dispatchers.IO) {
        readBody(open(path, timeoutMs))
    }

    private fun open(path: String, timeoutMs: Int): HttpURLConnection =
        (URL(url(path)).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs; readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
        }

    private fun readBody(c: HttpURLConnection): String = try {
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw HttpException(code, text)
        text
    } finally { c.disconnect() }

    private inline fun copy(input: java.io.InputStream, out: OutputStream, onChunk: (Int) -> Unit) {
        val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); onChunk(n) }
    }

    companion object {
        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** Name, type and size of a content:// or file:// item. */
        fun describe(cr: ContentResolver, uri: Uri, fallbackName: String): UploadItem {
            var name = fallbackName; var size: Long? = null
            runCatching {
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cur ->
                    if (cur.moveToFirst()) {
                        cur.getString(0)?.let { name = it }
                        if (!cur.isNull(1)) size = cur.getLong(1)
                    }
                }
            }
            if ((size ?: 0L) <= 0L) size = runCatching { cr.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { l -> l >= 0 } } }.getOrNull()
            val mime = cr.getType(uri) ?: if (name.endsWith(".mp4", true)) "video/mp4" else "image/jpeg"
            return UploadItem(uri, name, mime, size)
        }
    }
}

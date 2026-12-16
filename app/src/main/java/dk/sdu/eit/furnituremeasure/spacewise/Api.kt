package dk.sdu.eit.furnituremeasure.spacewise

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Data model and JSON parsing for the web scan server (scan/eitscan/server.py).
 * Pure Kotlin + org.json so it is unit-tested against saved server responses (src/test/resources/api).
 */

data class Dims(val w: Double, val d: Double, val h: Double) {
    fun asText(): String = "${w.cm()} × ${d.cm()} × ${h.cm()} cm"
    operator fun get(k: Char): Double = when (k) { 'w' -> w; 'd' -> d; else -> h }
}

/** Whole centimetres, like the web page. */
fun Double.cm(): String = roundToInt().toString()

enum class ScannerState { Ready, Starting, Problem, Offline }

data class Health(val state: ScannerState, val detail: String) {
    val label: String get() = when (state) {
        ScannerState.Ready -> "Ready"; ScannerState.Starting -> "Starting…"
        ScannerState.Problem -> "Problem"; ScannerState.Offline -> "Offline"
    }
    /** Text of the banner under the header, or null when the scanner is ready. */
    val banner: String? get() = when (state) {
        ScannerState.Ready -> null
        ScannerState.Starting -> "The scanner is getting ready… this takes about 20 seconds."
        ScannerState.Problem -> "The scanner has a problem. Restart the server on the PC."
        ScannerState.Offline -> "Can't reach the scanner. Check that the PC is on and the server is running."
    }
    companion object { val OFFLINE = Health(ScannerState.Offline, "") }
}

data class Sample(val id: String, val title: String, val thumbUrl: String, val gt: Dims?)

data class JobSummary(
    val jobId: String, val status: String, val stage: String, val progress: Double,
    val created: String, val label: String?, val sampleId: String?, val dims: Dims?, val error: String?,
) {
    val displayName: String get() = label?.let(::stripSuffix)?.ifBlank { null } ?: if (sampleId != null) "Example" else "Furniture"
    /** "12-11 02:40" like the web History list. */
    val shortTime: String get() = created.replace('T', ' ').let { if (it.length >= 16) it.substring(5, 16) else it }
}

data class ScanResult(
    val jobId: String, val label: String?, val dims: Dims, val gt: Dims?, val scaleSource: String,
    val framesUsed: Int?, val nPoints: Long?, val totalSeconds: Double?, val warnings: List<String>, val hasGlb: Boolean,
) {
    val title: String get() = (label?.let(::stripSuffix)?.ifBlank { null } ?: "Measured size") +
        if (scaleSource == "known-height") " · scaled to your height" else ""
    val unscaled: Boolean get() = scaleSource == "none"
    val notice: String? get() = when {
        unscaled -> "We couldn't work out the real size. Enter the known height under Options and scan again."
        warnings.isNotEmpty() -> "This measurement may be less accurate. See “View more details”."
        else -> null
    }
    val metaLine: String get() {
        val src = when (scaleSource) {
            "da3-metric" -> "metric scale from DA3-metric"; "known-height" -> "scaled to the given height"
            "none" -> "NO metric scale (relative units)"; else -> scaleSource
        }
        val pts = nPoints?.let { "%,d".format(it) } ?: "?"
        val t = totalSeconds?.let { "%.1f".format(it) } ?: "—"
        return "${label?.let { "$it · " } ?: ""}${framesUsed ?: "?"} frames · $pts points · $t s · $src"
    }
    val gtNote: String get() = if (gt != null)
        "Actual size: human-annotated 3D box (Google Objectron). $DIMS_NOTE"
    else DIMS_NOTE
    /** Download links: file name to title. */
    val downloads: List<Pair<String, String>> get() = listOf(
        "points.ply" to "Point cloud (PLY)", "object.ply" to "Object only (PLY)", "scene.glb" to "3D scene (GLB)",
        "result.json" to "Data (JSON)", "preview.jpg" to "Preview image",
    ).filter { it.first != "scene.glb" || hasGlb }

    companion object { const val DIMS_NOTE = "W = longer footprint side, D = shorter, H = height above the floor." }
}

/** Signed error in percent of the actual value, e.g. -10.2. */
fun errorPercent(measured: Double, actual: Double): Double = (measured - actual) / actual * 100.0

/** 0 = within 10 %, 1 = within 25 %, 2 = worse (green/orange/red, as on the web). */
fun errorClass(p: Double): Int = abs(p).let { if (it <= 10) 0 else if (it <= 25) 1 else 2 }

fun errorText(measured: Double, actual: Double): String {
    val e = errorPercent(measured, actual)
    return "Actual ${actual.cm()} cm · ${if (e >= 0) "+" else "−"}${abs(e).roundToInt()} %"
}

/** Drops the dataset suffix, e.g. "Armchair (Objectron chair/batch-24/14)" -> "Armchair". */
fun stripSuffix(s: String): String = s.replace(Regex("""\s*\(.*\)\s*$"""), "")

val STAGE_TEXT = mapOf(
    "queued" to "Waiting for the scanner…", "frames" to "Preparing the video…", "recon" to "Building a 3D model…",
    "metric" to "Working out the real size…", "fit" to "Measuring the furniture…", "export" to "Almost done…", "done" to "Done",
)

object ApiJson {
    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k, "").ifEmpty { null }
    private fun JSONObject.dbl(k: String): Double? = if (!has(k) || isNull(k)) null else optDouble(k).takeUnless { it.isNaN() }

    fun dims(o: JSONObject?): Dims? {
        if (o == null) return null
        val w = o.dbl("w") ?: return null; val d = o.dbl("d") ?: return null; val h = o.dbl("h") ?: return null
        return Dims(w, d, h)
    }

    fun health(text: String): Health {
        val o = JSONObject(text)
        val loaded = o.optBoolean("model_loaded", false)
        val err = o.str("model_error")
        return when {
            loaded -> Health(ScannerState.Ready, "GPU ready · ${o.optInt("vram_mb")} MB VRAM")
            err != null -> Health(ScannerState.Problem, err)
            else -> Health(ScannerState.Starting, "loading model")
        }
    }

    fun samples(text: String): List<Sample> {
        val a = JSONObject(text).optJSONArray("samples") ?: JSONArray()
        return (0 until a.length()).map { i ->
            val s = a.getJSONObject(i)
            val id = s.getString("id")
            Sample(id, stripSuffix(s.str("title") ?: id), s.str("thumb_url") ?: "", dims(s.optJSONObject("gt_dims_cm")))
        }
    }

    fun jobSummary(o: JSONObject) = JobSummary(
        jobId = o.getString("job_id"), status = o.optString("status"), stage = o.optString("stage"),
        progress = o.dbl("progress") ?: 0.0, created = o.optString("created"), label = o.str("label"),
        sampleId = o.str("sample_id"), dims = dims(o.optJSONObject("dims_cm")), error = o.str("error"),
    )

    fun jobs(text: String): List<JobSummary> {
        val a = JSONObject(text).optJSONArray("jobs") ?: JSONArray()
        return (0 until a.length()).map { jobSummary(a.getJSONObject(it)) }
    }

    /** One job; the result is present once status is "done". */
    fun job(text: String): Pair<JobSummary, ScanResult?> {
        val o = JSONObject(text)
        return jobSummary(o) to o.optJSONObject("result")?.let(::result)
    }

    fun result(r: JSONObject): ScanResult {
        val warns = r.optJSONArray("warnings") ?: JSONArray()
        return ScanResult(
            jobId = r.getString("job_id"), label = r.str("label"),
            dims = dims(r.optJSONObject("dims_cm")) ?: Dims(0.0, 0.0, 0.0), gt = dims(r.optJSONObject("gt_dims_cm")),
            scaleSource = r.optString("scale_source", "none"),
            framesUsed = r.optJSONObject("input")?.takeIf { it.has("n_frames_used") }?.optInt("n_frames_used"),
            nPoints = if (r.has("n_points")) r.optLong("n_points") else null,
            totalSeconds = r.optJSONObject("timing_s")?.dbl("total"),
            warnings = (0 until warns.length()).map { warns.getString(it) },
            hasGlb = r.optJSONObject("files")?.str("glb") != null,
        )
    }

    /** {"job_id": ...} from POST /api/scan and /api/scan/sample. */
    fun jobId(text: String): String = JSONObject(text).optString("job_id").ifEmpty { throw IllegalStateException(text) }
}

/** Normalises what the user typed into a base URL ending in "/". */
fun normalizeServerUrl(input: String): String {
    var s = input.trim()
    if (s.isEmpty()) return s
    if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
    return if (s.endsWith("/")) s else "$s/"
}

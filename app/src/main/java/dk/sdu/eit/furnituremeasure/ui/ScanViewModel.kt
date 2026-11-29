package dk.sdu.eit.furnituremeasure.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.ar.core.Config
import dk.sdu.eit.furnituremeasure.ar.DepthFrameSampler
import dk.sdu.eit.furnituremeasure.data.ScanRecord
import dk.sdu.eit.furnituremeasure.data.ScanRepository
import dk.sdu.eit.furnituremeasure.measure.BoxFit
import dk.sdu.eit.furnituremeasure.measure.Coverage
import dk.sdu.eit.furnituremeasure.measure.Measurement
import dk.sdu.eit.furnituremeasure.measure.ObjectSegmenter
import dk.sdu.eit.furnituremeasure.measure.OrientedBox
import dk.sdu.eit.furnituremeasure.measure.Stats
import dk.sdu.eit.furnituremeasure.measure.VoxelAccumulator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface ScanPhase {
    data object Initializing : ScanPhase
    data class Unsupported(val message: String) : ScanPhase
    data object Searching : ScanPhase
    data object Ready : ScanPhase
    data class Collecting(val progress: Float, val points: Int, val canFinish: Boolean) : ScanPhase
    data object Processing : ScanPhase
    data class Result(val measurement: Measurement) : ScanPhase
    data class Saved(val record: ScanRecord, val measurement: Measurement) : ScanPhase
}

data class ScanUiState(
    val phase: ScanPhase = ScanPhase.Initializing,
    val hint: String? = "Starting AR…",
    val depthView: Boolean = false,
    val depthMode: Config.DepthMode? = null,
    val message: String? = null,
)

/** The tapped point and the floor height known at that moment (null → estimated from the cloud later). */
class Target(val x: Float, val y: Float, val z: Float, val floorY: Float?)

/**
 * Scan state machine (docs/architecture.md §5). The GL thread calls the `on*` methods every frame and reads
 * the `@Volatile` fields; the UI observes [state]. StateFlow updates are thread-safe.
 */
class ScanViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ScanRepository(app.filesDir)
    private val _state = MutableStateFlow(ScanUiState())
    val state: StateFlow<ScanUiState> = _state

    val accumulator = VoxelAccumulator()
    @Volatile var target: Target? = null; private set
    @Volatile var renderBox: BoxFit? = null; private set
    @Volatile var renderObjectPoints: FloatArray? = null; private set

    private val cameraTrack = ArrayList<Float>()
    private var collectStartNs = 0L
    @Volatile private var finishRequested = false

    val isCollecting: Boolean get() = _state.value.phase is ScanPhase.Collecting

    // ---- called from the GL thread -------------------------------------------------------------

    fun onSessionResumed(depthMode: Config.DepthMode) {
        _state.update {
            if (depthMode == Config.DepthMode.DISABLED) {
                it.copy(phase = ScanPhase.Unsupported("This phone does not support the ARCore Depth API, so it cannot measure."), depthMode = depthMode, hint = null)
            } else if (it.phase is ScanPhase.Initializing) {
                it.copy(phase = ScanPhase.Searching, depthMode = depthMode, hint = "Move the phone slowly to find the floor")
            } else it.copy(depthMode = depthMode)
        }
    }

    fun onError(message: String) {
        Log.e(TAG, message)
        _state.update { it.copy(phase = ScanPhase.Unsupported(message), hint = null) }
    }

    fun onTracking(tracking: Boolean, hasFloor: Boolean, failureReason: String?) {
        val s = _state.value
        when (s.phase) {
            is ScanPhase.Initializing, is ScanPhase.Searching, is ScanPhase.Ready -> {
                val phase = if (tracking && hasFloor) ScanPhase.Ready else ScanPhase.Searching
                val hint = when {
                    !tracking -> failureReason ?: "Move the phone slowly"
                    !hasFloor -> "Point at the floor around the furniture"
                    else -> "Tap the furniture to measure it"
                }
                if (phase != s.phase || hint != s.hint) _state.update {
                    // Re-check inside the atomic update: another thread may have moved on (e.g. onError).
                    if (it.phase is ScanPhase.Initializing || it.phase is ScanPhase.Searching || it.phase is ScanPhase.Ready) it.copy(phase = phase, hint = hint) else it
                }
            }
            is ScanPhase.Collecting -> {
                val hint = if (tracking) "Walk slowly around the furniture" else (failureReason ?: "Tracking lost — move slowly")
                if (hint != s.hint) _state.update { if (it.phase is ScanPhase.Collecting) it.copy(hint = hint) else it }
            }
            else -> {}
        }
    }

    /** Starts collection at the tapped world point. Returns false if the app was not ready. */
    fun startCollecting(x: Float, y: Float, z: Float, floorY: Float?): Boolean {
        if (_state.value.phase !is ScanPhase.Ready) return false
        accumulator.clear()
        synchronized(cameraTrack) { cameraTrack.clear() }
        target = Target(x, y, z, floorY)
        renderBox = null
        renderObjectPoints = null
        finishRequested = false
        collectStartNs = System.nanoTime()
        _state.update { it.copy(phase = ScanPhase.Collecting(0f, 0, false), hint = "Walk slowly around the furniture", message = null) }
        Log.i(TAG, "collecting at (%.2f, %.2f, %.2f) floorY=%s".format(x, y, z, floorY))
        return true
    }

    fun collectingRegion(): DepthFrameSampler.Region {
        val t = target!!
        val floor = t.floorY
        return if (floor != null) DepthFrameSampler.Region(t.x, t.z, RADIUS_M, floor - 0.10f, floor + 2.5f)
        else DepthFrameSampler.Region(t.x, t.z, RADIUS_M, t.y - 1.5f, t.y + 2.0f)
    }

    fun onFrameSampled(cameraX: Float, cameraZ: Float, nowNs: Long) {
        synchronized(cameraTrack) { cameraTrack.add(cameraX); cameraTrack.add(cameraZ) }
        val elapsedMs = (nowNs - collectStartNs) / 1_000_000
        val progress = (elapsedMs.toFloat() / COLLECT_MS).coerceIn(0f, 1f)
        _state.update { s ->
            if (s.phase is ScanPhase.Collecting) s.copy(phase = ScanPhase.Collecting(progress, accumulator.size, elapsedMs >= MIN_FINISH_MS)) else s
        }
    }

    fun shouldFinishCollecting(nowNs: Long): Boolean {
        val elapsedMs = (nowNs - collectStartNs) / 1_000_000
        return elapsedMs >= COLLECT_MS || (finishRequested && elapsedMs >= MIN_FINISH_MS)
    }

    fun finishCollecting(photoJpeg: ByteArray?) {
        val t = target ?: return
        if (_state.value.phase !is ScanPhase.Collecting) return
        _state.update { it.copy(phase = ScanPhase.Processing, hint = "Measuring…") }
        val track = synchronized(cameraTrack) { cameraTrack.toFloatArray() }
        viewModelScope.launch(Dispatchers.Default) { process(t, track, photoJpeg) }
    }

    // ---- processing (docs/architecture.md §4) -----------------------------------------------------

    private fun process(t: Target, track: FloatArray, photoJpeg: ByteArray?) {
        val started = System.nanoTime()
        var raw = accumulator.snapshot(minFrames = 2)
        if (Stats.pointCount(raw) < 500) raw = accumulator.snapshot(minFrames = 1)
        if (tooFew(raw)) return fail("Too few depth points. Move closer, add light and try again.")

        val floorY = t.floorY ?: ObjectSegmenter.estimateFloorY(raw)
        val obj = ObjectSegmenter.segment(raw, floatArrayOf(t.x, t.y, t.z), floorY)
        if (tooFew(obj)) return fail("Could not isolate the furniture. Tap on it directly and keep it in view.")

        val fit = OrientedBox.fit(obj, floorY) ?: return fail("Could not fit a box. Please rescan.")
        val coverage = Coverage.degrees(track, t.x, t.z)
        val consistency = accumulator.consistency(3)
        val count = Stats.pointCount(obj)
        val measurement = Measurement(fit, obj, coverage, consistency, Measurement.confidence(count, coverage))
        pendingPhoto = photoJpeg
        renderBox = fit
        renderObjectPoints = obj
        Log.i(TAG, "result %d x %d x %d cm, %d pts (raw %d), coverage %d deg, consistency %.2f, %d ms".format(
            measurement.widthCm, measurement.depthCm, measurement.heightCm, count, Stats.pointCount(raw), coverage, consistency,
            (System.nanoTime() - started) / 1_000_000))
        _state.update { it.copy(phase = ScanPhase.Result(measurement), hint = null) }
    }

    private fun fail(message: String) {
        Log.w(TAG, "scan failed: $message")
        _state.update { it.copy(phase = ScanPhase.Ready, hint = "Tap the furniture to measure it", message = message) }
    }

    @Volatile private var pendingPhoto: ByteArray? = null

    // ---- UI actions ----------------------------------------------------------------------------

    fun requestFinish() { finishRequested = true }

    fun rescan() {
        renderBox = null
        renderObjectPoints = null
        target = null
        _state.update { it.copy(phase = ScanPhase.Ready, hint = "Tap the furniture to measure it", message = null) }
    }

    fun save(label: String) {
        val phase = _state.value.phase as? ScanPhase.Result ?: return
        if (saveJob?.isActive == true) return
        val photo = pendingPhoto
        saveJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val record = repo.save(phase.measurement, label.trim(), photo)
                _state.update { if (it.phase == phase) it.copy(phase = ScanPhase.Saved(record, phase.measurement), message = "Saved") else it }
            } catch (e: IOException) {
                Log.e(TAG, "save failed", e)
                _state.update { it.copy(message = "Could not save the scan: ${e.message}") }
            }
        }
    }

    private var saveJob: Job? = null

    fun toggleDepthView() = _state.update { it.copy(depthView = !it.depthView) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun tooFew(points: FloatArray) = Stats.pointCount(points) < MIN_OBJECT_POINTS

    companion object {
        const val TAG = "FurniScan"
        const val COLLECT_MS = 8_000L
        const val MIN_FINISH_MS = 3_000L
        const val RADIUS_M = 1.5f
        const val MIN_OBJECT_POINTS = 200
    }
}

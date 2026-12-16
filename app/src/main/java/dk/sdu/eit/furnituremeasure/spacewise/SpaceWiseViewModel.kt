package dk.sdu.eit.furnituremeasure.spacewise

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dk.sdu.eit.furnituremeasure.BuildConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface Phase {
    data object Idle : Phase
    data class Working(val text: String, val frac: Double) : Phase
    data class Failed(val message: String) : Phase
    data class Done(val result: ScanResult) : Phase
}

data class UiState(
    val serverUrl: String,
    val dark: Boolean,
    /** Developer mode: shows the actual (ground-truth) size of the examples and the error per dimension. */
    val devMode: Boolean = false,
    val health: Health = Health(ScannerState.Starting, ""),
    val samples: List<Sample>? = null,
    val samplesError: Boolean = false,
    val history: List<JobSummary>? = null,
    val historyError: Boolean = false,
    val knownHeight: String = "",
    val label: String = "",
    val picked: List<UploadItem> = emptyList(),
    val phase: Phase = Phase.Idle,
    /** Bumped whenever the progress or result card should scroll into view. */
    val focusTick: Int = 0,
) {
    val pickedText: String get() = when (picked.size) { 0 -> ""; 1 -> picked[0].name; else -> "${picked.size} photos selected" }
}

/** Same flow as scan/web/index.html: health every 10 s, job polling every 1 s, history every 15 s. */
class SpaceWiseViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("spacewise", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        UiState(
            serverUrl = prefs.getString("server", null) ?: BuildConfig.DEFAULT_SERVER_URL,
            dark = prefs.getBoolean("dark", false),
            devMode = prefs.getBoolean("dev", false),
        ),
    )
    val state: StateFlow<UiState> = _state

    var client = ScanClient(_state.value.serverUrl); private set
    private var pollJob: Job? = null

    init {
        viewModelScope.launch { while (isActive) { refreshHealth(); delay(10_000) } }
        viewModelScope.launch { while (isActive) { delay(15_000); refreshHistory() } }
        loadSamples(); refreshHistory()
    }

    fun setDark(on: Boolean) { prefs.edit().putBoolean("dark", on).apply(); _state.update { it.copy(dark = on) } }

    fun setDevMode(on: Boolean) { prefs.edit().putBoolean("dev", on).apply(); _state.update { it.copy(devMode = on) } }

    fun setServerUrl(input: String) {
        val url = normalizeServerUrl(input).ifEmpty { BuildConfig.DEFAULT_SERVER_URL }
        prefs.edit().putString("server", url).apply()
        client = ScanClient(url)
        _state.update { it.copy(serverUrl = url, samples = null, history = null, health = Health(ScannerState.Starting, "")) }
        viewModelScope.launch { refreshHealth() }
        loadSamples(); refreshHistory()
    }

    fun setKnownHeight(s: String) = _state.update { it.copy(knownHeight = s.filter { c -> c.isDigit() || c == '.' || c == ',' }.replace(',', '.')) }
    fun setLabel(s: String) = _state.update { it.copy(label = s) }

    suspend fun refreshHealth() {
        val h = runCatching { client.health() }.getOrElse { Health.OFFLINE }
        _state.update { it.copy(health = h) }
        if (h.state == ScannerState.Ready && (_state.value.samples.isNullOrEmpty())) loadSamples()
    }

    fun loadSamples() = viewModelScope.launch {
        runCatching { client.samples() }
            .onSuccess { s -> _state.update { it.copy(samples = s, samplesError = false) } }
            .onFailure { _state.update { it.copy(samplesError = true) } }
    }

    fun refreshHistory() = viewModelScope.launch {
        runCatching { client.jobs(25) }
            .onSuccess { j -> _state.update { it.copy(history = j.filter { x -> x.status in setOf("done", "error", "running", "queued") }, historyError = false) } }
            .onFailure { _state.update { it.copy(historyError = true) } }
    }

    /** A single video (recorded or picked) goes straight away; photos wait for "Measure". */
    fun onPicked(items: List<UploadItem>) {
        _state.update { it.copy(picked = items) }
        if (items.size == 1 && items[0].isVideo) upload()
    }

    fun upload() {
        val s = _state.value
        if (s.picked.isEmpty() || s.phase is Phase.Working) return
        showWorking("Uploading…", 0.0)
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            runCatching {
                client.upload(getApplication<Application>().contentResolver, s.picked, s.knownHeight, s.label) { f ->
                    _state.update { it.copy(phase = Phase.Working("Uploading… ${(f * 100).toInt()} %", f * 0.15)) }
                }
            }.onSuccess { id -> poll(id) }
             .onFailure { e -> fail(uploadError(e)) }
        }
    }

    fun measureSample(id: String) {
        showWorking("Starting…", 0.1)
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            runCatching { client.startSample(id) }.onSuccess { poll(it) }.onFailure { fail(it.message ?: "Couldn't start.") }
        }
    }

    fun openJob(j: JobSummary) {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            if (j.status == "done") {
                runCatching { client.job(j.jobId) }.onSuccess { (_, r) -> r?.let(::showResult) }
                    .onFailure { fail(it.message ?: "Couldn't open the scan.") }
            } else { showWorking("Working…", 0.2); poll(j.jobId) }
        }
    }

    private suspend fun poll(jobId: String) {
        while (true) {
            val res = runCatching { client.job(jobId) }.getOrNull()   // transient errors: keep polling
            if (res != null) {
                val (j, r) = res
                when {
                    j.status == "error" -> { fail(j.error ?: "Processing failed."); refreshHistory(); return }
                    j.status == "done" && r != null -> { showResult(r); refreshHistory(); return }
                    else -> _state.update { it.copy(phase = Phase.Working(STAGE_TEXT[j.stage] ?: "Working…", 0.15 + 0.85 * j.progress)) }
                }
            }
            delay(1000)
        }
    }

    private fun showWorking(text: String, frac: Double) =
        _state.update { it.copy(phase = Phase.Working(text, frac), focusTick = it.focusTick + 1) }
    private fun showResult(r: ScanResult) = _state.update { it.copy(phase = Phase.Done(r), focusTick = it.focusTick + 1) }
    private fun fail(msg: String) = _state.update { it.copy(phase = Phase.Failed("Couldn't measure this one. $msg")) }

    private fun uploadError(e: Throwable) = when (e) {
        is HttpException -> "The upload failed (${e.code}). ${e.message?.substringAfter(' ')?.substringAfter(' ') ?: ""}"
        else -> "The upload failed. Check your connection."
    }
}

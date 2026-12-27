package com.deadshot.ai.core.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Observable lifecycle for the single primary Libra TTS engine.
 *
 * Percent is milestone-based, not fabricated byte progress: it advances only
 * after a real phase (asset verification, each ONNX graph, frontend, warm-up)
 * has completed. While ONNX Runtime is inside Session construction the UI
 * should show the current phase and an indeterminate activity indicator.
 */
enum class LibraTtsPhase {
    NOT_INSTALLED,
    DOWNLOADING,
    VERIFYING_ASSETS,
    LOADING_TALKER,
    LOADING_PREDICTOR,
    LOADING_DECODER,
    INITIALIZING_FRONTEND,
    WARMING_UP,
    READY,
    ERROR
}

data class LibraTtsStatus(
    val phase: LibraTtsPhase = LibraTtsPhase.NOT_INSTALLED,
    val progressPercent: Int = 0,
    val phaseLabel: String = "Libra voice is not installed.",
    val isIndeterminate: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null
) {
    val downloadPercent: Int?
        get() = if (totalBytes > 0L) {
            ((downloadedBytes.coerceIn(0L, totalBytes) * 100L) / totalBytes).toInt()
        } else null
}

/**
 * Process-wide state observed by the voice settings and chat UI.
 * Download byte progress is reported by the persistent downloader; load
 * progress advances only when the corresponding runtime phase completes.
 */
object LibraTtsRuntimeStatusStore {
    private val mutable = MutableStateFlow(LibraTtsStatus())
    val state: StateFlow<LibraTtsStatus> = mutable.asStateFlow()

    @Synchronized
    fun downloading(downloadedBytes: Long, totalBytes: Long) {
        val safeTotal = totalBytes.coerceAtLeast(0L)
        val safeDownloaded = downloadedBytes.coerceAtLeast(0L).let {
            if (safeTotal > 0L) it.coerceAtMost(safeTotal) else it
        }
        val percent = if (safeTotal > 0L) {
            ((safeDownloaded * 100L) / safeTotal).toInt()
        } else 0
        mutable.value = LibraTtsStatus(
            phase = LibraTtsPhase.DOWNLOADING,
            progressPercent = percent,
            phaseLabel = if (safeTotal > 0L) {
                "Downloading Libra voice: $percent%"
            } else {
                "Downloading Libra voice…"
            },
            isIndeterminate = safeTotal <= 0L,
            downloadedBytes = safeDownloaded,
            totalBytes = safeTotal
        )
    }

    @Synchronized
    fun beginLoading() {
        mutable.value = LibraTtsStatus(
            phase = LibraTtsPhase.VERIFYING_ASSETS,
            progressPercent = 0,
            phaseLabel = "Verifying downloaded voice files…",
            isIndeterminate = true
        )
    }

    @Synchronized
    fun phaseStarted(phase: LibraTtsPhase) {
        require(phase in LOAD_PHASES) { "Not a Libra model-loading phase: $phase" }
        val completed = LOAD_PHASES.indexOf(phase)
        val percent = completed * 100 / LOAD_PHASES.size
        mutable.value = mutable.value.copy(
            phase = phase,
            progressPercent = percent,
            phaseLabel = phase.label(),
            isIndeterminate = true,
            errorMessage = null
        )
    }

    @Synchronized
    fun phaseCompleted(phase: LibraTtsPhase) {
        require(phase in LOAD_PHASES) { "Not a Libra model-loading phase: $phase" }
        val completed = LOAD_PHASES.indexOf(phase) + 1
        val percent = completed * 100 / LOAD_PHASES.size
        val next = LOAD_PHASES.getOrNull(completed)
        mutable.value = mutable.value.copy(
            phase = if (next == null) LibraTtsPhase.READY else phase,
            progressPercent = if (next == null) 100 else percent,
            phaseLabel = if (next == null) "Libra voice is ready." else phase.label(),
            isIndeterminate = next != null,
            errorMessage = null
        )
    }

    @Synchronized
    fun failed(message: String) {
        mutable.value = mutable.value.copy(
            phase = LibraTtsPhase.ERROR,
            phaseLabel = "Libra voice setup failed.",
            isIndeterminate = false,
            errorMessage = message
        )
    }

    @Synchronized
    fun reset() {
        mutable.value = LibraTtsStatus()
    }

    private fun LibraTtsPhase.label(): String = when (this) {
        LibraTtsPhase.VERIFYING_ASSETS -> "Verifying voice files…"
        LibraTtsPhase.LOADING_TALKER -> "Loading speech model (talker)…"
        LibraTtsPhase.LOADING_PREDICTOR -> "Loading speech predictor…"
        LibraTtsPhase.LOADING_DECODER -> "Loading audio decoder…"
        LibraTtsPhase.INITIALIZING_FRONTEND -> "Preparing Bengali and English text frontend…"
        LibraTtsPhase.WARMING_UP -> "Warming up voice engine…"
        else -> name
    }

    private val LOAD_PHASES = listOf(
        LibraTtsPhase.VERIFYING_ASSETS,
        LibraTtsPhase.LOADING_TALKER,
        LibraTtsPhase.LOADING_PREDICTOR,
        LibraTtsPhase.LOADING_DECODER,
        LibraTtsPhase.INITIALIZING_FRONTEND,
        LibraTtsPhase.WARMING_UP
    )
}

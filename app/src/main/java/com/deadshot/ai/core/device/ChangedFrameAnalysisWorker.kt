package com.deadshot.ai.core.device

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Bounded latest-only changed-frame OCR worker; raw frames remain on-device and are wiped. */
class ChangedFrameAnalysisWorker(
    private val recognize: suspend (ByteArray) -> LocalScreenOcrResult,
    private val isSessionActive: () -> Boolean,
    private val onResult: (capturedAtEpochMillis: Long, result: LocalScreenOcrResult) -> Unit,
    private val onError: (capturedAtEpochMillis: Long, message: String) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : AutoCloseable {
    private data class PendingFrame(val bytes: ByteArray, val capturedAtEpochMillis: Long)
    private val lock = Any()
    private var pending: PendingFrame? = null
    private var worker: Job? = null
    private var closed = false

    /** Takes ownership of jpegBytes. */
    fun submit(jpegBytes: ByteArray, capturedAtEpochMillis: Long) {
        if (jpegBytes.isEmpty() || !isSessionActive()) {
            jpegBytes.fill(0)
            return
        }
        synchronized(lock) {
            if (closed) {
                jpegBytes.fill(0)
                return
            }
            pending?.bytes?.fill(0)
            pending = PendingFrame(jpegBytes, capturedAtEpochMillis)
            if (worker?.isActive != true) worker = scope.launch { drain() }
        }
    }

    private suspend fun drain() {
        while (true) {
            val frame = synchronized(lock) {
                val next = pending
                pending = null
                if (next == null) worker = null
                next
            } ?: return
            try {
                if (isSessionActive()) {
                    val result = recognize(frame.bytes)
                    if (isSessionActive()) onResult(frame.capturedAtEpochMillis, result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (isSessionActive()) onError(frame.capturedAtEpochMillis, error.message ?: "Changed-frame OCR failed.")
            } finally {
                frame.bytes.fill(0)
            }
        }
    }

    fun clearPending() {
        synchronized(lock) {
            pending?.bytes?.fill(0)
            pending = null
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            pending?.bytes?.fill(0)
            pending = null
            worker?.cancel()
            worker = null
        }
        scope.cancel()
    }
}

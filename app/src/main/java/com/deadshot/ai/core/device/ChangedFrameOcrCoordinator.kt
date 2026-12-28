package com.deadshot.ai.core.device

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Serial, latest-frame-wins OCR worker for MediaProjection change events.
 * It never queues an unbounded frame backlog and wipes every copied frame.
 */
class ChangedFrameOcrCoordinator(
    private val scope: CoroutineScope,
    private val isSharing: () -> Boolean,
    private val latestFrameCopy: () -> ByteArray?,
    private val latestFrameTimestamp: () -> Long?,
    private val recognize: suspend (ByteArray) -> LocalScreenOcrResult,
    private val publish: (LocalScreenOcrResult) -> Unit,
    private val publishError: (String) -> Unit
) {
    private val workerActive = AtomicBoolean(false)
    @Volatile private var lastProcessedTimestamp: Long = 0L

    /** Takes ownership of the incoming frame and clears it before returning. */
    fun onChangedFrame(frame: ByteArray) {
        frame.fill(0)
        scheduleLatest()
    }

    private fun scheduleLatest() {
        if (!isSharing() || !workerActive.compareAndSet(false, true)) return
        scope.launch {
            try {
                while (isSharing()) {
                    val capturedAt = latestFrameTimestamp() ?: break
                    if (capturedAt <= lastProcessedTimestamp) break
                    val frame = latestFrameCopy() ?: break
                    try {
                        if (!isSharing()) break
                        val result = recognize(frame)
                        // If a newer frame arrived during OCR, discard this stale result
                        // and immediately analyse only the newest retained frame.
                        if (isSharing() && latestFrameTimestamp() == capturedAt) {
                            publish(result)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (isSharing() && latestFrameTimestamp() == capturedAt) {
                            publishError(error.message ?: "Changed-frame OCR failed.")
                        }
                    } finally {
                        frame.fill(0)
                    }
                    lastProcessedTimestamp = capturedAt
                }
            } finally {
                workerActive.set(false)
                if (isSharing() && (latestFrameTimestamp() ?: 0L) > lastProcessedTimestamp) {
                    scheduleLatest()
                }
            }
        }
    }
}

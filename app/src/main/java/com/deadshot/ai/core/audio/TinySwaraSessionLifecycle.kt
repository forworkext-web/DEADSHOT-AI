package com.deadshot.ai.core.audio

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Coordinates native inference with runtime shutdown.
 *
 * Inference holds a shared lock for the complete ONNX run/result-consumption
 * window. Closing marks the runtime unavailable before waiting for active
 * calls, then closes the native session under the exclusive lock.
 */
internal class TinySwaraSessionLifecycle {
    private val closed = AtomicBoolean(false)
    private val lock = ReentrantReadWriteLock()

    val isClosed: Boolean
        get() = closed.get()

    fun <T> withSession(block: () -> T): T = lock.read {
        check(!closed.get()) { "Tiny-Swara runtime is closed." }
        block()
    }

    fun close(closeSession: () -> Unit) {
        if (closed.compareAndSet(false, true)) {
            lock.write { closeSession() }
        }
    }
}

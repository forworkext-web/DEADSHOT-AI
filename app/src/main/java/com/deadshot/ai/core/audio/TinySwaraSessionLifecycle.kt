package com.deadshot.ai.core.audio

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Coordinates ONNX inference/result consumption with native session shutdown. */
internal class TinySwaraSessionLifecycle {
    private val closed = AtomicBoolean(false)
    private val lock = ReentrantReadWriteLock()

    val isClosed: Boolean
        get() = closed.get()

    fun <T> withSession(block: () -> T): T {
        // Reject after close before waiting for the read lock: a writer may
        // already be queued while an older inference is still draining.
        check(!closed.get()) { "Tiny-Swara runtime is closed." }
        return lock.read {
            // Close may win the race after the optimistic check but before the
            // read lock is acquired, so re-check while holding the lock.
            check(!closed.get()) { "Tiny-Swara runtime is closed." }
            block()
        }
    }

    fun close(closeSession: () -> Unit) {
        if (closed.compareAndSet(false, true)) lock.write { closeSession() }
    }
}

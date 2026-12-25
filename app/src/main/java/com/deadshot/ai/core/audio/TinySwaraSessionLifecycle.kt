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

    fun <T> withSession(block: () -> T): T = lock.read {
        check(!closed.get()) { "Tiny-Swara runtime is closed." }
        block()
    }

    fun close(closeSession: () -> Unit) {
        if (closed.compareAndSet(false, true)) lock.write { closeSession() }
    }
}

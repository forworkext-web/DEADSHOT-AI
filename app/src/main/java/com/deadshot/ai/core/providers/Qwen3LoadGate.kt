package com.deadshot.ai.core.providers

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes local-model load requests and skips duplicate native loads when the
 * expected model is already ready. A failed load does not mark the model ready;
 * after an explicit unload, the next request can load it again.
 *
 * The caller must share this mutex with the engine's other lifecycle operations.
 */
internal suspend fun Mutex.withLoadedModelGuard(
    isModelLoaded: () -> Boolean,
    load: suspend () -> Unit
) {
    withLock {
        if (!isModelLoaded()) load()
    }
}

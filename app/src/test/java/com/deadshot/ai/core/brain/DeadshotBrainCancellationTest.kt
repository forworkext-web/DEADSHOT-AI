package com.deadshot.ai.core.brain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DeadshotBrainCancellationTest {
    @Test
    fun stopRequestIsForwardedToTheActiveLocalProvider() = runBlocking {
        val provider = CancellableLocalProvider()
        val brain = DeadshotBrain(modelRouter = ModelRouter(listOf(provider)))
        val generation = async(Dispatchers.Default) {
            brain.generate(ModelRequest(prompt = "Explain the solar system."))
        }

        provider.started.await()
        brain.cancelCurrentGeneration()

        val cancellation = try {
            generation.await()
            null
        } catch (error: CancellationException) {
            error
        }

        assertTrue("The provider cancellation must terminate the active generation.", cancellation != null)
        assertEquals(1, provider.cancelCalls.get())
    }

    @Test
    fun oneFinishedConcurrentCallDoesNotRemoveAnotherCallsCancellationTarget() = runBlocking {
        val provider = TwoCallLocalProvider()
        val brain = DeadshotBrain(modelRouter = ModelRouter(listOf(provider)))
        val first = async(Dispatchers.Default) { brain.generate(ModelRequest(prompt = "First request.")) }
        val second = async(Dispatchers.Default) { brain.generate(ModelRequest(prompt = "Second request.")) }

        provider.firstStarted.await()
        provider.secondStarted.await()

        brain.cancelCurrentGeneration()
        val firstFailure = runCatching { first.await() }.exceptionOrNull()
        assertTrue(firstFailure is CancellationException)

        // The first provider call has now unregistered. The second must remain
        // cancellable until its own finally block removes the final reference.
        brain.cancelCurrentGeneration()
        val secondFailure = runCatching { second.await() }.exceptionOrNull()
        assertTrue(secondFailure is CancellationException)
        assertEquals(2, provider.cancelCalls.get())
    }

    private class TwoCallLocalProvider : ModelProvider {
        override val id: String = "local-qwen3-1.7b"
        override val supportsPersonalData: Boolean = true
        override val isLocal: Boolean = true
        override val isReady: Boolean = true
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        private val firstCancelled = CompletableDeferred<Unit>()
        private val secondCancelled = CompletableDeferred<Unit>()
        private val callCount = AtomicInteger(0)
        val cancelCalls = AtomicInteger(0)

        override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
            when (callCount.getAndIncrement()) {
                0 -> {
                    firstStarted.complete(Unit)
                    firstCancelled.await()
                }
                else -> {
                    secondStarted.complete(Unit)
                    secondCancelled.await()
                }
            }
            throw CancellationException("Generation stopped by owner.")
        }

        override fun cancelCurrentGeneration() {
            when (cancelCalls.incrementAndGet()) {
                1 -> firstCancelled.complete(Unit)
                2 -> secondCancelled.complete(Unit)
            }
        }
    }

    private class CancellableLocalProvider : ModelProvider {
        override val id: String = "local-qwen3-1.7b"
        override val supportsPersonalData: Boolean = true
        override val isLocal: Boolean = true
        override val isReady: Boolean = true
        val started = CompletableDeferred<Unit>()
        private val cancelled = CompletableDeferred<Unit>()
        val cancelCalls = AtomicInteger(0)

        override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
            started.complete(Unit)
            cancelled.await()
            throw CancellationException("Generation stopped by owner.")
        }

        override fun cancelCurrentGeneration() {
            cancelCalls.incrementAndGet()
            cancelled.complete(Unit)
        }
    }
}

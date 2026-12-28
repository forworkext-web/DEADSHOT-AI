package com.deadshot.ai.core.device

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangedFrameAnalysisWorkerTest {
    @Test fun onlyNewestPendingFrameIsAnalyzedAndFramesAreWiped() = runBlocking {
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val thirdFinished = CompletableDeferred<Unit>()
        val analyzed = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val scope = kotlinx.coroutines.CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val worker = ChangedFrameAnalysisWorker(
            recognize = { bytes ->
                val value = bytes[0].toInt()
                if (value == 1) {
                    firstStarted.complete(Unit)
                    releaseFirst.await()
                }
                analyzed += value
                LocalScreenOcrResult("frame-$value", 90, "ben+eng")
            },
            isSessionActive = { true },
            onResult = { _, result -> if (result.text == "frame-3") thirdFinished.complete(Unit) },
            onError = { _, message -> throw AssertionError(message) },
            scope = scope
        )
        val first = byteArrayOf(1)
        worker.submit(first, 1L)
        withTimeout(2_000) { firstStarted.await() }
        val second = byteArrayOf(2)
        val third = byteArrayOf(3)
        worker.submit(second, 2L)
        worker.submit(third, 3L)
        assertEquals(0, second[0].toInt())
        releaseFirst.complete(Unit)
        withTimeout(2_000) { thirdFinished.await() }
        assertEquals(listOf(1, 3), analyzed.toList())
        assertEquals(0, first[0].toInt())
        assertEquals(0, third[0].toInt())
        worker.close()
        scope.cancel()
    }

    @Test fun inactiveSessionWipesIncomingFrameWithoutRecognition() = runBlocking {
        var recognized = false
        val worker = ChangedFrameAnalysisWorker(
            recognize = { recognized = true; LocalScreenOcrResult("", 0, "ben+eng") },
            isSessionActive = { false },
            onResult = { _, _ -> },
            onError = { _, _ -> }
        )
        val frame = byteArrayOf(9, 8, 7)
        worker.submit(frame, 1L)
        assertFalse(recognized)
        assertTrue(frame.all { it == 0.toByte() })
        worker.close()
    }
}

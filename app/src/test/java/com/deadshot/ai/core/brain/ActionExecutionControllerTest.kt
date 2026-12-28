package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionExecutionControllerTest {
    @Test fun foregroundUiActionsAreSerialized() = runBlocking {
        val controller = ActionExecutionController()
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()

        val first = launch {
            controller.execute("ui-action-1", ActionKind.NAVIGATE_UI) {
                firstStarted.complete(Unit)
                releaseFirst.await()
            }
        }
        firstStarted.await()
        val second = launch {
            controller.execute("ui-action-2", ActionKind.SCROLL_OR_SEARCH) {
                secondStarted.complete(Unit)
            }
        }

        assertFalse(secondStarted.isCompleted)
        releaseFirst.complete(Unit)
        first.join()
        second.join()
        assertTrue(secondStarted.isCompleted)
        assertEquals(0, controller.activeTaskCount())
    }

    @Test fun ownerCancellationCancelsTheTargetedAction() = runBlocking {
        val controller = ActionExecutionController()
        val started = CompletableDeferred<Unit>()
        val job = launch {
            controller.execute("cancel-me", ActionKind.INTERACT_WITH_UI) {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        assertTrue(controller.cancel("cancel-me"))
        job.join()
        assertFalse(controller.cancel("cancel-me"))
        assertEquals(0, controller.activeTaskCount())
    }

    @Test fun stopAllCancelsEveryActiveExecution() = runBlocking {
        val controller = ActionExecutionController()
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val first = launch {
            controller.execute("cancel-all-1", ActionKind.INTERACT_WITH_UI) {
                firstStarted.complete(Unit)
                awaitCancellation()
            }
        }
        val second = launch {
            controller.execute("cancel-all-2", ActionKind.READ_LOCAL_FILE) {
                secondStarted.complete(Unit)
                awaitCancellation()
            }
        }
        firstStarted.await()
        secondStarted.await()
        assertEquals(2, controller.cancelAll())
        first.join()
        second.join()
        assertEquals(0, controller.activeTaskCount())
    }

    @Test fun independentReadTasksAreNotGloballySerialized() = runBlocking {
        val controller = ActionExecutionController()
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = launch {
            controller.execute("read-1", ActionKind.READ_LOCAL_FILE) {
                firstStarted.complete(Unit)
                release.await()
            }
        }
        firstStarted.await()
        val second = launch {
            controller.execute("read-2", ActionKind.READ_CONNECTED_ACCOUNT) {
                secondStarted.complete(Unit)
            }
        }
        second.join()
        assertTrue(secondStarted.isCompleted)
        release.complete(Unit)
        first.join()
    }
}

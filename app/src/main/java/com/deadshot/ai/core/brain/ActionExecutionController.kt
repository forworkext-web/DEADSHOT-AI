package com.deadshot.ai.core.brain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import com.deadshot.ai.core.workflow.ExecutionClock
import com.deadshot.ai.core.workflow.ExecutionMetricsStore

data class ActionExecutionSnapshot(
    val activeTaskId: String? = null, val waitingCount: Int = 0,
    val lastCompletedTaskId: String? = null, val lastStatus: TaskStatus? = null,
    val isPaused: Boolean = false,
    val lastUpdatedAtEpochMillis: Long = System.currentTimeMillis()
)

/** Serializes side-effecting tasks and permits nested skills without mutex deadlock. */
class ActionExecutionController(private val maxQueuedTasks: Int = 8) {
    private val mutex = Mutex()
    private val waiting = AtomicInteger(0)
    private val activeTask = AtomicReference<String?>(null)
    private val activeJob = AtomicReference<Job?>(null)
    private val executionJobs = ConcurrentHashMap.newKeySet<Job>()
    private val paused = MutableStateFlow(false)
    private val mutableSnapshot = MutableStateFlow(ActionExecutionSnapshot())
    val snapshot: StateFlow<ActionExecutionSnapshot> = mutableSnapshot.asStateFlow()
    private class Owner(val controller: ActionExecutionController) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<Owner>
    }

    suspend fun execute(task: BrainTask, ownerApproved: Boolean, operation: suspend () -> BrainTaskResult): BrainTaskResult {
        if (currentCoroutineContext()[Owner]?.controller === this) {
            awaitIfResumed()
            val nested = FastDecisionEngine.decide(FastDecisionInput(task, ownerApproved, waiting.get(), maxQueuedTasks))
            return when (nested.disposition) {
                FastDecisionDisposition.BLOCKED -> BrainTaskResult(task.id, TaskStatus.BLOCKED, nested.reason)
                FastDecisionDisposition.NEEDS_APPROVAL -> BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, nested.reason)
                FastDecisionDisposition.EXECUTE -> operation()
            }
        }
        val currentJob = currentCoroutineContext()[Job]
        if (currentJob != null) executionJobs.add(currentJob)
        val queuedAtNanos = System.nanoTime()
        val depth = waiting.incrementAndGet()
        publishSnapshot()
        val decision = FastDecisionEngine.decide(FastDecisionInput(task, ownerApproved, depth, maxQueuedTasks))
        if (decision.disposition != FastDecisionDisposition.EXECUTE) {
            waiting.decrementAndGet()
            currentJob?.let(executionJobs::remove)
            publishSnapshot()
            val status = if (decision.disposition == FastDecisionDisposition.NEEDS_APPROVAL) TaskStatus.NEEDS_APPROVAL else TaskStatus.BLOCKED
            return BrainTaskResult(task.id, status, decision.reason)
        }
        var released = false
        try {
            return mutex.withLock {
                waiting.decrementAndGet()
                released = true
                awaitIfResumed()
                val dispatchMillis = (System.nanoTime() - queuedAtNanos) / 1_000_000L
                ExecutionMetricsStore.record(ExecutionClock.DISPATCH, dispatchMillis, true)
                val job = currentCoroutineContext()[Job]
                activeTask.set(task.id)
                activeJob.set(job)
                publishSnapshot()
                val appResponseStartedAt = System.nanoTime()
                try {
                    val result = withContext(Owner(this)) { operation() }
                    ExecutionMetricsStore.record(
                        ExecutionClock.APP_RESPONSE,
                        (System.nanoTime() - appResponseStartedAt) / 1_000_000L,
                        result.status == TaskStatus.SUCCEEDED
                    )
                    recordCompletion(result)
                    result
                } catch (error: Exception) {
                    ExecutionMetricsStore.record(
                        ExecutionClock.APP_RESPONSE,
                        (System.nanoTime() - appResponseStartedAt) / 1_000_000L,
                        false
                    )
                    throw error
                } finally {
                    activeTask.compareAndSet(task.id, null)
                    activeJob.compareAndSet(job, null)
                    publishSnapshot()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            if (!released) waiting.decrementAndGet()
            currentJob?.let(executionJobs::remove)
            publishSnapshot()
        }
    }

    fun pauseActiveExecution(): Boolean {
        val hasWork = activeTask.get() != null || waiting.get() > 0
        if (hasWork) paused.value = true
        publishSnapshot()
        return hasWork
    }

    fun resumeActiveExecution(): Boolean {
        val wasPaused = paused.value
        paused.value = false
        publishSnapshot()
        return wasPaused
    }

    private suspend fun awaitIfResumed() {
        paused.first { isPaused -> !isPaused }
    }

    fun cancelActiveExecution(): Boolean {
        val jobs = executionJobs.filter { it.isActive }
        if (jobs.isEmpty()) return false
        jobs.forEach { job ->
            job.cancel(CancellationException("The owner stopped the active DEADSHOT action or queued task."))
        }
        paused.value = false
        publishSnapshot()
        return true
    }
    fun recordCompletion(result: BrainTaskResult) {
        mutableSnapshot.value = mutableSnapshot.value.copy(
            lastCompletedTaskId = result.taskId, lastStatus = result.status,
            lastUpdatedAtEpochMillis = System.currentTimeMillis()
        )
    }
    private fun publishSnapshot() {
        mutableSnapshot.value = mutableSnapshot.value.copy(
            activeTaskId = activeTask.get(), waitingCount = waiting.get().coerceAtLeast(0),
            isPaused = paused.value,
            lastUpdatedAtEpochMillis = System.currentTimeMillis()
        )
    }
}

package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionRiskPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

enum class ActionExecutionMode { DRY_RUN, GUIDE, ASSISTED, BACKGROUND }
enum class ActionExecutionState { IDLE, QUEUED, RUNNING, CANCELLED }

data class ActionExecutionSnapshot(
    val state: ActionExecutionState = ActionExecutionState.IDLE,
    val activeTaskId: String? = null,
    val queuedCount: Int = 0,
    val startedAtEpochMillis: Long? = null,
    val lastResultStatus: TaskStatus? = null
)

/**
 * Single execution gate for skill actions. It serializes side effects, applies
 * mode-specific restrictions before dispatch, and exposes a cancellable active job.
 */
class ActionExecutionController(private val metrics: ExecutionMetricsRecorder = ExecutionMetricsRecorder()) {
    private val executionMutex = Mutex()
    private val waiting = AtomicInteger(0)
    private val mutableSnapshot = MutableStateFlow(ActionExecutionSnapshot())
    val snapshot: StateFlow<ActionExecutionSnapshot> = mutableSnapshot.asStateFlow()
    @Volatile private var activeJob: Job? = null

    suspend fun execute(
        task: BrainTask,
        mode: ActionExecutionMode,
        ownerApproved: Boolean,
        dispatch: suspend () -> BrainTaskResult
    ): BrainTaskResult {
        val approval = ActionRiskPolicy.decision(task.actionKind)
        when {
            mode == ActionExecutionMode.DRY_RUN ->
                return BrainTaskResult(task.id, TaskStatus.BLOCKED, "DRY_RUN: action was inspected but not executed.")
            mode == ActionExecutionMode.GUIDE ->
                return BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, "GUIDE: no device or external action was executed.")
            mode == ActionExecutionMode.BACKGROUND && approval.required ->
                return BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, "BACKGROUND mode blocks sensitive, destructive or unknown actions until foreground owner approval.")
            approval.required && !ownerApproved ->
                return BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, approval.reason)
        }

        waiting.incrementAndGet()
        var entered = false
        try {
            return executionMutex.withLock {
                entered = true
                waiting.decrementAndGet()
                val job = currentCoroutineContext()[Job]
                activeJob = job
                mutableSnapshot.value = ActionExecutionSnapshot(
                    state = ActionExecutionState.RUNNING,
                    activeTaskId = task.id,
                    queuedCount = waiting.get().coerceAtLeast(0),
                    startedAtEpochMillis = System.currentTimeMillis()
                )
                val dispatchStarted = System.nanoTime()
                try {
                    dispatch().also { result ->
                        mutableSnapshot.value = ActionExecutionSnapshot(
                            state = ActionExecutionState.IDLE,
                            queuedCount = waiting.get().coerceAtLeast(0),
                            lastResultStatus = result.status
                        )
                    }
                } catch (cancelled: CancellationException) {
                    mutableSnapshot.value = ActionExecutionSnapshot(
                        state = ActionExecutionState.CANCELLED,
                        queuedCount = waiting.get().coerceAtLeast(0),
                        lastResultStatus = TaskStatus.BLOCKED
                    )
                    throw cancelled
                } finally {
                    metrics.record(task.id, ExecutionClock.DISPATCH, ((System.nanoTime() - dispatchStarted) / 1_000_000L).coerceAtLeast(0L))
                    activeJob = null
                    if (mutableSnapshot.value.state == ActionExecutionState.RUNNING) {
                        mutableSnapshot.value = ActionExecutionSnapshot(
                            state = ActionExecutionState.IDLE,
                            queuedCount = waiting.get().coerceAtLeast(0)
                        )
                    }
                }
            }
        } finally {
            if (!entered) waiting.decrementAndGet()
            if (waiting.get() > 0 && mutableSnapshot.value.state == ActionExecutionState.IDLE) {
                mutableSnapshot.value = mutableSnapshot.value.copy(
                    state = ActionExecutionState.QUEUED,
                    queuedCount = waiting.get()
                )
            }
        }
    }

    fun cancelActive(): Boolean {
        val job = activeJob ?: return false
        job.cancel(CancellationException("Owner interrupted the active DEADSHOT action."))
        return true
    }
}

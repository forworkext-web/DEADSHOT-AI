package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionRiskPolicy

enum class FastCommandIntent { STOP, PAUSE, RESUME, APPROVE, DENY, NONE }
enum class FastDecisionDisposition { EXECUTE, NEEDS_APPROVAL, BLOCKED }
data class FastDecision(val disposition: FastDecisionDisposition, val reason: String, val queueDepth: Int)
data class FastDecisionInput(
    val task: BrainTask, val ownerApproved: Boolean, val queueDepth: Int = 0,
    val maxQueueDepth: Int = 8, val targetMatchCount: Int? = null, val targetStable: Boolean = true
)
object FastDecisionEngine {
    fun classifyCommand(instruction: String): FastCommandIntent {
        val value = instruction.trim().lowercase()
        if (value.isEmpty() || value.length > 160) return FastCommandIntent.NONE
        return when {
            value.matches(Regex("""^(?:stop|cancel|abort|halt)(?:\s+(?:the\s+)?(?:current\s+)?(?:task|action|job|operation|execution))?[.!]?$""")) ||
                value.matches(Regex("""^(?:থামাও|বন্ধ করো|বাতিল করো|কাজ বন্ধ করো|চালানো বন্ধ করো)[.!]?$""")) -> FastCommandIntent.STOP
            value.matches(Regex("""^(?:pause|hold)(?:\s+(?:the\s+)?(?:current\s+)?(?:task|job|operation))?[.!]?$""")) ||
                value.matches(Regex("""^(?:বিরতি দাও|পজ করো|সাময়িক বন্ধ করো|সাময়িক বন্ধ করো)[.!]?$""")) -> FastCommandIntent.PAUSE
            value.matches(Regex("""^(?:resume|continue)(?:\s+(?:the\s+)?(?:task|job|operation))?[.!]?$""")) ||
                value.matches(Regex("""^(?:আবার চালাও|চালিয়ে যাও|চালিয়ে যাও|পুনরায় শুরু করো|পুনরায় শুরু করো)[.!]?$""")) -> FastCommandIntent.RESUME
            value.matches(Regex("""^(?:approve|confirm|yes,?\s+proceed)[.!]?$""")) ||
                value.matches(Regex("""^(?:অনুমোদন দিচ্ছি|অনুমোদন করো|হ্যাঁ,?\s+চালাও)[.!]?$""")) -> FastCommandIntent.APPROVE
            value.matches(Regex("""^(?:deny|reject|no,?\s+do\s+not)[.!]?$""")) ||
                value.matches(Regex("""^(?:অনুমোদন নয়|অনুমোদন নয়|না,?\s+করো না)[.!]?$""")) -> FastCommandIntent.DENY
            else -> FastCommandIntent.NONE
        }
    }
    fun decide(input: FastDecisionInput): FastDecision {
        val task = input.task
        if (task.id.isBlank() || task.skillId.isBlank() || task.instruction.isBlank())
            return FastDecision(FastDecisionDisposition.BLOCKED, "Task identity, skill or instruction is empty.", input.queueDepth)
        if (task.instruction.length > 16_000)
            return FastDecision(FastDecisionDisposition.BLOCKED, "Task instruction exceeds the execution limit.", input.queueDepth)
        if (input.maxQueueDepth !in 1..64 || input.queueDepth > input.maxQueueDepth)
            return FastDecision(FastDecisionDisposition.BLOCKED, "Action queue is full; no new action was started.", input.queueDepth)
        if (!input.targetStable || (input.targetMatchCount != null && input.targetMatchCount != 1))
            return FastDecision(FastDecisionDisposition.BLOCKED, "The UI target is stale or ambiguous; refresh the screen before acting.", input.queueDepth)
        val requiresApproval = task.requiresApproval || ActionRiskPolicy.decision(task.actionKind).required
        if (requiresApproval && !input.ownerApproved)
            return FastDecision(FastDecisionDisposition.NEEDS_APPROVAL, "The action requires a separate owner approval.", input.queueDepth)
        return FastDecision(FastDecisionDisposition.EXECUTE, "Host policy permits this bounded action.", input.queueDepth)
    }
}

package com.deadshot.ai.core.brain

/**
 * Small, deterministic device-readiness evaluator. It reads only aggregate
 * device health supplied by the host; it never inspects notifications, apps,
 * screen contents, files or microphone data.
 */
data class DeviceHealthSnapshot(
    val masterBrainReady: Boolean,
    val accessibilityConnected: Boolean,
    val batteryPercent: Int? = null,
    val availableMemoryBytes: Long? = null,
    val lowMemory: Boolean = false,
    val pendingBoardTasks: Int = 0,
    val retryingBoardTasks: Int = 0,
    val activeBoardMode: String? = null
)

enum class ProactiveInsightPriority { HIGH, NORMAL, INFO }

data class ProactiveInsight(
    val id: String,
    val priority: ProactiveInsightPriority,
    val message: String
)

object ProactiveIntelligenceEngine {
    private const val LOW_BATTERY_PERCENT = 15
    private const val LOW_AVAILABLE_MEMORY_BYTES = 384L * 1024L * 1024L
    private const val MAX_INSIGHTS = 7
    private const val MAX_CONTEXT_CHARS = 700

    fun evaluate(snapshot: DeviceHealthSnapshot): List<ProactiveInsight> = buildList {
        if (!snapshot.masterBrainReady) {
            add(ProactiveInsight(
                "master_brain_unavailable",
                ProactiveInsightPriority.HIGH,
                "The local Qwen Master Brain is not currently ready. Do not imply offline reasoning or phone automation is available."
            ))
        }
        if (snapshot.lowMemory ||
            snapshot.availableMemoryBytes?.let { it in 1L until LOW_AVAILABLE_MEMORY_BYTES } == true
        ) {
            add(ProactiveInsight(
                "low_device_memory",
                ProactiveInsightPriority.HIGH,
                "Available device memory is low. Avoid loading additional models or starting memory-heavy tasks."
            ))
        }
        if (snapshot.batteryPercent?.let { it in 0..LOW_BATTERY_PERCENT } == true) {
            add(ProactiveInsight(
                "low_battery",
                ProactiveInsightPriority.NORMAL,
                "Battery is low. Prefer short, foreground tasks and avoid unnecessary background processing."
            ))
        }
        if (snapshot.retryingBoardTasks > 0) {
            add(ProactiveInsight(
                "retrying_board_tasks",
                ProactiveInsightPriority.HIGH,
                "${snapshot.retryingBoardTasks} Board task(s) are waiting for provider or network recovery. Check task reports and retry status."
            ))
        }
        if (snapshot.pendingBoardTasks > 0) {
            add(ProactiveInsight(
                "pending_board_tasks",
                ProactiveInsightPriority.NORMAL,
                "${snapshot.pendingBoardTasks} Board task(s) are unfinished. Review their reports and issue the next owner instruction when ready."
            ))
        }
        if (snapshot.activeBoardMode != null) {
            add(ProactiveInsight(
                "active_board_meeting",
                ProactiveInsightPriority.INFO,
                "${snapshot.activeBoardMode} Board Meeting is active. All three members can receive ordinary conversation turns."
            ))
        }
        if (!snapshot.accessibilityConnected) {
            add(ProactiveInsight(
                "phone_control_unavailable",
                ProactiveInsightPriority.INFO,
                "DEADSHOT Accessibility is not connected. Explain that phone-control actions are unavailable if the owner asks for them."
            ))
        }
    }.sortedWith(
        compareBy<ProactiveInsight> { it.priority.ordinal }.thenBy { it.id }
    ).take(MAX_INSIGHTS)

    fun toPromptContext(insights: List<ProactiveInsight>): String {
        if (insights.isEmpty()) return ""
        return insights.joinToString(" | ") { "${it.id}: ${it.message}" }.take(MAX_CONTEXT_CHARS)
    }
}

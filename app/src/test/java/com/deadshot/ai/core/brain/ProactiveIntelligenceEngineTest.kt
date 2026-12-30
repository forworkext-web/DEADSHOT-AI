package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProactiveIntelligenceEngineTest {
    @Test
    fun reportsOnlyRelevantAggregateReadinessSignals() {
        val insights = ProactiveIntelligenceEngine.evaluate(
            DeviceHealthSnapshot(
                masterBrainReady = false,
                accessibilityConnected = false,
                batteryPercent = 10,
                availableMemoryBytes = 128L * 1024L * 1024L
            )
        )
        assertEquals(4, insights.size)
        assertEquals(ProactiveInsightPriority.HIGH, insights.first().priority)
        assertTrue(insights.any { it.id == "low_device_memory" })
        assertTrue(insights.any { it.id == "low_battery" })
    }

    @Test
    fun boardTaskAndMeetingStateProduceProactiveInsights() {
        val insights = ProactiveIntelligenceEngine.evaluate(
            DeviceHealthSnapshot(
                masterBrainReady = true,
                accessibilityConnected = true,
                pendingBoardTasks = 3,
                retryingBoardTasks = 1,
                activeBoardMode = "DARK"
            )
        )
        assertTrue(insights.any { it.id == "retrying_board_tasks" && it.priority == ProactiveInsightPriority.HIGH })
        assertTrue(insights.any { it.id == "pending_board_tasks" })
        assertTrue(insights.any { it.id == "active_board_meeting" })
    }

    @Test
    fun healthyDeviceProducesNoProactiveNoise() {
        assertTrue(
            ProactiveIntelligenceEngine.evaluate(
                DeviceHealthSnapshot(
                    masterBrainReady = true,
                    accessibilityConnected = true,
                    batteryPercent = 80,
                    availableMemoryBytes = 2L * 1024L * 1024L * 1024L
                )
            ).isEmpty()
        )
    }

    @Test
    fun promptContextIsBoundedAndEmptyWhenThereAreNoSignals() {
        assertEquals("", ProactiveIntelligenceEngine.toPromptContext(emptyList()))
        val context = ProactiveIntelligenceEngine.toPromptContext(
            ProactiveIntelligenceEngine.evaluate(
                DeviceHealthSnapshot(false, false, 5, 64L, true)
            )
        )
        assertTrue(context.length <= 700)
        assertTrue(context.contains("low_device_memory"))
    }
}

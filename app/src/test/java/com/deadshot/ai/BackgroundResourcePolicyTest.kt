package com.deadshot.ai

import android.os.PowerManager
import com.deadshot.ai.core.workflow.BackgroundResourceDecision
import com.deadshot.ai.core.workflow.BackgroundResourcePolicy
import com.deadshot.ai.core.workflow.BackgroundResourceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundResourcePolicyTest {
    private fun snapshot(
        memory: Long = 1L shl 30,
        thermal: Int = PowerManager.THERMAL_STATUS_NONE,
        battery: Int? = 80,
        charging: Boolean = false
    ) = BackgroundResourceSnapshot(memory, thermal, battery, charging)

    @Test
    fun allowsWorkWhenResourcesAreHealthy() {
        assertEquals(BackgroundResourceDecision.RUN, BackgroundResourcePolicy.evaluate(snapshot()))
    }

    @Test
    fun defersWhenAvailableMemoryFallsBelowTheSafeFloor() {
        assertEquals(
            BackgroundResourceDecision.DEFER_LOW_MEMORY,
            BackgroundResourcePolicy.evaluate(snapshot(memory = BackgroundResourcePolicy.MIN_AVAILABLE_MEMORY_BYTES - 1))
        )
    }

    @Test
    fun allowsWorkAtExactlyTheMinimumMemoryFloor() {
        assertEquals(
            BackgroundResourceDecision.RUN,
            BackgroundResourcePolicy.evaluate(snapshot(memory = BackgroundResourcePolicy.MIN_AVAILABLE_MEMORY_BYTES))
        )
    }

    @Test
    fun defersWhenDeviceThermalStatusIsModerateOrHigher() {
        assertEquals(
            BackgroundResourceDecision.DEFER_THERMAL,
            BackgroundResourcePolicy.evaluate(snapshot(thermal = PowerManager.THERMAL_STATUS_MODERATE))
        )
    }

    @Test
    fun defersLowBatteryWhenNotCharging() {
        assertEquals(
            BackgroundResourceDecision.DEFER_BATTERY,
            BackgroundResourcePolicy.evaluate(snapshot(battery = BackgroundResourcePolicy.MIN_BATTERY_PERCENT - 1))
        )
    }

    @Test
    fun allowsWorkAtBatteryFloorAndWhileCharging() {
        assertEquals(
            BackgroundResourceDecision.RUN,
            BackgroundResourcePolicy.evaluate(snapshot(battery = BackgroundResourcePolicy.MIN_BATTERY_PERCENT))
        )
        assertEquals(
            BackgroundResourceDecision.RUN,
            BackgroundResourcePolicy.evaluate(snapshot(battery = 5, charging = true))
        )
    }

    @Test
    fun unknownBatteryLevelDoesNotBlockWork() {
        assertEquals(BackgroundResourceDecision.RUN, BackgroundResourcePolicy.evaluate(snapshot(battery = null)))
    }
}

package com.deadshot.ai

import android.os.PowerManager
import com.deadshot.ai.core.workflow.BackgroundResourceDecision
import com.deadshot.ai.core.workflow.BackgroundResourcePolicy
import com.deadshot.ai.core.workflow.BackgroundNetworkPolicy
import com.deadshot.ai.core.workflow.BackgroundResourceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundResourcePolicyTest {
    private fun snapshot(
        memory: Long = 1L shl 30,
        thermal: Int = PowerManager.THERMAL_STATUS_NONE,
        battery: Int? = 80,
        charging: Boolean = false,
        systemLowMemory: Boolean = false
    ) = BackgroundResourceSnapshot(memory, thermal, battery, charging, systemLowMemory)

    @Test
    fun allowsWorkWhenResourcesAreHealthy() {
        assertEquals(BackgroundResourceDecision.RUN, BackgroundResourcePolicy.evaluate(snapshot()))
    }

    @Test
    fun defersWhenAndroidReportsLowMemoryEvenAboveTheByteFloor() {
        assertEquals(
            BackgroundResourceDecision.DEFER_LOW_MEMORY,
            BackgroundResourcePolicy.evaluate(snapshot(memory = 1L shl 30, systemLowMemory = true))
        )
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
    @Test
    fun recognizesExplicitWifiOnlyInstructions() {
        assertEquals(true, BackgroundNetworkPolicy.requiresUnmeteredNetwork("Run the research on Wi-Fi only."))
        assertEquals(true, BackgroundNetworkPolicy.requiresUnmeteredNetwork("Only on wifi, please."))
        assertEquals(true, BackgroundNetworkPolicy.requiresUnmeteredNetwork("Use an unmetered connection."))
    }

    @Test
    fun doesNotForceWifiForOrdinaryNetworkInstructions() {
        assertEquals(false, BackgroundNetworkPolicy.requiresUnmeteredNetwork("Research this topic online."))
        assertEquals(false, BackgroundNetworkPolicy.requiresUnmeteredNetwork("Use Wi-Fi when it is available."))
    }

}

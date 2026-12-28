package com.deadshot.ai.core.workflow

import com.deadshot.ai.core.device.DeviceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveExecutionPolicyTest {
    private fun device(ram: Long, lowRam: Boolean = false) = DeviceProfile(
        "test", "test-device", "11", 30, listOf("arm64-v8a"),
        ram, ram / 2, 32L * 1024 * 1024 * 1024, 8L * 1024 * 1024 * 1024, lowRam
    )
    private fun resources(memory: Long, thermal: Int = 0, battery: Int = 80, low: Boolean = false) =
        BackgroundResourceSnapshot(memory, thermal, battery, false, low)
    @Test fun sixGigabyteDeviceRunsAtMostTwoAgents() {
        val p = AdaptiveExecutionPolicy.evaluate(device(6L * 1024 * 1024 * 1024), resources(1_500L * 1024 * 1024), true)
        assertEquals(2, p.maxConcurrentAgents)
    }
    @Test fun moderateThermalPressureKeepsInteractiveForegroundInferenceAvailable() {
        val profile = AdaptiveExecutionPolicy.evaluate(
            device(6L * 1024 * 1024 * 1024),
            resources(1L * 1024 * 1024 * 1024, thermal = android.os.PowerManager.THERMAL_STATUS_MODERATE),
            true
        )
        assertTrue(profile.allowForegroundModelInference)
        assertFalse(profile.allowBackgroundModelInference)
    }

    @Test fun lowMemoryDefersBackgroundInference() {
        val p = AdaptiveExecutionPolicy.evaluate(device(6L * 1024 * 1024 * 1024), resources(300L * 1024 * 1024, low = true), true)
        assertFalse(p.allowBackgroundModelInference)
        assertFalse(p.allowRealtimeVoiceVision)
        assertEquals(1, p.maxConcurrentAgents)
    }
    @Test fun healthyDeviceMayEnableOptionalRealtimeVision() {
        val p = AdaptiveExecutionPolicy.evaluate(device(6L * 1024 * 1024 * 1024), resources(2L * 1024 * 1024 * 1024), true)
        assertTrue(p.allowRealtimeVoiceVision)
    }
}

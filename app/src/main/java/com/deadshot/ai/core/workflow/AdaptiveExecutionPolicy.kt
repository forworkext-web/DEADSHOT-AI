package com.deadshot.ai.core.workflow

import com.deadshot.ai.core.device.DeviceProfile

data class AdaptiveExecutionProfile(
    val maxConcurrentAgents: Int,
    val minimumScreenAnalysisIntervalMillis: Long,
    val allowForegroundModelInference: Boolean,
    val allowBackgroundModelInference: Boolean,
    val allowScreenFrameAnalysis: Boolean,
    val allowRealtimeVoiceVision: Boolean,
    val reason: String
)

object AdaptiveExecutionPolicy {
    fun evaluate(device: DeviceProfile, resources: BackgroundResourceSnapshot, networkAvailable: Boolean): AdaptiveExecutionProfile {
        val totalRam = device.totalRamBytes.coerceAtLeast(1L)
        val available = resources.availableMemoryBytes
        val freeRatio = available.toDouble() / totalRam.toDouble()
        val base = BackgroundResourcePolicy.evaluate(resources)
        val lowMemoryDevice = device.isLowRamDevice || totalRam < FOUR_GIB
        val constrained = lowMemoryDevice || available < MIN_INTERACTIVE_MEMORY_BYTES || freeRatio < 0.16
        val thermal = resources.thermalStatus >= android.os.PowerManager.THERMAL_STATUS_MODERATE
        val lowBattery = resources.batteryPercent != null && resources.batteryPercent < 20 && !resources.isCharging
        val foreground = available >= MIN_INTERACTIVE_MEMORY_BYTES &&
            !resources.systemReportsLowMemory && freeRatio >= 0.12 &&
            resources.thermalStatus < android.os.PowerManager.THERMAL_STATUS_SEVERE
        val background = base == BackgroundResourceDecision.RUN && available >= MIN_BACKGROUND_MEMORY_BYTES && !thermal
        val frames = available >= MIN_SCREEN_MEMORY_BYTES && !resources.systemReportsLowMemory && !thermal
        val realtime = frames && networkAvailable && available >= MIN_REALTIME_MEMORY_BYTES &&
            !lowBattery && !device.isLowRamDevice && totalRam >= FOUR_GIB
        val agents = if (!background || constrained) 1 else if (totalRam >= SIX_GIB && available >= ONE_GIB) 2 else 1
        val reason = when {
            resources.systemReportsLowMemory || available < MIN_BACKGROUND_MEMORY_BYTES -> "Low memory: heavy background inference is deferred."
            thermal -> "Thermal pressure: optional multimodal work is paused."
            lowBattery -> "Battery policy: optional realtime vision is paused."
            constrained -> "Constrained device profile: specialist agents run sequentially."
            else -> "Device resources permit bounded local work."
        }
        return AdaptiveExecutionProfile(
            maxConcurrentAgents = agents,
            minimumScreenAnalysisIntervalMillis = if (constrained || thermal) 4_000L else 2_000L,
            allowForegroundModelInference = foreground,
            allowBackgroundModelInference = background,
            allowScreenFrameAnalysis = frames,
            allowRealtimeVoiceVision = realtime,
            reason = reason
        )
    }
    private const val MIN_BACKGROUND_MEMORY_BYTES = 512L * 1024L * 1024L
    private const val MIN_INTERACTIVE_MEMORY_BYTES = 768L * 1024L * 1024L
    private const val MIN_SCREEN_MEMORY_BYTES = 384L * 1024L * 1024L
    private const val MIN_REALTIME_MEMORY_BYTES = 1_024L * 1024L * 1024L
    private const val FOUR_GIB = 4L * 1024L * 1024L * 1024L
    private const val SIX_GIB = 6L * 1024L * 1024L * 1024L
    private const val ONE_GIB = 1_024L * 1024L * 1024L
}

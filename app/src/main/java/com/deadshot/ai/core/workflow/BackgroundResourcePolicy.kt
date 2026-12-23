package com.deadshot.ai.core.workflow

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

/**
 * Conservative device gate for long-running work on memory-constrained phones.
 * It never attempts to override Android power or thermal management.
 */
data class BackgroundResourceSnapshot(
    val availableMemoryBytes: Long,
    val thermalStatus: Int,
    val batteryPercent: Int?,
    val isCharging: Boolean,
    val systemReportsLowMemory: Boolean = false
)

enum class BackgroundResourceDecision {
    RUN,
    DEFER_LOW_MEMORY,
    DEFER_THERMAL,
    DEFER_BATTERY
}

object BackgroundResourcePolicy {
    const val MIN_AVAILABLE_MEMORY_BYTES: Long = 512L * 1024L * 1024L
    const val MIN_BATTERY_PERCENT = 15

    fun evaluate(snapshot: BackgroundResourceSnapshot): BackgroundResourceDecision = when {
        snapshot.systemReportsLowMemory ||
            snapshot.availableMemoryBytes < MIN_AVAILABLE_MEMORY_BYTES ->
            BackgroundResourceDecision.DEFER_LOW_MEMORY
        snapshot.thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE ->
            BackgroundResourceDecision.DEFER_THERMAL
        snapshot.batteryPercent != null &&
            snapshot.batteryPercent < MIN_BATTERY_PERCENT &&
            !snapshot.isCharging ->
            BackgroundResourceDecision.DEFER_BATTERY
        else -> BackgroundResourceDecision.RUN
    }
}

class AndroidBackgroundResourceMonitor(context: Context) {
    private val appContext = context.applicationContext

    fun snapshot(): BackgroundResourceSnapshot {
        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager.currentThermalStatus
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }
        val batteryIntent = appContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale) else null
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return BackgroundResourceSnapshot(
            availableMemoryBytes = memory.availMem,
            thermalStatus = thermal,
            batteryPercent = percent,
            isCharging = charging,
            systemReportsLowMemory = memory.lowMemory
        )
    }

    fun decision(): BackgroundResourceDecision =
        BackgroundResourcePolicy.evaluate(snapshot())
}

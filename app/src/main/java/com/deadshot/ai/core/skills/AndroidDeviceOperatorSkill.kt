package com.deadshot.ai.core.skills

import android.content.Context
import android.media.AudioManager
import android.os.BatteryManager
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.device.AccessibilityDiagnosticAction
import com.deadshot.ai.core.device.DeadshotAccessibilityService
import com.deadshot.ai.core.device.DeviceOwnerCommand
import com.deadshot.ai.core.device.DeviceOwnerCommandParser
import com.deadshot.ai.core.domain.ActionKind
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException

/**
 * Bounded Android accessibility adapter for routine navigation and explicit
 * foreground screen-text inspection. It never taps arbitrary nodes, types text,
 * grants permissions, sends messages or reads password fields.
 */
class AndroidDeviceOperatorSkill(context: Context) : ProofAwareDeadshotSkill {
    private val appContext = context.applicationContext

    override val id: String = "android_device_operator"
    override val displayName: String = "Android Device Operator"
    override val actionKind: ActionKind = ActionKind.NAVIGATE_UI

    override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? {
        if (!output.startsWith("Verified:")) return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((task.id + "\\u0000" + output).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SkillExecutionProof(task.id, "android-device:$digest", javaClass.name)
    }

    override suspend fun execute(task: BrainTask): Result<String> {
        return try {
        require(task.skillId == id) { "Task skill ID does not match Android Device Operator." }
        val command = DeviceOwnerCommandParser.parse(task.instruction)
            ?: throw IllegalArgumentException(
                "Unsupported device action. Supported exact commands include navigation, foreground screen inspection, scroll up/down, volume up/down and battery status."
            )
        when (command) {
            DeviceOwnerCommand.VOLUME_UP -> {
                val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    ?: throw IllegalStateException("Android audio service is unavailable.")
                val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                val after = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                check(after >= before) { "Android did not confirm a media-volume increase." }
                return Result.success(
                    if (after == before) "Verified: media volume is already at its maximum ($after)."
                    else "Verified: media volume increased from $before to $after."
                )
            }
            DeviceOwnerCommand.VOLUME_DOWN -> {
                val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    ?: throw IllegalStateException("Android audio service is unavailable.")
                val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                val after = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                check(after <= before) { "Android did not confirm a media-volume decrease." }
                return Result.success(
                    if (after == before) "Verified: media volume is already at its minimum ($after)."
                    else "Verified: media volume decreased from $before to $after."
                )
            }
            DeviceOwnerCommand.BATTERY_STATUS -> {
                val battery = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                    ?: throw IllegalStateException("Android battery service is unavailable.")
                val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                return Result.success(if (level in 0..100) "Verified: battery level is $level%." else "Verified: Android reports battery level unavailable.")
            }
            else -> Unit
        }
        if (!DeadshotAccessibilityService.isInstalled(appContext)) {
            throw IllegalStateException("DEADSHOT Accessibility Service is not installed on this device.")
        }
        if (!DeadshotAccessibilityService.isEnabled(appContext)) {
            throw IllegalStateException("Phone Control is not enabled. The owner must enable DEADSHOT in Android Accessibility Settings.")
        }
        if (!DeadshotAccessibilityService.isConnected(appContext)) {
            throw IllegalStateException("Phone Control is enabled but not connected. Reopen DEADSHOT and retry the owner-requested action.")
        }

        val result = when (command) {
            DeviceOwnerCommand.INSPECT_SCREEN -> {
                val screenText = DeadshotAccessibilityService.inspectVisibleScreenText(appContext)
                    ?: throw IllegalStateException("The foreground accessibility tree is unavailable.")
                "Verified: the foreground accessibility query completed.\n$screenText"
            }
            DeviceOwnerCommand.VOLUME_UP,
            DeviceOwnerCommand.VOLUME_DOWN,
            DeviceOwnerCommand.BATTERY_STATUS -> error("Native device command was already handled.")
            DeviceOwnerCommand.BACK,
            DeviceOwnerCommand.HOME,
            DeviceOwnerCommand.RECENTS,
            DeviceOwnerCommand.NOTIFICATIONS,
            DeviceOwnerCommand.QUICK_SETTINGS,
            DeviceOwnerCommand.SCROLL_UP,
            DeviceOwnerCommand.SCROLL_DOWN -> {
                val action = when (command) {
                    DeviceOwnerCommand.BACK -> AccessibilityDiagnosticAction.BACK
                    DeviceOwnerCommand.HOME -> AccessibilityDiagnosticAction.HOME
                    DeviceOwnerCommand.RECENTS -> AccessibilityDiagnosticAction.RECENTS
                    DeviceOwnerCommand.NOTIFICATIONS -> AccessibilityDiagnosticAction.NOTIFICATIONS
                    DeviceOwnerCommand.QUICK_SETTINGS -> AccessibilityDiagnosticAction.QUICK_SETTINGS
                    DeviceOwnerCommand.SCROLL_UP -> AccessibilityDiagnosticAction.SCROLL_BACKWARD
                    DeviceOwnerCommand.SCROLL_DOWN -> AccessibilityDiagnosticAction.SCROLL_FORWARD
                    DeviceOwnerCommand.VOLUME_UP,
                    DeviceOwnerCommand.VOLUME_DOWN,
                    DeviceOwnerCommand.BATTERY_STATUS,
                    DeviceOwnerCommand.INSPECT_SCREEN -> error("This command is handled separately.")
                }
                check(DeadshotAccessibilityService.performDiagnosticAction(appContext, action)) {
                    "Android did not accept the requested navigation action."
                }
                "Verified: Android accepted the owner-requested ${command.name.replace('_', ' ').lowercase()} action."
            }
        }
        Result.success(result)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
    }
}

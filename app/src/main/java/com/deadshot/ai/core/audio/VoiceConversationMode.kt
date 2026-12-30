package com.deadshot.ai.core.audio

import android.content.Context

/**
 * Persistent owner-controlled conversational voice mode.
 *
 * Wake Word standby remains enabled independently. When continuous conversation is
 * enabled, the shared audio coordinator routes speech segments to local VAD/ASR
 * without requiring the wake phrase before every turn.
 */
object VoiceConversationMode {
    private const val PREFERENCES = "deadshot_voice_preferences"
    private const val KEY_CONTINUOUS = "voice_conversation_enabled"
    private const val KEY_ALWAYS_READY = "always_ready_voice_enabled"

    enum class Command { START, STOP, WAKE_ENABLE, WAKE_DISABLE }

    fun parseCommand(text: String): Command? {
        val normalized = text.lowercase()
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isBlank() || normalized.length > 160) return null
        val commandText = normalized
            .removePrefix("please ")
            .removePrefix("দয়া করে ")
            .removePrefix("দয়া করে ")
            .removeSuffix(" please")
            .trim()
        val start = setOf(
            "voice mode start", "start voice mode", "voice mode on", "turn on voice mode",
            "ভয়েস মোড স্টার্ট", "ভয়েস মোড স্টার্ট", "ভয়েস মোড চালু",
            "ভয়েস মোড চালু", "ভয়েস মোড চালু করো", "ভয়েস মোড চালু করো",
            "ভয়েস মোড শুরু করো", "ভয়েস মোড শুরু করো"
        ).contains(commandText)
        val wakeEnable = setOf(
            "wake word on", "enable wake word", "turn on wake word", "wake word enable",
            "ওয়েক ওয়ার্ড চালু", "ওয়েক ওয়ার্ড চালু", "ওয়েক ওয়ার্ড অন", "ওয়েক ওয়ার্ড অন",
            "ওয়েক ওয়ার্ড চালু করো", "ওয়েক ওয়ার্ড চালু করো"
        ).contains(commandText)
        val wakeDisable = setOf(
            "wake word off", "disable wake word", "turn off wake word", "wake word disable",
            "ওয়েক ওয়ার্ড বন্ধ", "ওয়েক ওয়ার্ড বন্ধ", "ওয়েক ওয়ার্ড অফ", "ওয়েক ওয়ার্ড অফ",
            "ওয়েক ওয়ার্ড বন্ধ করো", "ওয়েক ওয়ার্ড বন্ধ করো"
        ).contains(commandText)
        val stop = setOf(
            "voice mode off", "voice mode stop", "stop voice mode",
            "turn voice mode off", "turn off voice mode",
            "ভয়েস মোড অফ", "ভয়েস মোড অফ", "ভয়েস মোড বন্ধ",
            "ভয়েস মোড বন্ধ", "ভয়েস মোড বন্ধ করো", "ভয়েস মোড বন্ধ করো",
            "ভয়েস মোড থামাও", "ভয়েস মোড থামাও"
        ).contains(commandText)
        return when {
            start && !stop && !wakeEnable && !wakeDisable -> Command.START
            stop && !start && !wakeEnable && !wakeDisable -> Command.STOP
            wakeEnable && !wakeDisable -> Command.WAKE_ENABLE
            wakeDisable && !wakeEnable -> Command.WAKE_DISABLE
            else -> null
        }
    }

    fun isContinuousEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(KEY_CONTINUOUS, false)

    fun isAlwaysReadyEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(KEY_ALWAYS_READY, false)

    fun apply(context: Context, command: Command) {
        val (alwaysReady, continuous) = when (command) {
            Command.START -> true to true
            Command.STOP, Command.WAKE_ENABLE -> true to false
            Command.WAKE_DISABLE -> false to false
        }
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALWAYS_READY, alwaysReady)
            .putBoolean(KEY_CONTINUOUS, continuous)
            .apply()
    }
}

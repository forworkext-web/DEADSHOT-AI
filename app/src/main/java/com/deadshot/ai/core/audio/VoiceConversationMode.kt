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

    enum class Command { START, STOP }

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
            "turn voice mode on", "enable voice mode", "begin voice mode",
            "voice conversation on", "start voice conversation", "start continuous voice", "voice on",
            "ভয়েস মোড স্টার্ট", "ভয়েস মোড স্টার্ট", "ভয়েস মোড চালু",
            "ভয়েস মোড চালু", "ভয়েস মোড চালু করো", "ভয়েস মোড চালু করো",
            "ভয়েস মোড শুরু করো", "ভয়েস মোড শুরু করো", "ভয়েস চালু করো", "ভয়েস চালু করো",
            "ভয়েস অন করো", "ভয়েস অন করো"
        ).contains(commandText)
        val stop = setOf(
            "voice mode off", "voice mode stop", "stop voice mode",
            "turn voice mode off", "turn off voice mode", "switch voice mode off",
            "disable voice mode", "voice conversation off", "stop voice conversation",
            "stop continuous voice", "voice off", "stop listening", "pause voice mode",
            "ভয়েস মোড অফ", "ভয়েস মোড অফ", "ভয়েস মোড বন্ধ",
            "ভয়েস মোড বন্ধ", "ভয়েস মোড বন্ধ করো", "ভয়েস মোড বন্ধ করো",
            "ভয়েস মোড থামাও", "ভয়েস মোড থামাও", "ভয়েস বন্ধ করো", "ভয়েস বন্ধ করো",
            "ভয়েস অফ করো", "ভয়েস অফ করো", "শোনা বন্ধ করো"
        ).contains(commandText)
        return when {
            start && !stop -> Command.START
            stop && !start -> Command.STOP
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
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        preferences.edit()
            // Starting continuous voice is explicit owner intent to enable the
            // foreground microphone service. Stopping it must not silently turn
            // Always-Ready listening on for an owner who had disabled it.
            .putBoolean(
                KEY_ALWAYS_READY,
                if (command == Command.START) true else preferences.getBoolean(KEY_ALWAYS_READY, false)
            )
            .putBoolean(KEY_CONTINUOUS, command == Command.START)
            .apply()
    }
}

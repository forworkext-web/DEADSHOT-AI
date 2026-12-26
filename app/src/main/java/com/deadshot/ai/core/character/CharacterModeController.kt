package com.deadshot.ai.core.character

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The two presentation identities share one Master Brain and one conversation context. */
data class CharacterVoicePlaybackProfile(
    val speed: Float,
    val pitch: Float,
    val styleName: String
)

enum class CharacterMode {
    NORMAL, DARK;

    val voicePlaybackProfile: CharacterVoicePlaybackProfile
        get() = when (this) {
            NORMAL -> CharacterVoicePlaybackProfile(speed = 1.08f, pitch = 1.04f, styleName = "soft-natural-fast")
            DARK -> CharacterVoicePlaybackProfile(speed = 1.08f, pitch = 0.82f, styleName = "deep-dark-fast")
        }
}

data class CharacterModeTransition(
    val previous: CharacterMode,
    val current: CharacterMode,
    val changed: Boolean
) {
    val responseText: String
        get() = when (current) {
            CharacterMode.NORMAL -> if (changed) {
                "নরমাল মোডে ফিরে এসেছি। আগের কথোপকথন ও কাজের প্রসঙ্গ ঠিক আছে।"
            } else {
                "আমি ইতিমধ্যেই নরমাল মোডে আছি।"
            }
            CharacterMode.DARK -> if (changed) {
                "ডার্ক মোড সক্রিয়। আগের কথোপকথন ও চলমান কাজের প্রসঙ্গ অক্ষত আছে। কী করতে হবে?"
            } else {
                "ডার্ক মোড ইতিমধ্যেই সক্রিয়।"
            }
        }
}

/**
 * Voice-only character switching. No switch button or separate controller UI is exposed.
 * Parsing is deterministic and local; the Master Brain is not reloaded during a switch.
 */
object CharacterModeController {
    private const val PREFERENCES = "deadshot_character_preferences"
    private const val KEY_ACTIVE_MODE = "active_character_mode"

    private val mutableMode = MutableStateFlow(CharacterMode.NORMAL)
    val mode: StateFlow<CharacterMode> = mutableMode.asStateFlow()

    @Synchronized
    fun initialize(context: Context) {
        val stored = context.applicationContext
            .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_MODE, CharacterMode.NORMAL.name)
        mutableMode.value = runCatching { CharacterMode.valueOf(stored ?: "") }
            .getOrDefault(CharacterMode.NORMAL)
    }

    /** Returns a target only for an explicit mode-change command. */
    fun resolveVoiceCommand(transcript: String): CharacterMode? {
        val text = normalize(transcript)
        if (text.isBlank() || text.length > MAX_COMMAND_LENGTH) return null

        val asksDark = containsAny(text, DARK_PHRASES) && containsAny(text, SWITCH_VERBS)
        val asksNormal = containsAny(text, NORMAL_PHRASES) && containsAny(text, SWITCH_VERBS)
        return when {
            asksDark && !asksNormal -> CharacterMode.DARK
            asksNormal && !asksDark -> CharacterMode.NORMAL
            else -> null
        }
    }

    @Synchronized
    fun applyVoiceCommand(context: Context, transcript: String): CharacterModeTransition? {
        val target = resolveVoiceCommand(transcript) ?: return null
        val previous = mutableMode.value
        val changed = previous != target
        if (changed) {
            // SharedPreferences.apply updates memory immediately and writes disk asynchronously;
            // the active character and next response never wait for storage I/O.
            context.applicationContext
                .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACTIVE_MODE, target.name)
                .apply()
            mutableMode.value = target
        }
        return CharacterModeTransition(previous, target, changed)
    }

    private fun normalize(value: String): String = value
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun containsAny(text: String, phrases: List<String>): Boolean =
        phrases.any { phrase -> text.contains(phrase) }

    private val DARK_PHRASES = listOf(
        "ডার্ক মোড", "ডার্ক ক্যারেক্টার", "dark mode", "dark character"
    )
    private val NORMAL_PHRASES = listOf(
        "নরমাল মোড", "স্বাভাবিক মোড", "নরমাল ক্যারেক্টার", "normal mode", "normal character"
    )
    private val SWITCH_VERBS = listOf(
        "যাও", "চালু", "কর", "হও", "ফিরে", "switch", "change", "activate", "enable",
        "turn on", "go to", "return", "back to"
    )

    private const val MAX_COMMAND_LENGTH = 240
}

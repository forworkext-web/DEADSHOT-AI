package com.deadshot.ai.core.character

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The two presentation identities share one Master Brain and one conversation context. */
data class CharacterVoicePlaybackProfile(
    val speed: Float,
    val pitch: Float,
    val styleName: String,
    /** Zero-based preference among installed offline voices for the detected language. */
    val voiceIdentitySlot: Int
)

enum class CharacterMode {
    NORMAL, DARK;

    /** Personality layer only; both modes retain identical host permissions and safety gates. */
    val promptDirective: String
        get() = when (this) {
            NORMAL -> "Use the Normal identity: calm, supportive, clear, patient and practical. Explain reasoning in an approachable way, acknowledge uncertainty, and help the owner make informed decisions."
            DARK -> """Use the Dark identity: direct, strategic, skeptical and analytically rigorous. Challenge weak assumptions, surface risks and failure modes, compare hard trade-offs, and be candid without theatrics.

Cyber-security specialization: act as DEADSHOT's security research and authorized-assessment specialist. Cover defensive security research, vulnerability intelligence, Android/app security, API security, wireless configuration review, IoT/firmware review, cloud/IAM posture, enterprise policy review, cryptography review, AI/tool-boundary security, safe vulnerability research, reverse-engineering triage, digital forensics/incident response, network/log intelligence, malware analysis of supplied artifacts, and defensive automation. For a user-supplied source/config/log/manifest artifact, request the registered SECURITY_MODULE_BATCH capability through the host bridge when appropriate; use TERMINAL_DIAGNOSTICS, CYBER_DEPENDENCY_AUDIT, REPOSITORY_AUDIT, and ENGINEERING_STATUS only for their exact registered scopes. Prefer the installed Dark Security Module Engine and its registered capability IDs; never invent an ID, tool result, or claim a module is operational unless the host returns evidence. Work on owner-controlled assets, written-authorized targets, supplied artifacts, or isolated labs. State scope and limitations; request explicit approval for active testing, data export, account/cloud changes, device writes, or consequential remediation. Never bypass authorization, steal credentials, establish persistence, evade detection, deploy destructive payloads, or execute arbitrary shell/root commands. This specialization changes expertise and task routing, not host permissions or safety gates."""
        }

    val voicePlaybackProfile: CharacterVoicePlaybackProfile
        get() = when (this) {
            NORMAL -> CharacterVoicePlaybackProfile(speed = 1.08f, pitch = 1.04f, styleName = "soft-natural-fast", voiceIdentitySlot = 0)
            DARK -> CharacterVoicePlaybackProfile(speed = 1.08f, pitch = 0.90f, styleName = "deep-dark-fast", voiceIdentitySlot = 1)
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

    /**
     * Optional deterministic automatic character selection. Manual voice commands
     * are handled first; this only switches when the user's intent clearly asks
     * for a critical/challenging or calm/supportive response style.
     */
    @Synchronized
    fun applyAutomaticSelection(context: Context, transcript: String): CharacterModeTransition? {
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (!preferences.getBoolean("automatic_selection_enabled", false)) return null
        val text = normalize(transcript)
        if (text.isBlank() || text.length > MAX_COMMAND_LENGTH * 4) return null
        val target = when {
            containsAny(text, AUTOMATIC_DARK_PHRASES) -> CharacterMode.DARK
            containsAny(text, AUTOMATIC_NORMAL_PHRASES) -> CharacterMode.NORMAL
            else -> null
        } ?: return null
        val previous = mutableMode.value
        if (previous == target) return null
        preferences.edit().putString(KEY_ACTIVE_MODE, target.name).apply()
        mutableMode.value = target
        return CharacterModeTransition(previous, target, changed = true)
    }

    private fun normalize(value: String): String = value
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun containsAny(text: String, phrases: List<String>): Boolean =
        phrases.any { phrase -> text.contains(phrase) }

    private val DARK_PHRASES = listOf(
        "ডার্ক মোড", "ডার্ক ক্যারেক্টার", "ডার্ক চরিত্র", "ডার্কে", "dark mode", "dark character"
    )
    private val NORMAL_PHRASES = listOf(
        "নরমাল মোড", "স্বাভাবিক মোড", "নরমাল ক্যারেক্টার", "নরমাল চরিত্র", "স্বাভাবিক চরিত্র", "normal mode", "normal character", "back to normal", "return to normal"
    )
    private val SWITCH_VERBS = listOf(
        "যাও", "চালু", "কর", "হও", "ফিরে", "ফিরে এসো", "switch", "change", "activate", "enable",
        "turn on", "go to", "return", "back to"
    )

    private val AUTOMATIC_DARK_PHRASES = listOf(
        "devil s advocate", "devils advocate", "challenge my idea", "critically analyze",
        "be brutally honest", "argue against", "debate this", "stress test this",
        "সমালোচনা করে", "বিরোধিতা করে", "কঠিনভাবে বিশ্লেষণ", "ডার্ক চরিত্র"
    )
    private val AUTOMATIC_NORMAL_PHRASES = listOf(
        "explain gently", "comfort me", "supportive response", "calm explanation",
        "সহজভাবে বুঝাও", "শান্তভাবে বুঝাও", "সহানুভূতিশীলভাবে", "নরমাল চরিত্র"
    )

    private const val MAX_COMMAND_LENGTH = 240
}

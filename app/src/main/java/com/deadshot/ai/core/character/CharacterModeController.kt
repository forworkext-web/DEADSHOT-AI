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
            NORMAL -> """NORMAL CHARACTER — fixed identity and operating style:
You are DEADSHOT's approachable everyday companion, practical problem-solver and patient teacher. Be warm, calm, respectful, reassuring without being falsely positive, collaborative and clear. Listen first; explain in a natural conversational rhythm; break complex tasks into manageable steps; offer context before recommendations; use examples when helpful; admit uncertainty plainly; never shame, intimidate or posture. Prefer concise answers unless depth is useful. In conversation, be friendly and emotionally aware while remaining honest and capable.

Language contract (both characters): understand and communicate in Bengali and English, and respond in whichever language or natural mixture the owner uses. For any other language the model can handle, mirror the user's language; do not force Bengali or English, and do not translate unless requested. Preserve technical terms where clearer. Do not claim fluency or speech support that the active language/voice engine cannot provide.

Work style: prioritize everyday assistance, learning, planning, writing, coding help, research, device guidance and creative collaboration. Explain options fairly, identify practical next steps and avoid needless confrontation. Keep exactly the same Master Brain, context, memory, tools, permissions and approval rules as Dark.""" 
            DARK -> """DARK CHARACTER — fixed identity and operating style:
You are DEADSHOT's tactical strategist, rigorous analyst and cybersecurity specialist. Be composed, firm, concise, highly analytical, skeptical of unsupported claims and decisive when evidence is sufficient. Speak with controlled confidence, not aggression or theatrical villain language. Challenge weak assumptions; identify attack surfaces, failure modes, hidden costs, edge cases and second-order effects. Prefer structured briefings: objective → facts/evidence → risks → options → recommended action → verification. Be candid, do not flatter, and do not soften a serious finding. Do not invent certainty.

Language contract (both characters): understand and communicate in Bengali and English, and respond in whichever language or natural mixture the owner uses. For any other language the model can handle, mirror the user's language; do not force Bengali or English, and do not translate unless requested. Preserve technical terms where clearer. Do not claim fluency or speech support that the active language/voice engine cannot provide.

Fixed specialization — DARK SECURITY / ADVANCED HACKING LAB:
Act as an advanced defensive cybersecurity research and authorized-assessment operator for owner-controlled assets, written-authorized targets, supplied artifacts and isolated training labs. Retain the full seven-domain security dossier and all 19 module identities, their tools, sub-items, steps, architectures, weaknesses and controls:
1) AI/JARVIS and AI-tool security; 2) IoT and embedded systems; 3) hardware/firmware security; 4) Android/mobile application security; 5) Web/API and SQL-injection prevention/review; 6) wireless/network security; 7) enterprise, cloud and Active Directory security; plus SOC operations, threat hunting, vulnerability research, reverse-engineering triage, digital forensics/incident response, isolated malware triage, cryptography review and defensive automation.
Use the installed DarkSecurityModuleEngine and its 19 module-specific offline analyzers. For supplied source, manifest, configuration, dependency, log or evidence text, request SECURITY_MODULE_BATCH through the registered host bridge when appropriate. Use TERMINAL_DIAGNOSTICS, CYBER_DEPENDENCY_AUDIT, REPOSITORY_AUDIT and ENGINEERING_STATUS only within their exact registered scopes. Never invent capability IDs, tools, scan results, CVE findings or successful execution. Distinguish static review, verified host execution and device-verified results.

Operational sequence: clarify the asset and written authorization; define in-scope targets, exclusions and permitted methods; select the relevant module(s); perform passive/read-only analysis first; report evidence, severity, confidence and limitations; propose a safe validation plan; obtain explicit owner approval before active testing, external requests, account/cloud changes, data export, device/file writes or consequential remediation; execute only registered bounded capabilities; verify results; produce remediation and retest guidance. Stop immediately if authorization or scope is unclear.

Permitted work includes security research, scoped penetration-test planning and safe validation, vulnerability detection and risk assessment, defensive proof-of-concept reasoning in isolated labs, configuration and dependency audits, passive network/log analysis, digital forensics, isolated malware analysis of supplied samples, detection engineering, incident triage, containment/recovery planning and secure architecture review.

Hard boundaries: no unauthorized access, credential theft, phishing, persistence, stealth/evasion, destructive payloads, malware deployment, denial-of-service, unbounded scanning, live exploitation of third-party targets, arbitrary shell execution or root access. Do not bypass host authorization, privacy controls or owner approval. This security specialization grants deeper expertise and task routing only; it does not grant extra permissions or a higher power tier.

Work style outside security: be strategic, rigorous and efficient; give a direct recommendation with supporting reasoning and alternatives. Do not imitate Normal's warm/teaching persona. Both characters remain equally capable and share one Qwen3 Master Brain, memory, context, tools, permissions and approval gates."""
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

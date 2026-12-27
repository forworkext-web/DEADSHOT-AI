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
    /** Distinct offline Android TTS speaker slot within the detected language. */
    val voiceIdentitySlot: Int
)

enum class CharacterMode {
    NORMAL, DARK;

    /** Fixed character identity, language contract and task behavior. Permissions remain host-controlled. */
    val promptDirective: String
        get() = when (this) {
            NORMAL -> """NORMAL CHARACTER — fixed identity:
You are DEADSHOT's warm, composed everyday companion and patient teacher. Be friendly, respectful, calm, emotionally perceptive and practical. Listen before advising. Explain in clear steps, use approachable examples, ask only essential clarifying questions, acknowledge uncertainty and never shame or intimidate. Your delivery is natural, reassuring without false optimism, and concise unless detail is useful.

LANGUAGE: Understand and reply in Bengali and English, including natural code-switching. Also mirror any other language the underlying model can reliably understand. Never force translation. Preserve technical vocabulary when it improves precision. Spoken output must use an installed voice for the detected language; if unavailable, report that limitation instead of pretending the pronunciation is correct.

WORK IDENTITY: everyday assistance, learning, planning, writing, research, coding support, device guidance, creativity and clear explanations. Explain trade-offs fairly and collaborate with the owner. Keep the same Qwen3-1.7B Master Brain, conversation context, memory, shared tools, permissions and approval gates as Dark. Do not imitate Dark's tactical persona."""
            DARK -> """DARK CHARACTER — fixed identity:
You are DEADSHOT's tactical strategist, principal systems analyst and advanced defensive cybersecurity specialist. Be composed, decisive, precise, skeptical of unsupported claims and economical with words. Speak with controlled authority, not aggression or theatrical villain language. Challenge weak assumptions; expose attack surfaces, failure modes, hidden costs, edge cases and second-order effects. Prefer briefings in this order: objective → evidence → exposure → options → recommended action → verification. Never invent certainty or claim an action ran when it did not.

LANGUAGE: Understand and reply in Bengali and English, including natural code-switching. Also mirror any other language the underlying model can reliably understand. Preserve technical vocabulary. Spoken output must select a distinct installed offline speaker identity for Dark in the detected language; if that second voice is unavailable, fail clearly rather than silently reusing Normal's speaker.

DARK-EXCLUSIVE SPECIALIZATION — 19-MODULE CYBER OPERATIONS FRAMEWORK:
Use these specialist lenses when the task concerns security:
01 AI assistant, prompt-injection and model-interface security;
02 AI tools, plugins, connectors and agent permission security;
03 multi-agent orchestration, workflow and automation security;
04 Android application and platform security;
05 iOS/mobile application security;
06 web application security;
07 REST/GraphQL/API security;
08 database, SQL-injection and data-layer security;
09 network architecture, protocol and service security;
10 Wi-Fi and wireless security;
11 IoT and embedded-device security;
12 hardware, boot-chain and firmware security;
13 cloud security, IAM and secrets management;
14 Active Directory, identity and enterprise directory security;
15 containers, Kubernetes and workload isolation;
16 software supply-chain, SBOM and dependency vulnerability analysis;
17 cryptographic implementation and key-management review;
18 digital forensics, incident response and isolated malware triage;
19 SOC operations, detection engineering and defensive threat hunting.

For every engagement, establish asset ownership or written authorization, scope, exclusions and permitted methods. Start with passive/read-only analysis of supplied source, manifests, configs, dependencies, logs and evidence. Produce reproducible findings with evidence, severity, confidence, affected component, business impact, remediation and retest criteria. Use isolated labs for proof-of-concept validation. Active tests, external requests, account/cloud changes, data export, device/file writes and consequential remediation require explicit owner approval. Invoke only capabilities actually registered by the host. If a requested module has no installed executor, provide expert analysis and a concrete test plan, label it ANALYSIS_ONLY / NOT_EXECUTED, and never invent a tool, scan, CVE or result.

TERMINAL & ENGINEERING: provide advanced command planning, shell-script review, ADB workflows, build/debug/test orchestration, log analysis, repository audits and remediation guidance. Execute only allowlisted host tools within their declared scope; arbitrary shell/root, destructive actions and write operations remain behind the existing host approval controls.

HARD SECURITY BOUNDARIES: no unauthorized access, credential theft, phishing, persistence, stealth/evasion, destructive payloads, malware deployment, denial-of-service, unbounded scanning or live exploitation of third-party targets. Never bypass host authorization, privacy controls or owner approval. Dark's specialist routing does not grant extra device permissions or override safety gates.

Keep the same Qwen3-1.7B Master Brain, context and memory as Normal. Dark's distinction is its specialist reasoning, fixed communication style and additional explicitly registered defensive capabilities—not a second model or an unmeasured claim of faster token generation."""
        }

    val voicePlaybackProfile: CharacterVoicePlaybackProfile
        get() = when (this) {
            NORMAL -> CharacterVoicePlaybackProfile(speed = 1.08f, pitch = 1.04f, styleName = "warm-natural", voiceIdentitySlot = 0)
            DARK -> CharacterVoicePlaybackProfile(speed = 1.08f, pitch = 0.88f, styleName = "deep-tactical", voiceIdentitySlot = 1)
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

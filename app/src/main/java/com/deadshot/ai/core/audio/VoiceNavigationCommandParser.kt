package com.deadshot.ai.core.audio

import java.util.Locale

/** Deterministic navigation intents available before a generative model is configured. */
object VoiceNavigationCommandParser {
    fun parse(transcript: String): String? {
        val text = transcript.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isBlank() || text.length > 120) return null
        return when {
            containsAny(text, "open chat", "go to chat", "show chat", "চ্যাট খোলো", "চ্যাটে যাও") -> "chat"
            containsAny(text, "open browser", "go to browser", "show browser", "ব্রাউজার খোলো", "ব্রাউজার দেখাও") -> "browser"
            containsAny(text, "open history", "show history", "go to history", "হিস্ট্রি খোলো", "ইতিহাস দেখাও") -> "history"
            containsAny(text, "open plugins", "show plugins", "plugin settings", "প্লাগইন খোলো", "প্লাগইন দেখাও") -> "connectors"
            containsAny(text, "open repository", "open repository console", "repository console", "git console", "রিপোজিটরি খোলো", "রিপোজিটরি কনসোল খোলো") -> "repository"
            containsAny(text, "open settings", "show settings", "go to settings", "open voice settings", "voice settings", "সেটিংস খোলো", "সেটিংসে যাও", "ভয়েস সেটিংস খোলো", "ভয়েস সেটিংস খোলো") -> "security"
            else -> null
        }
    }

    private fun containsAny(text: String, vararg phrases: String): Boolean =
        phrases.any { text.contains(it.lowercase(Locale.ROOT)) }
}

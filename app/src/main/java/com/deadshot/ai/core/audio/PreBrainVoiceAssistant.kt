package com.deadshot.ai.core.audio

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Deterministic on-device conversation layer available before Gemini or Qwen is connected.
 * It intentionally handles simple social turns and local readiness questions only.
 */
object PreBrainVoiceAssistant {
    fun reply(transcript: String): String? {
        val text = transcript.trim().lowercase(Locale.ROOT)
        if (text.isBlank()) return null

        return when {
            containsAny(text, "hello", "hi deadshot", "hey deadshot", "হ্যালো", "হাই", "আসসালামু আলাইকুম", "সালাম") ->
                "হ্যালো! আমি DEADSHOT। আমি শুনছি। তোমার সঙ্গে কথা বলতে এবং সাধারণ local command চালাতে আমি প্রস্তুত।"
            containsAny(text, "how are you", "কেমন আছ", "কেমন আছো", "তুমি কেমন") ->
                "আমি ভালো আছি। তোমার সঙ্গে কথা বলার জন্য প্রস্তুত আছি। তুমি কী করতে চাও?"
            containsAny(text, "who are you", "your name", "তুমি কে", "তোমার নাম কী", "তোমার নাম কি") ->
                "আমি DEADSHOT, তোমার on-device voice assistant।"
            containsAny(text, "can you hear me", "তুমি কি শুনতে পাচ্ছ", "আমার কথা শুনতে পাচ্ছ", "শুনতে পাচ্ছ") ->
                "হ্যাঁ, তোমার কথা শুনতে পাচ্ছি। বলো, কী সাহায্য লাগবে?"
            containsAny(text, "are you there", "তুমি আছ", "আছো কি", "জেগে আছ") ->
                "হ্যাঁ, আমি আছি এবং listening mode-এ আছি।"
            containsAny(text, "what time", "সময় কত", "সময় কত", "এখন কয়টা", "এখন কটা") ->
                "এখন " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()) + "।"
            containsAny(text, "what date", "today's date", "আজ কত তারিখ", "আজকের তারিখ") ->
                "আজ " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale("bn", "BD")).format(Date()) + "।"
            containsAny(text, "what can you do", "help me", "কি করতে পারো", "কী করতে পারো", "কী কী পারো", "সাহায্য করো") ->
                "আমি voice command শুনতে, সাধারণ কথার উত্তর দিতে, সময় ও তারিখ জানাতে, অনুমোদিত local phone command চালাতে এবং 'স্কিল চালাও [skill name] [কাজ]' ধরনের registered deterministic skill command brain ছাড়াও চালাতে পারি। জটিল reasoning ও model-assisted skill-এর জন্য Qwen বা Gemini দরকার।"
            containsAny(text, "is your brain connected", "brain connected", "তোমার ব্রেইন যুক্ত", "ব্রেইন কানেক্ট", "অনলাইন আছ") ->
                "আমার voice system এখনই কাজ করছে। Qwen local brain বা online provider সংযুক্ত না থাকলে জটিল AI reasoning চালু হবে না; সংযুক্ত হলে সেটি স্বয়ংক্রিয়ভাবে ব্যবহার করব।"
            containsAny(text, "thank you", "thanks", "ধন্যবাদ", "অনেক ধন্যবাদ") ->
                "স্বাগতম। আর কিছু লাগলে DEADSHOT বলে ডাকো।"
            containsAny(text, "good morning", "শুভ সকাল") -> "শুভ সকাল! আমি প্রস্তুত আছি।"
            containsAny(text, "good night", "শুভ রাত্রি", "শুভরাত্রি") -> "শুভ রাত্রি। প্রয়োজন হলে DEADSHOT বলে ডাকতে পারো।"
            else -> null
        }
    }

    fun brainUnavailable(transcript: String): String {
        val heard = transcript.trim().take(180)
        return if (heard.isBlank()) {
            "আমি শুনছি, কিন্তু এখনো AI brain সংযুক্ত নেই। Qwen local brain অথবা online provider সংযুক্ত হলে জটিল প্রশ্নের উত্তর দিতে পারব।"
        } else {
            "তোমার কথা শুনেছি: $heard। আমার offline voice assistant এবং স্পষ্টভাবে নাম ধরে চালানো deterministic skill command কাজ করছে, কিন্তু এখনো AI brain সংযুক্ত নেই; এই অনুরোধটির reasoning অংশের জন্য Qwen local brain বা verified Gemini provider দরকার।"
        }
    }

    private fun containsAny(text: String, vararg phrases: String): Boolean =
        phrases.any { text.contains(it.lowercase(Locale.ROOT)) }
}

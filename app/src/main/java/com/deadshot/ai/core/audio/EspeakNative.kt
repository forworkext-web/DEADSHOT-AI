package com.deadshot.ai.core.audio

import android.content.Context
import androidx.annotation.Keep
import java.io.File
import java.util.Locale

/**
 * One process-wide eSpeak NG phonemizer shared by Tiny-Swara and Mithi Tiny.
 * The model-specific Kotlin frontends own token mapping; this class only
 * returns pinned-version IPA from the requested language voice.
 */
@Keep
object EspeakNative {
    @Volatile private var ready = false
    private var activeUsers = 0
    private val initLock = Any()

    init {
        System.loadLibrary("deadshot_espeak")
    }

    private external fun nativeInitialize(dataPath: String): Int
    private external fun nativePhonemize(text: String, language: String, tie: Boolean): String
    private external fun nativeTerminate(): Int

    private val LANGUAGE_MARKER_REGEX =
        Regex("""\([a-z]{2}(?:-[a-z]{2,6})?\)|lang:[a-z]{2}(?:-[a-z]{2,6})?""")

    suspend fun initialize(context: Context) {
        synchronized(initLock) {
            if (ready) {
                activeUsers++
                return
            }
        }
        EspeakDataInstaller(context.applicationContext).install()
        synchronized(initLock) {
            if (!ready) {
                val dataRoot = File(context.applicationContext.filesDir, "tts-models")
                val sampleRate = nativeInitialize(dataRoot.absolutePath)
                check(sampleRate > 0) {
                    "eSpeak NG could not load the verified Bengali/English voice data."
                }
                ready = true
            }
            activeUsers++
        }
    }

    /** Release one runtime's eSpeak lease; native voice data is freed at zero users. */
    fun release() {
        synchronized(initLock) {
            if (activeUsers <= 0) return
            activeUsers--
            if (activeUsers == 0 && ready) {
                try {
                    nativeTerminate()
                } finally {
                    ready = false
                }
            }
        }
    }

    fun isReady(): Boolean = ready

    fun phonemize(text: String, language: String, tie: Boolean = true): String {
        check(ready) { "eSpeak NG has not been initialized." }
        require(text.isNotBlank()) { "Text for phonemization is empty." }
        require(text.length <= 16_384) { "Text for phonemization exceeds the safe bound." }
        val normalizedLanguage = language.trim().lowercase(Locale.ROOT)
        require(normalizedLanguage.matches(Regex("[a-z]{2,3}(?:-[a-z0-9]{2,8})?"))) {
            "Invalid eSpeak language identifier."
        }
        return nativePhonemize(text, normalizedLanguage, tie)
            .replace(LANGUAGE_MARKER_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .also {
                check(it.isNotEmpty()) { "eSpeak NG returned no phonemes for the requested text." }
            }
    }
}

private class EspeakDataInstaller(private val context: Context) {
    private val appContext = context.applicationContext
    private val assets = BundledTtsAssets(appContext)

    suspend fun install() {
        REQUIRED_DATA_FILES.forEach { relative ->
            assets.materializeVerified("espeak-ng-data/$relative")
        }
        val root = File(appContext.filesDir, "tts-models/espeak-ng-data")
        val required = listOf("phondata", "phonindex", "phontab", "intonations", "bn_dict", "en_dict")
        require(required.all { File(root, it).isFile }) {
            "Verified eSpeak NG core/Bengali/English data files are incomplete."
        }
    }

    companion object {
        private val REQUIRED_DATA_FILES = listOf(
            "phondata", "phondata-manifest", "phonindex", "phontab", "intonations",
            "as_dict", "bn_dict", "en_dict", "gu_dict", "hi_dict", "kn_dict",
            "ml_dict", "mr_dict", "or_dict", "pa_dict", "ta_dict", "te_dict",
            "lang/inc/as", "lang/inc/bn", "lang/inc/gu", "lang/inc/hi",
            "lang/inc/mr", "lang/inc/or", "lang/inc/pa",
            "lang/dra/kn", "lang/dra/ml", "lang/dra/ta", "lang/dra/te",
            "lang/gmw/en", "lang/gmw/en-US"
        )
    }
}

package com.deadshot.ai.core.skills

import com.deadshot.ai.core.audio.AndroidPlatformNarrationEngine
import com.deadshot.ai.core.audio.CreatorNarrationScriptExtractor
import com.deadshot.ai.core.audio.NarrationEmotion
import com.deadshot.ai.core.brain.BrainTask
import kotlinx.coroutines.CancellationException

/**
 * A real media-producing specialist. It writes verified WAV narration files through
 * Android's installed offline system TextToSpeech engine. Explicit emotion metadata is translated
 * into supported prosody controls without changing the channel's locked narrator.
 */
class CreatorVoiceoverSkill(
    private val profile: ProfessionalSkillProfile,
    private val engine: AndroidPlatformNarrationEngine
) : DeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the voiceover specialist." }
        val extracted = CreatorNarrationScriptExtractor.extract(task.instruction)
        val channelId = Regex("(?im)^CHANNEL_ID:\\s*([A-Za-z0-9._-]{3,48})\\s*$")
            .find(task.instruction)?.groupValues?.get(1) ?: "default"
        val emotionName = Regex("(?im)^NARRATION_EMOTION:\\s*([A-Za-z_-]{3,24})\\s*$")
            .find(task.instruction)?.groupValues?.get(1)
        val emotion = NarrationEmotion.parse(emotionName)
        val narratorCharacter = if (channelId == "the_cosmic_lens") {
            "The Cosmic Lens Narrator"
        } else {
            "Primary Narrator for $channelId"
        }
        val result = engine.generate(
            projectId = extracted.projectId,
            script = extracted.narrationText,
            languageTag = extracted.languageTag,
            channelId = channelId,
            emotion = emotion
        )
        require(result.chunks.isNotEmpty() && result.totalBytes > 0L) {
            "The TTS engine did not create any usable narration audio."
        }
        Result.success(
            buildString {
                appendLine("[REAL OFFLINE NARRATION AUDIO GENERATED]")
                appendLine("Project: ${result.projectId}")
                appendLine("Channel ID: $channelId")
                appendLine("Narrator character: $narratorCharacter")
                appendLine("Language: ${result.languageTag}")
                appendLine("Primary voice: ${result.voiceName}")
                appendLine("Voice identity lock: persisted per channel; silent substitution is blocked")
                appendLine("Engine: ${result.enginePackage ?: "Android platform TTS"}")
                appendLine("Synthesis mode: Android offline system voice only")
                appendLine("Expressive delivery: " + emotion.name)
                appendLine("Output directory: ${result.outputDirectory.absolutePath}")
                appendLine("Manifest: ${result.manifestFile.absolutePath}")
                appendLine("Audio chunks: ${result.chunks.size}")
                appendLine("Total WAV bytes: ${result.totalBytes}")
                result.chunks.forEach { chunk ->
                    appendLine(
                        "CHUNK ${chunk.index}: ${chunk.file.absolutePath} | " +
                            "${chunk.bytes} bytes | SHA-256 ${chunk.sha256}"
                    )
                }
                append("Voice identity remains fixed across every chunk in this narration run.")
            }
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}

package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorNarrationManifestLoader
import com.deadshot.ai.core.media.CreatorPcmAudioMixer
import com.deadshot.ai.core.media.CreatorSpeechDenoiser
import com.deadshot.ai.core.media.CreatorPcmPeakMaster
import com.deadshot.ai.core.media.CreatorPcmAudioAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Real local PCM sound-design stage.
 *
 * It assembles the hash-verified narration WAV chunks into one stereo 48 kHz
 * master stem with the bounded-memory PCM mixer. It deliberately does not invent
 * music, ambience, SFX or licence clearance when no trusted stems are supplied.
 */
class CreatorSoundDesignerSkill(
    private val profile: ProfessionalSkillProfile,
    private val projectsRootDirectory: File,
    private val mixer: CreatorPcmAudioMixer = CreatorPcmAudioMixer(),
    private val speechDenoiser: CreatorSpeechDenoiser = CreatorRnnoiseProcessor()
) : DeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override suspend fun execute(task: BrainTask): Result<String> {
        var stagingDirectory: File? = null
        return try {
        val executionContext = currentCoroutineContext()
        val checkActive = { executionContext.ensureActive() }
        require(task.skillId == id) { "Task skill ID does not match the sound-designer specialist." }
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Creator workflow ID is missing from the sound-design task.")
        val manifest = CreatorNarrationManifestLoader.loadLatest(
            projectsRoot = projectsRootDirectory,
            projectId = projectId,
            outputSampleRate = OUTPUT_SAMPLE_RATE
        ) ?: throw IllegalStateException(
            "A complete SHA-256 verified offline narration WAV manifest is required before sound design."
        )
        require(manifest.chunks.isNotEmpty()) { "The narration manifest contains no audio tracks." }

        val outputDirectory = File(projectsRootDirectory, "$projectId/generated/audio").canonicalFile
        val projectRoot = projectsRootDirectory.canonicalFile
        require(outputDirectory.toPath().startsWith(projectRoot.toPath())) {
            "Sound-design output escaped the app-private project directory."
        }
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the private sound-design output directory.")
        }
        // Stage every intermediate in a private per-run directory. Cancellation or failure
        // removes the whole staging tree and never exposes a half-finished master as final.
        val runDirectory = File(outputDirectory, ".sound-design-" + UUID.randomUUID().toString())
        require(runDirectory.mkdir()) { "Could not create isolated sound-design staging directory." }
        stagingDirectory = runDirectory
        // Run the bundled Xiph RNNoise model on every hash-verified narration chunk.
        // The processor resamples to 48 kHz mono for inference and returns 48 kHz stereo PCM.
        val denoisedTracks = manifest.chunks.mapIndexed { index, track ->
            checkActive()
            val denoisedFile = File(runDirectory, "narration-rnnoise-" + (index + 1).toString().padStart(3, '0') + ".wav")
            speechDenoiser.process(track.file, denoisedFile, checkActive = checkActive).let { track.copy(file = it.output) }
        }
        val output = File(runDirectory, "narration-mix.wav")
        val result = mixer.mixToWav(
            tracks = denoisedTracks,
            destination = output,
            outputSampleRate = OUTPUT_SAMPLE_RATE,
            outputChannels = OUTPUT_CHANNELS,
            checkActive = checkActive
        )
        require(result.output.isFile && result.output.length() >= 44L + result.dataBytes) {
            "PCM mixer did not produce a complete WAV file."
        }
        val masteredOutput = File(runDirectory, "narration-master.wav")
        val mastering = CreatorPcmPeakMaster().normalizeToWav(
            source = result.output,
            destination = masteredOutput,
            targetPeakDbfs = -1.0f,
            maxGain = 4.0f,
            checkActive = checkActive
        )
        val analysis = CreatorPcmAudioAnalyzer().analyze(masteredOutput, checkActive = checkActive)
        require(analysis.clippedSampleCount == 0L) {
            "Peak-mastered narration contains clipped PCM samples."
        }
        val digest = sha256(masteredOutput, checkActive)
        checkActive()
        val committedMix = File(outputDirectory, "narration-mix.wav")
        val committedMaster = File(outputDirectory, "narration-master.wav")
        moveCompletedFile(output, committedMix)
        moveCompletedFile(masteredOutput, committedMaster)
        Result.success(
            buildString {
                appendLine("[REAL LOCAL PCM SOUND MIX GENERATED]")
                appendLine("Project: $projectId")
                appendLine("Mix stem: ${committedMix.absolutePath}")
                appendLine("Peak-mastered output: ${committedMaster.absolutePath}")
                appendLine("Format: ${result.sampleRate} Hz · ${result.channels}-channel · 16-bit PCM WAV")
                appendLine("Duration: ${result.durationMillis} ms")
                appendLine("Frames: ${result.frameCount}")
                appendLine("Bytes: ${committedMaster.length()}")
                appendLine("Peak before: ${mastering.peakBefore}; peak after: ${mastering.peakAfter}; applied gain: ${mastering.appliedGain}")
                appendLine("Measured peak: ${analysis.peakDbfs} dBFS; RMS: ${analysis.rmsDbfs} dBFS; clipped samples: ${analysis.clippedSampleCount}")
                appendLine("Integrated loudness: ${analysis.integratedLufs?.let { "%.2f LUFS".format(it) } ?: "not measurable (short source or below the EBU absolute gate)"}")
                appendLine("SHA-256: $digest")
                appendLine("RNNoise-denoised narration chunks: ${denoisedTracks.size} (Xiph RNNoise 0b50c45; 48 kHz mono inference)")
                appendLine("Verified narration chunks mixed: ${manifest.chunks.size}")
                appendLine("Voice: ${manifest.voiceName}")
                appendLine("Music / ambience / SFX: not attached; no licensed stems were supplied to this run.")
                appendLine("Rights status: not self-certified; any external stem requires trusted provenance and licence review.")
                append("This is a peak-mastered narration stem, not LUFS mastering or a claim that the full cinematic soundtrack is complete.")
            }
        )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            stagingDirectory?.deleteRecursively()
        }
    }

    private fun moveCompletedFile(source: File, destination: File) {
        require(source.isFile && source.length() >= 44L) { "A complete staged PCM WAV is required before publishing sound output." }
        try {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun sha256(file: File, checkActive: () -> Unit): String = file.inputStream().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        while (true) {
            checkActive()
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val OUTPUT_SAMPLE_RATE = 48_000
        const val OUTPUT_CHANNELS = 2
        val WORKFLOW_ID = Regex("(?m)^WORKFLOW:[ \\t]*([A-Za-z0-9._-]{4,64})[ \\t]*$")
    }
}

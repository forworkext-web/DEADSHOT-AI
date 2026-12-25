package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorNarrationManifestLoader
import com.deadshot.ai.core.media.CreatorPcmAudioMixer
import com.deadshot.ai.core.media.CreatorPcmLoudnessMaster
import com.deadshot.ai.core.media.CreatorSpectralNoiseRepair
import com.deadshot.ai.core.media.CreatorSoundtrackManifestLoader
import com.deadshot.ai.core.media.CreatorProceduralSoundscapeEngine
import com.deadshot.ai.core.media.CreatorProceduralSoundscapeRights
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest

/**
 * Local multi-track sound stage. Hash-verified narration is mandatory. It uses
 * owner-reviewed imported stems when supplied; otherwise it synthesizes original
 * procedural music, ambience and transition accents. Generated stems are
 * provenance-hashed and remain pending owner review before final export.
 */
class CreatorSoundDesignerSkill(
    private val profile: ProfessionalSkillProfile,
    private val projectsRootDirectory: File,
    private val mixer: CreatorPcmAudioMixer = CreatorPcmAudioMixer()
) : ApprovalAwareDeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        ACTION.find(task.instruction)?.groupValues?.get(1)?.equals(
            "APPROVE_PROCEDURAL_SOUND_RIGHTS", ignoreCase = true
        ) == true

    override suspend fun executeWithOwnerApproval(
        task: BrainTask,
        ownerApproved: Boolean
    ): Result<String> {
        if (!requiresOwnerApproval(task)) return execute(task)
        if (!ownerApproved) return Result.failure(IllegalStateException(
            "Host owner approval is required before recording generated sound rights review."
        ))
        return try {
            require(task.skillId == id) { "Task skill ID does not match the sound-designer specialist." }
            val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("Creator workflow ID is missing from the rights-approval task.")
            val note = APPROVAL_NOTE.find(task.instruction)?.groupValues?.get(1)?.trim()
                ?: "Owner approved the exact SHA-256-pinned original procedural audio stems."
            Result.success(CreatorProceduralSoundscapeRights.approve(
                projectsRootDirectory, projectId, ownerApprovalConfirmed = true, approvalNote = note
            ))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    override suspend fun execute(task: BrainTask): Result<String> {
        return try {
        require(task.skillId == id) { "Task skill ID does not match the sound-designer specialist." }
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Creator workflow ID is missing from the sound-design task.")
        if (requiresOwnerApproval(task)) {
            throw IllegalStateException("Generated sound rights approval must pass through the host owner-approval gate.")
        }
        if (ACTION.find(task.instruction)?.groupValues?.get(1)?.equals("VERIFY_SOUND_RIGHTS", true) == true) {
            val externalSoundtrack = CreatorSoundtrackManifestLoader.load(
                projectsRootDirectory, projectId, OUTPUT_SAMPLE_RATE
            )
            val proceduralReview = CreatorProceduralSoundscapeRights.requireOwnerReviewed(
                projectsRootDirectory, projectId
            )
            require(externalSoundtrack != null || proceduralReview != null) {
                "Final export requires either an owner-reviewed imported soundtrack manifest or owner-reviewed original procedural sound stems."
            }
            val master = CreatorSoundtrackManifestLoader.loadVerifiedMasterTrack(
                projectsRootDirectory, projectId
            ) ?: throw IllegalStateException(
                "The hash-verified stereo soundtrack master receipt is missing; rerun sound design before final export."
            )
            val format = com.deadshot.ai.core.media.CreatorPcmWavReader.inspect(master.file)
            require(format.sampleRate == OUTPUT_SAMPLE_RATE && format.channels == 2 &&
                format.bitsPerSample == 16 && format.frameCount > 0) {
                "The approved soundtrack master is not a valid 48 kHz stereo PCM WAV."
            }
            return Result.success(buildString {
                appendLine("[SOUND RIGHTS AND MASTER VERIFIED]")
                appendLine("Project: $projectId")
                appendLine("External owner-reviewed stems: ${externalSoundtrack?.tracks?.size ?: 0}")
                appendLine("Procedural rights: ${proceduralReview ?: "not used"}")
                appendLine("Master: ${master.file.absolutePath}")
                appendLine("Sample rate: ${format.sampleRate} Hz · channels: ${format.channels} · frames: ${format.frameCount}")
                appendLine("SHA-256: ${sha256(master.file)}")
                append("This check is repeated by final export; any changed stem or master invalidates its hash-bound approval.")
            })
        }
        val narration = CreatorNarrationManifestLoader.loadLatest(
            projectsRoot = projectsRootDirectory,
            projectId = projectId,
            outputSampleRate = OUTPUT_SAMPLE_RATE
        ) ?: throw IllegalStateException(
            "A complete SHA-256 verified offline narration WAV manifest is required before sound design."
        )
        require(narration.chunks.isNotEmpty()) { "The narration manifest contains no audio tracks." }
        val soundtrack = CreatorSoundtrackManifestLoader.load(
            projectsRootDirectory, projectId, OUTPUT_SAMPLE_RATE
        )
        val narrationDurationMillis = narration.chunks.sumOf { chunk ->
            val format = com.deadshot.ai.core.media.CreatorPcmWavReader.inspect(chunk.file)
            format.frameCount * 1_000L / format.sampleRate
        }
        require(narrationDurationMillis in 1_000L..(30L * 60L * 1_000L)) {
            "Automatic procedural sound design supports narration up to 30 minutes per project; split longer documentaries into reels."
        }
        // If the owner has not supplied an owner-reviewed soundtrack manifest,
        // create original deterministic music, ambience and transition SFX.
        // These stems are marked pending owner review and remain blocked by the
        // existing final-export rights gate until the owner reviews them.
        val generatedSoundscape = if (soundtrack == null) {
            CreatorProceduralSoundscapeEngine(projectsRootDirectory).generate(
                projectId = projectId,
                durationMillis = narrationDurationMillis,
                seedText = projectId + ":" + narration.manifestFile.name
            )
        } else null
        val soundTracks = soundtrack?.tracks ?: generatedSoundscape?.tracks.orEmpty()
        val outputDirectory = File(projectsRootDirectory, "$projectId/generated/audio").canonicalFile
        val projectRoot = projectsRootDirectory.canonicalFile
        require(outputDirectory.toPath().startsWith(projectRoot.toPath())) {
            "Sound-design output escaped the app-private project directory."
        }
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the private sound-design output directory.")
        }
        val projectDirectory = File(projectRoot, projectId).canonicalFile
        val noiseProfileRelative = NOISE_PROFILE.find(task.instruction)?.groupValues?.get(1)
        val noiseProfile = noiseProfileRelative?.let { relative ->
            require(!relative.startsWith("/") && !relative.contains("\\") &&
                relative.split("/").none { it == ".." || it.isBlank() }) {
                "Noise-profile path must be a safe project-relative path."
            }
            File(projectDirectory, relative).canonicalFile.also { file ->
                require(file.toPath().startsWith(projectDirectory.toPath()) && file.isFile && file.canRead()) {
                    "Selected noise-only profile is missing or escapes the Creator project."
                }
            }
        }
        val processingContext = currentCoroutineContext()
        val repairedNarration = if (noiseProfile == null) narration.chunks else {
            val repairedDirectory = File(outputDirectory, "spectral-repair").canonicalFile
            require(repairedDirectory.toPath().startsWith(projectRoot.toPath()))
            if (!repairedDirectory.exists() && !repairedDirectory.mkdirs()) {
                throw IllegalStateException("Could not create the private spectral-repair directory.")
            }
            narration.chunks.mapIndexed { index, track ->
                val repaired = File(repairedDirectory, "narration-${(index + 1).toString().padStart(3, '0')}.wav")
                CreatorSpectralNoiseRepair().repair(track.file, noiseProfile, repaired) { processingContext.ensureActive() }
                track.copy(file = repaired)
            }
        }
        val mixTracks = repairedNarration + soundTracks
        val output = File(outputDirectory, "narration-mix.wav")
        val result = mixer.mixToWav(
            tracks = mixTracks,
            destination = output,
            outputSampleRate = OUTPUT_SAMPLE_RATE,
            outputChannels = OUTPUT_CHANNELS
        )
        require(result.output.isFile && result.output.length() >= 44L + result.dataBytes) {
            "PCM mixer did not produce a complete WAV file."
        }
        val masteredOutput = File(outputDirectory, "narration-master.wav")
        val mastering = CreatorPcmLoudnessMaster().masterToWav(
            source = result.output,
            destination = masteredOutput,
            targetIntegratedLufs = -14.0f,
            targetTruePeakDbtp = -1.0f,
            maxGainDb = 12.0f
        )
        require(mastering.after.truePeakDbtp <= -0.85f) {
            "Post-master ITU-R Annex 2 FIR true-peak measurement exceeds the safety ceiling."
        }
        val digest = sha256(masteredOutput)
        CreatorSoundtrackManifestLoader.writeMasterReceipt(
            projectsRootDirectory, projectId, masteredOutput, OUTPUT_SAMPLE_RATE,
            soundtrack?.tracks?.size ?: 0
        )
        Result.success(
            buildString {
                appendLine("[REAL LOCAL MULTI-TRACK SOUND MIX GENERATED]")
                appendLine("Project: $projectId")
                appendLine("Mix stem: ${result.output.absolutePath}")
                appendLine("LUFS/true-peak staged master: ${masteredOutput.absolutePath}")
                appendLine("Format: ${result.sampleRate} Hz · ${result.channels}-channel · 16-bit PCM WAV")
                appendLine("Duration: ${result.durationMillis} ms · frames: ${result.frameCount}")
                appendLine("Bytes: ${masteredOutput.length()} · SHA-256: $digest")
                appendLine("Integrated loudness before/after: ${mastering.before.integratedLufs} / ${mastering.after.integratedLufs} LUFS; target: ${mastering.targetIntegratedLufs} LUFS")
                appendLine("ITU-R BS.1770-5 Annex 2 4-phase FIR true-peak measurement before/after: ${mastering.before.truePeakDbtpEstimate} / ${mastering.after.truePeakDbtpEstimate} dBTP; ceiling: ${mastering.targetTruePeakDbtp} dBTP")
                appendLine("Applied gain: ${mastering.appliedGainDb} dB; peak-limited: ${mastering.peakLimited}")
                appendLine("Sample peak after mastering: ${mastering.after.samplePeakDbfs} dBFS; frames: ${mastering.after.frameCount}; duration: ${mastering.after.durationMillis} ms")
                appendLine("Narration chunks: ${narration.chunks.size}")
                appendLine("Spectral noise repair: ${if (noiseProfile == null) "not requested (no noise-only profile selected)" else "applied using owner-selected profile " + noiseProfile.relativeTo(projectDirectory)}")
                appendLine("Owner-reviewed imported soundtrack stems: ${soundtrack?.tracks?.size ?: 0}")
                appendLine("Original procedural music / ambience / transition SFX stems: ${generatedSoundscape?.generatedTrackCount ?: 0}")
                generatedSoundscape?.let {
                    appendLine("Procedural soundscape manifest: ${it.manifest.absolutePath}")
                    appendLine("Generated audio is original deterministic synthesis; rights status remains pending owner review before final export.")
                }
                soundtrack?.rightsBasisByFile?.forEach { (name, evidence) ->
                    appendLine("Owner-declared rights · $name: $evidence")
                }
                if (soundtrack != null) {
                    appendLine("External soundtrack rights declarations are recorded; independent licence review remains required before final export.")
                }
                append("The exact master is hash-receipted for the MP4 preview renderer. True-peak measurement uses the ITU-R BS.1770-5 Annex 2 48-tap four-phase FIR detector. EBU Tech 3341 conformance certification and independent listening QC are not claimed until their test evidence is recorded.")
            }
        )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private fun sha256(file: File): String = file.inputStream().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        while (true) {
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
        val ACTION = Regex("(?im)^ACTION:[ \\t]*([A-Z_]+)[ \\t]*$")
        val APPROVAL_NOTE = Regex("(?im)^APPROVAL_NOTE:[ \\t]*(.{1,500})$")
        val NOISE_PROFILE = Regex("(?im)^NOISE_PROFILE:[ \\t]*([A-Za-z0-9._/-]{1,180})[ \\t]*$")
    }
}

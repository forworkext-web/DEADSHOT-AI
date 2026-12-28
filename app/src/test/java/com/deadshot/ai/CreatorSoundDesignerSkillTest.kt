package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.skills.CreatorSoundDesignerSkill
import com.deadshot.ai.core.media.CreatorPcmWavReader
import com.deadshot.ai.core.media.CreatorRnnoiseResult
import com.deadshot.ai.core.media.CreatorSpeechDenoiser
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.sin

class CreatorSoundDesignerSkillTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun mixesVerifiedNarrationManifestIntoPrivateStereoMaster() = runBlocking {
        val projectId = "sound-test01"
        val projectsRoot = File(temporary.root, "creator-projects").also { assertTrue(it.mkdirs()) }
        val runDirectory = File(projectsRoot, "$projectId/generated/narration/run-1")
        assertTrue(runDirectory.mkdirs())
        val wave = File(runDirectory, "narration-001.wav")
        writeWave(wave, ShortArray(8_000) { index -> (sin(2.0 * PI * 440.0 * index / 8_000) * 4_000.0).toInt().toShort() })
        val manifest = JSONObject()
            .put("schema_version", 2)
            .put("status", "generated")
            .put("project_id", projectId)
            .put("channel_id", "the_cosmic_lens")
            .put("narrator_profile_id", "the_cosmic_lens_primary_narrator_v1")
            .put("voice_lock_policy", "persist exact offline voice and engine per channel; block silent substitution")
            .put("language_tag", "en-US")
            .put("voice_name", "Offline primary test voice")
            .put("network_required", false)
            .put("files", JSONArray().put(
                JSONObject()
                    .put("index", 1)
                    .put("path", wave.name)
                    .put("characters", 24)
                    .put("size_bytes", wave.length())
                    .put("sha256", sha256(wave))
            ))
        File(runDirectory, "narration-manifest.json").writeText(manifest.toString(), Charsets.UTF_8)

        val profile = ProfessionalSkillCatalog.runtimeProfiles().single { it.id == "sound_designer" }
        // Host-side JVM tests inject a deterministic PCM passthrough. Device builds use
        // the real JNI-backed Xiph RNNoise implementation by default.
        val testDenoiser = CreatorSpeechDenoiser { source, destination, checkActive ->
            checkActive()
            source.copyTo(destination, overwrite = true)
            val format = CreatorPcmWavReader.inspect(destination)
            CreatorRnnoiseResult(
                destination, format.sampleRate, format.channels, format.frameCount,
                format.frameCount * 1_000L / format.sampleRate
            )
        }
        val skill = CreatorSoundDesignerSkill(profile, projectsRoot, speechDenoiser = testDenoiser)
        val result = skill.execute(
            BrainTask(
                id = "sound-design-1",
                instruction = "WORKFLOW: $projectId\nCURRENT STEP: sound_design",
                skillId = "sound_designer"
            )
        ).getOrThrow()

        val audioDirectory = File(projectsRoot, "$projectId/generated/audio")
        val output = File(audioDirectory, "narration-master.wav")
        val mix = File(audioDirectory, "narration-mix.wav")
        assertTrue(output.isFile)
        assertTrue(output.length() > 44L)
        assertTrue(mix.isFile)
        assertTrue(mix.length() > 44L)
        assertTrue(audioDirectory.listFiles().orEmpty().none { it.name.startsWith(".sound-design-") })
        assertTrue(result.contains("[REAL LOCAL PCM SOUND MIX GENERATED]"))
        assertTrue(result.contains("Music / ambience / SFX: not attached"))
        assertTrue(result.contains("Peak-mastered output:"))
        assertTrue(result.contains("clipped samples: 0"))
        assertTrue(result.contains("Integrated loudness:"))
        assertTrue(result.contains("LUFS"))
        assertTrue(result.contains("SHA-256:"))
    }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }

    private fun writeWave(file: File, samples: ShortArray) {
        RandomAccessFile(file, "rw").use { out ->
            out.writeBytes("RIFF")
            out.writeIntLE(36 + samples.size * 2)
            out.writeBytes("WAVEfmt ")
            out.writeIntLE(16)
            out.writeShortLE(1)
            out.writeShortLE(1)
            out.writeIntLE(8_000)
            out.writeIntLE(16_000)
            out.writeShortLE(2)
            out.writeShortLE(16)
            out.writeBytes("data")
            out.writeIntLE(samples.size * 2)
            samples.forEach { out.writeShortLE(it.toInt()) }
        }
    }

    private fun RandomAccessFile.writeIntLE(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff)
        write((value ushr 24) and 0xff)
    }

    private fun RandomAccessFile.writeShortLE(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
    }
}

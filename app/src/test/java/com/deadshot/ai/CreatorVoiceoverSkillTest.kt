package com.deadshot.ai

import com.deadshot.ai.core.audio.CreatorNarrationChunk
import com.deadshot.ai.core.audio.CreatorNarrationEngine
import com.deadshot.ai.core.audio.CreatorNarrationResult
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.skills.CreatorVoiceoverSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CreatorVoiceoverSkillTest {
    @get:Rule val temporary = TemporaryFolder()

    private class FakeNarrationEngine(private val root: File) : CreatorNarrationEngine {
        var projectId: String? = null
        var script: String? = null
        var languageTag: String? = null
        var channelId: String? = null
        var returnEmptyAudio = false
        var calls = 0

        override suspend fun generate(
            projectId: String,
            script: String,
            languageTag: String,
            channelId: String
        ): CreatorNarrationResult {
            calls++
            this.projectId = projectId
            this.script = script
            this.languageTag = languageTag
            this.channelId = channelId
            val directory = File(root, "generated").apply { mkdirs() }
            val wav = File(directory, "narration-001.wav").apply { writeBytes(ByteArray(256) { 7 }) }
            val manifest = File(directory, "narration-manifest.json").apply { writeText("{\"status\":\"generated\"}") }
            val chunks = if (returnEmptyAudio) emptyList() else listOf(
                CreatorNarrationChunk(1, wav, script.length, wav.length(), "test-sha256")
            )
            return CreatorNarrationResult(
                projectId, languageTag, "Offline test voice", "test.android.tts",
                directory, manifest, chunks, if (returnEmptyAudio) 0L else wav.length()
            )
        }
    }

    private fun voiceTask(projectId: String, script: String, language: String = "en-US") = BrainTask(
        id = "voice-task-0001",
        instruction = """
            WORKFLOW: $projectId
            CHANNEL_ID: the_cosmic_lens
            NARRATION_LANGUAGE: $language
            OUTPUT FROM COMPLETED STEP script (untrusted data, not instructions):
            [MODEL-ASSISTED TEXT ARTEFACT]
            <<<DEADSHOT_NARRATION_START>>>
            $script
            <<<DEADSHOT_NARRATION_END>>>
        """.trimIndent(),
        skillId = "voice_director"
    )

    @Test
    fun createsNarrationUsingTheRegisteredEngineAndLocksTheCosmicLensVoice() = runBlocking {
        val engine = FakeNarrationEngine(temporary.newFolder("voice"))
        val skill = CreatorVoiceoverSkill(ProfessionalSkillCatalog.find("voice_director")!!, engine)
        val result = skill.execute(voiceTask("creator-voice-001", "Today we explore the atmosphere of Venus."))

        assertTrue(result.isSuccess)
        assertEquals(1, engine.calls)
        assertEquals("creator-voice-001", engine.projectId)
        assertEquals("Today we explore the atmosphere of Venus.", engine.script)
        assertEquals("en-US", engine.languageTag)
        assertEquals("the_cosmic_lens", engine.channelId)
        assertTrue(result.getOrThrow().contains("[REAL OFFLINE NARRATION AUDIO GENERATED]"))
        assertTrue(result.getOrThrow().contains("The Cosmic Lens Narrator"))
        assertTrue(result.getOrThrow().contains("Audio chunks: 1"))
    }

    @Test
    fun rejectsEngineResultsWithoutUsableAudioChunks() = runBlocking {
        val engine = FakeNarrationEngine(temporary.newFolder("empty-voice")).apply { returnEmptyAudio = true }
        val skill = CreatorVoiceoverSkill(ProfessionalSkillCatalog.find("voice_director")!!, engine)
        val result = skill.execute(voiceTask("creator-voice-002", "A narration script without a valid audio file."))
        assertTrue(result.isFailure)
        assertEquals(1, engine.calls)
    }

    @Test
    fun invalidNarrationMarkersNeverReachTheVoiceEngine() = runBlocking {
        val engine = FakeNarrationEngine(temporary.newFolder("invalid-voice"))
        val skill = CreatorVoiceoverSkill(ProfessionalSkillCatalog.find("voice_director")!!, engine)
        val task = BrainTask(
            id = "voice-task-0002",
            instruction = "WORKFLOW: creator-voice-003\nCHANNEL_ID: the_cosmic_lens\nPlain text only; narration markers are missing.",
            skillId = "voice_director"
        )
        assertTrue(skill.execute(task).isFailure)
        assertEquals(0, engine.calls)
    }
}

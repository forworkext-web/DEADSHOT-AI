package com.deadshot.ai.core.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorShortsBatchPlanFactoryTest {

    @Test
    fun buildsExactlyThreeDistinctSequentialShortsPlans() {
        val topic = "How deep ocean ecosystems survive without sunlight"
        val plans = CreatorShortsBatchPlanFactory.build(
            topic = topic,
            batchId = "cosmic_batch_2026"
        )

        assertEquals(3, plans.size)
        assertEquals(listOf(1, 2, 3), plans.map { it.index })
        assertEquals(3, plans.map { it.projectId }.distinct().size)
        plans.forEach { short ->
            assertEquals(8, short.plan.steps.size)
            assertEquals(
                listOf("script", "storyboard", "motion", "voiceover", "sound", "timeline", "video", "metadata"),
                short.plan.steps.map { it.id }
            )
            val script = short.plan.steps.single { it.id == "script" }.instruction
            assertTrue(script.contains("<<<DEADSHOT_NARRATION_START>>>"))
            assertTrue(script.contains("<<<DEADSHOT_NARRATION_END>>>"))
            val metadata = short.plan.steps.single { it.id == "metadata" }.instruction
            assertTrue(metadata.contains("OWNER-SELECTED TOPIC: $topic"))
            assertTrue(metadata.contains("three distinct"))
            val timeline = short.plan.steps.single { it.id == "timeline" }
            assertTrue(timeline.instruction.contains("CANVAS_PROFILE: VERTICAL_1080X1920"))
            assertEquals("the_cosmic_lens", Regex("CHANNEL_ID: ([A-Za-z0-9._-]+)")
                .find(short.plan.steps.single { it.id == "voiceover" }.instruction)?.groupValues?.get(1))
        }
    }

    @Test
    fun documentaryDerivedShortsReuseTheSourceEvidenceLedger() {
        val plans = CreatorShortsBatchPlanFactory.build(
            topic = "A verified science topic",
            batchId = "derived_batch_01",
            sourceProjectId = "documentary-project",
            documentaryScriptContext = "Approved documentary narration about verified science."
        )
        plans.forEach { short ->
            assertEquals(9, short.plan.steps.size)
            assertEquals("research", short.plan.steps.first().id)
            assertEquals("research_verification", short.plan.steps.first().skillId)
            assertTrue(short.plan.steps.first().instruction.contains("REUSE_PROJECT_LEDGER_FROM: documentary-project"))
            assertTrue(short.plan.steps.single { it.id == "script" }.dependsOn.contains("research"))
            assertTrue(short.plan.steps.single { it.id == "script" }.instruction.contains("Approved documentary narration about verified science."))
            assertTrue(short.plan.steps.single { it.id == "timeline" }.dependsOn.contains("research"))
        }
    }

    @Test
    fun eachShortUsesAnIndependentEditorialAngle() {
        val plans = CreatorShortsBatchPlanFactory.build("A topic worth explaining", "batch_1234")
        assertEquals(3, plans.map { it.editorialAngle }.distinct().size)
    }

    @Test
    fun selectedChannelIdentityAndMemoryReachEveryShortStage() {
        val plans = CreatorShortsBatchPlanFactory.build(
            topic = "A science topic",
            batchId = "batch_12345",
            channelId = "personal_channel",
            channelName = "My Personal Channel",
            channelProfileMemory = "English educational channel for curious adult learners."
        )

        assertEquals(3, plans.size)
        plans.forEach { short ->
            assertTrue(short.plan.steps.single { it.id == "script" }.instruction
                .contains("My Personal Channel"))
            assertTrue(short.plan.steps.single { it.id == "script" }.instruction
                .contains("curious adult learners"))
            assertTrue(short.plan.steps.single { it.id == "voiceover" }.instruction
                .contains("CHANNEL_ID: personal_channel"))
        }
    }

    @Test
    fun rejectsBlankOversizedTopicsAndUnsafeBatchIds() {
        assertTrue(runCatching { CreatorShortsBatchPlanFactory.build(" ", "batch_1234") }.isFailure)
        assertTrue(runCatching { CreatorShortsBatchPlanFactory.build("x".repeat(501), "batch_1234") }.isFailure)
        assertTrue(runCatching { CreatorShortsBatchPlanFactory.build("topic", "../bad") }.isFailure)
        assertTrue(runCatching { CreatorShortsBatchPlanFactory.build("topic", "ab") }.isFailure)
    }
}

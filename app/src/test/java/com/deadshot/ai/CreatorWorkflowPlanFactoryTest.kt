package com.deadshot.ai

import com.deadshot.ai.core.workflow.CreatorWorkflowPlanFactory
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStepSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorWorkflowPlanFactoryTest {
    @Test
    fun documentaryFallbackBuildsSequentialMultiSkillPipeline() {
        val plan = CreatorWorkflowPlanFactory.create("creator-test01", "YouTube Documentary", "Venus")
        assertEquals(16, plan.steps.size)
        assertEquals("Venus", plan.steps.first().instruction.substringAfter("OWNER-SELECTED TOPIC: "))
        assertEquals("research_verification", plan.steps.first().skillId)
        assertEquals("documentary_quality_controller", plan.steps.first { it.id == "qa" }.skillId)
        assertEquals("creator_delivery_packager", plan.steps.first { it.id == "delivery" }.skillId)
        assertTrue(plan.steps.first { it.id == "delivery" }.dependsOn.containsAll(listOf("qa", "shorts", "packaging")))
        assertEquals(
            "creator_delivery_packager",
            plan.steps.first { it.id == "delivery" }.skillId
        )
        assertTrue(plan.steps.first { it.id == "delivery" }.instruction.contains("DOCUMENTARY_SHA256"))
        assertTrue(plan.steps.first { it.id == "delivery" }.instruction.contains("owner must already have approved"))
        assertTrue(plan.steps.first { it.id == "archive" }.dependsOn.contains("delivery"))
        assertTrue(plan.steps.first { it.id == "qa" }.dependsOn.containsAll(
            listOf("research", "script", "storyboard", "sound", "edit", "rights", "packaging")
        ))
        assertTrue(plan.steps.first { it.id == "timeline" }.dependsOn.containsAll(
            listOf("research", "script", "storyboard", "motion", "voice")
        ))
    }

    @Test
    fun shortsAndResearchFormatsUseSmallerPipelines() {
        val shorts = CreatorWorkflowPlanFactory.create("creator-short01", "YouTube Shorts", "Mars")
        val research = CreatorWorkflowPlanFactory.create("creator-research01", "Research & Script", "Oceans")
        val threeShorts = CreatorWorkflowPlanFactory.create("creator-batch01", "Three YouTube Shorts", "Oceans")
        assertTrue(shorts.steps.size < 13)
        assertEquals(5, research.steps.size)
        assertTrue(shorts.steps.all { it.actionKind.name == "CREATE_LOCAL_DRAFT" })
        assertTrue(shorts.steps.first { it.id == "timeline" }.dependsOn.containsAll(
            listOf("research", "script", "visuals", "motion", "voice")
        ))
    }


    @Test
    fun threeShortsFallbackInvokesOnlyTheSequentialBatchSpecialist() {
        val plan = CreatorWorkflowPlanFactory.create(
            "creator-batch01",
            "Three YouTube Shorts",
            "How deep ocean ecosystems survive without sunlight"
        )

        assertEquals(1, plan.steps.size)
        assertEquals("creator_shorts_batch", plan.steps.single().skillId)
        assertTrue(plan.steps.single().instruction.startsWith("TOPIC: How deep ocean ecosystems survive without sunlight"))
        assertTrue(plan.steps.single().instruction.contains("do not upload or publish"))
        assertTrue(CreatorWorkflowPlanFactory.missingRequiredSkillIds("Three YouTube Shorts", plan).isEmpty())

        val incomplete = plan.copy(steps = emptyList())
        assertEquals(
            listOf("creator_shorts_batch"),
            CreatorWorkflowPlanFactory.missingRequiredSkillIds("Three YouTube Shorts", incomplete)
        )
    }

    @Test
    fun creatorResearchStepUsesAuthoritativeOwnerSelectedTopic() {
        val plan = WorkflowPlan(
            id = "creator-test01",
            title = "Documentary",
            steps = listOf(
                WorkflowStepSpec(
                    id = "research",
                    skillId = "research_verification",
                    instruction = "Build a research ledger.\nOWNER-SELECTED TOPIC: model-invented topic"
                )
            )
        )

        val updated = CreatorWorkflowPlanFactory.attachOwnerSelectedTopic(plan, "Venus atmosphere")
        val instruction = updated.steps.single().instruction
        assertTrue(instruction.contains("OWNER-SELECTED TOPIC: Venus atmosphere"))
        assertFalse(instruction.contains("model-invented topic"))
        assertTrue(instruction.length <= 3_000)
    }

    @Test
    fun documentaryPlanMissingCoreSpecialistIsDetected() {
        val complete = CreatorWorkflowPlanFactory.create("creator-test01", "YouTube Documentary", "Venus")
        val incomplete = complete.copy(
            steps = complete.steps.filterNot { it.skillId == "sound_designer" }
        )

        assertEquals(
            listOf("sound_designer"),
            CreatorWorkflowPlanFactory.missingRequiredSkillIds("YouTube Documentary", incomplete)
        )
    }

    @Test
    fun completeBuiltInPipelinesContainEveryRequiredSpecialist() {
        val documentary = CreatorWorkflowPlanFactory.create("creator-test01", "YouTube Documentary", "Venus")
        val shorts = CreatorWorkflowPlanFactory.create("creator-short01", "YouTube Shorts", "Mars")
        val research = CreatorWorkflowPlanFactory.create("creator-research01", "Research & Script", "Oceans")
        val threeShorts = CreatorWorkflowPlanFactory.create("creator-batch01", "Three YouTube Shorts", "Oceans")

        assertTrue(CreatorWorkflowPlanFactory.missingRequiredSkillIds("YouTube Documentary", documentary).isEmpty())
        assertTrue(CreatorWorkflowPlanFactory.missingRequiredSkillIds("YouTube Shorts", shorts).isEmpty())
        assertTrue(CreatorWorkflowPlanFactory.missingRequiredSkillIds("Research & Script", research).isEmpty())
        assertTrue(CreatorWorkflowPlanFactory.missingRequiredSkillIds("Three YouTube Shorts", threeShorts).isEmpty())
    }

    @Test
    fun selectedChannelMemoryIsInjectedIntoEverySpecialistStep() {
        val base = CreatorWorkflowPlanFactory.create("creator-test01", "YouTube Documentary", "Venus")
        val updated = CreatorWorkflowPlanFactory.attachChannelProfile(
            base, "the_cosmic_lens", "The Cosmic Lens",
            "Global English science documentary channel. One fixed primary narrator."
        )
        assertTrue(updated.steps.all { it.instruction.contains("CHANNEL_ID: the_cosmic_lens") })
        assertTrue(updated.steps.all { it.instruction.contains("CHANNEL_NAME: The Cosmic Lens") })
        assertTrue(updated.steps.all { it.instruction.contains("CHANNEL_PROFILE_MEMORY:") })
        assertTrue(updated.steps.first { it.skillId == "voice_director" }.instruction.contains("One fixed primary narrator"))
    }

    @Test
    fun updatingChannelMemoryReplacesOldContextWithoutLeakingBetweenChannels() {
        val base = CreatorWorkflowPlanFactory.create("creator-test01", "YouTube Documentary", "Venus")
        val first = CreatorWorkflowPlanFactory.attachChannelProfile(base, "the_cosmic_lens", "The Cosmic Lens", "Old memory")
        val updated = CreatorWorkflowPlanFactory.attachChannelProfile(first, "personal_channel", "My Personal Channel", "New memory")
        val instruction = updated.steps.first().instruction
        assertTrue(instruction.contains("CHANNEL_ID: personal_channel"))
        assertTrue(instruction.contains("CHANNEL_PROFILE_MEMORY: New memory"))
        assertFalse(instruction.contains("CHANNEL_ID: the_cosmic_lens"))
        assertFalse(instruction.contains("Old memory"))
    }

    @Test
    fun invalidTopicIsRejected() {
        try {
            CreatorWorkflowPlanFactory.create("creator-test01", "YouTube Documentary", " ")
            throw AssertionError("Blank topic must be rejected.")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}

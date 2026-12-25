package com.deadshot.ai.core.character

import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DualCharacterDebateSessionControllerTest {
    @Test
    fun voicePauseResumeAndStopControlActiveSession() {
        val job = Job()
        DualCharacterDebateSessionController.begin(job, "test task")
        assertEquals(DebateSessionState.RUNNING, DualCharacterDebateSessionController.state.value.state)

        assertTrue(DualCharacterDebateSessionController.handleVoiceCommand("DEADSHOT pause debate")!!.contains("Pause"))
        assertEquals(DebateSessionState.PAUSED, DualCharacterDebateSessionController.state.value.state)

        assertTrue(DualCharacterDebateSessionController.handleVoiceCommand("DEADSHOT resume debate")!!.contains("চালু"))
        assertEquals(DebateSessionState.RUNNING, DualCharacterDebateSessionController.state.value.state)

        assertTrue(DualCharacterDebateSessionController.handleVoiceCommand("DEADSHOT stop debate")!!.contains("বন্ধ"))
        assertEquals(DebateSessionState.STOPPED, DualCharacterDebateSessionController.state.value.state)
        assertFalse(job.isActive)
    }

    @Test
    fun staleStoppedSessionCannotClearANewerDebate() {
        val oldJob = Job()
        DualCharacterDebateSessionController.begin(oldJob, "old")
        DualCharacterDebateSessionController.stopByVoice()

        val newJob = Job()
        DualCharacterDebateSessionController.begin(newJob, "new")
        DualCharacterDebateSessionController.finish(oldJob)

        assertEquals(DebateSessionState.RUNNING, DualCharacterDebateSessionController.state.value.state)
        assertEquals("new", DualCharacterDebateSessionController.state.value.topic)
        newJob.cancel()
        DualCharacterDebateSessionController.finish(newJob)
    }

    @Test
    fun unrelatedVoiceCommandDoesNotChangeDebateState() {
        val job = Job()
        DualCharacterDebateSessionController.begin(job, "test task")
        assertEquals(null, DualCharacterDebateSessionController.handleVoiceCommand("switch to dark mode"))
        assertEquals(DebateSessionState.RUNNING, DualCharacterDebateSessionController.state.value.state)
        job.cancel()
        DualCharacterDebateSessionController.finish(job)
    }
}

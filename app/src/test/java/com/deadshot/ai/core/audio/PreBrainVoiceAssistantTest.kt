package com.deadshot.ai.core.audio

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreBrainVoiceAssistantTest {
    @Test
    fun bengaliGreetingWorksWithoutAnyBrainProvider() {
        val reply = PreBrainVoiceAssistant.reply("হ্যালো DEADSHOT")
        assertNotNull(reply)
        assertTrue(reply!!.contains("আমি DEADSHOT"))
    }

    @Test
    fun englishGreetingWorksOffline() {
        assertNotNull(PreBrainVoiceAssistant.reply("Hello"))
    }

    @Test
    fun identityAndHelpAreAvailableBeforeBrainConnection() {
        assertNotNull(PreBrainVoiceAssistant.reply("তুমি কে"))
        assertNotNull(PreBrainVoiceAssistant.reply("তুমি কী করতে পারো"))
        assertNotNull(PreBrainVoiceAssistant.reply("What can you do?"))
    }

    @Test
    fun brainStatusExplainsIndependentVoiceReadiness() {
        val reply = PreBrainVoiceAssistant.reply("তোমার ব্রেইন কানেক্ট আছে?")
        assertNotNull(reply)
        assertTrue(reply!!.contains("voice system"))
    }

    @Test
    fun complexRequestsAreNotPretendedToBeSolved() {
        assertTrue(PreBrainVoiceAssistant.reply("Explain quantum field theory") == null)
        assertTrue(PreBrainVoiceAssistant.brainUnavailable("Explain quantum field theory").contains("AI brain"))
    }
}

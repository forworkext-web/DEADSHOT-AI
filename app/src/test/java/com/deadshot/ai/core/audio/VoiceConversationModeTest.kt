package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceConversationModeTest {
    @Test fun parsesEnglishStartAndStopCommands() {
        assertEquals(VoiceConversationMode.Command.START, VoiceConversationMode.parseCommand("Voice Mode Start"))
        assertEquals(VoiceConversationMode.Command.START, VoiceConversationMode.parseCommand("Please start voice mode"))
        assertEquals(VoiceConversationMode.Command.STOP, VoiceConversationMode.parseCommand("Voice Mode Off"))
        assertEquals(VoiceConversationMode.Command.STOP, VoiceConversationMode.parseCommand("Stop voice mode"))
        assertEquals(VoiceConversationMode.Command.STOP, VoiceConversationMode.parseCommand("Please turn voice mode off"))
    }

    @Test fun parsesBengaliStartAndStopCommands() {
        assertEquals(VoiceConversationMode.Command.START, VoiceConversationMode.parseCommand("ভয়েস মোড চালু করো"))
        assertEquals(VoiceConversationMode.Command.START, VoiceConversationMode.parseCommand("ভয়েস মোড স্টার্ট"))
        assertEquals(VoiceConversationMode.Command.STOP, VoiceConversationMode.parseCommand("ভয়েস মোড বন্ধ করো"))
        assertEquals(VoiceConversationMode.Command.STOP, VoiceConversationMode.parseCommand("ভয়েস মোড অফ"))
    }

    @Test fun parsesWakeWordEnableAndDisableCommandsInEnglishAndBengali() {
        assertEquals(VoiceConversationMode.Command.WAKE_ENABLE, VoiceConversationMode.parseCommand("Enable wake word"))
        assertEquals(VoiceConversationMode.Command.WAKE_ENABLE, VoiceConversationMode.parseCommand("ওয়েক ওয়ার্ড চালু করো"))
        assertEquals(VoiceConversationMode.Command.WAKE_DISABLE, VoiceConversationMode.parseCommand("Turn off wake word"))
        assertEquals(VoiceConversationMode.Command.WAKE_DISABLE, VoiceConversationMode.parseCommand("ওয়েক ওয়ার্ড বন্ধ করো"))
    }

    @Test fun ignoresAmbiguousOrUnrelatedText() {
        assertNull(VoiceConversationMode.parseCommand("Voice mode start and voice mode off"))
        assertNull(VoiceConversationMode.parseCommand("Turn the music off"))
        assertNull(VoiceConversationMode.parseCommand("I do not want voice mode off"))
        assertNull(VoiceConversationMode.parseCommand(""))
    }
}

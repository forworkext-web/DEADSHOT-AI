package com.deadshot.ai.core.character

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CharacterModeControllerTest {
    @Test
    fun recognizesBanglaDarkSwitchCommands() {
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("DEADSHOT, ডার্ক মোডে যাও"))
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("ডার্ক মোড চালু করো"))
    }

    @Test
    fun recognizesEnglishDarkSwitchCommands() {
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("Switch to dark mode"))
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("Activate dark character"))
    }

    @Test
    fun recognizesBanglaAndEnglishNormalSwitchCommands() {
        assertEquals(CharacterMode.NORMAL, CharacterModeController.resolveVoiceCommand("নরমাল মোডে ফিরে এসো"))
        assertEquals(CharacterMode.NORMAL, CharacterModeController.resolveVoiceCommand("Return to normal mode"))
    }

    @Test
    fun ordinaryConversationAndAmbiguousCommandsDoNotSwitch() {
        assertNull(CharacterModeController.resolveVoiceCommand("আজ ডার্ক মোড সম্পর্কে বলো"))
        assertNull(CharacterModeController.resolveVoiceCommand("ডার্ক মোড নাকি নরমাল মোড?"))
        assertNull(CharacterModeController.resolveVoiceCommand(""))
    }

    @Test
    fun excessivelyLongTranscriptIsRejected() {
        assertNull(CharacterModeController.resolveVoiceCommand("ডার্ক মোডে যাও " + "কথা ".repeat(100)))
    }
}

package com.deadshot.ai.core.character

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterModeControllerTest {
    @Test
    fun recognizesBanglaDarkSwitchCommands() {
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("DEADSHOT, ডার্ক মোডে যাও"))
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("ডার্ক মোড চালু করো"))
    }

    @Test
    fun preservesBengaliCombiningMarksAndPunctuationDuringNormalization() {
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("DEADSHOT, ডার্ক মোডে যাও!"))
        assertEquals(CharacterMode.NORMAL, CharacterModeController.resolveVoiceCommand("নরমাল মোডে ফিরে এসো।"))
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
    fun recognizesNaturalBanglaAndMixedLanguageCharacterCommands() {
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("DEADSHOT ডার্ক ক্যারেক্টারে যাও"))
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("ডার্কে যাও"))
        assertEquals(CharacterMode.DARK, CharacterModeController.resolveVoiceCommand("switch to dark character"))
        assertEquals(CharacterMode.NORMAL, CharacterModeController.resolveVoiceCommand("স্বাভাবিক চরিত্রে ফিরে এসো"))
        assertEquals(CharacterMode.NORMAL, CharacterModeController.resolveVoiceCommand("নরমাল চরিত্রে যাও"))
        assertEquals(CharacterMode.NORMAL, CharacterModeController.resolveVoiceCommand("go back to normal"))
    }

    @Test
    fun ordinaryConversationAndAmbiguousCommandsDoNotSwitch() {
        assertNull(CharacterModeController.resolveVoiceCommand("আজ ডার্ক মোড সম্পর্কে বলো"))
        assertNull(CharacterModeController.resolveVoiceCommand("ডার্ক মোড নাকি নরমাল মোড?"))
        assertNull(CharacterModeController.resolveVoiceCommand(""))
    }

    @Test
    fun normalAndDarkHaveDistinctPersonalityProfiles() {
        val normal = CharacterMode.NORMAL.promptDirective
        val dark = CharacterMode.DARK.promptDirective
        assertTrue(normal.contains("supportive"))
        assertTrue(dark.contains("skeptical"))
        assertTrue(dark.contains("failure modes"))
        assertTrue(normal.contains("Bengali and English"))
        assertTrue(normal.contains("whichever language"))
        assertTrue(normal.contains("patient teacher"))
        assertTrue(dark.contains("Bengali and English"))
        assertTrue(dark.contains("tactical strategist"))
        assertTrue(dark.contains("DARK SECURITY / ADVANCED HACKING LAB"))
        assertTrue(dark.contains("SECURITY_MODULE_BATCH"))
        assertTrue(dark.contains("DarkSecurityModuleEngine"))
        assertTrue(dark.contains("19 module-specific offline analyzers"))
        assertTrue(dark.contains("Do not bypass host authorization"))
        assertTrue(normal != dark)
    }

    @Test
    fun bothCharactersKeepFastPlaybackWhileDarkUsesLowerPitch() {
        val normal = CharacterMode.NORMAL.voicePlaybackProfile
        val dark = CharacterMode.DARK.voicePlaybackProfile
        assertTrue(normal.speed >= 1.0f)
        assertEquals(normal.speed, dark.speed, 0.0f)
        assertTrue(dark.pitch < normal.pitch)
        assertEquals("soft-natural-fast", normal.styleName)
        assertEquals("deep-dark-fast", dark.styleName)
        assertEquals(0, normal.voiceIdentitySlot)
        assertEquals(1, dark.voiceIdentitySlot)
    }

    @Test
    fun excessivelyLongTranscriptIsRejected() {
        assertNull(CharacterModeController.resolveVoiceCommand("ডার্ক মোডে যাও " + "কথা ".repeat(100)))
    }
}

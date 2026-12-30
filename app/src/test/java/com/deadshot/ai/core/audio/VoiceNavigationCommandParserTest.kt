package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceNavigationCommandParserTest {
    @Test
    fun parsesEnglishDestinations() {
        assertEquals("security", VoiceNavigationCommandParser.parse("open voice settings"))
        assertEquals("connectors", VoiceNavigationCommandParser.parse("show plugins"))
        assertEquals("connectors", VoiceNavigationCommandParser.parse("show connected plugins"))
        assertEquals("connectors", VoiceNavigationCommandParser.parse("connect an MCP server"))
        assertEquals("repository", VoiceNavigationCommandParser.parse("open repository console"))
        assertEquals("browser", VoiceNavigationCommandParser.parse("go to browser"))
        assertEquals("history", VoiceNavigationCommandParser.parse("open history"))
        assertEquals("chat", VoiceNavigationCommandParser.parse("open chat"))
    }

    @Test
    fun parsesBanglaDestinations() {
        assertEquals("security", VoiceNavigationCommandParser.parse("সেটিংস খোলো"))
        assertEquals("connectors", VoiceNavigationCommandParser.parse("প্লাগইন খোলো"))
        assertEquals("repository", VoiceNavigationCommandParser.parse("রিপোজিটরি কনসোল খোলো"))
        assertEquals("browser", VoiceNavigationCommandParser.parse("ব্রাউজার খোলো"))
    }

    @Test
    fun rejectsUnrelatedAndOversizedText() {
        assertNull(VoiceNavigationCommandParser.parse("tell me a joke"))
        assertNull(VoiceNavigationCommandParser.parse("I do not want to open settings"))
        assertNull(VoiceNavigationCommandParser.parse("don't open settings"))
        assertNull(VoiceNavigationCommandParser.parse("না, সেটিংস খোলো"))
        assertNull(VoiceNavigationCommandParser.parse("x".repeat(121)))
    }
}

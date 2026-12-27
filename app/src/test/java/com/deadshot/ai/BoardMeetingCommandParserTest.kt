package com.deadshot.ai

import com.deadshot.ai.core.device.BoardMeetingCommand
import com.deadshot.ai.core.device.BoardMeetingCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardMeetingCommandParserTest {
    @Test
    fun parsesEnglishMeetingCommandsAfterWakeWord() {
        assertEquals(BoardMeetingCommand.START_NORMAL, BoardMeetingCommandParser.parseAfterWake("start normal board meeting"))
        assertEquals(BoardMeetingCommand.START_DARK, BoardMeetingCommandParser.parseAfterWake("dark board meeting"))
        assertEquals(BoardMeetingCommand.END, BoardMeetingCommandParser.parseAfterWake("end meeting"))
        assertEquals(BoardMeetingCommand.START_NORMAL, BoardMeetingCommandParser.parseAfterWake("Deadshot, normal board meeting start"))
    }

    @Test
    fun parsesBanglaMeetingCommandsAfterWakeWord() {
        assertEquals(BoardMeetingCommand.START_NORMAL, BoardMeetingCommandParser.parseAfterWake("নরমাল বোর্ড মিটিং শুরু করো"))
        assertEquals(BoardMeetingCommand.START_DARK, BoardMeetingCommandParser.parseAfterWake("ডেডশট, ডার্ক বোর্ড মিটিং চালু করো"))
        assertEquals(BoardMeetingCommand.END, BoardMeetingCommandParser.parseAfterWake("মিটিং শেষ করো"))
    }

    @Test
    fun rejectsUnlistedOrAmbiguousCommands() {
        assertNull(BoardMeetingCommandParser.parseAfterWake("start a meeting with my team"))
        assertNull(BoardMeetingCommandParser.parseAfterWake("delete all files"))
        assertNull(BoardMeetingCommandParser.parseAfterWake("normal board meeting and send an email"))
        assertNull(BoardMeetingCommandParser.parseAfterWake(""))
    }
}

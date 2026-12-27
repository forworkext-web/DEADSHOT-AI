package com.deadshot.ai

import com.deadshot.ai.core.audio.BoardMeetingCommand
import com.deadshot.ai.core.audio.BoardMeetingCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardMeetingCommandParserTest {
    @Test fun parsesEnglishAndBanglaMeetingCommands() {
        assertEquals(BoardMeetingCommand.START_NORMAL, BoardMeetingCommandParser.parse("Deadshot, start normal board meeting"))
        assertEquals(BoardMeetingCommand.START_NORMAL, BoardMeetingCommandParser.parse("Normal Board Meeting শুরু করো"))
        assertEquals(BoardMeetingCommand.START_DARK, BoardMeetingCommandParser.parse("ডার্ক বোর্ড মিটিং চালু করো"))
        assertEquals(BoardMeetingCommand.END, BoardMeetingCommandParser.parse("Deadshot, meeting শেষ করো"))
        assertEquals(BoardMeetingCommand.END, BoardMeetingCommandParser.parse("end meeting"))
    }

    @Test fun rejectsAmbiguousOrEmbeddedCommands() {
        assertNull(BoardMeetingCommandParser.parse("How do I start a normal board meeting?"))
        assertNull(BoardMeetingCommandParser.parse("start normal board meeting and delete files"))
        assertNull(BoardMeetingCommandParser.parse("please explain 'end meeting'"))
    }
}

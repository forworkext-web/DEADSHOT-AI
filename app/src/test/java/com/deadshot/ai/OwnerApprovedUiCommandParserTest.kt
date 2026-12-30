package com.deadshot.ai

import com.deadshot.ai.core.device.OwnerApprovedUiCommand
import com.deadshot.ai.core.device.OwnerApprovedUiCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnerApprovedUiCommandParserTest {
    @Test
    fun parsesExactVisibleLabelTap() {
        assertEquals(
            OwnerApprovedUiCommand.TapExactLabel("Settings"),
            OwnerApprovedUiCommandParser.parse("tap exact visible text: \"Settings\"")
        )
    }

    @Test
    fun parsesFocusedFieldTextWithoutSubmitting() {
        assertEquals(
            OwnerApprovedUiCommand.TypeIntoFocusedField("Hello from DEADSHOT"),
            OwnerApprovedUiCommandParser.parse("phone: type into focused field: Hello from DEADSHOT")
        )
    }

    @Test
    fun rejectsCoordinatesAndUnboundedNaturalLanguage() {
        assertNull(OwnerApprovedUiCommandParser.parse("tap at coordinates 200, 400"))
        assertNull(OwnerApprovedUiCommandParser.parse("please click whatever looks right"))
        assertNull(OwnerApprovedUiCommandParser.parse("swipe from 20,30 to 80,90"))
    }

    @Test
    fun rejectsEmptyAndOversizedPayloads() {
        assertNull(OwnerApprovedUiCommandParser.parse("tap exact visible text:"))
        assertNull(OwnerApprovedUiCommandParser.parse("type into focused field: " + "x".repeat(501)))
        assertNull(OwnerApprovedUiCommandParser.parse("tap exact visible text: " + "x".repeat(121)))
    }
}

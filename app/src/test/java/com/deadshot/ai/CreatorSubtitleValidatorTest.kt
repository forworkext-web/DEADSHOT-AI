package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorSubtitleFormat
import com.deadshot.ai.core.media.CreatorSubtitleValidator
import org.junit.Assert.*
import org.junit.Test

class CreatorSubtitleValidatorTest {
    @Test fun acceptsValidSrt() {
        val r = CreatorSubtitleValidator.validate("1\n00:00:01,000 --> 00:00:02,500\nHello\n\n2\n00:00:03,000 --> 00:00:04,000\nNext", CreatorSubtitleFormat.SRT, 5000)
        assertTrue(r.passed); assertEquals(2, r.cues.size)
    }
    @Test fun rejectsOverlapAndMediaOverflow() {
        val r = CreatorSubtitleValidator.validate("1\n00:00:01,000 --> 00:00:03,000\nA\n\n2\n00:00:02,000 --> 00:00:06,000\nB", CreatorSubtitleFormat.SRT, 5000)
        assertTrue(r.issues.any { it.code == "CUE_OVERLAP" }); assertTrue(r.issues.any { it.code == "CUE_OUTSIDE_MEDIA" }); assertFalse(r.passed)
    }
    @Test fun acceptsBomAndWebVttShortTime() {
        val r = CreatorSubtitleValidator.validate("\uFEFFWEBVTT\n\n00:01.000 --> 00:02.000\nCaption", CreatorSubtitleFormat.WEBVTT, 3000)
        assertTrue(r.passed)
    }
    @Test fun reportsMissingHeaderAndZeroLengthCue() {
        val r = CreatorSubtitleValidator.validate("00:00:01.000 --> 00:00:01.000\n", CreatorSubtitleFormat.WEBVTT)
        assertTrue(r.issues.any { it.code == "WEBVTT_HEADER_MISSING" }); assertTrue(r.issues.any { it.code == "CUE_DURATION_INVALID" })
    }

    @Test fun acceptsNonNumericWebVttCueIdentifiers() {
        val r = CreatorSubtitleValidator.validate(
            "WEBVTT\n\nintro-card\n00:00:01.000 --> 00:00:02.000\nOpening caption",
            CreatorSubtitleFormat.WEBVTT,
            3_000
        )
        assertTrue(r.passed)
        assertEquals("Opening caption", r.cues.single().text)
    }

    @Test fun longSubtitleGapIsWarningNotExportBlocker() {
        val r = CreatorSubtitleValidator.validate(
            "1\n00:00:00,000 --> 00:00:01,000\nOpening\n\n2\n00:00:12,000 --> 00:00:13,000\nNext",
            CreatorSubtitleFormat.SRT,
            20_000
        )
        assertTrue(r.passed)
        assertTrue(r.warnings.any { it.code == "CUE_GAP_LONG" })
    }

    @Test fun rejectsInvalidMinuteAndSecondFields() {
        val r = CreatorSubtitleValidator.validate(
            "1\n00:61:70,000 --> 00:62:71,000\nInvalid time",
            CreatorSubtitleFormat.SRT
        )
        assertFalse(r.passed)
        assertTrue(r.issues.any { it.code == "TIMESTAMP_INVALID" })
    }
}

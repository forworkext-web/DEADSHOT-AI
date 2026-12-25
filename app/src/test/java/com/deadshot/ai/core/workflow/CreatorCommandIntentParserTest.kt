package com.deadshot.ai.core.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CreatorCommandIntentParserTest {
    @Test fun parsesThreeShortsCreationCommand() {
        val intent = CreatorCommandIntentParser.parse("Create 3 YouTube Shorts about black holes")
        assertEquals("Three YouTube Shorts", intent?.format)
        assertEquals("black holes", intent?.topic)
    }

    @Test fun parsesDocumentaryCreationCommand() {
        val intent = CreatorCommandIntentParser.parse("Make a documentary about the history of the Moon.")
        assertEquals("YouTube Documentary", intent?.format)
        assertEquals("the history of the Moon", intent?.topic)
    }

    @Test fun parsesSingleShortCreationCommand() {
        val intent = CreatorCommandIntentParser.parse("Generate a Short on the James Webb telescope")
        assertEquals("YouTube Shorts", intent?.format)
        assertEquals("the James Webb telescope", intent?.topic)
    }

    @Test fun parsesBengaliShortsCommandWithTopicBeforeAction() {
        val intent = CreatorCommandIntentParser.parse("ব্ল্যাক হোল নিয়ে ৩টি শর্টস তৈরি করো")
        assertEquals("Three YouTube Shorts", intent?.format)
        assertEquals("ব্ল্যাক হোল", intent?.topic)
    }

    @Test fun parsesBengaliShortsCommandWithBatchAtTheStart() {
        val intent = CreatorCommandIntentParser.parse("৩টা শর্টস বানাও ব্ল্যাক হোল নিয়ে")
        assertEquals("Three YouTube Shorts", intent?.format)
        assertEquals("ব্ল্যাক হোল", intent?.topic)
    }

    @Test fun ordinaryQuestionsDoNotStartProduction() {
        assertNull(CreatorCommandIntentParser.parse("What is a documentary about black holes?"))
        assertNull(CreatorCommandIntentParser.parse("How do I create three Shorts about black holes?"))
        assertNull(CreatorCommandIntentParser.parse("How can I make a documentary about Mars?"))
        assertNull(CreatorCommandIntentParser.parse("What should I create about black holes?"))
        assertNull(CreatorCommandIntentParser.parse("কীভাবে ব্ল্যাক হোল নিয়ে ডকুমেন্টারি তৈরি করবো?"))
        assertNull(CreatorCommandIntentParser.parse("Create a documentary"))
    }

    @Test fun rejectsOversizedCommands() {
        assertNull(CreatorCommandIntentParser.parse("create a documentary about " + "x".repeat(4_100)))
    }
}

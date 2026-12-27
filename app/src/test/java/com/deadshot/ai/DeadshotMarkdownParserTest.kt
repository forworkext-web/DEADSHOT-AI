package com.deadshot.ai

import org.commonmark.node.BulletList
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadshotMarkdownParserTest {
    @Test
    fun parsesHeadingsParagraphsAndInlineFormatting() {
        val document = DeadshotMarkdownParser.parse(
            "# Heading\n\nA **bold** and *italic* paragraph with code."
        )
        assertTrue(document.firstChild is Heading)
        assertTrue(document.firstChild?.next is Paragraph)
    }

    @Test
    fun preservesFencedCodeAndLanguageMetadata() {
        val fence = "\u0060".repeat(3)
        val document = DeadshotMarkdownParser.parse(
            "Example:\n\n" + fence + "kotlin\nval answer = 42\n" + fence
        )
        val code = document.firstChild?.next
        assertTrue(code is FencedCodeBlock)
        assertEquals("kotlin", (code as FencedCodeBlock).info)
        assertEquals("val answer = 42\n", code.literal)
    }

    @Test
    fun parsesUnorderedAndOrderedListsAsDistinctBlocks() {
        val unordered = DeadshotMarkdownParser.parse("- first\n- second")
        val ordered = DeadshotMarkdownParser.parse("1. first\n2. second")
        assertTrue(unordered.firstChild is BulletList)
        assertTrue(ordered.firstChild is OrderedList)
    }
}

package com.deadshot.ai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class ChatMarkdownBlock(
    val kind: Kind,
    val text: String,
    val level: Int = 0,
    val language: String = ""
) {
    enum class Kind { PARAGRAPH, HEADING, BULLET, NUMBERED, QUOTE, CODE }
}

@Composable
fun ChatMarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFFE7E9EF)
) {
    val blocks = remember(text) { parseChatMarkdown(text) }
    SelectionContainer {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            blocks.forEach { block ->
                when (block.kind) {
                    ChatMarkdownBlock.Kind.CODE -> CodeBlock(block.language, block.text)
                    ChatMarkdownBlock.Kind.HEADING -> Text(
                        inlineMarkdown(block.text, color),
                        color = color,
                        fontSize = when (block.level) { 1 -> 18.sp; 2 -> 16.sp; else -> 14.sp },
                        fontWeight = FontWeight.Bold,
                        lineHeight = 22.sp
                    )
                    ChatMarkdownBlock.Kind.BULLET,
                    ChatMarkdownBlock.Kind.NUMBERED -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            if (block.kind == ChatMarkdownBlock.Kind.BULLET) "•" else block.level.toString() + ".",
                            color = Color(0xFF9D8BFF),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            inlineMarkdown(block.text, color),
                            color = color,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    ChatMarkdownBlock.Kind.QUOTE -> Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF171B24))
                    ) {
                        Text(
                            inlineMarkdown(block.text, color),
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            color = Color(0xFFB9C0CF),
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                    ChatMarkdownBlock.Kind.PARAGRAPH -> Text(
                        inlineMarkdown(block.text, color),
                        color = color,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(language: String, code: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF11151D))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (language.isNotBlank()) {
                Text(language.uppercase(), color = Color(0xFF9CA8BB), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Text(
                    highlightCode(code),
                    color = Color(0xFFE7E9EF),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

private fun parseChatMarkdown(input: String): List<ChatMarkdownBlock> {
    val result = mutableListOf<ChatMarkdownBlock>()
    val paragraph = mutableListOf<String>()
    val code = mutableListOf<String>()
    var codeLanguage = ""
    var inCode = false

    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            result += ChatMarkdownBlock(ChatMarkdownBlock.Kind.PARAGRAPH, paragraph.joinToString("\n"))
            paragraph.clear()
        }
    }

    input.replace("\r\n", "\n").split('\n').forEach { line ->
        val trimmed = line.trim()
        if (trimmed.startsWith("\u0060\u0060\u0060")) {
            if (inCode) {
                result += ChatMarkdownBlock(ChatMarkdownBlock.Kind.CODE, code.joinToString("\n"), language = codeLanguage)
                code.clear()
                codeLanguage = ""
                inCode = false
            } else {
                flushParagraph()
                inCode = true
                codeLanguage = trimmed.removePrefix("\u0060\u0060\u0060").trim()
            }
            return@forEach
        }
        if (inCode) {
            code += line
            return@forEach
        }
        if (trimmed.isBlank()) {
            flushParagraph()
            return@forEach
        }

        val heading = Regex("^(#{1,3})\\s+(.+)$").matchEntire(trimmed)
        val bullet = Regex("^[-*+]\\s+(.+)$").matchEntire(trimmed)
        val numbered = Regex("^([0-9]{1,2})[.)]\\s+(.+)$").matchEntire(trimmed)
        when {
            heading != null -> {
                flushParagraph()
                result += ChatMarkdownBlock(ChatMarkdownBlock.Kind.HEADING, heading.groupValues[2], level = heading.groupValues[1].length)
            }
            bullet != null -> {
                flushParagraph()
                result += ChatMarkdownBlock(ChatMarkdownBlock.Kind.BULLET, bullet.groupValues[1])
            }
            numbered != null -> {
                flushParagraph()
                result += ChatMarkdownBlock(ChatMarkdownBlock.Kind.NUMBERED, numbered.groupValues[2], level = numbered.groupValues[1].toIntOrNull() ?: 1)
            }
            trimmed.startsWith(">") -> {
                flushParagraph()
                result += ChatMarkdownBlock(ChatMarkdownBlock.Kind.QUOTE, trimmed.removePrefix(">").trim())
            }
            else -> paragraph += line
        }
    }
    if (inCode) result += ChatMarkdownBlock(ChatMarkdownBlock.Kind.CODE, code.joinToString("\n"), language = codeLanguage)
    flushParagraph()
    return result
}

private fun inlineMarkdown(value: String, baseColor: Color): AnnotatedString {
    val token = Regex("(\\u0060[^\\u0060]+\\u0060|\\\\*\\\\*.+?\\\\*\\\\*|__.+?__|~~.+?~~|\\\\*[^*]+\\\\*|_[^_]+_)")
    return buildAnnotatedString {
        var cursor = 0
        token.findAll(value).forEach { match ->
            if (match.range.first > cursor) append(value.substring(cursor, match.range.first))
            val raw = match.value
            val content = when {
                raw.startsWith("\u0060") -> raw.removeSurrounding("\u0060")
                raw.startsWith("**") -> raw.removeSurrounding("**")
                raw.startsWith("__") -> raw.removeSurrounding("__")
                raw.startsWith("~~") -> raw.removeSurrounding("~~")
                else -> raw.substring(1, raw.length - 1)
            }
            val style = when {
                raw.startsWith("\u0060") -> SpanStyle(
                    color = Color(0xFFB9D7F5),
                    fontFamily = FontFamily.Monospace,
                    background = Color(0xFF252B36)
                )
                raw.startsWith("~~") -> SpanStyle(textDecoration = TextDecoration.LineThrough, color = baseColor)
                raw.startsWith("**") || raw.startsWith("__") -> SpanStyle(fontWeight = FontWeight.Bold, color = baseColor)
                else -> SpanStyle(
                    fontWeight = FontWeight.Medium,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    color = baseColor
                )
            }
            pushStyle(style)
            append(content)
            pop()
            cursor = match.range.last + 1
        }
        if (cursor < value.length) append(value.substring(cursor))
    }
}

private fun highlightCode(code: String): AnnotatedString {
    val pattern = Regex(
        "\\"(?:\\\\.|[^\\"\\\\])* \\"|'(?:\\\\.|[^'\\\\])*'|//[^\\n]*|#[^\\n]*|\\b(?:fun|class|val|var|return|if|else|for|while|when|import|package|private|public|protected|suspend|true|false|null|def|from|as|let|async|await|function|const|new|throw|try|catch|object|interface|override|data)\\b|\\b[0-9]+(?:\\.[0-9]+)?\\b".replace(" ", "")
    )
    return buildAnnotatedString {
        var cursor = 0
        pattern.findAll(code).forEach { match ->
            if (match.range.first > cursor) append(code.substring(cursor, match.range.first))
            val token = match.value
            val color = when {
                token.startsWith("\\"") || token.startsWith("'") -> Color(0xFFB6D7A8)
                token.startsWith("//") || token.startsWith("#") -> Color(0xFF8794A8)
                token.firstOrNull()?.isDigit() == true -> Color(0xFFF0B67A)
                else -> Color(0xFFC6A0F6)
            }
            pushStyle(SpanStyle(color = color, fontWeight = FontWeight.Medium))
            append(token)
            pop()
            cursor = match.range.last + 1
        }
        if (cursor < code.length) append(code.substring(cursor))
    }
}

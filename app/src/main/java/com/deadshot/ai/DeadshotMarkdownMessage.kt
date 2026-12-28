package com.deadshot.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code as MarkdownCodeNode
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image as MarkdownImageNode
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link as MarkdownLinkNode
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as MarkdownTextNode
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

private val MarkdownTextColor = Color(0xFFE9EDF4)
private val MarkdownMutedColor = Color(0xFFAAB4C2)
private val MarkdownCodeBackground = Color(0xFF090D14)
private val MarkdownInlineCodeBackground = Color(0xFF252B36)
private val MarkdownAccent = Color(0xFF82B7FF)

internal object DeadshotMarkdownParser {
    fun parse(source: String): Node = Parser.builder().build().parse(source)
}

@Composable
internal fun DeadshotMarkdownMessage(markdown: String, modifier: Modifier = Modifier) {
    val document = remember(markdown) { DeadshotMarkdownParser.parse(markdown) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RenderMarkdownChildren(document)
    }
}

@Composable
private fun RenderMarkdownChildren(parent: Node) {
    var child = parent.firstChild
    while (child != null) {
        RenderMarkdownBlock(child)
        child = child.next
    }
}

@Composable
private fun RenderMarkdownBlock(node: Node) {
    when (node) {
        is Heading -> {
            val size = when (node.level) {
                1 -> 21.sp
                2 -> 18.sp
                3 -> 16.sp
                else -> 14.sp
            }
            Text(
                text = inlineContent(node),
                color = MarkdownTextColor,
                fontSize = size,
                lineHeight = size * 1.35f,
                fontWeight = FontWeight.Bold
            )
        }
        is Paragraph -> Text(
            text = inlineContent(node),
            color = MarkdownTextColor,
            fontSize = 14.sp,
            lineHeight = 21.sp
        )
        is FencedCodeBlock -> RenderMarkdownCode(node.literal.orEmpty(), node.info.orEmpty())
        is IndentedCodeBlock -> RenderMarkdownCode(node.literal.orEmpty(), "")
        is BulletList -> RenderMarkdownList(node, ordered = false)
        is OrderedList -> RenderMarkdownList(node, ordered = true)
        is BlockQuote -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier.width(3.dp).heightIn(min = 24.dp)
                    .background(MarkdownAccent, RoundedCornerShape(3.dp))
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) { RenderMarkdownChildren(node) }
        }
        is ThematicBreak -> Box(
            Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF394352))
        )
        is HtmlBlock -> Text(
            text = node.literal.orEmpty(),
            color = MarkdownMutedColor,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
        else -> if (node.firstChild != null) RenderMarkdownChildren(node)
    }
}

@Composable
private fun RenderMarkdownList(node: Node, ordered: Boolean) {
    val start = (node as? OrderedList)?.startNumber ?: 1
    var item = node.firstChild
    var index = start
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        while (item != null) {
            if (item is ListItem) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = if (ordered) "$index." else "•",
                        color = MarkdownAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) { RenderMarkdownChildren(item) }
                }
                index += 1
            }
            item = item.next
        }
    }
}

@Composable
private fun RenderMarkdownCode(code: String, info: String) {
    val clipboard = LocalClipboardManager.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MarkdownCodeBackground,
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = info.substringBefore(' ').ifBlank { "CODE" }.uppercase(),
                    color = MarkdownMutedColor,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                    Text("COPY", color = MarkdownAccent, fontSize = 10.sp)
                }
            }
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(
                    text = code.trimEnd(),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    color = Color(0xFFD6E2F2),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    softWrap = false
                )
            }
        }
    }
}

private fun inlineContent(parent: Node): AnnotatedString {
    val builder = AnnotatedString.Builder()
    appendInlineChildren(parent, builder)
    return builder.toAnnotatedString()
}

private fun appendInlineChildren(parent: Node, builder: AnnotatedString.Builder) {
    var child = parent.firstChild
    while (child != null) {
        when (child) {
            is MarkdownTextNode -> builder.append(child.literal)
            is MarkdownCodeNode -> {
                builder.pushStyle(
                    SpanStyle(
                        color = Color(0xFFFFD28A),
                        background = MarkdownInlineCodeBackground,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                )
                builder.append(child.literal)
                builder.pop()
            }
            is Emphasis -> appendStyled(
                child, builder,
                SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            )
            is StrongEmphasis -> appendStyled(child, builder, SpanStyle(fontWeight = FontWeight.Bold))
            is MarkdownLinkNode -> {
                builder.pushStringAnnotation("URL", child.destination.orEmpty())
                builder.pushStyle(
                    SpanStyle(color = MarkdownAccent, textDecoration = TextDecoration.Underline)
                )
                appendInlineChildren(child, builder)
                builder.pop()
                builder.pop()
            }
            is MarkdownImageNode -> {
                builder.pushStyle(
                    SpanStyle(
                        color = MarkdownMutedColor,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                    )
                )
                builder.append("[Image: ")
                appendInlineChildren(child, builder)
                builder.append("]")
                builder.pop()
            }
            is HtmlInline -> builder.append(child.literal)
            is HardLineBreak, is SoftLineBreak -> builder.append('\n')
            else -> if (child.firstChild != null) appendInlineChildren(child, builder)
        }
        child = child.next
    }
}

private fun appendStyled(node: Node, builder: AnnotatedString.Builder, style: SpanStyle) {
    builder.pushStyle(style)
    appendInlineChildren(node, builder)
    builder.pop()
}

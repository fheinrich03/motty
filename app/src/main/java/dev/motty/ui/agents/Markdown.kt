package dev.motty.ui.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.ui.design.CodeColors
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.Text

/** The Markdown blocks Chat View draws. */
sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock

    data class Heading(val level: Int, val text: String) : MdBlock

    /** One list item; [marker] is "•" or "3.". */
    data class ListItem(val marker: String, val indent: Int, val text: String) : MdBlock

    data class Quote(val text: String) : MdBlock

    /** Fenced code, and tables, which keep their columns in monospace. */
    data class Code(val text: String) : MdBlock

    data object Rule : MdBlock
}

/**
 * A small Markdown reader for agent replies: headings, lists, quotes, fenced code, tables (as
 * monospace), rules and paragraphs; inline code, bold, italic, strikethrough and links. Line breaks
 * inside a paragraph are kept, as agents use them on purpose.
 */
object Markdown {
    private val heading = Regex("^(#{1,6})\\s+(.*)$")
    private val bullet = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val ordered = Regex("^(\\s*)(\\d{1,4})[.)]\\s+(.*)$")
    private val rule = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")

    fun blocks(text: String): List<MdBlock> {
        val blocks = mutableListOf<MdBlock>()
        val paragraph = mutableListOf<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) blocks += MdBlock.Paragraph(paragraph.joinToString("\n"))
            paragraph.clear()
        }
        val lines = text.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.startsWith("```") || trimmed.startsWith("~~~") -> {
                    flush()
                    val fence = trimmed.take(3)
                    val code = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith(fence)) code += lines[i++]
                    blocks += MdBlock.Code(code.joinToString("\n"))
                }
                trimmed.isEmpty() -> flush()
                trimmed.startsWith("|") -> {
                    flush()
                    val table = mutableListOf<String>()
                    while (i < lines.size && lines[i].trim().startsWith("|")) table += lines[i++].trim()
                    i--
                    blocks += MdBlock.Code(table.joinToString("\n"))
                }
                rule.matches(line) -> {
                    flush()
                    blocks += MdBlock.Rule
                }
                heading.matches(trimmed) -> {
                    flush()
                    val match = heading.find(trimmed)!!
                    blocks += MdBlock.Heading(match.groupValues[1].length, match.groupValues[2])
                }
                bullet.matches(line) -> {
                    flush()
                    val match = bullet.find(line)!!
                    blocks += MdBlock.ListItem("•", match.groupValues[1].length / 2, match.groupValues[2])
                }
                ordered.matches(line) -> {
                    flush()
                    val match = ordered.find(line)!!
                    blocks += MdBlock.ListItem("${match.groupValues[2]}.", match.groupValues[1].length / 2, match.groupValues[3])
                }
                trimmed.startsWith(">") -> {
                    flush()
                    val quote = mutableListOf<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) quote += lines[i++].trim().removePrefix(">").trim()
                    i--
                    blocks += MdBlock.Quote(quote.joinToString("\n"))
                }
                else -> {
                    // A continuation line of a list item belongs to it.
                    val last = blocks.lastOrNull()
                    if (paragraph.isEmpty() && last is MdBlock.ListItem && line.startsWith("  ")) {
                        blocks[blocks.lastIndex] = last.copy(text = last.text + "\n" + trimmed)
                    } else {
                        paragraph += line
                    }
                }
            }
            i++
        }
        flush()
        return blocks
    }

    /** Inline Markdown as styled text; links open in the browser. */
    fun inline(text: String): AnnotatedString = buildAnnotatedString { appendInline(text) }

    private fun AnnotatedString.Builder.appendInline(text: String) {
        var i = 0
        val plain = StringBuilder()
        fun flushPlain() {
            if (plain.isNotEmpty()) append(plain.toString())
            plain.clear()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length && text[i + 1] in ESCAPABLE -> {
                    plain.append(text[i + 1])
                    i += 2
                }
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end < 0) {
                        plain.append(c)
                        i++
                    } else {
                        flushPlain()
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = MottyColors.high, color = CodeColors.code)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    }
                }
                text.startsWith("**", i) || text.startsWith("__", i) -> i = span(text, i, text.substring(i, i + 2), SpanStyle(fontWeight = FontWeight.SemiBold), plain, ::flushPlain)
                text.startsWith("~~", i) -> i = span(text, i, "~~", SpanStyle(textDecoration = TextDecoration.LineThrough), plain, ::flushPlain)
                (c == '*' || c == '_') && isOpening(text, i) -> i = span(text, i, c.toString(), SpanStyle(fontStyle = FontStyle.Italic), plain, ::flushPlain)
                c == '[' -> {
                    val close = text.indexOf("](", i + 1)
                    val end = if (close > 0) text.indexOf(')', close + 2) else -1
                    if (close < 0 || end < 0 || text.substring(i + 1, close).contains('\n')) {
                        plain.append(c)
                        i++
                    } else {
                        flushPlain()
                        val url = text.substring(close + 2, end).trim()
                        val style = TextLinkStyles(SpanStyle(color = MottyColors.accent, textDecoration = TextDecoration.Underline))
                        withLink(LinkAnnotation.Url(url, style)) { appendInline(text.substring(i + 1, close)) }
                        i = end + 1
                    }
                }
                else -> {
                    plain.append(c)
                    i++
                }
            }
        }
        flushPlain()
    }

    /** `*word*` opens a span; `2 * 3` does not. */
    private fun isOpening(text: String, i: Int): Boolean {
        val next = text.getOrNull(i + 1) ?: return false
        val previous = text.getOrNull(i - 1)
        return !next.isWhitespace() && (previous == null || !previous.isLetterOrDigit())
    }

    private fun AnnotatedString.Builder.span(
        text: String,
        start: Int,
        delimiter: String,
        style: SpanStyle,
        plain: StringBuilder,
        flushPlain: () -> Unit,
    ): Int {
        val end = text.indexOf(delimiter, start + delimiter.length)
        if (end <= start + delimiter.length) {
            plain.append(delimiter)
            return start + delimiter.length
        }
        flushPlain()
        withStyle(style) { appendInline(text.substring(start + delimiter.length, end)) }
        return end + delimiter.length
    }

    private const val ESCAPABLE = "\\`*_[]()#+-.!~|>"
}

/** An agent reply rendered from Markdown. */
@Composable
fun MarkdownText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val blocks = remember(text) { Markdown.blocks(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            when (block) {
                is MdBlock.Paragraph -> Text(Markdown.inline(block.text), style = style, color = MottyColors.text)
                is MdBlock.Heading -> Text(
                    Markdown.inline(block.text),
                    style = style.copy(fontWeight = FontWeight.SemiBold, fontSize = if (block.level <= 2) style.fontSize * 1.15f else style.fontSize),
                    color = MottyColors.text,
                )
                is MdBlock.ListItem -> Row(Modifier.padding(start = (block.indent * 16).dp)) {
                    Text(block.marker, style = style, color = MottyColors.textSecondary, modifier = Modifier.widthIn(min = 22.dp))
                    Text(Markdown.inline(block.text), style = style, color = MottyColors.text)
                }
                is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(MottyColors.separator))
                    Text(Markdown.inline(block.text), style = style, color = MottyColors.textSecondary, modifier = Modifier.padding(start = 10.dp))
                }
                is MdBlock.Code -> CodeBlock(block.text)
                MdBlock.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(MottyColors.separator))
            }
        }
    }
}

/** Monospace text on a dark block that scrolls sideways instead of wrapping. */
@Composable
fun CodeBlock(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .background(MottyColors.card, MottyShapes.small)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, color = CodeColors.code, softWrap = false)
    }
}

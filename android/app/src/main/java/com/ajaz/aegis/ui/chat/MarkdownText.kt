package com.ajaz.aegis.ui.chat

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ajaz.aegis.ui.theme.Aegis

/*
 * Dependency-free Markdown renderer for AEGIS replies.
 * Supported: H1-H4, paragraphs, bullet / numbered / nested / task lists, quotes, rules, fenced code,
 *            tables (scrollable grid), **bold**, *italic*, ~~strike~~, `code`, [links] (tappable).
 * Maths ($...$ / $$...$$) is shown as styled monospace LaTeX source (no native KaTeX).
 * Safe for partial text: unfinished fences/links/delimiters never break the layout while a reply is revealed.
 */

private sealed interface Block {
    data class Para(val text: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Item(val indent: Int, val marker: String, val text: String, val task: Boolean?) : Block
    data class Quote(val text: String) : Block
    data class Code(val lang: String, val code: String) : Block
    data class Table(val header: List<String>, val rows: List<List<String>>) : Block
    data class Math(val tex: String) : Block
    data object Rule : Block
}

private val headingRe = Regex("^(#{1,4})\\s+(.*)$")
private val bulletRe = Regex("^(\\s*)[-*+]\\s+(.*)$")
private val numberedRe = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")
private val taskRe = Regex("^\\[( |x|X)]\\s+(.*)$")
private val ruleRe = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
private val sepRe = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

/** Makes a half-written Markdown string safe to render while a reply is being revealed. */
fun healMarkdown(text: String): String {
    var t = text
    val fences = Regex("(?m)^\\s*```").findAll(t).count()
    if (fences % 2 == 1) return "$t\n```"
    t = t.replace(Regex("(\\*\\*|__|~~|\\*|`)$"), "")
    t = t.replace(Regex("\\[([^\\]\\n]*)]\\([^)\\n]*$"), "$1")
    t = t.replace(Regex("\\[[^\\]\\n]*$")) { it.value.drop(1) }
    if (Regex("\\$\\$").findAll(t).count() % 2 == 1) t = t.substringBeforeLast("$$")
    return t
}

private fun splitRow(line: String): List<String> =
    line.trim().trim('|').split('|').map { it.trim() }

private fun parseBlocks(src: String): List<Block> {
    val out = mutableListOf<Block>()
    val lines = src.replace("\r\n", "\n").split("\n")
    val para = StringBuilder()
    fun flush() { if (para.isNotEmpty()) { out += Block.Para(para.toString().trimEnd()); para.clear() } }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.startsWith("```") -> {
                flush()
                val lang = trimmed.removePrefix("```").trim()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) { code.append(lines[i]).append('\n'); i++ }
                out += Block.Code(lang, code.toString().trimEnd('\n'))
            }
            trimmed.startsWith("$$") -> {
                flush()
                val tex = StringBuilder(trimmed.removePrefix("$$"))
                if (tex.endsWith("$$")) { tex.setLength(tex.length - 2) } else {
                    i++
                    while (i < lines.size && !lines[i].contains("$$")) { tex.append('\n').append(lines[i]); i++ }
                    if (i < lines.size) tex.append('\n').append(lines[i].substringBefore("$$"))
                }
                out += Block.Math(tex.toString().trim())
            }
            trimmed.isEmpty() -> flush()
            ruleRe.matches(line) -> { flush(); out += Block.Rule }
            headingRe.matches(trimmed) -> {
                flush()
                val m = headingRe.find(trimmed)!!
                out += Block.Heading(m.groupValues[1].length, m.groupValues[2])
            }
            trimmed.startsWith("|") -> {
                flush()
                val rows = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith("|")) { rows += lines[i].trim(); i++ }
                i--
                val body = rows.filterNot { sepRe.matches(it) }
                if (body.isNotEmpty()) out += Block.Table(splitRow(body.first()), body.drop(1).map { splitRow(it) })
            }
            bulletRe.matches(line) -> {
                flush()
                val m = bulletRe.find(line)!!
                val content = m.groupValues[2]
                val t = taskRe.find(content)
                out += if (t != null) Block.Item(m.groupValues[1].length / 2, "", t.groupValues[2], t.groupValues[1] != " ")
                else Block.Item(m.groupValues[1].length / 2, "•", content, null)
            }
            numberedRe.matches(line) -> {
                flush()
                val m = numberedRe.find(line)!!
                out += Block.Item(m.groupValues[1].length / 2, m.groupValues[2] + ".", m.groupValues[3], null)
            }
            trimmed.startsWith(">") -> { flush(); out += Block.Quote(trimmed.removePrefix(">").trim()) }
            else -> { if (para.isNotEmpty()) para.append('\n'); para.append(trimmed) }
        }
        i++
    }
    flush()
    return out
}

private fun inlineStyled(src: String, codeBg: Color, link: Color, mathColor: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < src.length) {
        val c = src[i]
        if (c == '*' && src.startsWith("**", i)) {
            val end = src.indexOf("**", i + 2)
            if (end != -1 && end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(src.substring(i + 2, end)) }
                i = end + 2; continue
            }
        }
        if (c == '~' && src.startsWith("~~", i)) {
            val end = src.indexOf("~~", i + 2)
            if (end != -1 && end > i + 2) {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(src.substring(i + 2, end)) }
                i = end + 2; continue
            }
        }
        if (c == '`') {
            val end = src.indexOf('`', i + 1)
            if (end != -1 && end > i + 1) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, background = codeBg)) { append(src.substring(i + 1, end)) }
                i = end + 1; continue
            }
        }
        if (c == '$') {
            val end = src.indexOf('$', i + 1)
            if (end != -1 && end > i + 1 && !src[i + 1].isWhitespace() && !src[end - 1].isWhitespace()) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontStyle = FontStyle.Italic, fontSize = 14.sp, color = mathColor)) { append(src.substring(i + 1, end)) }
                i = end + 1; continue
            }
        }
        if (c == '*') {
            val end = src.indexOf('*', i + 1)
            if (end != -1 && end > i + 1 && src[i + 1] != ' ') {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(src.substring(i + 1, end)) }
                i = end + 1; continue
            }
        }
        if (c == '[') {
            val mid = src.indexOf("](", i + 1)
            val end = if (mid != -1) src.indexOf(')', mid + 2) else -1
            if (mid != -1 && end != -1) {
                val url = src.substring(mid + 2, end).trim()
                val label = src.substring(i + 1, mid)
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) { append(label) }
                } else {
                    withStyle(SpanStyle(color = link)) { append(label) }
                }
                i = end + 1; continue
            }
        }
        append(c); i++
    }
}

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, streaming: Boolean = false) {
    val src = if (streaming) healMarkdown(text) else text
    val blocks = remember(src) { parseBlocks(src) }
    val colors = Aegis.colors
    val body = MaterialTheme.typography.bodyLarge
    val codeBg = colors.surface2
    val link = colors.accent
    val math = colors.accent

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (block in blocks) {
            when (block) {
                is Block.Para -> Text(inlineStyled(block.text, codeBg, link, math), style = body, color = colors.ink)
                is Block.Heading -> Text(
                    inlineStyled(block.text, codeBg, link, math),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.headlineSmall
                        2 -> MaterialTheme.typography.titleLarge
                        else -> MaterialTheme.typography.titleMedium
                    },
                    color = if (block.level >= 4) colors.muted else colors.ink,
                    modifier = Modifier.padding(top = 6.dp)
                )
                is Block.Item -> Row(Modifier.padding(start = (block.indent * 18).dp)) {
                    when (block.task) {
                        null -> Text(block.marker, style = body, color = link, modifier = Modifier.width(if (block.marker == "•") 18.dp else 28.dp))
                        else -> {
                            val checked = block.task == true
                            Box(
                            Modifier.padding(top = 5.dp, end = 10.dp).size(17.dp).clip(RoundedCornerShape(4.dp))
                                .background(if (checked) colors.accentStrong else Color.Transparent)
                                .drawBehind {
                                    if (!checked) drawRect(color = colors.muted, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
                                    else {
                                        drawLine(Color.White, Offset(size.width * 0.24f, size.height * 0.52f), Offset(size.width * 0.44f, size.height * 0.72f), strokeWidth = 4f)
                                        drawLine(Color.White, Offset(size.width * 0.44f, size.height * 0.72f), Offset(size.width * 0.78f, size.height * 0.3f), strokeWidth = 4f)
                                    }
                                }
                            )
                        }
                    }
                    Text(inlineStyled(block.text, codeBg, link, math), style = body, color = colors.ink)
                }
                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(colors.accentStrong))
                    Text(inlineStyled(block.text, codeBg, link, math), style = body, color = colors.muted, modifier = Modifier.padding(start = 12.dp))
                }
                is Block.Code -> CodeBlock(block.lang, block.code)
                is Block.Math -> Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(codeBg).horizontalScroll(rememberScrollState()).padding(12.dp)
                ) {
                    Text(block.tex, fontFamily = FontFamily.Monospace, fontStyle = FontStyle.Italic, fontSize = 14.sp, color = colors.accent)
                }
                is Block.Table -> TableBlock(block, colors.ink, colors.hairline, colors.surface, colors.surface2, link, codeBg, math)
                Block.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            }
        }
    }
}

@Composable
private fun TableBlock(t: Block.Table, ink: Color, line: Color, surface: Color, head: Color, link: Color, codeBg: Color, math: Color) {
    val cols = maxOf(t.header.size, t.rows.maxOfOrNull { it.size } ?: 0)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(surface)
            .drawBehind { drawRect(line, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f)) }
            .horizontalScroll(rememberScrollState())
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            for (c in 0 until cols) TableCell(t.header.getOrElse(c) { "" }, true, head, ink, link, codeBg, math)
        }
        t.rows.forEach { r ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(line))
            Row(Modifier.height(IntrinsicSize.Min)) { for (c in 0 until cols) TableCell(r.getOrElse(c) { "" }, false, surface, ink, link, codeBg, math) }
        }
    }
}

@Composable
private fun TableCell(value: String, bold: Boolean, bg: Color, ink: Color, link: Color, codeBg: Color, math: Color) {
    Box(Modifier.width(150.dp).fillMaxHeight().background(bg).padding(horizontal = 12.dp, vertical = 9.dp)) {
        Text(inlineStyled(value, codeBg, link, math), fontSize = 14.sp, lineHeight = 20.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, color = ink)
    }
}

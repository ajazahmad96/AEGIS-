package com.ajaz.aegis.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Small, dependency-free Markdown renderer for AEGIS replies.
 * Supported: headings, paragraphs, bullet/numbered lists, quotes, fenced code blocks,
 * **bold**, *italic*, `inline code`, [links] (shown as text), and tables (shown monospaced).
 * Not supported: LaTeX maths and images (shown as plain text).
 */

private sealed interface Block {
    data class Para(val text: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Bullet(val text: String) : Block
    data class Numbered(val n: String, val text: String) : Block
    data class Quote(val text: String) : Block
    data class Code(val lang: String, val code: String) : Block
    data class Table(val rows: List<String>) : Block
    data object Rule : Block
}

private val headingRe = Regex("^(#{1,4})\\s+(.*)$")
private val bulletRe = Regex("^\\s*[-*+]\\s+(.*)$")
private val numberedRe = Regex("^\\s*(\\d+)[.)]\\s+(.*)$")
private val ruleRe = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")

private fun parseBlocks(src: String): List<Block> {
    val out = mutableListOf<Block>()
    val lines = src.replace("\r\n", "\n").split("\n")
    val para = StringBuilder()
    fun flush() {
        if (para.isNotEmpty()) {
            out += Block.Para(para.toString().trimEnd())
            para.clear()
        }
    }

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
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code.append(lines[i]).append('\n')
                    i++
                }
                out += Block.Code(lang, code.toString().trimEnd('\n'))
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
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    rows += lines[i].trim()
                    i++
                }
                i-- // compensate for the i++ below
                out += Block.Table(rows)
            }
            bulletRe.matches(line) -> {
                flush()
                out += Block.Bullet(bulletRe.find(line)!!.groupValues[1])
            }
            numberedRe.matches(line) -> {
                flush()
                val m = numberedRe.find(line)!!
                out += Block.Numbered(m.groupValues[1], m.groupValues[2])
            }
            trimmed.startsWith(">") -> {
                flush()
                out += Block.Quote(trimmed.removePrefix(">").trim())
            }
            else -> {
                if (para.isNotEmpty()) para.append('\n')
                para.append(trimmed)
            }
        }
        i++
    }
    flush()
    return out
}

private fun inlineStyled(src: String, codeBg: Color, linkColor: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < src.length) {
        val c = src[i]
        if (c == '*' && src.startsWith("**", i)) {
            val end = src.indexOf("**", i + 2)
            if (end != -1 && end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(src.substring(i + 2, end)) }
                i = end + 2
                continue
            }
        }
        if (c == '`') {
            val end = src.indexOf('`', i + 1)
            if (end != -1 && end > i + 1) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, background = codeBg)) {
                    append(src.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }
        if (c == '*') {
            val end = src.indexOf('*', i + 1)
            if (end != -1 && end > i + 1 && src[i + 1] != ' ') {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(src.substring(i + 1, end)) }
                i = end + 1
                continue
            }
        }
        if (c == '[') {
            val mid = src.indexOf("](", i + 1)
            val end = if (mid != -1) src.indexOf(')', mid + 2) else -1
            if (mid != -1 && end != -1) {
                withStyle(SpanStyle(color = linkColor)) { append(src.substring(i + 1, mid)) }
                i = end + 1
                continue
            }
        }
        append(c)
        i++
    }
}

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    val blocks = parseBlocks(text)
    val codeBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val link = MaterialTheme.colorScheme.primary
    val body = MaterialTheme.typography.bodyLarge

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            when (block) {
                is Block.Para -> Text(inlineStyled(block.text, codeBg, link), style = body, color = color)
                is Block.Heading -> Text(
                    inlineStyled(block.text, codeBg, link),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.headlineSmall
                        2 -> MaterialTheme.typography.titleLarge
                        else -> MaterialTheme.typography.titleMedium
                    },
                    color = color
                )
                is Block.Bullet -> Row {
                    Text("•", style = body, color = link, modifier = Modifier.width(18.dp))
                    Text(inlineStyled(block.text, codeBg, link), style = body, color = color)
                }
                is Block.Numbered -> Row {
                    Text("${block.n}.", style = body, color = link, modifier = Modifier.width(26.dp))
                    Text(inlineStyled(block.text, codeBg, link), style = body, color = color)
                }
                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(link.copy(alpha = 0.6f))
                    )
                    Text(
                        inlineStyled(block.text, codeBg, link),
                        style = body,
                        color = color.copy(alpha = 0.8f),
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
                is Block.Code -> CodeBlock(block.lang, block.code)
                is Block.Table -> Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(codeBg)
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        block.rows.joinToString("\n"),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = color
                    )
                }
                Block.Rule -> Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outline)
                )
            }
        }
    }
}

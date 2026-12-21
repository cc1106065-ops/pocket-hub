package com.pockethub.aichat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class MdBlock(val isCode: Boolean, val lang: String, val text: String)

private fun splitBlocks(src: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val buf = StringBuilder()
    var inCode = false
    var lang = ""
    src.lines().forEach { line ->
        val t = line.trimStart()
        if (t.startsWith("```")) {
            if (inCode) {
                out.add(MdBlock(true, lang, buf.toString().trimEnd()))
                buf.clear()
                inCode = false
                lang = ""
            } else {
                if (buf.isNotEmpty()) {
                    out.add(MdBlock(false, "", buf.toString().trimEnd()))
                    buf.clear()
                }
                inCode = true
                lang = t.removePrefix("```").trim()
            }
        } else {
            if (buf.isNotEmpty()) buf.append('\n')
            buf.append(line)
        }
    }
    if (buf.isNotEmpty()) {
        out.add(MdBlock(inCode, lang, buf.toString().trimEnd()))
    }
    return out
}

private fun parseInlineMd(raw: String, accent: Color): AnnotatedString {
    return buildAnnotatedString {
        raw.lines().forEachIndexed { lineIdx, rawLine ->
            if (lineIdx > 0) append('\n')
            var line = rawLine
            val trimmed = line.trimStart()
            var headingScale = 0
            when {
                trimmed.startsWith("### ") -> { headingScale = 3; line = trimmed.removePrefix("### ") }
                trimmed.startsWith("## ") -> { headingScale = 2; line = trimmed.removePrefix("## ") }
                trimmed.startsWith("# ") -> { headingScale = 1; line = trimmed.removePrefix("# ") }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> { line = "• " + trimmed.drop(2) }
            }
            if (headingScale > 0) {
                val sz = when (headingScale) { 1 -> 17.sp; 2 -> 15.5.sp; else -> 14.5.sp }
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = sz, color = accent)) {
                    append(line.replace("**", ""))
                }
                return@forEachIndexed
            }
            var i = 0
            while (i < line.length) {
                when {
                    line.startsWith("**", i) -> {
                        val end = line.indexOf("**", i + 2)
                        if (end > i + 2) {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                append(line.substring(i + 2, end))
                            }
                            i = end + 2
                        } else {
                            append("**"); i += 2
                        }
                    }
                    line[i] == '`' -> {
                        val end = line.indexOf('`', i + 1)
                        if (end > i + 1) {
                            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = Color(0xFF7DD3FC), background = Color(0xFF1E293B))) {
                                append(" ${line.substring(i + 1, end)} ")
                            }
                            i = end + 1
                        } else {
                            append('`'); i++
                        }
                    }
                    line[i] == '*' && i + 1 < line.length && line[i + 1] != ' ' -> {
                        val end = line.indexOf('*', i + 1)
                        if (end > i + 1) {
                            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                append(line.substring(i + 1, end))
                            }
                            i = end + 1
                        } else {
                            append('*'); i++
                        }
                    }
                    else -> {
                        append(line[i]); i++
                    }
                }
            }
        }
    }
}

@Composable
internal fun AiMarkdownView(
    text: String,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val blocks = splitBlocks(text)
    SelectionContainer {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            blocks.forEach { block ->
                if (block.isCode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF060B14))
                            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(8.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0F172A))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = block.lang.ifBlank { "code" },
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "复制代码",
                                color = Color(0xFF38BDF8),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("code", block.text))
                                    Toast.makeText(ctx, "已复制代码", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(
                                text = block.text,
                                color = Color(0xFFE2E8F0),
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                } else {
                    Text(
                        text = parseInlineMd(block.text, Color(0xFF38BDF8)),
                        color = Color(0xFFF1F5F9),
                        fontSize = 14.5.sp,
                        lineHeight = 22.sp
                    )
                }
            }
        }
    }
}

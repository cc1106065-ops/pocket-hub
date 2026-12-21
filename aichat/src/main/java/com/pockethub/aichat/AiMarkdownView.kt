package com.pockethub.aichat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class MdBlock(val isCode: Boolean, val lang: String, val text: String)
private data class ExtractedLink(val label: String, val url: String)

private val MD_LINK_REGEX = Regex("\\[([^\\]]{1,80})\\]\\s*\\((https?://[^\\s)]+)\\)")
private val RAW_URL_REGEX = Regex("https?://[^\\s<>()\\[\\]\"'，。；！？、]+")
private val MULTILINE_LINK_FIX = Regex("\\]\\s*\\n\\s*\\((https?://)")

private fun extractLinksFromText(src: String): List<ExtractedLink> {
    val result = mutableListOf<ExtractedLink>()
    val seen = LinkedHashSet<String>()

    MD_LINK_REGEX.findAll(src).forEach { m ->
        val label = m.groupValues[1].trim()
        val url = m.groupValues[2].trim().trimEnd('.', ',', ';', ')', ']', '。', '，')
        if (url.isNotBlank() && seen.add(url)) {
            result.add(ExtractedLink(label.ifBlank { shortHostLabel(url) }, url))
        }
    }

    RAW_URL_REGEX.findAll(src).forEach { m ->
        val url = m.value.trim().trimEnd('.', ',', ';', ')', ']', '。', '，')
        if (url.isNotBlank() && seen.add(url)) {
            result.add(ExtractedLink(shortHostLabel(url), url))
        }
    }
    return result
}

private fun shortHostLabel(url: String): String {
    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
    val clean = host.removePrefix("www.")
    return if (clean.isNotBlank()) "打开 $clean" else "打开网页链接"
}

private fun openUrlInDefaultBrowser(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "无法打开默认浏览器：${it.message ?: "请检查链接"}", Toast.LENGTH_SHORT).show()
    }
}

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

private fun parseInlineMd(
    raw: String,
    textColor: Color,
    codeFg: Color,
    codeBg: Color,
    linkColor: Color,
    boldWeightInt: Int
): AnnotatedString {
    val boldWeight = toComposeFontWeight(boldWeightInt)
    val boldShadow = weightBoostShadow(boldWeightInt, textColor)
    val normalized = raw.replace(MULTILINE_LINK_FIX, "]($1")
    return buildAnnotatedString {
        normalized.lines().forEachIndexed { lineIdx, rawLine ->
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
                val sz = when (headingScale) { 1 -> 18.sp; 2 -> 16.5.sp; else -> 15.5.sp }
                withStyle(
                    SpanStyle(
                        fontWeight = boldWeight,
                        fontSize = sz,
                        color = textColor,
                        shadow = boldShadow
                    )
                ) {
                    append(line.replace("**", ""))
                }
                return@forEachIndexed
            }
            var i = 0
            while (i < line.length) {
                when {
                    line[i] == '[' -> {
                        val m = MD_LINK_REGEX.matchAt(line, i)
                        if (m != null) {
                            val label = m.groupValues[1].trim()
                            withStyle(
                                SpanStyle(
                                    color = linkColor,
                                    fontWeight = FontWeight.SemiBold,
                                    textDecoration = TextDecoration.Underline
                                )
                            ) {
                                append("$label ↗")
                            }
                            i = m.range.last + 1
                        } else {
                            append('['); i++
                        }
                    }
                    line.startsWith("**", i) -> {
                        val end = line.indexOf("**", i + 2)
                        if (end > i + 2) {
                            withStyle(
                                SpanStyle(
                                    fontWeight = boldWeight,
                                    color = textColor,
                                    shadow = boldShadow
                                )
                            ) {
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
                            withStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    color = codeFg,
                                    background = codeBg,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            ) {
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
    val blocks = remember(text) { splitBlocks(text) }
    val links = remember(text) { extractLinksFromText(text) }
    val bodyW = aiBodyFontWeight
    val boldW = aiBoldFontWeight
    val bodyColor = TextPrimary
    val bodyShadow = weightBoostShadow(bodyW, bodyColor)
    val codeBgColor = if (aiIsDarkTheme) Color(0xFF1E1F20) else Color(0xFFF4F6F8)
    val codeHeaderBg = if (aiIsDarkTheme) Color(0xFF282A2C) else Color(0xFFE9EEF6)
    val codeTextColor = if (aiIsDarkTheme) Color(0xFFE3E3E3) else Color(0xFF1F1F1F)
    val linkColor = AccentCyan

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                blocks.forEach { block ->
                    if (block.isCode) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(codeBgColor)
                                .border(1.dp, BorderDark, RoundedCornerShape(12.dp))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(codeHeaderBg)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = block.lang.ifBlank { "code" },
                                    color = TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "复制代码",
                                    color = AccentBlue,
                                    fontSize = 11.5.sp,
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
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = block.text,
                                    color = codeTextColor,
                                    fontSize = 12.5.sp,
                                    lineHeight = 19.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    } else {
                        val inlineAnnotated = remember(block.text, bodyColor, boldW, aiIsDarkTheme) {
                            parseInlineMd(
                                raw = block.text,
                                textColor = bodyColor,
                                codeFg = InlineCodeFg,
                                codeBg = InlineCodeBg,
                                linkColor = linkColor,
                                boldWeightInt = boldW
                            )
                        }
                        Text(
                            text = inlineAnnotated,
                            style = TextStyle(
                                color = bodyColor,
                                fontSize = 15.5.sp,
                                lineHeight = 24.5.sp,
                                fontWeight = toComposeFontWeight(bodyW),
                                shadow = bodyShadow
                            )
                        )
                    }
                }
            }
        }

        // 一键直达默认浏览器快捷指令栏（点一下直接用默认浏览器打开，不被复制选中拦截）
        if (links.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                links.forEach { link ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (aiIsDarkTheme) Color(0xFF1A283B) else Color(0xFFEBF3FE))
                            .border(1.dp, AccentBlue.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clickable { openUrlInDefaultBrowser(ctx, link.url) }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("🌐", fontSize = 14.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "直达：${link.label}",
                                color = AccentBlue,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "浏览器打开 ↗",
                            color = AccentBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

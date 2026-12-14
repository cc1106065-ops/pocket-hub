package com.pockethub.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object GeminiLauncher {
    fun openInAppBrowser(context: Context, url: String, toolbarColor: Color) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Chrome Custom Tabs lightweight protocol (works without GMS / extra libraries)
            val extras = Bundle().apply {
                putBinder("android.support.customtabs.extra.SESSION", null)
                putInt("android.support.customtabs.extra.TOOLBAR_COLOR", toolbarColor.toArgb())
                putBoolean("android.support.customtabs.extra.ENABLE_URLBAR_HIDING", true)
                putInt("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
            }
            putExtras(extras)
        }
        // Prefer Chrome or Edge if installed so Google Login works 100% smoothly without GMS
        val preferred = listOf("com.android.chrome", "com.microsoft.emmx", "com.kiwibrowser.browser")
        for (pkg in preferred) {
            val check = Intent(intent).setPackage(pkg)
            if (check.resolveActivity(context.packageManager) != null) {
                runCatching {
                    context.startActivity(check)
                    return
                }
            }
        }
        runCatching { context.startActivity(intent) }
    }
}

@Composable
fun MarkdownText(
    text: String,
    textColor: Color,
    codeBg: Color,
    codeBorder: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val segments = parseCodeSegments(text)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        segments.forEach { (isCodeBlock, content) ->
            if (isCodeBlock) {
                Text(
                    text = content.trimEnd(),
                    color = textColor,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(codeBg)
                        .border(1.dp, codeBorder, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                )
            } else {
                val lines = content.split("\n")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    lines.forEach { rawLine ->
                        val line = rawLine.trimEnd()
                        when {
                            line.startsWith("#### ") -> {
                                Text(
                                    text = parseInlineMarkdown(line.removePrefix("#### "), accentColor, codeBg),
                                    color = textColor,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 20.sp
                                )
                            }
                            line.startsWith("### ") -> {
                                Text(
                                    text = parseInlineMarkdown(line.removePrefix("### "), accentColor, codeBg),
                                    color = textColor,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 21.sp
                                )
                            }
                            line.startsWith("## ") -> {
                                Text(
                                    text = parseInlineMarkdown(line.removePrefix("## "), accentColor, codeBg),
                                    color = textColor,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 22.sp
                                )
                            }
                            line.startsWith("# ") -> {
                                Text(
                                    text = parseInlineMarkdown(line.removePrefix("# "), accentColor, codeBg),
                                    color = textColor,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 24.sp
                                )
                            }
                            line.startsWith("- ") || line.startsWith("* ") -> {
                                Text(
                                    text = parseInlineMarkdown("• " + line.drop(2), accentColor, codeBg),
                                    color = textColor,
                                    fontSize = 14.sp,
                                    lineHeight = 21.sp
                                )
                            }
                            line.isNotEmpty() -> {
                                Text(
                                    text = parseInlineMarkdown(line, accentColor, codeBg),
                                    color = textColor,
                                    fontSize = 14.sp,
                                    lineHeight = 21.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun parseCodeSegments(input: String): List<Pair<Boolean, String>> {
    val result = mutableListOf<Pair<Boolean, String>>()
    val parts = input.split("```")
    parts.forEachIndexed { idx, part ->
        if (part.isEmpty()) return@forEachIndexed
        if (idx % 2 == 1) {
            // Strip optional language header on first line
            val nl = part.indexOf('\n')
            val clean = if (nl in 0..16) part.substring(nl + 1) else part
            result.add(true to clean)
        } else {
            result.add(false to part)
        }
    }
    if (result.isEmpty()) result.add(false to input)
    return result
}

private fun parseInlineMarkdown(line: String, accentColor: Color, codeBg: Color): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        val n = line.length
        while (i < n) {
            when {
                i + 1 < n && line[i] == '*' && line[i + 1] == '*' -> {
                    val end = line.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) {
                            append(line.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                line[i] == '`' -> {
                    val end = line.indexOf('`', i + 1)
                    if (end > i + 1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBg,
                                color = accentColor,
                                fontWeight = FontWeight.Medium
                            )
                        ) {
                            append(" " + line.substring(i + 1, end) + " ")
                        }
                        i = end + 1
                    } else {
                        append('`')
                        i += 1
                    }
                }
                line[i] == '*' && (i + 1 < n && line[i + 1] != ' ') -> {
                    val end = line.indexOf('*', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(line.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append('*')
                        i += 1
                    }
                }
                else -> {
                    append(line[i])
                    i += 1
                }
            }
        }
    }
}

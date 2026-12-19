package com.pockethub.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val PC_INPUT_PREFS = "pockethub_pc_input_prefs"

private fun computeRealtimeDiff(oldStr: String, newStr: String): Pair<Int, String> {
    var i = 0
    val minLen = minOf(oldStr.length, newStr.length)
    while (i < minLen && oldStr[i] == newStr[i]) {
        i++
    }
    if (i > 0 && i < oldStr.length && Character.isLowSurrogate(oldStr[i])) {
        i--
    }
    val delCount = Character.codePointCount(oldStr, i, oldStr.length)
    val insText = newStr.substring(i)
    return delCount to insText
}

@Composable
internal fun PcInputSyncScreen(
    p: HubPalette,
    lanIp: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PC_INPUT_PREFS, Context.MODE_PRIVATE) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }

    var statusTick by remember { mutableIntStateOf(0) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var lastSyncedText by remember { mutableStateOf("") }
    var imeOpen by remember { mutableStateOf(false) }
    var lastInputAtMs by remember { mutableLongStateOf(0L) }

    val syncEnabled = remember { prefs.getBoolean("sync_enabled", true) }
    val scrollSpeed = remember { prefs.getFloat("scroll_speed", 1.6f).coerceIn(0.4f, 5.0f) }
    val naturalScroll = remember { prefs.getBoolean("natural_scroll", true) }
    val autoClearIdle = remember { prefs.getBoolean("auto_clear_idle", true) }

    var isDragging by remember { mutableStateOf(false) }
    var dragHint by remember { mutableStateOf("上下滑动滚动电脑页面") }
    var dragDirection by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        PcInputSyncServer.start()
        val listener: () -> Unit = { statusTick += 1 }
        PcInputSyncServer.addStatusListener(listener)
        onDispose {
            PcInputSyncServer.removeStatusListener(listener)
        }
    }

    LaunchedEffect(lastInputAtMs, autoClearIdle) {
        if (!autoClearIdle || lastInputAtMs == 0L) return@LaunchedEffect
        delay(6_000L)
        if (textValue.text.isNotEmpty() && textValue.composition == null) {
            textValue = TextFieldValue("")
            lastSyncedText = ""
        }
    }

    val connectedClients = remember(statusTick) { PcInputSyncServer.connectedClients() }
    val isConnected = connectedClients.isNotEmpty()
    val lockEnabled = remember(statusTick) { PcInputSyncServer.pcLockEnabled }
    val lockedTitle = remember(statusTick) { PcInputSyncServer.pcLockedTitle }

    val statusDotColor = if (isConnected) Color(0xFF22C55E) else Color(0xFFEF4444)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 顶部极简栏：左上角小巧「⌨ 输入法」开关 | 中间状态 | 右上角红绿灯小点
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (imeOpen) p.cyan.copy(alpha = 0.18f) else p.card)
                    .border(1.dp, if (imeOpen) p.cyan else p.border, RoundedCornerShape(9.dp))
                    .clickable {
                        if (imeOpen) {
                            imeOpen = false
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        } else {
                            imeOpen = true
                            runCatching {
                                focusRequester.requestFocus()
                                keyboardController?.show()
                            }
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (imeOpen) "⌨ 关输入法" else "⌨ 输入法",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (imeOpen) p.cyan else p.textMain
                )
            }

            Text(
                text = when {
                    !isConnected -> "等待电脑连接"
                    lockEnabled && lockedTitle.isNotEmpty() -> "🔒 $lockedTitle"
                    else -> "电脑直连中"
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.textSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            )

            // 右上角红绿灯状态指示小点（绿=已连上，红=未连上）
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(statusDotColor.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(statusDotColor)
                )
            }
        }

        // 隐藏的 1dp 透明输入缓冲（完全不占界面空间）
        BasicTextField(
            value = textValue,
            onValueChange = { newVal ->
                textValue = newVal
                lastInputAtMs = System.currentTimeMillis()
                if (!syncEnabled) {
                    lastSyncedText = newVal.text
                    return@BasicTextField
                }
                val (delCount, insText) = computeRealtimeDiff(lastSyncedText, newVal.text)
                if (delCount > 0 || insText.isNotEmpty()) {
                    PcInputSyncServer.sendDiff(delCount, insText)
                    lastSyncedText = newVal.text
                }
            },
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
                .focusRequester(focusRequester)
        )

        // 主体：满屏精致上下滚动滑板 + 屏幕正中间左侧悬浮 2x2 左手小按钮区
        val padBorderColor = when {
            isDragging -> p.cyan
            isConnected -> Color(0xFF22C55E).copy(alpha = 0.45f)
            else -> p.border
        }
        val padBrush = Brush.verticalGradient(
            colors = listOf(
                p.card,
                if (isDragging) p.cyan.copy(alpha = 0.11f) else p.cardInner,
                p.card
            )
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(22.dp))
                .background(padBrush)
                .border(if (isDragging) 2.dp else 1.2.dp, padBorderColor, RoundedCornerShape(22.dp))
                .pointerInput(scrollSpeed, naturalScroll, syncEnabled) {
                    var accum = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            isDragging = true
                            accum = 0f
                        },
                        onDragEnd = {
                            isDragging = false
                            dragDirection = 0
                            dragHint = "上下滑动滚动电脑页面"
                            accum = 0f
                        },
                        onDragCancel = {
                            isDragging = false
                            dragDirection = 0
                            dragHint = "上下滑动滚动电脑页面"
                            accum = 0f
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            if (!syncEnabled) return@detectVerticalDragGestures
                            val sign = if (naturalScroll) 1f else -1f
                            accum += dragAmount * sign * scrollSpeed * 2.4f
                            val sendDelta = accum.roundToInt()
                            if (abs(sendDelta) >= 6) {
                                PcInputSyncServer.sendScroll(sendDelta)
                                accum -= sendDelta
                                if (dragAmount < 0f) {
                                    dragDirection = -1
                                    dragHint = if (naturalScroll) "▲ 上滑 · 页面下滚" else "▲ 上滑 · 页面上滚"
                                } else if (dragAmount > 0f) {
                                    dragDirection = 1
                                    dragHint = if (naturalScroll) "▼ 下滑 · 页面上滚" else "▼ 下滑 · 页面下滚"
                                }
                            }
                        }
                    )
                }
        ) {
            // 中右视觉滑槽指示（让开左侧左手拇指按钮区）
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 26.dp)
            ) {
                Text(
                    text = "▲",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (dragDirection == -1) p.cyan else p.textSub.copy(alpha = 0.42f)
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    repeat(3) { idx ->
                        Box(
                            modifier = Modifier
                                .width(if (idx == 1) 46.dp else 28.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (isDragging) p.cyan.copy(alpha = 0.85f)
                                    else p.textSub.copy(alpha = 0.28f)
                                )
                        )
                    }
                }
                Text(
                    text = dragHint,
                    fontSize = 11.sp,
                    fontWeight = if (isDragging) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isDragging) p.cyan else p.textSub
                )
                Text(
                    text = "${String.format(Locale.US, "%.1f", scrollSpeed)}x",
                    fontSize = 10.sp,
                    color = p.textSub.copy(alpha = 0.65f)
                )
                Text(
                    text = "▼",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (dragDirection == 1) p.cyan else p.textSub.copy(alpha = 0.42f)
                )
            }

            // 屏幕正中间左侧：左手拇指快捷 2x2 小按钮区
            // 第一行：左「复制」 右「粘贴」；第二行：左「全选」 右「截窗」
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.bg.copy(alpha = 0.82f))
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    CompactLeftButton(
                        label = "复制",
                        accent = p.cyan,
                        p = p,
                        onClick = { PcInputSyncServer.sendKey("COPY") }
                    )
                    CompactLeftButton(
                        label = "粘贴",
                        accent = p.green,
                        p = p,
                        onClick = { PcInputSyncServer.sendKey("PASTE") }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    CompactLeftButton(
                        label = "全选",
                        accent = p.purple,
                        p = p,
                        onClick = { PcInputSyncServer.sendKey("SELECT_ALL") }
                    )
                    CompactLeftButton(
                        label = "截窗",
                        accent = p.amber,
                        p = p,
                        onClick = { PcInputSyncServer.sendKey("SCREENSHOT_WINDOW") }
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactLeftButton(
    label: String,
    accent: Color,
    p: HubPalette,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .width(56.dp)
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(p.card)
            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1
        )
    }
}

@Composable
internal fun PcInputSettingsCard(p: HubPalette) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PC_INPUT_PREFS, Context.MODE_PRIVATE) }
    var syncEnabled by remember { mutableStateOf(prefs.getBoolean("sync_enabled", true)) }
    var scrollSpeed by remember { mutableFloatStateOf(prefs.getFloat("scroll_speed", 1.6f).coerceIn(0.4f, 5.0f)) }
    var naturalScroll by remember { mutableStateOf(prefs.getBoolean("natural_scroll", true)) }
    var autoClearIdle by remember { mutableStateOf(prefs.getBoolean("auto_clear_idle", true)) }
    var lockEnabled by remember { mutableStateOf(PcInputSyncServer.pcLockEnabled) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(p.cardInner)
            .border(1.dp, p.green.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("⌨ 电脑直连与滚动设置", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.green)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("进入即自动同步", fontSize = 12.sp, color = p.textMain)
            Switch(
                checked = syncEnabled,
                onCheckedChange = { on ->
                    syncEnabled = on
                    prefs.edit().putBoolean("sync_enabled", on).apply()
                },
                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.green)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("上下滑动速度", fontSize = 12.sp, color = p.textMain)
                Text("${String.format(Locale.US, "%.1f", scrollSpeed)}x", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
            }
            Slider(
                value = scrollSpeed,
                onValueChange = { v ->
                    scrollSpeed = (v * 10f).roundToInt() / 10f
                    prefs.edit().putFloat("scroll_speed", scrollSpeed).apply()
                },
                valueRange = 0.4f..5.0f,
                colors = SliderDefaults.colors(thumbColor = p.cyan, activeTrackColor = p.cyan)
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("自然滚动（上滑下滚）", fontSize = 12.sp, color = p.textMain)
                Text(if (naturalScroll) "手指上滑 -> 电脑往下滚" else "手指上滑 -> 电脑往上滚", fontSize = 10.sp, color = p.textSub)
            }
            Switch(
                checked = naturalScroll,
                onCheckedChange = { on ->
                    naturalScroll = on
                    prefs.edit().putBoolean("natural_scroll", on).apply()
                },
                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("锁定电脑输入窗口", fontSize = 12.sp, color = p.textMain)
                Text("看别的界面不误输，点新输入栏才切换", fontSize = 10.sp, color = p.textSub)
            }
            Switch(
                checked = lockEnabled,
                onCheckedChange = { on ->
                    lockEnabled = on
                    PcInputSyncServer.sendLockCmd("toggle")
                },
                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("停顿 6 秒静默清缓冲", fontSize = 12.sp, color = p.textMain)
            Switch(
                checked = autoClearIdle,
                onCheckedChange = { on ->
                    autoClearIdle = on
                    prefs.edit().putBoolean("auto_clear_idle", on).apply()
                },
                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.green)
            )
        }
    }
}

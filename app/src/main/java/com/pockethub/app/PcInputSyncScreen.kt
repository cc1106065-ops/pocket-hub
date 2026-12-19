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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val PC_INPUT_PREFS = "pockethub_pc_input_prefs"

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
    val focusRequester = remember { FocusRequester() }

    var statusTick by remember { mutableIntStateOf(0) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var lastSyncedText by remember { mutableStateOf("") }
    var syncActive by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }

    // 持久化设置：滚动速度（0.4x ~ 5.0x）、自然滚动方向（默认上滑页面下滚）、空闲自动清手机框
    var scrollSpeed by remember { mutableFloatStateOf(prefs.getFloat("scroll_speed", 1.6f).coerceIn(0.4f, 5.0f)) }
    var naturalScroll by remember { mutableStateOf(prefs.getBoolean("natural_scroll", true)) }
    var autoClearIdle by remember { mutableStateOf(prefs.getBoolean("auto_clear_idle", true)) }
    var lastInputAtMs by remember { mutableLongStateOf(0L) }

    // 滚动触控板实时视觉反馈
    var isDragging by remember { mutableStateOf(false) }
    var dragHint by remember { mutableStateOf("上下滑动即可流畅滚动电脑页面") }
    var dragDirection by remember { mutableIntStateOf(0) } // -1=上滑下滚, 1=下滑上滚, 0=静止

    DisposableEffect(Unit) {
        PcInputSyncServer.start()
        val listener: () -> Unit = { statusTick += 1 }
        PcInputSyncServer.addStatusListener(listener)
        onDispose {
            PcInputSyncServer.removeStatusListener(listener)
        }
    }

    // 停顿 6 秒自动静默清空手机输入框（绝不删电脑已打字，保持华为输入法永远流畅）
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 顶部栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.card)
                    .border(1.dp, p.border, RoundedCornerShape(10.dp))
                    .clickable { onBack() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text("← 返回", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = "⌨ 电脑直连控制",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        !isConnected -> "○ 正在自动直连电脑..."
                        !lockEnabled -> "● 已直连 · 自由跟随光标"
                        lockedTitle.isNotEmpty() -> "🔒 已锁: $lockedTitle"
                        else -> "🔒 已直连 · 输入自动锁窗"
                    },
                    fontSize = 11.sp,
                    color = if (isConnected) p.green else p.amber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .clickable { showSettings = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text("⚙ 设置", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (syncActive) p.green.copy(alpha = 0.16f) else p.red.copy(alpha = 0.16f))
                        .border(1.dp, if (syncActive) p.green else p.red, RoundedCornerShape(10.dp))
                        .clickable {
                            syncActive = !syncActive
                            if (syncActive) {
                                lastSyncedText = textValue.text
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = if (syncActive) "▶ 同步" else "⏸ 暂停",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (syncActive) p.green else p.red
                    )
                }
            }
        }

        // 精简快捷栏：只留 复制 / 粘贴 / 全选
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickActionButton(
                label = "复制",
                accent = p.cyan,
                p = p,
                modifier = Modifier.weight(1f),
                onClick = { PcInputSyncServer.sendKey("COPY") }
            )
            QuickActionButton(
                label = "粘贴",
                accent = p.green,
                p = p,
                modifier = Modifier.weight(1f),
                onClick = { PcInputSyncServer.sendKey("PASTE") }
            )
            QuickActionButton(
                label = "全选",
                accent = p.purple,
                p = p,
                modifier = Modifier.weight(1f),
                onClick = { PcInputSyncServer.sendKey("SELECT_ALL") }
            )
        }

        // 中央主区域：精致上下滚动滑板（手指上滑 -> 电脑往下滚；手指下滑 -> 电脑往上滚）
        val padBorderColor = when {
            isDragging -> p.cyan
            isConnected -> p.green.copy(alpha = 0.55f)
            else -> p.border
        }
        val padBrush = Brush.verticalGradient(
            colors = listOf(
                p.card,
                if (isDragging) p.cyan.copy(alpha = 0.10f) else p.cardInner,
                p.card
            )
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(padBrush)
                .border(if (isDragging) 2.dp else 1.2.dp, padBorderColor, RoundedCornerShape(20.dp))
                .pointerInput(scrollSpeed, naturalScroll, syncActive) {
                    var accum = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            isDragging = true
                            accum = 0f
                        },
                        onDragEnd = {
                            isDragging = false
                            dragDirection = 0
                            dragHint = "上下滑动即可流畅滚动电脑页面"
                            accum = 0f
                        },
                        onDragCancel = {
                            isDragging = false
                            dragDirection = 0
                            dragHint = "上下滑动即可流畅滚动电脑页面"
                            accum = 0f
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            if (!syncActive) return@detectVerticalDragGestures
                            // dragAmount < 0 表示手指往上滑；dragAmount > 0 表示手指往下滑
                            // Win32 MOUSEEVENTF_WHEEL: 负值 = 页面往下滚，正值 = 页面往上滚
                            val sign = if (naturalScroll) 1f else -1f
                            accum += dragAmount * sign * scrollSpeed * 2.4f
                            val sendDelta = accum.roundToInt()
                            if (abs(sendDelta) >= 6) {
                                PcInputSyncServer.sendScroll(sendDelta)
                                accum -= sendDelta
                                if (dragAmount < 0f) {
                                    dragDirection = -1
                                    dragHint = if (naturalScroll) "▲ 手指上滑 · 电脑页面向下滚动" else "▲ 手指上滑 · 电脑页面向上滚动"
                                } else if (dragAmount > 0f) {
                                    dragDirection = 1
                                    dragHint = if (naturalScroll) "▼ 手指下滑 · 电脑页面向上滚动" else "▼ 手指下滑 · 电脑页面向下滚动"
                                }
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 20.dp)
            ) {
                Text(
                    text = "▲",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (dragDirection == -1) p.cyan else p.textSub.copy(alpha = 0.45f)
                )

                // 精致纹理滑槽线
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    repeat(3) { idx ->
                        Box(
                            modifier = Modifier
                                .width(if (idx == 1) 64.dp else 40.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (isDragging) p.cyan.copy(alpha = 0.8f)
                                    else p.textSub.copy(alpha = 0.28f)
                                )
                        )
                    }
                }

                Text(
                    text = dragHint,
                    fontSize = 13.sp,
                    fontWeight = if (isDragging) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isDragging) p.cyan else p.textSub
                )

                Text(
                    text = "滚动速度 ${String.format(Locale.US, "%.1f", scrollSpeed)}x · ${if (naturalScroll) "上滑下滚" else "上滑上滚"}",
                    fontSize = 11.sp,
                    color = p.textSub.copy(alpha = 0.72f)
                )

                Text(
                    text = "▼",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (dragDirection == 1) p.cyan else p.textSub.copy(alpha = 0.45f)
                )
            }
        }

        // 最底部：精简语音/输入法实时同步框（移到最下面，点一下即唤起输入法与麦克风）
        OutlinedTextField(
            value = textValue,
            onValueChange = { newVal ->
                textValue = newVal
                lastInputAtMs = System.currentTimeMillis()
                if (!syncActive) {
                    lastSyncedText = newVal.text
                    return@OutlinedTextField
                }
                val (delCount, insText) = computeRealtimeDiff(lastSyncedText, newVal.text)
                if (delCount > 0 || insText.isNotEmpty()) {
                    PcInputSyncServer.sendDiff(delCount, insText)
                    lastSyncedText = newVal.text
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            maxLines = 2,
            textStyle = TextStyle(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = p.textMain
            ),
            placeholder = {
                Text(
                    text = "点此语音说话或打字，实时直输电脑光标...",
                    fontSize = 14.sp,
                    color = p.textSub
                )
            },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = if (isConnected) p.green else p.cyan,
                unfocusedBorderColor = p.border,
                focusedContainerColor = p.card,
                unfocusedContainerColor = p.card,
                cursorColor = p.cyan
            )
        )
    }

    // ⚙ 设置弹窗：滚动速度滑块 + 滚动方向 + 空闲自动清手机框
    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            containerColor = p.card,
            titleContentColor = p.textMain,
            textContentColor = p.textSub,
            title = {
                Text("触控滚动与输入设置", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("上下滑动速度", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text(
                                text = "${String.format(Locale.US, "%.1f", scrollSpeed)}x",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.cyan
                            )
                        }
                        Slider(
                            value = scrollSpeed,
                            onValueChange = { v ->
                                scrollSpeed = (v * 10f).roundToInt() / 10f
                                prefs.edit().putFloat("scroll_speed", scrollSpeed).apply()
                            },
                            valueRange = 0.4f..5.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = p.cyan,
                                activeTrackColor = p.cyan
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("慢速精细 0.4x", fontSize = 11.sp, color = p.textSub)
                            Text("极速翻页 5.0x", fontSize = 11.sp, color = p.textSub)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("锁定电脑输入窗口", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text(
                                text = if (lockEnabled) "看别的界面不误输，点新输入栏自动切换" else "关闭：跟随当前点击的任意窗口",
                                fontSize = 11.sp,
                                color = p.textSub
                            )
                        }
                        Switch(
                            checked = lockEnabled,
                            onCheckedChange = { PcInputSyncServer.sendLockCmd("toggle") },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("自然滚动方向", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text(
                                text = if (naturalScroll) "上滑 -> 页面向下滚（类似手机）" else "上滑 -> 页面向上滚（传统滚轮）",
                                fontSize = 11.sp,
                                color = p.textSub
                            )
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("停顿自动清手机框", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text("停顿 6 秒静默清空，不删电脑内容", fontSize = 11.sp, color = p.textSub)
                        }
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
            },
            confirmButton = {
                TextButton(onClick = { showSettings = false }) {
                    Text("完成", color = p.cyan, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun QuickActionButton(
    label: String,
    accent: Color,
    p: HubPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(p.card)
            .border(1.2.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = accent
        )
    }
}

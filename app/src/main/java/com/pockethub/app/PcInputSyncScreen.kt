package com.pockethub.app

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val PC_INPUT_PREFS = "pockethub_pc_input_prefs"

internal data class PcShortcutOption(
    val code: String,
    val shortLabel: String,
    val fullName: String,
    val group: String
)

private val ALL_PC_SHORTCUTS = listOf(
    PcShortcutOption("NONE", "关闭", "不触发任何操作（关闭）", "常用编辑"),
    PcShortcutOption("COPY", "复制", "复制 (Ctrl+C)", "常用编辑"),
    PcShortcutOption("PASTE", "粘贴", "粘贴 (Ctrl+V)", "常用编辑"),
    PcShortcutOption("SELECT_ALL", "全选", "全选 (Ctrl+A)", "常用编辑"),
    PcShortcutOption("CUT", "剪切", "剪切 (Ctrl+X)", "常用编辑"),
    PcShortcutOption("UNDO", "撤销", "撤销 (Ctrl+Z)", "常用编辑"),
    PcShortcutOption("REDO", "重做", "重做 (Ctrl+Y)", "常用编辑"),
    PcShortcutOption("ENTER", "回车", "回车 (Enter)", "常用编辑"),
    PcShortcutOption("CTRL_ENTER", "发送", "快捷发送 (Ctrl+Enter)", "常用编辑"),
    PcShortcutOption("BACKSPACE", "退格", "退格 (Backspace)", "常用编辑"),
    PcShortcutOption("DELETE", "删除", "删除 (Delete)", "常用编辑"),
    PcShortcutOption("ESC", "Esc", "取消 / 返回 (Esc)", "常用编辑"),
    PcShortcutOption("TAB", "Tab", "缩进 / 切换焦点 (Tab)", "常用编辑"),
    PcShortcutOption("SCREENSHOT_WINDOW", "截窗", "截取当前点击窗口并复制图片", "截图"),
    PcShortcutOption("SCREENSHOT_FULL", "全屏截", "截取整个屏幕并复制图片", "截图"),
    PcShortcutOption("SNIP_TOOL", "框选截", "系统框选截图 (Win+Shift+S)", "截图"),
    PcShortcutOption("ZOOM_IN", "＋", "页面放大 (Ctrl+加号)", "缩放与窗口"),
    PcShortcutOption("ZOOM_OUT", "－", "页面缩小 (Ctrl+减号)", "缩放与窗口"),
    PcShortcutOption("ZOOM_RESET", "100%", "恢复原大小 (Ctrl+0)", "缩放与窗口"),
    PcShortcutOption("ALT_TAB", "切窗", "切换窗口 (Alt+Tab)", "缩放与窗口"),
    PcShortcutOption("CTRL_TAB", "切页", "切换标签页 (Ctrl+Tab)", "缩放与窗口"),
    PcShortcutOption("CLOSE_TAB", "关页", "关闭标签页 (Ctrl+W)", "缩放与窗口"),
    PcShortcutOption("SAVE", "保存", "保存 (Ctrl+S)", "缩放与窗口"),
    PcShortcutOption("REFRESH", "刷新", "刷新页面 (F5)", "缩放与窗口"),
    PcShortcutOption("SHOW_DESKTOP", "桌面", "显示桌面 (Win+D)", "缩放与窗口")
)

private val DEFAULT_SLOT_CODES = listOf(
    "ZOOM_OUT",
    "ZOOM_IN",
    "COPY",
    "PASTE",
    "SELECT_ALL",
    "SCREENSHOT_WINDOW"
)

private fun shortcutByCode(code: String): PcShortcutOption {
    return ALL_PC_SHORTCUTS.firstOrNull { it.code == code } ?: ALL_PC_SHORTCUTS[1]
}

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

@OptIn(ExperimentalFoundationApi::class)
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
    val scope = rememberCoroutineScope()

    var statusTick by remember { mutableIntStateOf(0) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var lastSyncedText by remember { mutableStateOf("") }
    var imeOpen by remember { mutableStateOf(false) }
    var lastInputAtMs by remember { mutableLongStateOf(0L) }

    // 6 个左侧自定义按钮槽位
    var slotCodes by remember {
        mutableStateOf(
            DEFAULT_SLOT_CODES.mapIndexed { idx, def ->
                prefs.getString("slot_code_$idx", def) ?: def
            }
        )
    }

    // 触控板单击 / 双击 / 长按快捷键 & 双击判定时间（150ms ~ 500ms，默认 260ms）
    var singleTapCode by remember { mutableStateOf(prefs.getString("pad_single_tap", "COPY") ?: "COPY") }
    var doubleTapCode by remember { mutableStateOf(prefs.getString("pad_double_tap", "PASTE") ?: "PASTE") }
    var longPressCode by remember { mutableStateOf(prefs.getString("pad_long_press", "SELECT_ALL") ?: "SELECT_ALL") }
    var doubleTapMs by remember { mutableIntStateOf(prefs.getInt("pad_double_tap_ms", 260).coerceIn(150, 500)) }

    // 实时生效的触控与同步参数
    var syncEnabled by remember { mutableStateOf(prefs.getBoolean("sync_enabled", true)) }
    var scrollSpeed by remember { mutableFloatStateOf(prefs.getFloat("scroll_speed", 1.6f).coerceIn(0.4f, 5.0f)) }
    var naturalScroll by remember { mutableStateOf(prefs.getBoolean("natural_scroll", true)) }
    var autoClearIdle by remember { mutableStateOf(prefs.getBoolean("auto_clear_idle", true)) }

    // 弹窗状态：-1=无, 0..5=编辑左侧槽位, 10=编辑单击, 11=编辑双击, 12=编辑长按
    var pickerTarget by remember { mutableIntStateOf(-1) }
    var showPadSettings by remember { mutableStateOf(false) }

    var pendingTapJob by remember { mutableStateOf<Job?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var dragHint by remember { mutableStateOf("上下滑动 · 单击/双击/长按触发指令") }
    var dragDirection by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        PcInputSyncServer.start()
        val listener: () -> Unit = { statusTick += 1 }
        PcInputSyncServer.addStatusListener(listener)
        onDispose {
            pendingTapJob?.cancel()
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

    fun fireShortcutCode(code: String, prefix: String = "") {
        if (code == "NONE" || !syncEnabled) return
        val opt = shortcutByCode(code)
        PcInputSyncServer.sendKey(opt.code)
        if (prefix.isNotEmpty()) {
            dragHint = "$prefix → ${opt.shortLabel}"
            scope.launch {
                delay(900L)
                if (!isDragging) dragHint = "上下滑动 · 单击/双击/长按触发指令"
            }
        }
        if (opt.code == "SCREENSHOT_WINDOW" || opt.code == "SCREENSHOT_FULL") {
            Toast.makeText(context, "已发送：${opt.shortLabel}并复制", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 顶部极简栏：左上角「⌨ 输入法」开关 | 中间状态 | 右上角「⚙ 设置」+ 红绿灯圆点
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

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 绿灯旁边的小巧设置按钮
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(9.dp))
                        .clickable { showPadSettings = true }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text("⚙", fontSize = 14.sp, color = p.textMain)
                }

                // 红绿灯连接状态点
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
        }

        // 隐藏的 1dp 透明输入缓冲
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

        // 主体：满屏精致上下滚动滑板（支持单击/双击自定义快捷指令 + 左侧 3x2 左手小按钮）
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
                .pointerInput(singleTapCode, doubleTapCode, longPressCode, doubleTapMs, syncEnabled) {
                    detectTapGestures(
                        onLongPress = {
                            if (!syncEnabled) return@detectTapGestures
                            pendingTapJob?.cancel()
                            pendingTapJob = null
                            fireShortcutCode(longPressCode, "⚡ 长按")
                        },
                        onTap = {
                            if (!syncEnabled) return@detectTapGestures
                            if (pendingTapJob?.isActive == true) {
                                pendingTapJob?.cancel()
                                pendingTapJob = null
                                fireShortcutCode(doubleTapCode, "⚡ 双击")
                            } else if (doubleTapCode == "NONE") {
                                fireShortcutCode(singleTapCode, "⚡ 单击")
                            } else {
                                pendingTapJob = scope.launch {
                                    delay(doubleTapMs.toLong())
                                    pendingTapJob = null
                                    fireShortcutCode(singleTapCode, "⚡ 单击")
                                }
                            }
                        }
                    )
                }
                .pointerInput(scrollSpeed, naturalScroll, syncEnabled) {
                    var accum = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            pendingTapJob?.cancel()
                            pendingTapJob = null
                            isDragging = true
                            accum = 0f
                        },
                        onDragEnd = {
                            isDragging = false
                            dragDirection = 0
                            dragHint = "上下滑动 · 单击/双击/长按触发指令"
                            accum = 0f
                        },
                        onDragCancel = {
                            isDragging = false
                            dragDirection = 0
                            dragHint = "上下滑动 · 单击/双击/长按触发指令"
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
            // 右侧视觉滑槽与单击/双击状态提示
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 20.dp)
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
                    fontWeight = if (isDragging || dragHint.startsWith("⚡")) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isDragging || dragHint.startsWith("⚡")) p.cyan else p.textSub
                )
                Text(
                    text = "单:${shortcutByCode(singleTapCode).shortLabel} · 双:${shortcutByCode(doubleTapCode).shortLabel} · 长:${shortcutByCode(longPressCode).shortLabel}",
                    fontSize = 10.sp,
                    color = p.textSub.copy(alpha = 0.7f)
                )
                Text(
                    text = "▼",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (dragDirection == 1) p.cyan else p.textSub.copy(alpha = 0.42f)
                )
            }

            // 屏幕正中间左侧：左手拇指 3 行紧凑按钮区（全部支持长按自由替换）
            val accents = listOf(p.textMain, p.textMain, p.cyan, p.green, p.purple, p.amber)
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.bg.copy(alpha = 0.84f))
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactLeftButton(
                        label = shortcutByCode(slotCodes[0]).shortLabel,
                        accent = accents[0],
                        p = p,
                        heightDp = 30,
                        onClick = { fireShortcutCode(slotCodes[0]) },
                        onLongClick = { pickerTarget = 0 }
                    )
                    CompactLeftButton(
                        label = shortcutByCode(slotCodes[1]).shortLabel,
                        accent = accents[1],
                        p = p,
                        heightDp = 30,
                        onClick = { fireShortcutCode(slotCodes[1]) },
                        onLongClick = { pickerTarget = 1 }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactLeftButton(
                        label = shortcutByCode(slotCodes[2]).shortLabel,
                        accent = accents[2],
                        p = p,
                        heightDp = 36,
                        onClick = { fireShortcutCode(slotCodes[2]) },
                        onLongClick = { pickerTarget = 2 }
                    )
                    CompactLeftButton(
                        label = shortcutByCode(slotCodes[3]).shortLabel,
                        accent = accents[3],
                        p = p,
                        heightDp = 36,
                        onClick = { fireShortcutCode(slotCodes[3]) },
                        onLongClick = { pickerTarget = 3 }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactLeftButton(
                        label = shortcutByCode(slotCodes[4]).shortLabel,
                        accent = accents[4],
                        p = p,
                        heightDp = 36,
                        onClick = { fireShortcutCode(slotCodes[4]) },
                        onLongClick = { pickerTarget = 4 }
                    )
                    CompactLeftButton(
                        label = shortcutByCode(slotCodes[5]).shortLabel,
                        accent = accents[5],
                        p = p,
                        heightDp = 36,
                        onClick = { fireShortcutCode(slotCodes[5]) },
                        onLongClick = { pickerTarget = 5 }
                    )
                }
            }
        }
    }

    // ⚙ 触控板快捷设置弹窗（点右上角绿灯旁 ⚙ 即开）
    if (showPadSettings) {
        AlertDialog(
            onDismissRequest = { showPadSettings = false },
            containerColor = p.card,
            titleContentColor = p.textMain,
            textContentColor = p.textSub,
            title = {
                Text("触控手势与滚动设置", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 单击指令选择
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.border, RoundedCornerShape(10.dp))
                            .clickable { pickerTarget = 10 }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("滑板单击指令", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text("轻点滑板空白处触发", fontSize = 10.sp, color = p.textSub)
                        }
                        Text("${shortcutByCode(singleTapCode).shortLabel} ▸", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    }

                    // 双击指令选择
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.border, RoundedCornerShape(10.dp))
                            .clickable { pickerTarget = 11 }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("滑板双击指令", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text("连点两下滑板空白处触发", fontSize = 10.sp, color = p.textSub)
                        }
                        Text("${shortcutByCode(doubleTapCode).shortLabel} ▸", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.green)
                    }

                    // 长按指令选择
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.border, RoundedCornerShape(10.dp))
                            .clickable { pickerTarget = 12 }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("滑板长按指令", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text("长按滑板空白处触发", fontSize = 10.sp, color = p.textSub)
                        }
                        Text("${shortcutByCode(longPressCode).shortLabel} ▸", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.purple)
                    }

                    // 双击判定间隔调节（150ms ~ 500ms）
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("双击判定速度", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text("${doubleTapMs} ms", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                        }
                        Slider(
                            value = doubleTapMs.toFloat(),
                            onValueChange = { v ->
                                doubleTapMs = ((v / 10f).roundToInt() * 10).coerceIn(150, 500)
                                prefs.edit().putInt("pad_double_tap_ms", doubleTapMs).apply()
                            },
                            valueRange = 150f..500f,
                            colors = SliderDefaults.colors(thumbColor = p.cyan, activeTrackColor = p.cyan)
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("快响应 150ms", fontSize = 10.sp, color = p.textSub)
                            Text("推荐 260ms", fontSize = 10.sp, color = p.textSub)
                            Text("宽松 500ms", fontSize = 10.sp, color = p.textSub)
                        }
                    }

                    // 上下滚动速度调节
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("上下滑动速度", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Text("${String.format(Locale.US, "%.1f", scrollSpeed)}x", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.cyan)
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
                        Text("自然滚动（上滑下滚）", fontSize = 13.sp, color = p.textMain)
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
                        Text("锁定电脑输入窗口", fontSize = 13.sp, color = p.textMain)
                        Switch(
                            checked = lockEnabled,
                            onCheckedChange = { PcInputSyncServer.sendLockCmd("toggle") },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPadSettings = false }) {
                    Text("完成", color = p.cyan, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // 快捷键选择弹窗（左侧 6 个按钮长按 + 滑板单击/双击共用）
    if (pickerTarget >= 0) {
        val currentCode = when (pickerTarget) {
            10 -> singleTapCode
            11 -> doubleTapCode
            12 -> longPressCode
            else -> slotCodes.getOrElse(pickerTarget) { "COPY" }
        }
        val titleText = when (pickerTarget) {
            10 -> "选择「滑板单击」指令"
            11 -> "选择「滑板双击」指令"
            12 -> "选择「滑板长按」指令"
            else -> "替换按钮（当前：${shortcutByCode(currentCode).shortLabel}）"
        }
        AlertDialog(
            onDismissRequest = { pickerTarget = -1 },
            containerColor = p.card,
            titleContentColor = p.textMain,
            textContentColor = p.textSub,
            title = { Text(titleText, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val groups = listOf("常用编辑", "截图", "缩放与窗口")
                    groups.forEach { g ->
                        Text(
                            text = g,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.cyan,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        ALL_PC_SHORTCUTS.filter { it.group == g }.forEach { opt ->
                            val selected = opt.code == currentCode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) p.cyan.copy(alpha = 0.16f) else p.cardInner)
                                    .border(1.dp, if (selected) p.cyan else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        when (pickerTarget) {
                                            10 -> {
                                                singleTapCode = opt.code
                                                prefs.edit().putString("pad_single_tap", opt.code).apply()
                                            }
                                            11 -> {
                                                doubleTapCode = opt.code
                                                prefs.edit().putString("pad_double_tap", opt.code).apply()
                                            }
                                            12 -> {
                                                longPressCode = opt.code
                                                prefs.edit().putString("pad_long_press", opt.code).apply()
                                            }
                                            else -> {
                                                val next = slotCodes.toMutableList()
                                                next[pickerTarget] = opt.code
                                                slotCodes = next
                                                prefs.edit().putString("slot_code_$pickerTarget", opt.code).apply()
                                            }
                                        }
                                        pickerTarget = -1
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(opt.fullName, fontSize = 13.sp, color = if (selected) p.cyan else p.textMain)
                                Text(opt.shortLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickerTarget = -1 }) {
                    Text("取消", color = p.textSub)
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactLeftButton(
    label: String,
    accent: Color,
    p: HubPalette,
    heightDp: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .width(54.dp)
            .height(heightDp.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(p.card)
            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(9.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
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

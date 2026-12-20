package com.pockethub.remote

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

internal const val PC_INPUT_PREFS = "pockethub_pc_input_prefs"
private const val KEY_PAD_BUTTONS = "pad_buttons_v2"

internal data class PcShortcutOption(
    val code: String,
    val shortLabel: String,
    val fullName: String,
    val group: String
)

internal data class PadButtonItem(
    val id: String,
    val code: String,
    val xPct: Float,
    val yPct: Float,
    val widthDp: Int,
    val heightDp: Int
)

private val ALL_PC_SHORTCUTS = listOf(
    PcShortcutOption("NONE", "关闭", "不触发任何操作（关闭）", "常用编辑"),
    PcShortcutOption("SMART_COPY_ENTER", "智复/回车", "智能单点 (有选复制 / 无选回车)", "常用编辑"),
    PcShortcutOption("COPY", "复制", "复制 (Ctrl+C)", "常用编辑"),
    PcShortcutOption("PASTE", "粘贴", "粘贴 (Ctrl+V)", "常用编辑"),
    PcShortcutOption("SELECT_ALL", "全选", "全选 (Ctrl+A)", "常用编辑"),
    PcShortcutOption("ENTER", "回车", "回车 (Enter)", "常用编辑"),
    PcShortcutOption("CTRL_ENTER", "发送", "快捷发送 (Ctrl+Enter)", "常用编辑"),
    PcShortcutOption("CUT", "剪切", "剪切 (Ctrl+X)", "常用编辑"),
    PcShortcutOption("UNDO", "撤销", "撤销 (Ctrl+Z)", "常用编辑"),
    PcShortcutOption("REDO", "重做", "重做 (Ctrl+Y)", "常用编辑"),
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

private fun defaultPadButtons(): List<PadButtonItem> = listOf(
    PadButtonItem("b_zoom_out", "ZOOM_OUT", 0.03f, 0.25f, 56, 32),
    PadButtonItem("b_zoom_in", "ZOOM_IN", 0.23f, 0.25f, 56, 32),
    PadButtonItem("b_copy", "COPY", 0.03f, 0.36f, 56, 40),
    PadButtonItem("b_paste", "PASTE", 0.23f, 0.36f, 56, 40),
    PadButtonItem("b_select_all", "SELECT_ALL", 0.03f, 0.48f, 56, 40),
    PadButtonItem("b_enter", "ENTER", 0.23f, 0.48f, 56, 40),
    PadButtonItem("b_shot", "SCREENSHOT_WINDOW", 0.03f, 0.60f, 56, 40)
)

private fun loadPadButtons(raw: String?): List<PadButtonItem> {
    if (raw == null) return defaultPadButtons()
    if (raw.isEmpty()) return emptyList()
    val parsed = raw.split("\n").mapNotNull { line ->
        val parts = line.trim().split("|")
        if (parts.size < 6) return@mapNotNull null
        val id = parts[0].ifEmpty { "b_${System.nanoTime()}" }
        val code = parts[1].ifEmpty { "COPY" }
        val x = parts[2].toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.05f
        val y = parts[3].toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.4f
        val w = parts[4].toIntOrNull()?.coerceIn(36, 140) ?: 56
        val h = parts[5].toIntOrNull()?.coerceIn(28, 96) ?: 40
        PadButtonItem(id, code, x, y, w, h)
    }
    return parsed
}

private fun serializePadButtons(list: List<PadButtonItem>): String {
    return list.joinToString("\n") { b ->
        "${b.id}|${b.code}|${String.format(Locale.US, "%.4f", b.xPct)}|${String.format(Locale.US, "%.4f", b.yPct)}|${b.widthDp}|${b.heightDp}"
    }
}

private fun shortcutByCode(code: String): PcShortcutOption {
    return ALL_PC_SHORTCUTS.firstOrNull { it.code == code } ?: ALL_PC_SHORTCUTS[1]
}

private fun accentForShortcut(code: String, p: RemotePalette): Color {
    return when (code) {
        "SMART_COPY_ENTER", "COPY", "CUT" -> p.cyan
        "PASTE", "ENTER", "CTRL_ENTER" -> p.green
        "SELECT_ALL", "UNDO", "REDO" -> p.purple
        "SCREENSHOT_WINDOW", "SCREENSHOT_FULL", "SNIP_TOOL" -> p.amber
        "DELETE", "BACKSPACE", "CLOSE_TAB" -> Color(0xFFF87171)
        else -> p.textMain
    }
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

internal fun triggerPadVibration(context: Context, enabled: Boolean, level: Int, strongBoost: Boolean = false) {
    if (!enabled) return
    runCatching {
        @Suppress("DEPRECATION")
        val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (!vib.hasVibrator()) return
        val baseMs = when (level.coerceIn(0, 3)) {
            0 -> 10L
            1 -> 20L
            2 -> 36L
            else -> 58L
        }
        val baseAmp = when (level.coerceIn(0, 3)) {
            0 -> 75
            1 -> 140
            2 -> 205
            else -> 255
        }
        val ms = if (strongBoost) (baseMs + 18L).coerceAtMost(85L) else baseMs
        val amp = if (strongBoost) (baseAmp + 40).coerceAtMost(255) else baseAmp
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createOneShot(ms, amp))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(ms)
        }
    }
}

// 重叠安全最近中心命中算法：多按钮边缘微叠时按中心距离裁决（带 6px 迟滞防边界抖动），绝不误触双发
private fun findNearestHitButton(
    pos: Offset,
    buttons: List<PadButtonItem>,
    padWidthPx: Float,
    padHeightPx: Float,
    densityScale: Float,
    currentId: String? = null
): PadButtonItem? {
    var best: PadButtonItem? = null
    var bestScore = Float.MAX_VALUE
    for (btn in buttons) {
        val wPx = btn.widthDp * densityScale
        val hPx = btn.heightDp * densityScale
        val availW = (padWidthPx - wPx).coerceAtLeast(1f)
        val availH = (padHeightPx - hPx).coerceAtLeast(1f)
        val left = btn.xPct.coerceIn(0f, 1f) * availW
        val top = btn.yPct.coerceIn(0f, 1f) * availH
        val right = left + wPx
        val bottom = top + hPx
        if (pos.x in left..right && pos.y in top..bottom) {
            val cx = left + wPx * 0.5f
            val cy = top + hPx * 0.5f
            var dist = hypot(pos.x - cx, pos.y - cy)
            if (currentId != null && btn.id == currentId) {
                dist = (dist - 6f).coerceAtLeast(0f)
            }
            if (dist < bestScore) {
                bestScore = dist
                best = btn
            }
        }
    }
    return best
}

// 按钮右侧边界 X 坐标（用于判断手指是否往右滑出按钮区进入右侧滑动板以取消执行）
private fun buttonRightPx(
    btn: PadButtonItem,
    padWidthPx: Float,
    densityScale: Float
): Float {
    val wPx = btn.widthDp * densityScale
    val availW = (padWidthPx - wPx).coerceAtLeast(1f)
    return btn.xPct.coerceIn(0f, 1f) * availW + wPx
}

// 同列垂直滑选辅助：当手指在按钮列内上下滑动（哪怕略微偏左贴边或滑过按钮间距），仍按 Y 轴精准匹配同列按钮
private fun findVerticalColumnButton(
    pos: Offset,
    anchorBtn: PadButtonItem,
    buttons: List<PadButtonItem>,
    padWidthPx: Float,
    padHeightPx: Float,
    densityScale: Float,
    currentId: String? = null
): PadButtonItem? {
    val anchorW = anchorBtn.widthDp * densityScale
    val anchorAvailW = (padWidthPx - anchorW).coerceAtLeast(1f)
    val anchorCx = anchorBtn.xPct.coerceIn(0f, 1f) * anchorAvailW + anchorW * 0.5f

    var best: PadButtonItem? = null
    var bestDistY = Float.MAX_VALUE
    for (btn in buttons) {
        val wPx = btn.widthDp * densityScale
        val hPx = btn.heightDp * densityScale
        val availW = (padWidthPx - wPx).coerceAtLeast(1f)
        val availH = (padHeightPx - hPx).coerceAtLeast(1f)
        val left = btn.xPct.coerceIn(0f, 1f) * availW
        val top = btn.yPct.coerceIn(0f, 1f) * availH
        val bottom = top + hPx
        val cx = left + wPx * 0.5f
        if (abs(cx - anchorCx) <= maxOf(wPx, anchorW) * 0.85f && pos.y in top..bottom) {
            val cy = top + hPx * 0.5f
            var dy = abs(pos.y - cy)
            if (currentId != null && btn.id == currentId) {
                dy = (dy - 6f).coerceAtLeast(0f)
            }
            if (dy < bestDistY) {
                bestDistY = dy
                best = btn
            }
        }
    }
    return best
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TouchpadSyncView(
    p: RemotePalette,
    lanIp: String,
    onSwitchToSunflower: () -> Unit,
    onCheckUpdate: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PC_INPUT_PREFS, Context.MODE_PRIVATE) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var statusTick by remember { mutableIntStateOf(0) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var lastSyncedText by remember { mutableStateOf("") }
    var imeOpen by remember { mutableStateOf(false) }
    var lastInputAtMs by remember { mutableLongStateOf(0L) }

    // 独立可增删、可调位置和大小的悬浮按钮列表
    var buttons by remember {
        mutableStateOf(
            if (prefs.contains(KEY_PAD_BUTTONS)) {
                loadPadButtons(prefs.getString(KEY_PAD_BUTTONS, ""))
            } else {
                defaultPadButtons()
            }
        )
    }

    fun persistButtons(next: List<PadButtonItem>) {
        buttons = next
        prefs.edit().putString(KEY_PAD_BUTTONS, serializePadButtons(next)).apply()
    }

    // 触控板单击 / 双击 / 长按快捷键 & 双击判定时间（150ms ~ 500ms，默认 260ms）
    var singleTapCode by remember {
        val raw = prefs.getString("pad_single_tap", "SMART_COPY_ENTER") ?: "SMART_COPY_ENTER"
        val migrated = if (!prefs.getBoolean("v161_smart_tap_migrated", false) && raw == "COPY") {
            prefs.edit()
                .putString("pad_single_tap", "SMART_COPY_ENTER")
                .putBoolean("v161_smart_tap_migrated", true)
                .apply()
            "SMART_COPY_ENTER"
        } else {
            if (!prefs.getBoolean("v161_smart_tap_migrated", false)) {
                prefs.edit().putBoolean("v161_smart_tap_migrated", true).apply()
            }
            raw
        }
        mutableStateOf(migrated)
    }
    var doubleTapCode by remember { mutableStateOf(prefs.getString("pad_double_tap", "PASTE") ?: "PASTE") }
    var longPressCode by remember { mutableStateOf(prefs.getString("pad_long_press", "SELECT_ALL") ?: "SELECT_ALL") }
    var doubleTapMs by remember { mutableIntStateOf(prefs.getInt("pad_double_tap_ms", 260).coerceIn(150, 500)) }
    // 双击后限时单击连击指令（默认：双击后 1.0 秒内单击立即发送回车，可自定义指令和秒数）
    var afterDoubleTapCode by remember { mutableStateOf(prefs.getString("pad_after_double_tap", "ENTER") ?: "ENTER") }
    var afterDoubleTapWindowMs by remember { mutableIntStateOf(prefs.getInt("pad_after_double_tap_ms", 1000).coerceIn(300, 3000)) }
    var lastDoubleTapAtMs by remember { mutableLongStateOf(0L) }

    // 实时生效的触控与同步参数
    var syncEnabled by remember { mutableStateOf(prefs.getBoolean("sync_enabled", true)) }
    var scrollSpeed by remember { mutableFloatStateOf(prefs.getFloat("scroll_speed", 1.6f).coerceIn(0.4f, 5.0f)) }
    var naturalScroll by remember { mutableStateOf(prefs.getBoolean("natural_scroll", true)) }
    var autoClearIdle by remember { mutableStateOf(prefs.getBoolean("auto_clear_idle", true)) }

    // 震动开关、震感强度（0轻柔/1清脆/2扎实/3强震）、按钮长按行为与判定时长
    var vibrateEnabled by remember { mutableStateOf(prefs.getBoolean("pad_vibrate_enabled", true)) }
    var vibrateLevel by remember { mutableIntStateOf(prefs.getInt("pad_vibrate_level", 1).coerceIn(0, 3)) }
    var btnLongPressAction by remember { mutableStateOf(prefs.getString("pad_btn_lp_action_v2", "NONE") ?: "NONE") }
    var autoFocusOnScroll by remember { mutableStateOf(prefs.getBoolean("pad_auto_focus_scroll", true)) }
    var voiceMode by remember { mutableStateOf(prefs.getBoolean("pad_voice_mode", false)) }
    var voiceHeightPct by remember { mutableFloatStateOf(prefs.getFloat("pad_voice_height_pct", 0.46f).coerceIn(0.28f, 0.72f)) }
    var btnLongPressMs by remember { mutableIntStateOf(prefs.getInt("pad_btn_lp_ms", 480).coerceIn(300, 800)) }
    var activeHoverButtonId by remember { mutableStateOf<String?>(null) }

    // 弹窗 & 排版模式状态
    var showPadSettings by remember { mutableStateOf(false) }
    var editLayoutMode by remember { mutableStateOf(false) }
    var editingButtonId by remember { mutableStateOf<String?>(null) }
    // pickerMode: null=无, "SINGLE", "DOUBLE", "LONG", "ADD_BTN", "BTN:<id>"
    var pickerMode by remember { mutableStateOf<String?>(null) }

    var pendingTapJob by remember { mutableStateOf<Job?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var dragHint by remember { mutableStateOf("上下滑动 · 单击/双击/长按触发指令") }
    var dragDirection by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        RemoteControlServer.start()
        val listener: () -> Unit = { statusTick += 1 }
        RemoteControlServer.addStatusListener(listener)
        onDispose {
            pendingTapJob?.cancel()
            RemoteControlServer.removeStatusListener(listener)
        }
    }

    val cloudSyncTick = CloudSyncManager.syncVersionTick.intValue
    LaunchedEffect(cloudSyncTick) {
        if (cloudSyncTick <= 0) return@LaunchedEffect
        buttons = if (prefs.contains(KEY_PAD_BUTTONS)) loadPadButtons(prefs.getString(KEY_PAD_BUTTONS, "")) else defaultPadButtons()
        singleTapCode = prefs.getString("pad_single_tap", "SMART_COPY_ENTER") ?: "SMART_COPY_ENTER"
        doubleTapCode = prefs.getString("pad_double_tap", "PASTE") ?: "PASTE"
        longPressCode = prefs.getString("pad_long_press", "SELECT_ALL") ?: "SELECT_ALL"
        doubleTapMs = prefs.getInt("pad_double_tap_ms", 260).coerceIn(150, 500)
        afterDoubleTapCode = prefs.getString("pad_after_double_tap", "ENTER") ?: "ENTER"
        afterDoubleTapWindowMs = prefs.getInt("pad_after_double_tap_ms", 1000).coerceIn(300, 3000)
        syncEnabled = prefs.getBoolean("sync_enabled", true)
        scrollSpeed = prefs.getFloat("scroll_speed", 1.6f).coerceIn(0.4f, 5.0f)
        naturalScroll = prefs.getBoolean("natural_scroll", true)
        autoClearIdle = prefs.getBoolean("auto_clear_idle", true)
        vibrateEnabled = prefs.getBoolean("pad_vibrate_enabled", true)
        vibrateLevel = prefs.getInt("pad_vibrate_level", 1).coerceIn(0, 3)
        btnLongPressAction = prefs.getString("pad_btn_lp_action_v2", "NONE") ?: "NONE"
        autoFocusOnScroll = prefs.getBoolean("pad_auto_focus_scroll", true)
        voiceMode = prefs.getBoolean("pad_voice_mode", false)
        voiceHeightPct = prefs.getFloat("pad_voice_height_pct", 0.46f).coerceIn(0.28f, 0.72f)
        btnLongPressMs = prefs.getInt("pad_btn_lp_ms", 480).coerceIn(300, 800)
    }

    LaunchedEffect(lastInputAtMs, autoClearIdle) {
        if (!autoClearIdle || lastInputAtMs == 0L) return@LaunchedEffect
        delay(6_000L)
        if (textValue.text.isNotEmpty() && textValue.composition == null) {
            textValue = TextFieldValue("")
            lastSyncedText = ""
        }
    }

    val connectedClients = remember(statusTick) { RemoteControlServer.connectedClients() }
    val isConnected = connectedClients.isNotEmpty()
    val lockEnabled = remember(statusTick) { RemoteControlServer.pcLockEnabled }
    val lockedTitle = remember(statusTick) { RemoteControlServer.pcLockedTitle }

    val statusDotColor = if (isConnected) Color(0xFF22C55E) else Color(0xFFEF4444)

    fun fireShortcutCode(code: String, prefix: String = "⚡ 已发", skipVibe: Boolean = false) {
        if (code == "NONE" || !syncEnabled) return
        val opt = shortcutByCode(code)
        if (!skipVibe) triggerPadVibration(context, vibrateEnabled, vibrateLevel)
        RemoteControlServer.sendKey(opt.code)
        dragHint = if (isConnected) "$prefix → ${opt.shortLabel}" else "⚠ 未连电脑（${opt.shortLabel}）"
        scope.launch {
            delay(900L)
            if (!isDragging) dragHint = "上下滑动 · 单击/双击/长按触发指令"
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
                            try {
                                focusRequester.requestFocus()
                            } catch (_: Throwable) {
                            }
                            keyboardController?.show()
                        }
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (imeOpen) "⌨ 收起" else "⌨ 输入法",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (imeOpen) p.cyan else p.textMain
                )
            }

            Box(
                modifier = Modifier
                    .padding(start = 6.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (voiceMode) p.green.copy(alpha = 0.22f) else p.card)
                    .border(1.dp, if (voiceMode) p.green else p.border, RoundedCornerShape(9.dp))
                    .clickable {
                        voiceMode = !voiceMode
                        prefs.edit().putBoolean("pad_voice_mode", voiceMode).apply()
                        if (voiceMode && imeOpen) {
                            imeOpen = false
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        }
                    }
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (voiceMode) "⌨ 切正常" else "🎙 语音",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (voiceMode) p.green else p.amber
                )
            }

            if (editLayoutMode) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(p.cyan.copy(alpha = 0.2f))
                        .border(1.dp, p.cyan, RoundedCornerShape(9.dp))
                        .clickable { editLayoutMode = false }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "✓ 完成按钮排版",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.cyan
                    )
                }
            } else {
                Text(
                    text = when {
                        !isConnected -> if (lanIp != "127.0.0.1") "等待连接 · $lanIp" else "请连接同一Wi-Fi"
                        lockEnabled && lockedTitle.isNotBlank() -> "锁定：$lockedTitle"
                        else -> "已直连电脑"
                    },
                    fontSize = 11.sp,
                    color = if (isConnected) p.textSub else Color(0xFFF87171),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(p.cyan.copy(alpha = 0.16f))
                        .border(1.dp, p.cyan, RoundedCornerShape(9.dp))
                        .clickable { onSwitchToSunflower() }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text("🖥 控屏", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(p.card)
                        .border(1.dp, p.border, CircleShape)
                        .clickable { showPadSettings = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "⚙",
                        fontSize = 14.sp,
                        color = p.textMain
                    )
                }

                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(statusDotColor.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                            .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                    )
                }
            }
        }

        // 隐形输入接收器（1dp 透明，完全不占界面，承接系统输入法与语音麦克风实时输入）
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
                    RemoteControlServer.sendDiff(delCount, insText)
                    lastSyncedText = newVal.text
                }
            },
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
                .focusRequester(focusRequester)
        )

        // 主体：正常模式（全屏滑板+左侧悬浮按钮）或 分屏语音模式（上方正常滑板+按钮，下方可调高度语音区）
        val padBorderColor = when {
            editLayoutMode -> p.amber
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
        val topPadWeight = if (voiceMode) (1f - voiceHeightPct).coerceIn(0.28f, 0.72f) else 1f

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(topPadWeight)
                .clip(RoundedCornerShape(22.dp))
                .background(padBrush)
                .border(if (isDragging || editLayoutMode) 2.dp else 1.2.dp, padBorderColor, RoundedCornerShape(22.dp))
                .pointerInput(singleTapCode, doubleTapCode, longPressCode, doubleTapMs, afterDoubleTapCode, afterDoubleTapWindowMs, syncEnabled, editLayoutMode) {
                    if (editLayoutMode) return@pointerInput
                    detectTapGestures(
                        onLongPress = {
                            if (!syncEnabled) return@detectTapGestures
                            pendingTapJob?.cancel()
                            pendingTapJob = null
                            lastDoubleTapAtMs = 0L
                            fireShortcutCode(longPressCode, "⚡ 长按")
                        },
                        onTap = {
                            if (!syncEnabled) return@detectTapGestures
                            val now = System.currentTimeMillis()
                            if (pendingTapJob?.isActive == true) {
                                pendingTapJob?.cancel()
                                pendingTapJob = null
                                lastDoubleTapAtMs = now
                                fireShortcutCode(doubleTapCode, "⚡ 双击")
                            } else if (afterDoubleTapCode != "NONE" && lastDoubleTapAtMs > 0L && (now - lastDoubleTapAtMs) <= afterDoubleTapWindowMs.toLong()) {
                                // 双击后限时窗口（默认 1.0 秒）内单击 → 立即执行连击指令（默认回车）
                                lastDoubleTapAtMs = 0L
                                fireShortcutCode(afterDoubleTapCode, "⚡ 双击后连击")
                            } else if (doubleTapCode == "NONE") {
                                lastDoubleTapAtMs = 0L
                                fireShortcutCode(singleTapCode, "⚡ 单击")
                            } else {
                                lastDoubleTapAtMs = 0L
                                pendingTapJob = scope.launch {
                                    delay(doubleTapMs.toLong())
                                    pendingTapJob = null
                                    fireShortcutCode(singleTapCode, "⚡ 单击")
                                }
                            }
                        }
                    )
                }
                .pointerInput(scrollSpeed, naturalScroll, autoFocusOnScroll, syncEnabled, editLayoutMode) {
                    if (editLayoutMode) return@pointerInput
                    var accum = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            pendingTapJob?.cancel()
                            pendingTapJob = null
                            lastDoubleTapAtMs = 0L
                            isDragging = true
                            accum = 0f
                            if (syncEnabled && autoFocusOnScroll) {
                                RemoteControlServer.sendPadTouch(true)
                            }
                        },
                        onDragEnd = {
                            if (autoFocusOnScroll) RemoteControlServer.sendPadTouch(false)
                            isDragging = false
                            dragDirection = 0
                            dragHint = "上下滑动 · 单击/双击/长按触发指令"
                            accum = 0f
                        },
                        onDragCancel = {
                            if (autoFocusOnScroll) RemoteControlServer.sendPadTouch(false)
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
                                RemoteControlServer.sendScroll(sendDelta, autoFocusOnScroll)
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
            val density = LocalDensity.current
            val padWidthPx = with(density) { maxWidth.toPx() }
            val padHeightPx = with(density) { maxHeight.toPx() }

            // 右侧视觉滑槽与手势状态提示
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 18.dp)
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
                    text = if (editLayoutMode) "拖动任意按钮改位置 · 点按钮调大小" else dragHint,
                    fontSize = 11.sp,
                    fontWeight = if (isDragging || dragHint.startsWith("⚡") || editLayoutMode) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (editLayoutMode) p.amber else if (isDragging || dragHint.startsWith("⚡")) p.cyan else p.textSub
                )
                Text(
                    text = "单:${if (singleTapCode == "SMART_COPY_ENTER") { if (RemoteControlServer.pcHasSelectionState.value) "复制" else "回车" } else shortcutByCode(singleTapCode).shortLabel} · 双:${shortcutByCode(doubleTapCode).shortLabel} · 长:${shortcutByCode(longPressCode).shortLabel}",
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

            // 独立悬浮按钮（支持摸到即震、滑到下一个立刻震动、边缘重叠不出错、长按进设置或连发）
            val curButtonsState by rememberUpdatedState(buttons)
            val curVibeEnabled by rememberUpdatedState(vibrateEnabled)
            val curVibeLevel by rememberUpdatedState(vibrateLevel)
            val curBtnLpAction by rememberUpdatedState(btnLongPressAction)
            val curBtnLpMs by rememberUpdatedState(btnLongPressMs)

            buttons.forEach { btn ->
                val opt = shortcutByCode(btn.code)
                val accent = accentForShortcut(btn.code, p)
                val isHovered = (!editLayoutMode && activeHoverButtonId == btn.id)
                val btnWPx = with(density) { btn.widthDp.dp.toPx() }
                val btnHPx = with(density) { btn.heightDp.dp.toPx() }
                val availW = (padWidthPx - btnWPx).coerceAtLeast(1f)
                val availH = (padHeightPx - btnHPx).coerceAtLeast(1f)

                var dragOffsetX by remember(btn.id, btn.xPct, btn.widthDp, padWidthPx) {
                    mutableFloatStateOf(btn.xPct.coerceIn(0f, 1f) * availW)
                }
                var dragOffsetY by remember(btn.id, btn.yPct, btn.heightDp, padHeightPx) {
                    mutableFloatStateOf(btn.yPct.coerceIn(0f, 1f) * availH)
                }

                val baseMod = Modifier
                    .offset { IntOffset(dragOffsetX.roundToInt(), dragOffsetY.roundToInt()) }
                    .width(btn.widthDp.dp)
                    .height(btn.heightDp.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            editLayoutMode -> p.card.copy(alpha = 0.96f)
                            isHovered -> accent.copy(alpha = 0.28f)
                            else -> p.bg.copy(alpha = 0.86f)
                        }
                    )
                    .border(
                        width = if (editLayoutMode || isHovered) 2.dp else 1.dp,
                        color = when {
                            editLayoutMode -> p.amber
                            isHovered -> Color.White
                            else -> accent.copy(alpha = 0.65f)
                        },
                        shape = RoundedCornerShape(10.dp)
                    )

                val finalMod = if (editLayoutMode) {
                    baseMod
                        .pointerInput(btn.id, availW, availH, buttons) {
                            detectDragGestures(
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragOffsetX = (dragOffsetX + dragAmount.x).coerceIn(0f, availW)
                                    dragOffsetY = (dragOffsetY + dragAmount.y).coerceIn(0f, availH)
                                },
                                onDragEnd = {
                                    val newX = (dragOffsetX / availW).coerceIn(0f, 1f)
                                    val newY = (dragOffsetY / availH).coerceIn(0f, 1f)
                                    val next = buttons.map {
                                        if (it.id == btn.id) it.copy(xPct = newX, yPct = newY) else it
                                    }
                                    persistButtons(next)
                                }
                            )
                        }
                        .clickable { editingButtonId = btn.id }
                } else {
                    baseMod
                }

                Box(
                    modifier = finalMod,
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = opt.shortLabel,
                        fontSize = if (btn.widthDp < 46 || btn.heightDp < 32) 11.sp else 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isHovered) Color.White else accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 统一滑动触感路由层（非排版模式下启用：
            // 1. 摸到即震、滑到下一个即震、边缘微叠按最近中心裁决不串台
            // 2. 上下滑动（含滑出上下边界/按钮间距）始终保持锁定，松手直接执行
            // 3. 往右滑到右侧滑动板区域立刻取消选中，松手不执行；滑回左边可重新选中）
            if (!editLayoutMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(padWidthPx, padHeightPx, density.density) {
                            val cancelSwipeRightMarginPx = 26f * density.density
                            awaitEachGesture {
                                val firstDown = awaitFirstDown(requireUnconsumed = false)
                                val hit0 = findNearestHitButton(
                                    firstDown.position, curButtonsState, padWidthPx, padHeightPx, density.density
                                )
                                // 未落在任何按钮上：不消费事件，完全放行给下方滑板滚动/单击/双击/长按
                                if (hit0 == null) return@awaitEachGesture

                                firstDown.consume()
                                var currentBtn: PadButtonItem? = hit0
                                var lastValidBtn: PadButtonItem = hit0
                                var cancelledBySwipeRight = false
                                var longPressFired = false
                                var lpJob: Job? = null

                                fun armLongPress(btn: PadButtonItem) {
                                    lpJob?.cancel()
                                    val act = curBtnLpAction
                                    if (act == "NONE") return
                                    lpJob = scope.launch {
                                        delay(curBtnLpMs.toLong())
                                        longPressFired = true
                                        triggerPadVibration(context, curVibeEnabled, curVibeLevel, strongBoost = true)
                                        if (act == "SETTINGS") {
                                            activeHoverButtonId = null
                                            editingButtonId = btn.id
                                        } else if (act == "REPEAT") {
                                            while (true) {
                                                fireShortcutCode(btn.code, "⚡ 连发", skipVibe = true)
                                                delay(115L)
                                            }
                                        }
                                    }
                                }

                                activeHoverButtonId = hit0.id
                                dragHint = "松手执行：${shortcutByCode(hit0.code).shortLabel}（右滑取消）"
                                triggerPadVibration(context, curVibeEnabled, curVibeLevel)
                                armLongPress(hit0)

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val active = event.changes.filter { it.pressed }
                                    if (active.isEmpty()) break
                                    val p0 = active[0]
                                    p0.consume()
                                    if (longPressFired && curBtnLpAction == "SETTINGS") continue

                                    val directHit = findNearestHitButton(
                                        p0.position, curButtonsState, padWidthPx, padHeightPx, density.density, currentBtn?.id
                                    )
                                    val nextBtn: PadButtonItem?
                                    if (directHit != null) {
                                        cancelledBySwipeRight = false
                                        lastValidBtn = directHit
                                        nextBtn = directHit
                                    } else {
                                        val rightEdge = buttonRightPx(lastValidBtn, padWidthPx, density.density)
                                        if (p0.position.x > rightEdge + cancelSwipeRightMarginPx) {
                                            // 往右滑到右侧滑动板区域 -> 取消执行
                                            cancelledBySwipeRight = true
                                            nextBtn = null
                                        } else {
                                            // 上下滑动（即使滑过按钮间隙或超出顶部/底部，甚至略微贴左边缘）-> 继续锁定并执行
                                            cancelledBySwipeRight = false
                                            val colHit = findVerticalColumnButton(
                                                p0.position, lastValidBtn, curButtonsState, padWidthPx, padHeightPx, density.density, currentBtn?.id
                                            )
                                            if (colHit != null) {
                                                lastValidBtn = colHit
                                                nextBtn = colHit
                                            } else {
                                                nextBtn = lastValidBtn
                                            }
                                        }
                                    }

                                    if (nextBtn?.id != currentBtn?.id) {
                                        lpJob?.cancel()
                                        lpJob = null
                                        longPressFired = false
                                        currentBtn = nextBtn
                                        activeHoverButtonId = nextBtn?.id
                                        if (nextBtn != null) {
                                            dragHint = "松手执行：${shortcutByCode(nextBtn.code).shortLabel}（右滑取消）"
                                            triggerPadVibration(context, curVibeEnabled, curVibeLevel)
                                            armLongPress(nextBtn)
                                        } else if (cancelledBySwipeRight) {
                                            dragHint = "✕ 已右滑取消（松手不执行）"
                                        }
                                    }
                                }

                                lpJob?.cancel()
                                activeHoverButtonId = null
                                val finalBtn = currentBtn
                                if (!longPressFired && finalBtn != null) {
                                    fireShortcutCode(finalBtn.code, "⚡ 按钮", skipVibe = true)
                                } else if (cancelledBySwipeRight) {
                                    dragHint = "✕ 已取消"
                                    scope.launch {
                                        delay(700L)
                                        if (!isDragging && activeHoverButtonId == null) {
                                            dragHint = "上下滑动 · 单击/双击/长按触发指令"
                                        }
                                    }
                                } else {
                                    dragHint = "上下滑动 · 单击/双击/长按触发指令"
                                }
                            }
                        }
                )
            }
        }

        if (voiceMode) {
            VoiceDockPanel(
                p = p,
                isConnected = isConnected,
                vibrateEnabled = vibrateEnabled,
                vibrateLevel = vibrateLevel,
                heightPct = voiceHeightPct,
                onChangeHeightPct = { next ->
                    val clamped = next.coerceIn(0.28f, 0.72f)
                    voiceHeightPct = clamped
                    prefs.edit().putFloat("pad_voice_height_pct", clamped).apply()
                },
                onOpenImeFallback = {
                    imeOpen = true
                    try {
                        focusRequester.requestFocus()
                    } catch (_: Throwable) {
                    }
                    keyboardController?.show()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(voiceHeightPct.coerceIn(0.28f, 0.72f))
            )
        }
    }

    // ⚙ 触控板与独立按钮设置总弹窗
    if (showPadSettings) {
        AlertDialog(
            onDismissRequest = { showPadSettings = false },
            containerColor = p.card,
            titleContentColor = p.textMain,
            textContentColor = p.textSub,
            title = {
                Text("触控手势与按钮设置", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 📳 摇一摇切换模式开关（滑板 ↔ 向日葵控屏）
                    val hubPrefs = remember { context.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
                    var shakeSwitchOn by remember(showPadSettings) { mutableStateOf(hubPrefs.getBoolean("shake_switch_enabled", true)) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.cyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("📳 摇一摇切换模式（滑板 ↔ 控屏）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                            Text("使劲摇晃手机即可秒切，无需点切换按钮", fontSize = 10.sp, color = p.textSub)
                        }
                        Switch(
                            checked = shakeSwitchOn,
                            onCheckedChange = { on ->
                                shakeSwitchOn = on
                                hubPrefs.edit().putBoolean("shake_switch_enabled", on).apply()
                            }
                        )
                    }

                    // ☁ 多手机在线云端同步（改即传 + 每5秒自动检测，新手机默认只拉取绝不覆盖）
                    var autoSyncOn by remember(showPadSettings) { mutableStateOf(CloudSyncManager.isAutoSyncEnabled(context)) }
                    var ghTokenInput by remember(showPadSettings) { mutableStateOf(CloudSyncManager.getGithubToken(context)) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.green.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("☁ 在线云端同步（每 5 秒自动检测）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.green)
                                Text(CloudSyncManager.syncStatusText.value, fontSize = 10.sp, color = p.textSub, maxLines = 2)
                            }
                            Switch(
                                checked = autoSyncOn,
                                onCheckedChange = { on ->
                                    autoSyncOn = on
                                    CloudSyncManager.setAutoSyncEnabled(context, on)
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = p.green, checkedTrackColor = p.green.copy(alpha = 0.35f))
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.green.copy(alpha = 0.2f))
                                    .border(1.dp, p.green, RoundedCornerShape(8.dp))
                                    .clickable { CloudSyncManager.uploadNow(context, force = true, showToast = true) }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("⬆ 上传本机配置", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.green)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.cyan.copy(alpha = 0.18f))
                                    .border(1.dp, p.cyan, RoundedCornerShape(8.dp))
                                    .clickable { CloudSyncManager.pullNow(context, showToast = true) }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("⬇ 拉取云端配置", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                            }
                        }
                        OutlinedTextField(
                            value = ghTokenInput,
                            onValueChange = {
                                ghTokenInput = it
                                CloudSyncManager.setGithubToken(context, it)
                            },
                            label = { Text("GitHub Token（可选：填后支持跨网公网上传，连电脑免填）", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // 独立悬浮按钮管理
                    Text("独立悬浮按钮（滑选松手触发 · 点下方按钮微调位置/大小）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.cyan.copy(alpha = 0.16f))
                                .border(1.dp, p.cyan, RoundedCornerShape(8.dp))
                                .clickable { pickerMode = "ADD_BTN" }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("＋ 添加按钮", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.amber.copy(alpha = 0.16f))
                                .border(1.dp, p.amber, RoundedCornerShape(8.dp))
                                .clickable {
                                    showPadSettings = false
                                    editLayoutMode = true
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("✥ 拖动排版", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.amber)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.cardInner)
                                .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                .clickable { persistButtons(defaultPadButtons()) }
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("重置", fontSize = 12.sp, color = p.textSub)
                        }
                    }

                    if (buttons.isEmpty()) {
                        Text("当前无独立按钮，点上方「＋ 添加按钮」即可添加", fontSize = 11.sp, color = p.textSub)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            buttons.forEach { btn ->
                                val opt = shortcutByCode(btn.code)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.cardInner)
                                        .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(opt.shortLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                                        Text(
                                            "位置 ${(btn.xPct * 100).roundToInt()}%,${(btn.yPct * 100).roundToInt()}% · 尺寸 ${btn.widthDp}×${btn.heightDp}",
                                            fontSize = 10.sp,
                                            color = p.textSub
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(p.cyan.copy(alpha = 0.14f))
                                                .clickable { editingButtonId = btn.id }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text("微调", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xFFEF4444).copy(alpha = 0.15f))
                                                .clickable {
                                                    persistButtons(buttons.filterNot { it.id == btn.id })
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text("删", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF87171))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text("滑板空白处手势", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan, modifier = Modifier.padding(top = 4.dp))

                    // 单击指令选择
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.border, RoundedCornerShape(10.dp))
                            .clickable { pickerMode = "SINGLE" }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("滑板单击指令", fontSize = 13.sp, color = p.textMain)
                        Text("${shortcutByCode(singleTapCode).shortLabel} ▸", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    }

                    // 双击指令选择
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.border, RoundedCornerShape(10.dp))
                            .clickable { pickerMode = "DOUBLE" }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("滑板双击指令", fontSize = 13.sp, color = p.textMain)
                        Text("${shortcutByCode(doubleTapCode).shortLabel} ▸", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.green)
                    }

                    // 长按指令选择
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.border, RoundedCornerShape(10.dp))
                            .clickable { pickerMode = "LONG" }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("滑板长按指令", fontSize = 13.sp, color = p.textMain)
                        Text("${shortcutByCode(longPressCode).shortLabel} ▸", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.purple)
                    }

                    // 双击判定间隔调节（150ms ~ 500ms）
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("双击判定速度", fontSize = 13.sp, color = p.textMain)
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
                    }

                    // 双击后限时单击连击指令（例如双击粘贴后 1 秒内单击直接回车）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.amber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                            .clickable { pickerMode = "AFTER_DOUBLE" }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("双击后限时单击指令", fontSize = 13.sp, color = p.textMain)
                            Text(
                                "双击后 ${String.format(Locale.US, "%.1f", afterDoubleTapWindowMs / 1000f)} 秒内单击立即触发",
                                fontSize = 10.sp,
                                color = p.textSub
                            )
                        }
                        Text("${shortcutByCode(afterDoubleTapCode).shortLabel} ▸", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.amber)
                    }

                    // 双击后限时窗口秒数调节（0.3 秒 ~ 3.0 秒）
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("双击后连击时间窗口", fontSize = 13.sp, color = p.textMain)
                            Text("${String.format(Locale.US, "%.1f", afterDoubleTapWindowMs / 1000f)} 秒", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.amber)
                        }
                        Slider(
                            value = afterDoubleTapWindowMs.toFloat(),
                            onValueChange = { v ->
                                afterDoubleTapWindowMs = ((v / 100f).roundToInt() * 100).coerceIn(300, 3000)
                                prefs.edit().putInt("pad_after_double_tap_ms", afterDoubleTapWindowMs).apply()
                            },
                            valueRange = 300f..3000f,
                            colors = SliderDefaults.colors(thumbColor = p.amber, activeTrackColor = p.amber)
                        )
                    }

                    // 在设置里直接点选任意按钮进行位置/宽高/功能微调（不再依赖误触长按）
                    if (buttons.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("点按钮微调位置 / 宽度 / 高度 / 功能", fontSize = 12.sp, color = p.textSub)
                            buttons.chunked(3).forEach { rowBtns ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowBtns.forEach { b ->
                                        val bOpt = shortcutByCode(b.code)
                                        val bAcc = accentForShortcut(b.code, p)
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(p.cardInner)
                                                .border(1.dp, bAcc.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                                .clickable {
                                                    showPadSettings = false
                                                    editingButtonId = b.id
                                                }
                                                .padding(vertical = 7.dp, horizontal = 4.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "${bOpt.shortLabel} ✎",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = bAcc,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    repeat(3 - rowBtns.size) {
                                        Box(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    // 震动反馈与震感强度设置
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("触摸/滑过按钮震动", fontSize = 13.sp, color = p.textMain)
                        Switch(
                            checked = vibrateEnabled,
                            onCheckedChange = { on ->
                                vibrateEnabled = on
                                prefs.edit().putBoolean("pad_vibrate_enabled", on).apply()
                                if (on) triggerPadVibration(context, true, vibrateLevel)
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }

                    if (vibrateEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("震感强度（点击立即试震）", fontSize = 12.sp, color = p.textSub)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(0 to "轻柔", 1 to "清脆", 2 to "扎实", 3 to "强震").forEach { (lvl, lbl) ->
                                    val sel = vibrateLevel == lvl
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (sel) p.cyan.copy(alpha = 0.22f) else p.cardInner)
                                            .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(8.dp))
                                            .clickable {
                                                vibrateLevel = lvl
                                                prefs.edit().putInt("pad_vibrate_level", lvl).apply()
                                                triggerPadVibration(context, true, lvl)
                                            }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain)
                                    }
                                }
                            }
                        }
                    }

                    // 悬浮按钮长按设置
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("按钮长按设置", fontSize = 12.sp, color = p.textSub)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("NONE" to "关闭(松手选)", "SETTINGS" to "长按进设置", "REPEAT" to "长按连发").forEach { (act, lbl) ->
                                val sel = btnLongPressAction == act
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (sel) p.green.copy(alpha = 0.2f) else p.cardInner)
                                        .border(1.dp, if (sel) p.green else p.border, RoundedCornerShape(8.dp))
                                        .clickable {
                                            btnLongPressAction = act
                                            prefs.edit().putString("pad_btn_lp_action_v2", act).apply()
                                        }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.green else p.textMain, maxLines = 1)
                                }
                            }
                        }
                        if (btnLongPressAction != "NONE") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("按钮长按判定时间", fontSize = 12.sp, color = p.textMain)
                                Text("${btnLongPressMs} ms", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.green)
                            }
                            Slider(
                                value = btnLongPressMs.toFloat(),
                                onValueChange = { v ->
                                    val snapped = ((v / 20f).roundToInt() * 20).coerceIn(300, 800)
                                    btnLongPressMs = snapped
                                    prefs.edit().putInt("pad_btn_lp_ms", snapped).apply()
                                },
                                valueRange = 300f..800f,
                                colors = SliderDefaults.colors(thumbColor = p.green, activeTrackColor = p.green)
                            )
                        }
                    }

                    // 上下滚动速度调节
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("上下滑动速度", fontSize = 13.sp, color = p.textMain)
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text("滑后按住持续置顶光标下窗口", fontSize = 13.sp, color = p.textMain)
                            Text("先轻滑一下不松手，光标指到哪个窗口就自动浮到最前（不与长按冲突）", fontSize = 11.sp, color = p.textSub)
                        }
                        Switch(
                            checked = autoFocusOnScroll,
                            onCheckedChange = { on ->
                                autoFocusOnScroll = on
                                prefs.edit().putBoolean("pad_auto_focus_scroll", on).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("打字锁定电脑窗口", fontSize = 13.sp, color = p.textMain)
                        Switch(
                            checked = lockEnabled,
                            onCheckedChange = { RemoteControlServer.sendLockCmd("toggle") },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPadSettings = false }) {
                    Text("完成", color = p.cyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPadSettings = false
                    onCheckUpdate()
                }) {
                    Text("检查更新 (~5MB)", color = p.green, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // 单个独立按钮的精细微调弹窗（位置 X/Y、宽/高、换功能、删除）
    val targetBtn = buttons.firstOrNull { it.id == editingButtonId }
    if (targetBtn != null) {
        fun updateTarget(transform: (PadButtonItem) -> PadButtonItem) {
            persistButtons(buttons.map { if (it.id == targetBtn.id) transform(it) else it })
        }
        AlertDialog(
            onDismissRequest = { editingButtonId = null },
            containerColor = p.card,
            titleContentColor = p.textMain,
            textContentColor = p.textSub,
            title = {
                Text(
                    "微调按钮：${shortcutByCode(targetBtn.code).shortLabel}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textMain
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 更换快捷指令
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.border, RoundedCornerShape(9.dp))
                            .clickable { pickerMode = "BTN:${targetBtn.id}" }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("按钮功能", fontSize = 13.sp, color = p.textMain)
                        Text("${shortcutByCode(targetBtn.code).fullName} ▸", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    }

                    // 左右位置 X
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("左右位置 (X)：${(targetBtn.xPct * 100).roundToInt()}%", fontSize = 12.sp, color = p.textMain)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiniStepBtn("◀", p) { updateTarget { it.copy(xPct = (it.xPct - 0.02f).coerceIn(0f, 1f)) } }
                                MiniStepBtn("▶", p) { updateTarget { it.copy(xPct = (it.xPct + 0.02f).coerceIn(0f, 1f)) } }
                            }
                        }
                        Slider(
                            value = targetBtn.xPct,
                            onValueChange = { v -> updateTarget { it.copy(xPct = v.coerceIn(0f, 1f)) } },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(thumbColor = p.cyan, activeTrackColor = p.cyan)
                        )
                    }

                    // 上下位置 Y
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("上下位置 (Y)：${(targetBtn.yPct * 100).roundToInt()}%", fontSize = 12.sp, color = p.textMain)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiniStepBtn("▲", p) { updateTarget { it.copy(yPct = (it.yPct - 0.02f).coerceIn(0f, 1f)) } }
                                MiniStepBtn("▼", p) { updateTarget { it.copy(yPct = (it.yPct + 0.02f).coerceIn(0f, 1f)) } }
                            }
                        }
                        Slider(
                            value = targetBtn.yPct,
                            onValueChange = { v -> updateTarget { it.copy(yPct = v.coerceIn(0f, 1f)) } },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(thumbColor = p.cyan, activeTrackColor = p.cyan)
                        )
                    }

                    // 按钮宽度
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("按钮宽度：${targetBtn.widthDp} dp", fontSize = 12.sp, color = p.textMain)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiniStepBtn("－", p) { updateTarget { it.copy(widthDp = (it.widthDp - 4).coerceIn(36, 140)) } }
                                MiniStepBtn("＋", p) { updateTarget { it.copy(widthDp = (it.widthDp + 4).coerceIn(36, 140)) } }
                            }
                        }
                        Slider(
                            value = targetBtn.widthDp.toFloat(),
                            onValueChange = { v -> updateTarget { it.copy(widthDp = v.roundToInt().coerceIn(36, 140)) } },
                            valueRange = 36f..140f,
                            colors = SliderDefaults.colors(thumbColor = p.green, activeTrackColor = p.green)
                        )
                    }

                    // 按钮高度
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("按钮高度：${targetBtn.heightDp} dp", fontSize = 12.sp, color = p.textMain)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiniStepBtn("－", p) { updateTarget { it.copy(heightDp = (it.heightDp - 4).coerceIn(28, 96)) } }
                                MiniStepBtn("＋", p) { updateTarget { it.copy(heightDp = (it.heightDp + 4).coerceIn(28, 96)) } }
                            }
                        }
                        Slider(
                            value = targetBtn.heightDp.toFloat(),
                            onValueChange = { v -> updateTarget { it.copy(heightDp = v.roundToInt().coerceIn(28, 96)) } },
                            valueRange = 28f..96f,
                            colors = SliderDefaults.colors(thumbColor = p.green, activeTrackColor = p.green)
                        )
                    }

                    // 删除此按钮
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFEF4444).copy(alpha = 0.16f))
                            .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .clickable {
                                persistButtons(buttons.filterNot { it.id == targetBtn.id })
                                editingButtonId = null
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("删除此按钮", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF87171))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingButtonId = null }) {
                    Text("完成", color = p.cyan, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // 快捷键选择弹窗（添加按钮 / 替换按钮 / 滑板单击 / 双击 / 长按共用）
    val activePicker = pickerMode
    if (activePicker != null) {
        val currentCode = when {
            activePicker == "SINGLE" -> singleTapCode
            activePicker == "DOUBLE" -> doubleTapCode
            activePicker == "LONG" -> longPressCode
            activePicker == "AFTER_DOUBLE" -> afterDoubleTapCode
            activePicker.startsWith("BTN:") -> {
                val bid = activePicker.removePrefix("BTN:")
                buttons.firstOrNull { it.id == bid }?.code ?: "COPY"
            }
            else -> ""
        }
        val titleText = when {
            activePicker == "SINGLE" -> "选择「滑板单击」指令"
            activePicker == "DOUBLE" -> "选择「滑板双击」指令"
            activePicker == "LONG" -> "选择「滑板长按」指令"
            activePicker == "AFTER_DOUBLE" -> "选择「双击后限时单击」指令"
            activePicker == "ADD_BTN" -> "选择要添加的独立按钮"
            else -> "更换按钮功能"
        }
        AlertDialog(
            onDismissRequest = { pickerMode = null },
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
                        ALL_PC_SHORTCUTS
                            .filter { it.group == g && !(activePicker == "ADD_BTN" && it.code == "NONE") }
                            .forEach { opt ->
                                val selected = opt.code == currentCode
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) p.cyan.copy(alpha = 0.16f) else p.cardInner)
                                        .border(1.dp, if (selected) p.cyan else p.border, RoundedCornerShape(8.dp))
                                        .clickable {
                                            when {
                                                activePicker == "SINGLE" -> {
                                                    singleTapCode = opt.code
                                                    prefs.edit().putString("pad_single_tap", opt.code).apply()
                                                }
                                                activePicker == "DOUBLE" -> {
                                                    doubleTapCode = opt.code
                                                    prefs.edit().putString("pad_double_tap", opt.code).apply()
                                                }
                                                activePicker == "LONG" -> {
                                                    longPressCode = opt.code
                                                    prefs.edit().putString("pad_long_press", opt.code).apply()
                                                }
                                                activePicker == "AFTER_DOUBLE" -> {
                                                    afterDoubleTapCode = opt.code
                                                    prefs.edit().putString("pad_after_double_tap", opt.code).apply()
                                                }
                                                activePicker == "ADD_BTN" -> {
                                                    val newId = "b_${System.currentTimeMillis()}"
                                                    val newBtn = PadButtonItem(
                                                        id = newId,
                                                        code = opt.code,
                                                        xPct = 0.12f,
                                                        yPct = 0.72f,
                                                        widthDp = 58,
                                                        heightDp = 40
                                                    )
                                                    persistButtons(buttons + newBtn)
                                                    editingButtonId = newId
                                                }
                                                activePicker.startsWith("BTN:") -> {
                                                    val bid = activePicker.removePrefix("BTN:")
                                                    persistButtons(buttons.map {
                                                        if (it.id == bid) it.copy(code = opt.code) else it
                                                    })
                                                }
                                            }
                                            pickerMode = null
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
                TextButton(onClick = { pickerMode = null }) {
                    Text("取消", color = p.textSub)
                }
            }
        )
    }
}

@Composable
private fun MiniStepBtn(label: String, p: RemotePalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(p.cardInner)
            .border(1.dp, p.border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.textMain)
    }
}

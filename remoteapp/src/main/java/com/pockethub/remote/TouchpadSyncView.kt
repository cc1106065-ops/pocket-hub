package com.pockethub.remote

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.os.BatteryManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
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
    PcShortcutOption("SMART_COPY_ENTER", "复制", "纯复制 (Ctrl+C，不发回车)", "常用编辑"),
    PcShortcutOption("ENTER", "回车", "回车 (Enter)", "常用编辑"),
    PcShortcutOption("BACKSPACE", "删除", "退格删除 (Backspace)", "常用编辑"),
    PcShortcutOption("SELECT_ALL", "全选", "全选 (Ctrl+A)", "常用编辑"),
    PcShortcutOption("COPY", "复制", "复制 (Ctrl+C)", "常用编辑"),
    PcShortcutOption("PASTE", "粘贴", "粘贴 (Ctrl+V)", "常用编辑"),
    PcShortcutOption("CTRL_ENTER", "发送", "快捷发送 (Ctrl+Enter)", "常用编辑"),
    PcShortcutOption("CUT", "剪切", "剪切 (Ctrl+X)", "常用编辑"),
    PcShortcutOption("UNDO", "撤销", "撤销 (Ctrl+Z)", "常用编辑"),
    PcShortcutOption("REDO", "重做", "重做 (Ctrl+Y)", "常用编辑"),
    PcShortcutOption("DELETE", "Del", "向后删除 (Delete)", "常用编辑"),
    PcShortcutOption("ESC", "Esc", "取消 / 返回 (Esc)", "常用编辑"),
    PcShortcutOption("TAB", "Tab", "缩进 / 切换焦点 (Tab)", "常用编辑"),
    PcShortcutOption("SCREENSHOT_WINDOW", "截窗", "截取当前点击窗口并复制图片", "截图"),
    PcShortcutOption("SCREENSHOT_FULL", "全屏截", "截取整个屏幕并复制图片", "截图"),
    PcShortcutOption("SNIP_TOOL", "框选截", "系统框选截图 (Win+Shift+S)", "截图"),
    PcShortcutOption("ZOOM_IN", "放大", "页面放大 (Ctrl+加号)", "缩放与窗口"),
    PcShortcutOption("ZOOM_OUT", "缩小", "页面缩小 (Ctrl+减号)", "缩放与窗口"),
    PcShortcutOption("ZOOM_RESET", "100%", "恢复原大小 (Ctrl+0)", "缩放与窗口"),
    PcShortcutOption("ALT_TAB", "切窗", "切换窗口 (Alt+Tab)", "缩放与窗口"),
    PcShortcutOption("CTRL_TAB", "切页", "切换标签页 (Ctrl+Tab)", "缩放与窗口"),
    PcShortcutOption("CLOSE_TAB", "关页", "关闭标签页 (Ctrl+W)", "缩放与窗口"),
    PcShortcutOption("SAVE", "保存", "保存 (Ctrl+S)", "缩放与窗口"),
    PcShortcutOption("REFRESH", "刷新", "刷新页面 (F5)", "缩放与窗口"),
    PcShortcutOption("SHOW_DESKTOP", "桌面", "显示桌面 (Win+D)", "缩放与窗口")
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

@Suppress("DEPRECATION")
internal fun triggerPadVibration(context: Context, enabled: Boolean, level: Int, strongBoost: Boolean = false) {
    if (!enabled || level < 0) return
    runCatching {
        val vib: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vib == null || !vib.hasVibrator()) return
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
            vib.vibrate(ms)
        }
    }
}

@Suppress("DEPRECATION")
private fun triggerSlideTickVibration(context: Context, level: Int) {
    // 0=关闭, 1=极轻, 2=轻柔, 3=清脆, 4=扎实
    if (level <= 0) return
    runCatching {
        val vib: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vib == null || !vib.hasVibrator()) return
        val (ms, amp) = when (level.coerceIn(1, 4)) {
            1 -> 6L to 55
            2 -> 12L to 95
            3 -> 20L to 155
            else -> 32L to 220
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createOneShot(ms, amp))
        } else {
            vib.vibrate(ms)
        }
    }
}

private data class BatteryDisplayState(
    val pct: Int = 100,
    val charging: Boolean = false,
    val remainingText: String = "计算中..."
)

private fun formatDurationChinese(totalMinutes: Int): String {
    val clamped = totalMinutes.coerceIn(1, 99 * 60)
    val h = clamped / 60
    val m = clamped % 60
    return when {
        h <= 0 -> "${m}分钟"
        m == 0 -> "${h}小时"
        else -> "${h}小时${m}分钟"
    }
}

private fun estimateBatteryRemaining(context: Context, pct: Int, charging: Boolean): String {
    if (charging) {
        if (pct >= 100) return "已充满"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val remainMs = runCatching { bm?.computeChargeTimeRemaining() ?: -1L }.getOrDefault(-1L)
            if (remainMs > 60_000L && remainMs < 24L * 3600L * 1000L) {
                return "充电中 · 约${formatDurationChinese((remainMs / 60_000L).toInt())}"
            }
        }
        return "充电中"
    }
    if (pct <= 1) return "即将耗尽"
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    if (bm != null) {
        val chargeUah = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) }.getOrDefault(0)
        val curUa = abs(runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }.getOrDefault(0))
        // 部分手机返回 mA，部分返回 uA；合理电流范围 80mA ~ 3500mA
        val curUaNormalized = when {
            curUa in 80..3500 -> curUa * 1000
            curUa in 80_000..3_500_000 -> curUa
            else -> 0
        }
        if (chargeUah > 50_000 && curUaNormalized > 0) {
            val mins = ((chargeUah.toDouble() / curUaNormalized.toDouble()) * 60.0).roundToInt()
            if (mins in 5..(48 * 60)) {
                return formatDurationChinese(mins)
            }
        }
    }
    // 兜底：亮屏控电脑典型功耗约每小时 22%（约 4.5 小时满电亮屏续航）
    val estMins = (pct * 2.72f).roundToInt().coerceAtLeast(3)
    return formatDurationChinese(estMins)
}

@Composable
internal fun TouchpadSyncView(
    p: RemotePalette,
    lanIp: String,
    onSwitchToSunflower: () -> Unit,
    onSwitchToTabletMode: () -> Unit = {},
    onSwitchToMedia: () -> Unit = {},
    onCheckUpdate: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val prefs = remember { context.getSharedPreferences(PC_INPUT_PREFS, Context.MODE_PRIVATE) }
    val hubPrefs = remember { context.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var statusTick by remember { mutableIntStateOf(0) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var lastSyncedText by remember { mutableStateOf("") }
    var imeOpen by remember { mutableStateOf(false) }
    var lastInputAtMs by remember { mutableLongStateOf(0L) }
    var lastInteractionAtMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // 左侧 3 个大色块按钮（默认：绿=回车、红=删除、蓝=全选，长按色块或在设置里随时换功能）
    var leftBtn0Code by remember { mutableStateOf(prefs.getString("retro_left_btn_0", "ENTER") ?: "ENTER") }
    var leftBtn1Code by remember { mutableStateOf(prefs.getString("retro_left_btn_1", "BACKSPACE") ?: "BACKSPACE") }
    var leftBtn2Code by remember { mutableStateOf(prefs.getString("retro_left_btn_2", "SELECT_ALL") ?: "SELECT_ALL") }
    var activeLeftIdx by remember { mutableIntStateOf(-1) }
    var leftSwipeCancelled by remember { mutableStateOf(false) }

    // 左触摸板模式（关闭=经典三键，开启=左触摸板：单击/双击/上滑/下滑 4 个独立指令）
    var leftTouchpadMode by remember { mutableStateOf(prefs.getBoolean("retro_left_touchpad_mode", false)) }
    var leftPadSingleCode by remember { mutableStateOf(prefs.getString("retro_lpad_single", "ENTER") ?: "ENTER") }
    var leftPadDoubleCode by remember { mutableStateOf(prefs.getString("retro_lpad_double", "BACKSPACE") ?: "BACKSPACE") }
    var leftPadSwipeUpCode by remember { mutableStateOf(prefs.getString("retro_lpad_up", "SELECT_ALL") ?: "SELECT_ALL") }
    var leftPadSwipeDownCode by remember { mutableStateOf(prefs.getString("retro_lpad_down", "SELECT_ALL") ?: "SELECT_ALL") }
    var leftPadPendingSingleJob by remember { mutableStateOf<Job?>(null) }
    var leftPadLastTapUpMs by remember { mutableLongStateOf(0L) }

    // 顶部输入框点击锁定末尾 1 秒（永远从最后一个字开始输入）
    var lockCursorEnd1s by remember { mutableStateOf(prefs.getBoolean("retro_lock_cursor_end_1s", true)) }
    var cursorEndLockUntilMs by remember { mutableLongStateOf(0L) }

    // 触控板单击 / 双击 / 长按快捷键 & 双击判定时间
    var singleTapCode by remember {
        val raw = prefs.getString("pad_single_tap", "COPY") ?: "COPY"
        val migrated = if (raw == "SMART_COPY_ENTER") {
            prefs.edit().putString("pad_single_tap", "COPY").apply()
            "COPY"
        } else raw
        mutableStateOf(migrated)
    }
    var doubleTapCode by remember {
        mutableStateOf(prefs.getString("pad_double_tap", "PASTE") ?: "PASTE")
    }
    var longPressCode by remember {
        mutableStateOf(prefs.getString("pad_long_press_v2", "SCREENSHOT_WINDOW") ?: "SCREENSHOT_WINDOW")
    }
    var doubleTapMs by remember { mutableIntStateOf(prefs.getInt("pad_double_tap_ms", 260).coerceIn(150, 500)) }
    var afterDoubleTapCode by remember { mutableStateOf(prefs.getString("pad_after_double_tap", "ENTER") ?: "ENTER") }
    var afterDoubleTapWindowMs by remember { mutableIntStateOf(prefs.getInt("pad_after_double_tap_ms", 1000).coerceIn(300, 3000)) }
    var lastDoubleTapAtMs by remember { mutableLongStateOf(0L) }

    // 屏幕方向 / 亮度 / 省电降亮 / 摇一摇 / 自动弹输入法 / 滚轮或光标模式
    var reverseOrientation by remember { mutableStateOf(prefs.getBoolean("retro_reverse_orient", false)) }
    var manualBrightnessPct by remember { mutableIntStateOf(prefs.getInt("retro_manual_bright_pct", 0).coerceIn(0, 100)) } // 0=跟随系统, 10~100=固定亮度
    var powerSaveDimEnabled by remember { mutableStateOf(prefs.getBoolean("retro_power_save_dim", false)) }
    var isIdleDimmed by remember { mutableStateOf(false) }
    var autoPopIme by remember { mutableStateOf(prefs.getBoolean("retro_auto_pop_ime", true)) }
    var cursorMode by remember { mutableStateOf(prefs.getBoolean("retro_cursor_mode", false)) }

    // 字体大小（可自由调节：电量字号 / 提示字号 / 左侧三键字号）
    var batteryTextSp by remember { mutableIntStateOf(prefs.getInt("retro_battery_sp", 22).coerceIn(14, 36)) }
    var hintTextSp by remember { mutableIntStateOf(prefs.getInt("retro_hint_sp", 13).coerceIn(10, 22)) }
    var leftBtnTextSp by remember { mutableIntStateOf(prefs.getInt("retro_left_btn_sp", 20).coerceIn(14, 28)) }

    // 实时生效的触控与同步参数
    var syncEnabled by remember { mutableStateOf(prefs.getBoolean("sync_enabled", true)) }
    var scrollSpeed by remember { mutableFloatStateOf(prefs.getFloat("scroll_speed", 1.6f).coerceIn(0.4f, 5.0f)) }
    var cursorSpeed by remember { mutableFloatStateOf(prefs.getFloat("retro_cursor_speed", 1.8f).coerceIn(0.6f, 4.0f)) }
    var naturalScroll by remember { mutableStateOf(prefs.getBoolean("natural_scroll", true)) }
    var autoClearIdle by remember { mutableStateOf(prefs.getBoolean("auto_clear_idle", true)) }
    var autoFocusOnScroll by remember { mutableStateOf(prefs.getBoolean("pad_auto_focus_scroll", true)) }

    // 双通道独立震感：确认/触发震感 + 左侧滑动切换震感
    var vibrateEnabled by remember { mutableStateOf(prefs.getBoolean("pad_vibrate_enabled", true)) }
    var vibrateLevel by remember { mutableIntStateOf(prefs.getInt("pad_vibrate_level", 1).coerceIn(0, 3)) }
    var slideVibeLevel by remember { mutableIntStateOf(prefs.getInt("retro_slide_vibe_level", 2).coerceIn(0, 4)) }

    // 菜单与弹窗状态
    var showQuickMenu by remember { mutableStateOf(false) }
    var showPadSettings by remember { mutableStateOf(false) }
    // pickerMode: null, "SINGLE", "DOUBLE", "LONG", "AFTER_DOUBLE", "LEFT0", "LEFT1", "LEFT2"
    var pickerMode by remember { mutableStateOf<String?>(null) }

    // 居中操作反馈大勾弹窗
    var actionFeedbackText by remember { mutableStateOf<String?>(null) }
    var actionFeedbackJob by remember { mutableStateOf<Job?>(null) }

    var pendingTapJob by remember { mutableStateOf<Job?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var scrollDir by remember { mutableIntStateOf(0) } // 1=上滑↑, -1=下滑↓, 0=不滑不动
    var lastScrollMoveAtMs by remember { mutableLongStateOf(0L) }
    var lastScrollVibeAtMs by remember { mutableLongStateOf(0L) }
    var scrollVibeLevel by remember { mutableIntStateOf(prefs.getInt("scroll_vibe_level_10", 2).coerceIn(0, 10)) }

    fun scrollVibeLabel(lv: Int): String = when (lv) {
        0 -> "关闭"
        in 1..5 -> "微震 $lv 档"
        in 6..10 -> "强震 ${lv - 5} 档"
        else -> "微震 2 档"
    }

    fun triggerScrollVibe(lv: Int, forcePreview: Boolean = false) {
        if (lv <= 0) return
        val now = System.currentTimeMillis()
        if (!forcePreview && now - lastScrollVibeAtMs < 42L) return
        lastScrollVibeAtMs = now
        val ms = when (lv) {
            1 -> 5L; 2 -> 7L; 3 -> 9L; 4 -> 11L; 5 -> 13L
            6 -> 16L; 7 -> 20L; 8 -> 25L; 9 -> 32L; else -> 40L
        }
        val amp = when (lv) {
            1 -> 22; 2 -> 40; 3 -> 62; 4 -> 86; 5 -> 115
            6 -> 145; 7 -> 175; 8 -> 205; 9 -> 232; else -> 255
        }
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vib != null && vib.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createOneShot(ms, amp))
                } else {
                    @Suppress("DEPRECATION")
                    vib.vibrate(ms)
                }
            }
        }
    }

    // 手指停住 180ms 不再滑动时自动隐藏方向箭头（不滑就不动）
    LaunchedEffect(scrollDir, lastScrollMoveAtMs) {
        if (scrollDir != 0) {
            val snap = lastScrollMoveAtMs
            delay(180L)
            if (lastScrollMoveAtMs == snap) {
                scrollDir = 0
            }
        }
    }

    // 实时电池电量与预估续航
    var batteryState by remember { mutableStateOf(BatteryDisplayState()) }

    fun markUserActive() {
        lastInteractionAtMs = System.currentTimeMillis()
        if (isIdleDimmed) isIdleDimmed = false
    }

    fun applyWindowBrightness(pct: Int, dimmed: Boolean) {
        val win = activity?.window ?: return
        val lp = win.attributes
        lp.screenBrightness = when {
            dimmed -> 0.06f
            pct <= 0 -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            else -> (pct / 100f).coerceIn(0.08f, 1.0f)
        }
        win.attributes = lp
    }

    // 应用屏幕方向（正方向 / 180°倒置，连同系统输入法一起旋转）
    LaunchedEffect(reverseOrientation) {
        activity?.requestedOrientation = if (reverseOrientation) {
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    // 应用亮度（关闭省电模式时绝不自动降亮）
    LaunchedEffect(manualBrightnessPct, powerSaveDimEnabled, isIdleDimmed) {
        applyWindowBrightness(manualBrightnessPct, powerSaveDimEnabled && isIdleDimmed)
    }

    // 省电模式闲置 30 秒降亮（关闭时立即恢复且永不降亮）
    LaunchedEffect(powerSaveDimEnabled, lastInteractionAtMs) {
        if (!powerSaveDimEnabled) {
            isIdleDimmed = false
            return@LaunchedEffect
        }
        delay(30_000L)
        if (powerSaveDimEnabled && System.currentTimeMillis() - lastInteractionAtMs >= 29_500L) {
            isIdleDimmed = true
        }
    }

    // 自动弹出系统输入法
    LaunchedEffect(autoPopIme) {
        if (autoPopIme) {
            delay(280L)
            imeOpen = true
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    // 右上角菜单 8 秒无操作自动收起
    LaunchedEffect(showQuickMenu) {
        if (showQuickMenu) {
            delay(8_000L)
            showQuickMenu = false
        }
    }

    // 实时延迟直接由 RemoteControlServer.lastRttMsState 驱动，避免每秒触发整屏 Compose 重组

    // 监听连接状态 + 实时电池广播
    DisposableEffect(Unit) {
        RemoteControlServer.initContext(context)
        RemoteControlServer.start()
        val listener: () -> Unit = { statusTick += 1 }
        RemoteControlServer.addStatusListener(listener)

        val batReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent == null) return
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                if (level >= 0) {
                    val pct = ((level * 100f) / scale.toFloat()).roundToInt().coerceIn(0, 100)
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                    val snap = LiveBatteryPower.sample(context)
                    batteryState = BatteryDisplayState(
                        pct = snap.pct,
                        charging = snap.charging || snap.full,
                        remainingText = snap.shortEtaText
                    )
                }
            }
        }
        val sticky = runCatching {
            context.registerReceiver(batReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (sticky != null) {
            batReceiver.onReceive(context, sticky)
        }

        onDispose {
            pendingTapJob?.cancel()
            actionFeedbackJob?.cancel()
            RemoteControlServer.removeStatusListener(listener)
            runCatching { context.unregisterReceiver(batReceiver) }
        }
    }

    // 精确每 3 秒按实时硬件功耗刷新电量与预计剩余时间（后台 IO 采样 + 防异常断流 + 返回前台立刻刷新）
    val powerResumeTick = LiveBatteryPower.resumeTick.intValue
    LaunchedEffect(powerResumeTick) {
        while (true) {
            val startMs = android.os.SystemClock.elapsedRealtime()
            val snap = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    LiveBatteryPower.sample(context)
                }
            }.getOrNull()
            if (snap != null) {
                batteryState = BatteryDisplayState(
                    pct = snap.pct,
                    charging = snap.charging || snap.full,
                    remainingText = snap.shortEtaText
                )
            }
            val spent = android.os.SystemClock.elapsedRealtime() - startMs
            delay((3_000L - spent).coerceIn(300L, 3_000L))
        }
    }

    // 云端配置同步监听
    val cloudSyncTick = CloudSyncManager.syncVersionTick.intValue
    LaunchedEffect(cloudSyncTick) {
        if (cloudSyncTick <= 0) return@LaunchedEffect
        leftBtn0Code = prefs.getString("retro_left_btn_0", "ENTER") ?: "ENTER"
        leftBtn1Code = prefs.getString("retro_left_btn_1", "BACKSPACE") ?: "BACKSPACE"
        leftBtn2Code = prefs.getString("retro_left_btn_2", "SELECT_ALL") ?: "SELECT_ALL"
        singleTapCode = (prefs.getString("pad_single_tap", "COPY") ?: "COPY").let { if (it == "SMART_COPY_ENTER") "COPY" else it }
        doubleTapCode = prefs.getString("pad_double_tap", "PASTE") ?: "PASTE"
        longPressCode = prefs.getString("pad_long_press_v2", "SCREENSHOT_WINDOW") ?: "SCREENSHOT_WINDOW"
        doubleTapMs = prefs.getInt("pad_double_tap_ms", 260).coerceIn(150, 500)
        afterDoubleTapCode = prefs.getString("pad_after_double_tap", "ENTER") ?: "ENTER"
        afterDoubleTapWindowMs = prefs.getInt("pad_after_double_tap_ms", 1000).coerceIn(300, 3000)
        syncEnabled = prefs.getBoolean("sync_enabled", true)
        scrollSpeed = prefs.getFloat("scroll_speed", 1.6f).coerceIn(0.4f, 5.0f)
        naturalScroll = prefs.getBoolean("natural_scroll", true)
        autoClearIdle = prefs.getBoolean("auto_clear_idle", true)
        vibrateEnabled = prefs.getBoolean("pad_vibrate_enabled", true)
        vibrateLevel = prefs.getInt("pad_vibrate_level", 1).coerceIn(0, 3)
        slideVibeLevel = prefs.getInt("retro_slide_vibe_level", 2).coerceIn(0, 4)
        autoFocusOnScroll = prefs.getBoolean("pad_auto_focus_scroll", true)
    }

    // 绝不中途清空输入框（避免打断百度/系统语音连续听写）；仅在文本超长且静默 60 秒后保留最后 8 字防无限增长
    LaunchedEffect(lastInputAtMs) {
        if (lastInputAtMs == 0L) return@LaunchedEffect
        delay(60_000L)
        if (textValue.text.length > 400 && textValue.composition == null) {
            val tail = textValue.text.takeLast(8)
            lastSyncedText = tail
            textValue = TextFieldValue(tail, selection = TextRange(tail.length))
        }
    }

    val connectedClients = remember(statusTick) { RemoteControlServer.connectedClients() }
    val isConnected = connectedClients.isNotEmpty()
    val lockEnabled = remember(statusTick) { RemoteControlServer.pcLockEnabled }
    val statusDotColor = if (isConnected) Color(0xFF22C55E) else Color(0xFFEF4444)

    fun showActionBadge(text: String) {
        actionFeedbackJob?.cancel()
        actionFeedbackText = text
        actionFeedbackJob = scope.launch {
            delay(750L)
            actionFeedbackText = null
        }
    }

    fun fireShortcutCode(code: String, skipVibe: Boolean = false) {
        markUserActive()
        if (code == "NONE" || !syncEnabled) return
        val effectiveCode = if (code == "SMART_COPY_ENTER") "COPY" else code
        val opt = shortcutByCode(effectiveCode)
        if (!skipVibe) triggerPadVibration(context, vibrateEnabled, vibrateLevel)
        RemoteControlServer.sendKey(opt.code)
        val displayLbl = opt.shortLabel
        showActionBadge(if (isConnected) displayLbl else "未连电脑 · $displayLbl")
        if (opt.code == "SCREENSHOT_WINDOW" || opt.code == "SCREENSHOT_FULL") {
            Toast.makeText(context, "已发送：${opt.shortLabel}并复制", Toast.LENGTH_SHORT).show()
        }
    }

    fun toggleIme(forceShow: Boolean? = null) {
        markUserActive()
        val target = forceShow ?: !imeOpen
        imeOpen = target
        if (target) {
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
            runCatching {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                val view = activity?.currentFocus ?: activity?.window?.decorView
                if (imm != null && view != null) {
                    view.postDelayed({
                        runCatching { imm.showSoftInput(view, InputMethodManager.SHOW_FORCED) }
                    }, 80L)
                }
            }
        } else {
            keyboardController?.hide()
            focusManager.clearFocus()
            runCatching {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                val token = (activity?.currentFocus ?: activity?.window?.decorView)?.windowToken
                if (imm != null && token != null) {
                    imm.hideSoftInputFromWindow(token, 0)
                }
            }
        }
    }

    // 根容器：纯黑底 + imePadding()，所有空间全给上方的「左三色大卡片 + 右触控板」
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0D12))
            .imePadding()
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        val leftCodes = listOf(leftBtn0Code, leftBtn1Code, leftBtn2Code)
        val leftBaseColors = listOf(Color(0xFF288E56), Color(0xFFB92727), Color(0xFF2348BE))
        val leftActiveColors = listOf(Color(0xFF34C77B), Color(0xFFEF4444), Color(0xFF3B82F6))

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // ================= 左侧栏：左上角「⌨ 输入法」开关 + 下方三张纯色大卡片（绿回车 / 红删除 / 蓝全选）=================
            val curLeftCodes by rememberUpdatedState(leftCodes)
            val curVibeEnabled by rememberUpdatedState(vibrateEnabled)
            val curVibeLevel by rememberUpdatedState(vibrateLevel)
            val curSlideVibe by rememberUpdatedState(slideVibeLevel)

            Column(
                modifier = Modifier
                    .weight(0.29f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 左上角实体单行小文本框（点一下直接弹起系统/百度输入法，保留文字不清空，连续语音说话不中断）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (imeOpen) Color(0xFF12263A) else Color(0xFF161E2B))
                        .border(
                            width = if (imeOpen) 1.8.dp else 1.2.dp,
                            color = if (imeOpen) Color(0xFF38BDF8) else Color(0xFF475569),
                            shape = RoundedCornerShape(11.dp)
                        )
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    BasicTextField(
                        value = textValue,
                        onValueChange = { rawVal ->
                            markUserActive()
                            val nowMs = System.currentTimeMillis()
                            val newVal = if (lockCursorEnd1s && nowMs <= cursorEndLockUntilMs) {
                                rawVal.copy(selection = TextRange(rawVal.text.length))
                            } else {
                                rawVal
                            }
                            textValue = newVal
                            lastInputAtMs = nowMs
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
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(Color(0xFF38BDF8)),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                            .pointerInput(lockCursorEnd1s) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    if (lockCursorEnd1s) {
                                        cursorEndLockUntilMs = System.currentTimeMillis() + 1000L
                                        textValue = textValue.copy(selection = TextRange(textValue.text.length))
                                    }
                                }
                            }
                            .onFocusChanged { state ->
                                imeOpen = state.isFocused
                                if (state.isFocused && lockCursorEnd1s) {
                                    cursorEndLockUntilMs = System.currentTimeMillis() + 1000L
                                    textValue = textValue.copy(selection = TextRange(textValue.text.length))
                                }
                            },
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (textValue.text.isEmpty()) {
                                    Text(
                                        text = "点此输入",
                                        fontSize = 12.sp,
                                        color = Color(0xFF94A3B8),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                val density = LocalDensity.current
                val colWidthPx = with(density) { maxWidth.toPx() }
                val colHeightPx = with(density) { maxHeight.toPx() }
                val cancelRightMarginPx = with(density) { 26.dp.toPx() }
                val curLeftPadSingle by rememberUpdatedState(leftPadSingleCode)
                val curLeftPadDouble by rememberUpdatedState(leftPadDoubleCode)
                val curLeftPadUp by rememberUpdatedState(leftPadSwipeUpCode)
                val curLeftPadDown by rememberUpdatedState(leftPadSwipeDownCode)
                val curDoubleTapMs by rememberUpdatedState(doubleTapMs)

                if (leftTouchpadMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF0E1B2A))
                            .border(1.8.dp, Color(0xFF38BDF8), RoundedCornerShape(14.dp))
                            .pointerInput(colWidthPx, colHeightPx) {
                                val swipeThreshPx = with(density) { 36.dp.toPx() }
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    markUserActive()
                                    showQuickMenu = false
                                    val startY = down.position.y
                                    var lastY = startY
                                    var swiped = false

                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val pressed = ev.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) break
                                        val p0 = pressed[0]
                                        p0.consume()
                                        lastY = p0.position.y
                                        val dy = lastY - startY
                                        if (!swiped && kotlin.math.abs(dy) >= swipeThreshPx) {
                                            swiped = true
                                            leftPadPendingSingleJob?.cancel()
                                            leftPadPendingSingleJob = null
                                            leftPadLastTapUpMs = 0L
                                            if (dy < 0f) {
                                                fireShortcutCode(curLeftPadUp, skipVibe = false)
                                            } else {
                                                fireShortcutCode(curLeftPadDown, skipVibe = false)
                                            }
                                        }
                                    }

                                    if (!swiped) {
                                        val now = System.currentTimeMillis()
                                        if (now - leftPadLastTapUpMs <= curDoubleTapMs) {
                                            leftPadPendingSingleJob?.cancel()
                                            leftPadPendingSingleJob = null
                                            leftPadLastTapUpMs = 0L
                                            fireShortcutCode(curLeftPadDouble, skipVibe = false)
                                        } else {
                                            leftPadLastTapUpMs = now
                                            leftPadPendingSingleJob?.cancel()
                                            leftPadPendingSingleJob = scope.launch {
                                                kotlinx.coroutines.delay(curDoubleTapMs.toLong())
                                                leftPadLastTapUpMs = 0L
                                                fireShortcutCode(curLeftPadSingle, skipVibe = false)
                                            }
                                        }
                                    }
                                }
                            }
                            .padding(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "左触摸板",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF38BDF8)
                            )
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("单击: ${shortcutByCode(leftPadSingleCode).shortLabel}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF4ADE80))
                                Text("双击: ${shortcutByCode(leftPadDoubleCode).shortLabel}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFF87171))
                                Text("上滑: ${shortcutByCode(leftPadSwipeUpCode).shortLabel}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF60A5FA))
                                Text("下滑: ${shortcutByCode(leftPadSwipeDownCode).shortLabel}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFBBF24))
                            }
                            Text(
                                text = "菜单可改手势",
                                fontSize = 10.sp,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }
                } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (idx in 0..2) {
                        val isSel = (activeLeftIdx == idx && !leftSwipeCancelled)
                        val opt = shortcutByCode(leftCodes[idx])
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(13.dp))
                                .background(if (isSel) leftActiveColors[idx] else leftBaseColors[idx])
                                .border(
                                    width = if (isSel) 2.5.dp else 1.dp,
                                    color = if (isSel) Color.White else Color.White.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(13.dp)
                                )
                        ) {
                            // 第一张绿卡左上角：醒目红绿灯连线状态点（与复古界面一致）
                            if (idx == 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(statusDotColor.copy(alpha = 0.28f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(statusDotColor)
                                            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                                    )
                                }
                            }

                            Text(
                                text = opt.shortLabel,
                                fontSize = leftBtnTextSp.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 4.dp)
                            )

                            Text(
                                text = if (isSel) "松手确认" else "点击/滑选",
                                fontSize = 10.sp,
                                color = Color.White.copy(alpha = if (isSel) 0.95f else 0.65f),
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 5.dp)
                            )
                        }
                    }
                }

                // 左侧统一滑选/右滑取消/长按改功能手势层
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(colWidthPx, colHeightPx) {
                            fun idxForY(y: Float): Int {
                                if (colHeightPx <= 1f) return 0
                                return ((y / colHeightPx) * 3f).toInt().coerceIn(0, 2)
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                markUserActive()
                                showQuickMenu = false

                                var curIdx = idxForY(down.position.y)
                                var cancelled = false

                                activeLeftIdx = curIdx
                                leftSwipeCancelled = false
                                triggerSlideTickVibration(context, curSlideVibe)

                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val pressed = ev.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break
                                    val p0 = pressed[0]
                                    p0.consume()

                                    if (p0.position.x > colWidthPx + cancelRightMarginPx) {
                                        if (!cancelled) {
                                            cancelled = true
                                            leftSwipeCancelled = true
                                            activeLeftIdx = -1
                                            showActionBadge("✕ 已右滑取消")
                                        }
                                    } else {
                                        val nextIdx = idxForY(p0.position.y)
                                        if (cancelled || nextIdx != curIdx) {
                                            cancelled = false
                                            leftSwipeCancelled = false
                                            curIdx = nextIdx
                                            activeLeftIdx = nextIdx
                                            triggerSlideTickVibration(context, curSlideVibe)
                                        }
                                    }
                                }

                                activeLeftIdx = -1
                                leftSwipeCancelled = false
                                if (!cancelled && curIdx in 0..2) {
                                    fireShortcutCode(curLeftCodes[curIdx], skipVibe = false)
                                }
                            }
                        }
                )
                }
            }

            }

            // ================= 右侧大触控板（橙框深底 + 左上手势提示 + 右上≡菜单 + 电量续航）=================
            val padBorderColor = when {
                isDragging -> Color(0xFF38BDF8)
                else -> Color(0xFFE07A20)
            }

            val padGestureMod = if (cursorMode) {
                Modifier.pointerInput(cursorSpeed, syncEnabled) {
                    detectDragGestures(
                        onDragStart = {
                            markUserActive()
                            showQuickMenu = false
                            pendingTapJob?.cancel()
                            pendingTapJob = null
                            lastDoubleTapAtMs = 0L
                            isDragging = true
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            if (!syncEnabled) return@detectDragGestures
                            val dx = (dragAmount.x * cursorSpeed).roundToInt()
                            val dy = (dragAmount.y * cursorSpeed).roundToInt()
                            if (dx != 0 || dy != 0) {
                                RemoteControlServer.sendMouseMoveRel(dx, dy)
                            }
                        }
                    )
                }
            } else {
                Modifier.pointerInput(scrollSpeed, naturalScroll, autoFocusOnScroll, syncEnabled, scrollVibeLevel) {
                    var accum = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            markUserActive()
                            showQuickMenu = false
                            pendingTapJob?.cancel()
                            pendingTapJob = null
                            lastDoubleTapAtMs = 0L
                            isDragging = true
                            scrollDir = 0
                            accum = 0f
                            if (syncEnabled && autoFocusOnScroll) {
                                RemoteControlServer.sendPadTouch(true)
                            }
                        },
                        onDragEnd = {
                            if (autoFocusOnScroll) RemoteControlServer.sendPadTouch(false)
                            isDragging = false
                            scrollDir = 0
                            accum = 0f
                        },
                        onDragCancel = {
                            if (autoFocusOnScroll) RemoteControlServer.sendPadTouch(false)
                            isDragging = false
                            scrollDir = 0
                            accum = 0f
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            if (!syncEnabled) return@detectVerticalDragGestures
                            if (dragAmount < -1.2f) {
                                scrollDir = 1
                                lastScrollMoveAtMs = System.currentTimeMillis()
                            } else if (dragAmount > 1.2f) {
                                scrollDir = -1
                                lastScrollMoveAtMs = System.currentTimeMillis()
                            }
                            val sign = if (naturalScroll) 1f else -1f
                            accum += dragAmount * sign * scrollSpeed * 2.4f
                            val sendDelta = accum.roundToInt()
                            if (abs(sendDelta) >= 6) {
                                RemoteControlServer.sendScroll(sendDelta, autoFocusOnScroll)
                                triggerScrollVibe(scrollVibeLevel)
                                accum -= sendDelta
                            }
                        }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(0.71f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF171A1F))
                    .border(if (isDragging) 2.dp else 1.5.dp, padBorderColor, RoundedCornerShape(14.dp))
                    .pointerInput(singleTapCode, doubleTapCode, longPressCode, doubleTapMs, afterDoubleTapCode, afterDoubleTapWindowMs, syncEnabled) {
                        detectTapGestures(
                            onLongPress = {
                                markUserActive()
                                showQuickMenu = false
                                if (!syncEnabled) return@detectTapGestures
                                pendingTapJob?.cancel()
                                pendingTapJob = null
                                lastDoubleTapAtMs = 0L
                                fireShortcutCode(longPressCode)
                            },
                            onTap = {
                                markUserActive()
                                if (showQuickMenu) {
                                    showQuickMenu = false
                                    return@detectTapGestures
                                }
                                if (!syncEnabled) return@detectTapGestures
                                val now = System.currentTimeMillis()
                                if (pendingTapJob?.isActive == true) {
                                    pendingTapJob?.cancel()
                                    pendingTapJob = null
                                    lastDoubleTapAtMs = now
                                    fireShortcutCode(doubleTapCode)
                                } else if (afterDoubleTapCode != "NONE" && lastDoubleTapAtMs > 0L && (now - lastDoubleTapAtMs) <= afterDoubleTapWindowMs.toLong()) {
                                    lastDoubleTapAtMs = 0L
                                    fireShortcutCode(afterDoubleTapCode)
                                } else if (doubleTapCode == "NONE") {
                                    lastDoubleTapAtMs = 0L
                                    fireShortcutCode(singleTapCode)
                                } else {
                                    lastDoubleTapAtMs = 0L
                                    pendingTapJob = scope.launch {
                                        delay(doubleTapMs.toLong())
                                        pendingTapJob = null
                                        fireShortcutCode(singleTapCode)
                                    }
                                }
                            }
                        )
                    }
                    .then(padGestureMod)
                    .padding(10.dp)
            ) {
                // 左上角：单击 / 双击 / 长按提示（可调大小）
                val singleDisp = if (singleTapCode == "SMART_COPY_ENTER") {
                    "复制"
                } else {
                    shortcutByCode(singleTapCode).shortLabel
                }
                Column(
                    modifier = Modifier.align(Alignment.TopStart),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "单击: $singleDisp",
                        fontSize = hintTextSp.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFD1D5DB)
                    )
                    Text(
                        text = "双击: ${shortcutByCode(doubleTapCode).shortLabel}",
                        fontSize = hintTextSp.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFD1D5DB)
                    )
                    Text(
                        text = "长按: ${shortcutByCode(longPressCode).shortLabel}",
                        fontSize = hintTextSp.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFD1D5DB)
                    )
                    if (!isConnected) {
                        Text(
                            text = if (lanIp != "127.0.0.1") "等待连线 · $lanIp" else "请连同一Wi-Fi",
                            fontSize = (hintTextSp - 2).coerceAtLeast(10).sp,
                            color = Color(0xFFF87171),
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    } else if (cursorMode) {
                        Text(
                            text = "光标移动模式",
                            fontSize = (hintTextSp - 2).coerceAtLeast(10).sp,
                            color = Color(0xFF38BDF8),
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }

                // 右上角：真实延迟数字（每秒刷新：绿<40ms / 黄40~100ms / 红>100ms或断线）+ 圆形 ≡ 悬浮菜单 + 电量续航
                val rttDisplayMs = if (isConnected) {
                    val v = RemoteControlServer.lastRttMsState.longValue
                    if (RemoteControlServer.effectiveRttMs() > v) RemoteControlServer.effectiveRttMs() else v
                } else -1L
                val rttLabel = when {
                    !isConnected -> "断线"
                    rttDisplayMs <= 0L -> "...ms"
                    else -> "${rttDisplayMs}ms"
                }
                val rttColor = when {
                    !isConnected -> Color(0xFFEF4444)
                    rttDisplayMs <= 0L -> Color(0xFFFACC15)
                    rttDisplayMs < 40L -> Color(0xFF22C55E)
                    rttDisplayMs <= 100L -> Color(0xFFFACC15)
                    else -> Color(0xFFEF4444)
                }
                Column(
                    modifier = Modifier.align(Alignment.TopEnd),
                    horizontalAlignment = Alignment.End
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(rttColor.copy(alpha = 0.15f))
                                .border(1.dp, rttColor.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = rttLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = rttColor,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (showQuickMenu) Color(0xFF22C55E).copy(alpha = 0.25f) else Color(0xFF1A281E))
                                .border(1.5.dp, Color(0xFF4ADE80), CircleShape)
                                .clickable {
                                    markUserActive()
                                    showQuickMenu = !showQuickMenu
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (showQuickMenu) "✕" else "≡",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF4ADE80)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "${batteryState.pct}%",
                        fontSize = batteryTextSp.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (batteryState.charging) Color(0xFF4ADE80) else Color(0xFFF5B041),
                        textAlign = TextAlign.End
                    )
                    Text(
                        text = batteryState.remainingText,
                        fontSize = (batteryTextSp * 0.74f).roundToInt().coerceAtLeast(11).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (batteryState.charging) Color(0xFF86EFAC) else Color(0xFFF5B041),
                        textAlign = TextAlign.End
                    )
                }

                // 华为版同款上下滑动方向箭头（上滑↑ / 下滑↓ / 不滑就不动）
                if (!cursorMode && scrollDir != 0) {
                    val isUp = scrollDir > 0
                    val arrowAccent = if (isUp) Color(0xFF38BDF8) else Color(0xFFFBBF24)
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(72.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color(0xD80F172A))
                            .border(2.dp, arrowAccent, RoundedCornerShape(22.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isUp) "↑" else "↓",
                            fontSize = 36.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = arrowAccent
                        )
                    }
                }

                // 中央操作确认大勾气泡（触发任意手势或左键时瞬间弹出）
                val badge = actionFeedbackText
                if (badge != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xDD111827))
                            .border(1.5.dp, Color(0xFF4ADE80), RoundedCornerShape(16.dp))
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (badge.startsWith("✕")) "✕" else "✓",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (badge.startsWith("✕")) Color(0xFFF87171) else Color(0xFF4ADE80)
                        )
                        Text(
                            text = badge.removePrefix("✕ "),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                // 底部极淡提示（无语音框，空间全归触控板）
                Text(
                    text = if (cursorMode) "滑动移光标 · 摇一摇切控屏" else "上下滑滚轮 · 摇一摇切控屏",
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.28f),
                    modifier = Modifier.align(Alignment.BottomCenter)
                )

                // 右上角展开的悬浮快捷菜单
                if (showQuickMenu) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 42.dp)
                            .width(176.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xF5111827))
                            .border(1.2.dp, Color(0xFF38BDF8).copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QuickMenuBtn(if (imeOpen) "⌨ 收起键盘" else "⌨ 弹出键盘", Color(0xFF38BDF8)) {
                            showQuickMenu = false
                            toggleIme()
                        }
                        QuickMenuBtn("🖥 向日葵远控屏", Color(0xFF34D399)) {
                            showQuickMenu = false
                            onSwitchToSunflower()
                        }
                        QuickMenuBtn("🎬 电脑影音遥控 (快进/音量±1)", Color(0xFF38BDF8)) {
                            showQuickMenu = false
                            onSwitchToMedia()
                        }
                        QuickMenuBtn("📱 平板模式 (控小米平板)", Color(0xFFFB7185)) {
                            showQuickMenu = false
                            onSwitchToTabletMode()
                        }
                        QuickMenuBtn(if (cursorMode) "📜 切回滚轮模式" else "🖱 切到光标模式", Color(0xFFFBBF24)) {
                            cursorMode = !cursorMode
                            prefs.edit().putBoolean("retro_cursor_mode", cursorMode).apply()
                            showQuickMenu = false
                            showActionBadge(if (cursorMode) "光标模式" else "滚轮模式")
                        }
                        QuickMenuBtn("⚙ 全部设置", Color(0xFFF8FAFC)) {
                            showQuickMenu = false
                            showPadSettings = true
                        }
                        QuickMenuBtn("↻ 检查更新 (v${BuildConfig.VERSION_NAME})", Color(0xFFA78BFA)) {
                            showQuickMenu = false
                            onCheckUpdate()
                        }
                    }
                }
            }
        }
    }

    // ================= ⚙ 完整设置总弹窗（全面迁移复古版全部选项）=================
    if (showPadSettings) {
        var shakeSwitchOn by remember(showPadSettings) { mutableStateOf(hubPrefs.getBoolean("shake_switch_enabled", true)) }
        var shakeG by remember(showPadSettings) { mutableFloatStateOf(hubPrefs.getFloat("shake_switch_g", 2.10f)) }
        var autoSyncOn by remember(showPadSettings) { mutableStateOf(CloudSyncManager.isAutoSyncEnabled(context)) }
        var ghTokenInput by remember(showPadSettings) { mutableStateOf(CloudSyncManager.getGithubToken(context)) }

        AlertDialog(
            onDismissRequest = { showPadSettings = false },
            containerColor = p.card,
            titleContentColor = p.textMain,
            textContentColor = p.textSub,
            title = {
                Text("极速远控 · 全部设置", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 470.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. 屏幕方向（正方向 / 反方向 180°倒置，输入法一起倒置）
                    SettingSectionTitle("屏幕方向与摇一摇", p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(false to "正方向", true to "反方向 (180°倒置)").forEach { (rev, lbl) ->
                            val sel = reverseOrientation == rev
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.cyan.copy(alpha = 0.22f) else p.cardInner)
                                    .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        reverseOrientation = rev
                                        prefs.edit().putBoolean("retro_reverse_orient", rev).apply()
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain)
                            }
                        }
                    }

                    // 2. 摇一摇切换控屏开关 + 力度
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.cyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("📳 摇一摇切换控屏", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                            Text("晃动手机秒切「极速滑板 ↔ 向日葵控屏」", fontSize = 10.sp, color = p.textSub)
                        }
                        Switch(
                            checked = shakeSwitchOn,
                            onCheckedChange = { on ->
                                shakeSwitchOn = on
                                hubPrefs.edit().putBoolean("shake_switch_enabled", on).apply()
                            }
                        )
                    }
                    if (shakeSwitchOn) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(
                                1.45f to "1极轻",
                                1.75f to "2轻甩",
                                2.10f to "3适中",
                                2.45f to "4较重",
                                2.85f to "5大力"
                            ).forEach { (g, lbl) ->
                                val sel = abs(shakeG - g) < 0.14f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (sel) p.green.copy(alpha = 0.22f) else p.cardInner)
                                        .border(1.dp, if (sel) p.green else p.border, RoundedCornerShape(8.dp))
                                        .clickable {
                                            shakeG = g
                                            hubPrefs.edit().putFloat("shake_switch_g", g).apply()
                                            (activity as? MainActivity)?.reloadShakeConfig()
                                        }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(lbl, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = if (sel) p.green else p.textMain)
                                }
                            }
                        }
                    }

                    // 3. 屏幕亮度与省电模式（关闭省电绝不自动降亮）
                    SettingSectionTitle("屏幕亮度与省电模式", p.amber)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("手动屏幕亮度", fontSize = 12.sp, color = p.textMain)
                            Text(
                                if (manualBrightnessPct <= 0) "跟随系统" else "$manualBrightnessPct%",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.amber
                            )
                        }
                        Slider(
                            value = manualBrightnessPct.toFloat(),
                            onValueChange = { v ->
                                val pct = v.roundToInt().let { if (it < 8) 0 else it.coerceIn(10, 100) }
                                manualBrightnessPct = pct
                                prefs.edit().putInt("retro_manual_bright_pct", pct).apply()
                            },
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(thumbColor = p.amber, activeTrackColor = p.amber)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("省电模式 · 闲置自动降亮度", fontSize = 12.sp, color = p.textMain)
                            Text("关闭后永不自动降亮；开启后 30 秒无操作自动柔暗", fontSize = 10.sp, color = p.textSub)
                        }
                        Switch(
                            checked = powerSaveDimEnabled,
                            onCheckedChange = { on ->
                                powerSaveDimEnabled = on
                                if (!on) isIdleDimmed = false
                                prefs.edit().putBoolean("retro_power_save_dim", on).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.amber)
                        )
                    }

                    // 4. 界面文字大小调节（电量 / 手势提示 / 左侧三键）
                    SettingSectionTitle("界面文字大小（实时生效）", p.green)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("右侧电量/续航文字大小", fontSize = 12.sp, color = p.textMain)
                            Text("${batteryTextSp} sp", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.amber)
                        }
                        Slider(
                            value = batteryTextSp.toFloat(),
                            onValueChange = { v ->
                                batteryTextSp = v.roundToInt().coerceIn(14, 36)
                                prefs.edit().putInt("retro_battery_sp", batteryTextSp).apply()
                            },
                            valueRange = 14f..36f,
                            colors = SliderDefaults.colors(thumbColor = p.amber, activeTrackColor = p.amber)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("单击/双击/长按提示文字大小", fontSize = 12.sp, color = p.textMain)
                            Text("${hintTextSp} sp", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                        }
                        Slider(
                            value = hintTextSp.toFloat(),
                            onValueChange = { v ->
                                hintTextSp = v.roundToInt().coerceIn(10, 22)
                                prefs.edit().putInt("retro_hint_sp", hintTextSp).apply()
                            },
                            valueRange = 10f..22f,
                            colors = SliderDefaults.colors(thumbColor = p.cyan, activeTrackColor = p.cyan)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("左侧三键文字大小", fontSize = 12.sp, color = p.textMain)
                            Text("${leftBtnTextSp} sp", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.green)
                        }
                        Slider(
                            value = leftBtnTextSp.toFloat(),
                            onValueChange = { v ->
                                leftBtnTextSp = v.roundToInt().coerceIn(14, 28)
                                prefs.edit().putInt("retro_left_btn_sp", leftBtnTextSp).apply()
                            },
                            valueRange = 14f..28f,
                            colors = SliderDefaults.colors(thumbColor = p.green, activeTrackColor = p.green)
                        )
                    }

                    // 5. 左侧三键功能自定义（主界面长按任意色块也可改）
                    SettingSectionTitle("左侧三键功能（点击自定义）", p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val slotColors = listOf(Color(0xFF34C77B), Color(0xFFF87171), Color(0xFF60A5FA))
                        val slotCodes = listOf(leftBtn0Code, leftBtn1Code, leftBtn2Code)
                        for (i in 0..2) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.cardInner)
                                    .border(1.dp, slotColors[i].copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                    .clickable { pickerMode = "LEFT$i" }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "左${i + 1}:${shortcutByCode(slotCodes[i]).shortLabel}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = slotColors[i],
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // 5.5 左触摸板设置（单击 / 双击 / 往上滑 / 往下滑 各自独立设置）
                    SettingSectionTitle("左触摸板模式与手势", p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("开启左触摸板模式", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                            Text("开启后左侧三键区合并为触摸板，支持单双击和上下滑", fontSize = 10.sp, color = p.textSub)
                        }
                        Switch(
                            checked = leftTouchpadMode,
                            onCheckedChange = { on ->
                                leftTouchpadMode = on
                                prefs.edit().putBoolean("retro_left_touchpad_mode", on).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }
                    SettingPickerRow("左板 · 单击", shortcutByCode(leftPadSingleCode).shortLabel, p.green, p) { pickerMode = "LPAD_SINGLE" }
                    SettingPickerRow("左板 · 双击", shortcutByCode(leftPadDoubleCode).shortLabel, Color(0xFFF87171), p) { pickerMode = "LPAD_DOUBLE" }
                    SettingPickerRow("左板 · 往上滑", shortcutByCode(leftPadSwipeUpCode).shortLabel, p.cyan, p) { pickerMode = "LPAD_UP" }
                    SettingPickerRow("左板 · 往下滑", shortcutByCode(leftPadSwipeDownCode).shortLabel, p.amber, p) { pickerMode = "LPAD_DOWN" }

                    // 6. 右侧触控板手势指令
                    SettingSectionTitle("右侧触控板手势指令", p.cyan)
                    SettingPickerRow("单击指令", shortcutByCode(singleTapCode).shortLabel, p.cyan, p) { pickerMode = "SINGLE" }
                    SettingPickerRow("双击指令", shortcutByCode(doubleTapCode).shortLabel, p.green, p) { pickerMode = "DOUBLE" }
                    SettingPickerRow("长按指令", shortcutByCode(longPressCode).shortLabel, p.purple, p) { pickerMode = "LONG" }
                    SettingPickerRow(
                        "双击后限时单击 (${String.format(Locale.US, "%.1f", afterDoubleTapWindowMs / 1000f)}秒内)",
                        shortcutByCode(afterDoubleTapCode).shortLabel,
                        p.amber,
                        p
                    ) { pickerMode = "AFTER_DOUBLE" }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("双击判定间隔", fontSize = 12.sp, color = p.textMain)
                            Text("${doubleTapMs} ms", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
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

                    // 7. 双通道震感独立调节
                    SettingSectionTitle("双通道震感（点击试震）", p.purple)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("确认 / 触发操作震动", fontSize = 12.sp, color = p.textMain)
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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
                                    Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain)
                                }
                            }
                        }
                    }
                    Text("左侧滑动切换震感", fontSize = 12.sp, color = p.textSub)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0 to "关", 1 to "极轻", 2 to "轻柔", 3 to "清脆", 4 to "扎实").forEach { (lvl, lbl) ->
                            val sel = slideVibeLevel == lvl
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.purple.copy(alpha = 0.22f) else p.cardInner)
                                    .border(1.dp, if (sel) p.purple else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        slideVibeLevel = lvl
                                        prefs.edit().putInt("retro_slide_vibe_level", lvl).apply()
                                        triggerSlideTickVibration(context, lvl)
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.purple else p.textMain)
                            }
                        }
                    }

                    // 8. 输入法、滚轮与窗口锁定
                    SettingSectionTitle("输入法、滚轮与窗口", p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("启动自动弹出输入法", fontSize = 12.sp, color = p.textMain)
                        Switch(
                            checked = autoPopIme,
                            onCheckedChange = { on ->
                                autoPopIme = on
                                prefs.edit().putBoolean("retro_auto_pop_ime", on).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("输入框点击锁定末尾 1 秒", fontSize = 12.sp, color = p.textMain)
                            Text("点输入框永远从最后一个字开始输入，1秒后再自由选字", fontSize = 10.sp, color = p.textSub)
                        }
                        Switch(
                            checked = lockCursorEnd1s,
                            onCheckedChange = { on ->
                                lockCursorEnd1s = on
                                prefs.edit().putBoolean("retro_lock_cursor_end_1s", on).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("上下滑动滚轮速度", fontSize = 12.sp, color = p.textMain)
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
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("上下滑动震感（微震5档 + 强震5档）", fontSize = 12.sp, color = p.textMain)
                            Text(scrollVibeLabel(scrollVibeLevel), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (scrollVibeLevel == 0) p.textSub else p.cyan)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val offSel = scrollVibeLevel == 0
                            Box(
                                modifier = Modifier
                                    .width(42.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (offSel) p.cyan.copy(alpha = 0.24f) else p.cardInner)
                                    .border(1.dp, if (offSel) p.cyan else p.border, RoundedCornerShape(7.dp))
                                    .clickable {
                                        scrollVibeLevel = 0
                                        prefs.edit().putInt("scroll_vibe_level_10", 0).apply()
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("关", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (offSel) p.cyan else p.textSub)
                            }
                            (1..5).forEach { lv ->
                                val sel = scrollVibeLevel == lv
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (sel) p.cyan.copy(alpha = 0.24f) else p.cardInner)
                                        .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(7.dp))
                                        .clickable {
                                            scrollVibeLevel = lv
                                            prefs.edit().putInt("scroll_vibe_level_10", lv).apply()
                                            triggerScrollVibe(lv, forcePreview = true)
                                        }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("微$lv", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain, maxLines = 1)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (6..10).forEach { lv ->
                                val sel = scrollVibeLevel == lv
                                val strongIdx = lv - 5
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (sel) Color(0xFFFBBF24).copy(alpha = 0.24f) else p.cardInner)
                                        .border(1.dp, if (sel) Color(0xFFFBBF24) else p.border, RoundedCornerShape(7.dp))
                                        .clickable {
                                            scrollVibeLevel = lv
                                            prefs.edit().putInt("scroll_vibe_level_10", lv).apply()
                                            triggerScrollVibe(lv, forcePreview = true)
                                        }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("强$strongIdx", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) Color(0xFFFBBF24) else p.textMain, maxLines = 1)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("自然滚动（上滑下滚）", fontSize = 12.sp, color = p.textMain)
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
                        Text("滑后置顶光标下窗口", fontSize = 12.sp, color = p.textMain)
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
                        Text("打字锁定电脑窗口", fontSize = 12.sp, color = p.textMain)
                        Switch(
                            checked = lockEnabled,
                            onCheckedChange = { RemoteControlServer.sendLockCmd("toggle") },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }

                    // 9. 在线云端同步
                    SettingSectionTitle("在线云端同步", p.green)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.green.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("自动同步配置", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.green)
                                Text(CloudSyncManager.syncStatusText.value, fontSize = 10.sp, color = p.textSub, maxLines = 2)
                            }
                            Switch(
                                checked = autoSyncOn,
                                onCheckedChange = { on ->
                                    autoSyncOn = on
                                    CloudSyncManager.setAutoSyncEnabled(context, on)
                                }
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
                                Text("⬆ 上传配置", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.green)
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
                                Text("⬇ 拉取配置", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                            }
                        }
                        OutlinedTextField(
                            value = ghTokenInput,
                            onValueChange = {
                                ghTokenInput = it
                                CloudSyncManager.setGithubToken(context, it)
                            },
                            label = { Text("GitHub Token（可选）", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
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
                    Text("检查更新", color = p.green, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // ================= 快捷键选择弹窗（左三键 + 单击/双击/长按/双击后连击共用）=================
    val activePicker = pickerMode
    if (activePicker != null) {
        val currentCode = when (activePicker) {
            "SINGLE" -> singleTapCode
            "DOUBLE" -> doubleTapCode
            "LONG" -> longPressCode
            "AFTER_DOUBLE" -> afterDoubleTapCode
            "LEFT0" -> leftBtn0Code
            "LEFT1" -> leftBtn1Code
            "LEFT2" -> leftBtn2Code
            "LPAD_SINGLE" -> leftPadSingleCode
            "LPAD_DOUBLE" -> leftPadDoubleCode
            "LPAD_UP" -> leftPadSwipeUpCode
            "LPAD_DOWN" -> leftPadSwipeDownCode
            else -> ""
        }
        val titleText = when (activePicker) {
            "SINGLE" -> "选择「触控板单击」指令"
            "DOUBLE" -> "选择「触控板双击」指令"
            "LONG" -> "选择「触控板长按」指令"
            "AFTER_DOUBLE" -> "选择「双击后限时单击」指令"
            "LEFT0" -> "更换左侧第 1 键（绿）功能"
            "LEFT1" -> "更换左侧第 2 键（红）功能"
            "LEFT2" -> "更换左侧第 3 键（蓝）功能"
            "LPAD_SINGLE" -> "左触摸板 · 单击指令"
            "LPAD_DOUBLE" -> "左触摸板 · 双击指令"
            "LPAD_UP" -> "左触摸板 · 往上滑指令"
            "LPAD_DOWN" -> "左触摸板 · 往下滑指令"
            else -> "选择指令"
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
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("常用编辑", "截图", "缩放与窗口").forEach { g ->
                        Text(
                            text = g,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.cyan,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        ALL_PC_SHORTCUTS
                            .filter { it.group == g && !(activePicker.startsWith("LEFT") && it.code == "NONE") }
                            .forEach { opt ->
                                val selected = opt.code == currentCode
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) p.cyan.copy(alpha = 0.16f) else p.cardInner)
                                        .border(1.dp, if (selected) p.cyan else p.border, RoundedCornerShape(8.dp))
                                        .clickable {
                                            when (activePicker) {
                                                "SINGLE" -> {
                                                    singleTapCode = opt.code
                                                    prefs.edit().putString("pad_single_tap", opt.code).apply()
                                                }
                                                "DOUBLE" -> {
                                                    doubleTapCode = opt.code
                                                    prefs.edit().putString("pad_double_tap", opt.code).apply()
                                                }
                                                "LONG" -> {
                                                    longPressCode = opt.code
                                                    prefs.edit().putString("pad_long_press_v2", opt.code).apply()
                                                }
                                                "AFTER_DOUBLE" -> {
                                                    afterDoubleTapCode = opt.code
                                                    prefs.edit().putString("pad_after_double_tap", opt.code).apply()
                                                }
                                                "LEFT0" -> {
                                                    leftBtn0Code = opt.code
                                                    prefs.edit().putString("retro_left_btn_0", opt.code).apply()
                                                }
                                                "LEFT1" -> {
                                                    leftBtn1Code = opt.code
                                                    prefs.edit().putString("retro_left_btn_1", opt.code).apply()
                                                }
                                                "LEFT2" -> {
                                                    leftBtn2Code = opt.code
                                                    prefs.edit().putString("retro_left_btn_2", opt.code).apply()
                                                }
                                                "LPAD_SINGLE" -> {
                                                    leftPadSingleCode = opt.code
                                                    prefs.edit().putString("retro_lpad_single", opt.code).apply()
                                                }
                                                "LPAD_DOUBLE" -> {
                                                    leftPadDoubleCode = opt.code
                                                    prefs.edit().putString("retro_lpad_double", opt.code).apply()
                                                }
                                                "LPAD_UP" -> {
                                                    leftPadSwipeUpCode = opt.code
                                                    prefs.edit().putString("retro_lpad_up", opt.code).apply()
                                                }
                                                "LPAD_DOWN" -> {
                                                    leftPadSwipeDownCode = opt.code
                                                    prefs.edit().putString("retro_lpad_down", opt.code).apply()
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
private fun QuickMenuBtn(label: String, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingSectionTitle(title: String, color: Color) {
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = color,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun SettingPickerRow(
    label: String,
    value: String,
    valueColor: Color,
    p: RemotePalette,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(p.cardInner)
            .border(1.dp, p.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.sp, color = p.textMain)
        Text("$value ▸", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

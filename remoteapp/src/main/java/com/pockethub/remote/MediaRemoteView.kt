package com.pockethub.remote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private fun formatMediaEta(totalMins: Int): String {
    if (totalMins < 60) return "${totalMins}分钟"
    val h = totalMins / 60
    val m = totalMins % 60
    return if (m == 0) "${h}小时" else "${h}小时${m}分"
}

private val MEDIA_VIBE_LEVELS = listOf(
    0 to "关闭",
    8 to "极轻",
    16 to "轻柔",
    28 to "中等",
    45 to "强震"
)

private val MEDIA_REPEAT_HZ = listOf(
    1 to "1次",
    2 to "2次",
    3 to "3次",
    4 to "4次",
    5 to "5次"
)

@Suppress("DEPRECATION")
@Composable
internal fun MediaRemoteView(
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var gestureMode by remember { mutableStateOf(prefs.getBoolean("media_gesture_mode", false)) }
    var seekStepSec by remember {
        val saved = prefs.getInt("media_seek_step_sec", 10)
        mutableIntStateOf(if (saved == 5 || saved == 15) saved else 10)
    }
    var vibeMs by remember {
        mutableIntStateOf(prefs.getInt("media_vibe_ms", 16).coerceIn(0, 60))
    }
    var repeatHz by remember {
        mutableIntStateOf(prefs.getInt("media_repeat_hz", 3).coerceIn(1, 5))
    }
    var btnRepeatHz by remember {
        mutableIntStateOf(prefs.getInt("media_btn_repeat_hz", 3).coerceIn(1, 5))
    }
    var shakeReturnSec by remember {
        mutableIntStateOf(prefs.getInt("media_shake_chain_sec_v2", 2).coerceIn(1, 5))
    }
    var showSettings by remember { mutableStateOf(false) }

    var flashText by remember { mutableStateOf("") }
    var lastTapCode by remember { mutableStateOf("") }
    var lastTapAtMs by remember { mutableLongStateOf(0L) }
    var tapCount by remember { mutableIntStateOf(0) }
    var flashJob by remember { mutableStateOf<Job?>(null) }

    var pcConnected by remember { mutableStateOf(RemoteControlServer.hasConnectedClients()) }
    var batEtaText by remember { mutableStateOf("电量读取中") }
    var batColor by remember { mutableStateOf(Color(0xFFCBD5E1)) }
    var batStartPct by remember { mutableIntStateOf(-1) }
    var batStartMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        while (true) {
            pcConnected = RemoteControlServer.hasConnectedClients()
            delay(1_200L)
        }
    }

    // 精确每 3 秒按实时硬件功耗刷新电量与预计剩余时间（后台 IO 采样 + 防异常断流 + 返回前台立刻刷新）
    val powerResumeTick = LiveBatteryPower.resumeTick.intValue
    LaunchedEffect(powerResumeTick) {
        while (true) {
            val startMs = android.os.SystemClock.elapsedRealtime()
            val snap = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    LiveBatteryPower.sample(ctx)
                }
            }.getOrNull()
            if (snap != null) {
                batEtaText = snap.mediaBarText
                batColor = when {
                    snap.full || snap.charging -> Color(0xFF34D399)
                    snap.pct <= 15 -> Color(0xFFF87171)
                    snap.pct <= 30 -> Color(0xFFFBBF24)
                    else -> Color(0xFFCBD5E1)
                }
            }
            val spent = android.os.SystemClock.elapsedRealtime() - startMs
            delay((3_000L - spent).coerceIn(300L, 3_000L))
        }
    }

    fun vibeNow(msOverride: Int = vibeMs) {
        if (msOverride <= 0) return
        runCatching {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (v == null || !v.hasVibrator()) return
            val ms = msOverride.toLong()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(ms, 180))
            } else {
                v.vibrate(ms)
            }
        }
    }

    fun showFlash(code: String, label: String) {
        val now = SystemClock.uptimeMillis()
        if (code == lastTapCode && now - lastTapAtMs <= 1_400L) {
            tapCount += 1
        } else {
            lastTapCode = code
            tapCount = 1
        }
        lastTapAtMs = now
        flashText = if (tapCount > 1) "$label ×$tapCount" else label
        flashJob?.cancel()
        flashJob = scope.launch {
            delay(500L)
            flashText = ""
        }
    }

    fun fireKey(code: String, label: String) {
        vibeNow()
        RemoteControlServer.sendKey(code)
        showFlash(code, label)
    }

    val latestStep by rememberUpdatedState(seekStepSec)
    val latestRepeatHz by rememberUpdatedState(repeatHz)
    val latestBtnRepeatHz by rememberUpdatedState(btnRepeatHz)
    val latestFireKey by rememberUpdatedState(::fireKey)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090E1A))
            .padding(10.dp)
    ) {
        // 顶部精简栏：连接灯 + 电量与预计时间 + 模式切换(手势板/按键) + 设置 + 返回
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (pcConnected) Color(0xFF22C55E) else Color(0xFFEF4444))
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = batEtaText,
                    color = batColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (gestureMode) Color(0xFF0284C7) else Color(0xFF1E293B))
                        .clickable {
                            gestureMode = !gestureMode
                            prefs.edit().putBoolean("media_gesture_mode", gestureMode).apply()
                            vibeNow()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (gestureMode) "按键" else "手势板",
                        color = Color(0xFFF8FAFC),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF1E293B))
                        .clickable { showSettings = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("设置", color = Color(0xFF38BDF8), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF334155))
                        .clickable { onBack() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("返回", color = Color(0xFFF8FAFC), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 左上角快捷上一首/下一首（音乐切歌/视频切集）+ 0.5 秒点击闪现条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF1E293B))
                    .clickable { fireKey("MEDIA_PREV", "上一首/上集") }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("⏮ 上一首", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF1E293B))
                    .clickable { fireKey("MEDIA_NEXT", "下一首/下集") }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("⏭ 下一首", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (flashText.isNotEmpty()) Color(0xFF0369A1) else Color.Transparent),
                contentAlignment = Alignment.Center
            ) {
                if (flashText.isNotEmpty()) {
                    Text(
                        text = flashText,
                        color = Color(0xFFF8FAFC),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (gestureMode) {
            // 影音手势触摸板：单击播放暂停 / 双击全屏退出 / 左右滑快进倒退(停住连发) / 上下滑音量±1(停住连发)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF111827))
                    .pointerInput(Unit) {
                        var lastTapUpMs = 0L
                        var pendingSingleJob: Job? = null
                        var repeatJob: Job? = null
                        try {
                        awaitPointerEventScope {
                            var downPos = Offset.Zero
                            var anchorX = 0f
                            var anchorY = 0f
                            var lockedDir = 0 // 0=none, 1=LEFT, 2=RIGHT, 3=UP, 4=DOWN
                            var moved = false

                            fun startDir(dir: Int) {
                                lockedDir = dir
                                val step = latestStep
                                val (code, label) = when (dir) {
                                    1 -> "VIDEO_REWIND_$step" to "倒退${step}秒"
                                    2 -> "VIDEO_FORWARD_$step" to "快进${step}秒"
                                    3 -> "VOL_UP_1" to "音量 +1"
                                    else -> "VOL_DOWN_1" to "音量 -1"
                                }
                                latestFireKey(code, label)
                                repeatJob?.cancel()
                                repeatJob = scope.launch {
                                    delay(330L)
                                    repeat(25) {
                                        val interval = (1000L / latestRepeatHz.coerceIn(1, 5)).coerceAtLeast(180L)
                                        latestFireKey(code, label)
                                        delay(interval)
                                    }
                                }
                            }

                            while (true) {
                                val event = awaitPointerEvent()
                                val active = event.changes.filter { it.pressed }
                                when (event.type) {
                                    PointerEventType.Press -> {
                                        if (active.size == 1) {
                                            downPos = active[0].position
                                            anchorX = downPos.x
                                            anchorY = downPos.y
                                            lockedDir = 0
                                            moved = false
                                            repeatJob?.cancel()
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                    PointerEventType.Move -> {
                                        if (active.size == 1) {
                                            val p = active[0].position
                                            if (lockedDir == 0) {
                                                val dx = p.x - downPos.x
                                                val dy = p.y - downPos.y
                                                if (abs(dx) > 34f || abs(dy) > 34f) {
                                                    moved = true
                                                    pendingSingleJob?.cancel()
                                                    lastTapUpMs = 0L
                                                    anchorX = p.x
                                                    anchorY = p.y
                                                    val dir = if (abs(dx) >= abs(dy)) {
                                                        if (dx < 0f) 1 else 2
                                                    } else {
                                                        if (dy < 0f) 3 else 4
                                                    }
                                                    startDir(dir)
                                                }
                                            } else if (lockedDir == 3) {
                                                // 上滑加音量中：继续上滑更新最高点；手指不松直接往下滑立刻切音量减！
                                                if (p.y < anchorY) anchorY = p.y
                                                else if (p.y - anchorY > 30f) {
                                                    anchorY = p.y
                                                    startDir(4)
                                                }
                                            } else if (lockedDir == 4) {
                                                // 下滑减音量中：继续下滑更新最低点；手指不松直接往上滑立刻切音量加！
                                                if (p.y > anchorY) anchorY = p.y
                                                else if (anchorY - p.y > 30f) {
                                                    anchorY = p.y
                                                    startDir(3)
                                                }
                                            } else if (lockedDir == 1) {
                                                // 左滑倒退中：继续左滑更新最左点；手指不松直接往右滑立刻切快进！
                                                if (p.x < anchorX) anchorX = p.x
                                                else if (p.x - anchorX > 30f) {
                                                    anchorX = p.x
                                                    startDir(2)
                                                }
                                            } else if (lockedDir == 2) {
                                                // 右滑快进中：继续右滑更新最右点；手指不松直接往左滑立刻切倒退！
                                                if (p.x > anchorX) anchorX = p.x
                                                else if (anchorX - p.x > 30f) {
                                                    anchorX = p.x
                                                    startDir(1)
                                                }
                                            }
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                    PointerEventType.Release -> {
                                        if (active.isEmpty()) {
                                            repeatJob?.cancel()
                                            if (!moved && lockedDir == 0) {
                                                val now = SystemClock.uptimeMillis()
                                                if (now - lastTapUpMs <= 260L) {
                                                    pendingSingleJob?.cancel()
                                                    lastTapUpMs = 0L
                                                    latestFireKey("KEY_F", "全屏/退出")
                                                } else {
                                                    lastTapUpMs = now
                                                    pendingSingleJob?.cancel()
                                                    pendingSingleJob = scope.launch {
                                                        delay(240L)
                                                        latestFireKey("MEDIA_PLAY_PAUSE", "播放/暂停")
                                                    }
                                                }
                                            }
                                            lockedDir = 0
                                            moved = false
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                    else -> {
                                        if (active.isEmpty()) {
                                            repeatJob?.cancel()
                                            lockedDir = 0
                                            moved = false
                                        }
                                    }
                                }
                            }
                        }
                        } finally {
                            repeatJob?.cancel()
                            pendingSingleJob?.cancel()
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    drawLine(Color(0xFF1E293B), Offset(24f, h * 0.5f), Offset(w - 24f, h * 0.5f), strokeWidth = 1.5f)
                    drawLine(Color(0xFF1E293B), Offset(w * 0.5f, 24f), Offset(w * 0.5f, h - 24f), strokeWidth = 1.5f)
                }
                Text(
                    text = "↑ 音量 +1（上滑停住连加）",
                    color = Color(0xFF64748B),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp)
                )
                Text(
                    text = "↓ 音量 -1（下滑停住连减）",
                    color = Color(0xFF64748B),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)
                )
                Text(
                    text = "←\n倒退\n${seekStepSec}秒",
                    color = Color(0xFF64748B),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 14.dp)
                )
                Text(
                    text = "→\n快进\n${seekStepSec}秒",
                    color = Color(0xFF64748B),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 14.dp)
                )
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("单击：播放 / 暂停", color = Color(0xFF94A3B8), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("双击：全屏 / 退出", color = Color(0xFF94A3B8), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("滑停连发：${repeatHz}次/秒", color = Color(0xFF38BDF8), fontSize = 12.sp)
                }
            }
        } else {
            // 按键模式：复刻联想小手机简洁全屏纯色块排版
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.3f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlatBlockBtn(
                    text = "<<\n倒退${seekStepSec}秒",
                    bg = Color(0xFF1E293B),
                    fontSizeSp = 18f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { fireKey("VIDEO_REWIND_$seekStepSec", "倒退${seekStepSec}秒") }
                )
                FlatInstantPressBtn(
                    text = "播放/暂停",
                    bg = Color(0xFF0284C7),
                    fontSizeSp = 19f,
                    modifier = Modifier.weight(1.12f).fillMaxHeight(),
                    onPressDown = { fireKey("MEDIA_PLAY_PAUSE", "播放/暂停") }
                )
                FlatBlockBtn(
                    text = ">>\n快进${seekStepSec}秒",
                    bg = Color(0xFF1E293B),
                    fontSizeSp = 18f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { fireKey("VIDEO_FORWARD_$seekStepSec", "快进${seekStepSec}秒") }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.78f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlatBlockBtn(
                    text = "上一集",
                    bg = Color(0xFF1E293B),
                    fontSizeSp = 15f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { fireKey("MEDIA_PREV", "上一集") }
                )
                FlatDualBlockBtn(
                    text = "全屏/退出",
                    bg = Color(0xFF1E293B),
                    fontSizeSp = 15f,
                    modifier = Modifier.weight(1.18f).fillMaxHeight(),
                    onTap = { fireKey("KEY_F", "全屏/退出") },
                    onLongPress = { fireKey("ESC", "退出全屏") }
                )
                FlatBlockBtn(
                    text = "静音",
                    bg = Color(0xFF334155),
                    fontSizeSp = 15f,
                    modifier = Modifier.weight(0.92f).fillMaxHeight(),
                    onClick = { fireKey("VOL_MUTE", "静音") }
                )
                FlatBlockBtn(
                    text = "下一集",
                    bg = Color(0xFF1E293B),
                    fontSizeSp = 15f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { fireKey("MEDIA_NEXT", "下一集") }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            FlatVolumeSlideBar(
                repeatHz = latestBtnRepeatHz,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.3f),
                onVolDown = { fireKey("VOL_DOWN_1", "音量 -1") },
                onVolUp = { fireKey("VOL_UP_1", "音量 +1") }
            )
        }
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color(0xFFF8FAFC),
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(if (gestureMode) "手势板设置" else "按键模式设置", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("按键与手势震动强度", fontSize = 13.sp, color = Color(0xFF94A3B8), fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        MEDIA_VIBE_LEVELS.forEach { (ms, lbl) ->
                            val sel = vibeMs == ms
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) Color(0xFF0284C7) else Color(0xFF1E293B))
                                    .clickable {
                                        vibeMs = ms
                                        prefs.edit().putInt("media_vibe_ms", ms).apply()
                                        vibeNow(ms)
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 11.5.sp, color = Color(0xFFF8FAFC), fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Text("快进 / 倒退步长", fontSize = 13.sp, color = Color(0xFF94A3B8), fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15).forEach { sec ->
                            val sel = seekStepSec == sec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) Color(0xFF0284C7) else Color(0xFF1E293B))
                                    .clickable {
                                        seekStepSec = sec
                                        prefs.edit().putInt("media_seek_step_sec", sec).apply()
                                        vibeNow()
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${sec}秒", fontSize = 13.sp, color = Color(0xFFF8FAFC), fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Text(
                        text = if (gestureMode) "手势滑停连发速度（每秒几次）" else "按键音量滑块连发速度（每秒几次）",
                        fontSize = 13.sp,
                        color = Color(0xFF94A3B8),
                        fontWeight = FontWeight.Bold
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val activeHz = if (gestureMode) repeatHz else btnRepeatHz
                        MEDIA_REPEAT_HZ.forEach { (hz, lbl) ->
                            val sel = activeHz == hz
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) Color(0xFF0284C7) else Color(0xFF1E293B))
                                    .clickable {
                                        if (gestureMode) {
                                            repeatHz = hz
                                            prefs.edit().putInt("media_repeat_hz", hz).apply()
                                        } else {
                                            btnRepeatHz = hz
                                            prefs.edit().putInt("media_btn_repeat_hz", hz).apply()
                                        }
                                        vibeNow()
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 11.5.sp, color = Color(0xFFF8FAFC), fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Text(
                        text = "连摇进全屏触摸板窗口（超时再摇直接回主界面）",
                        fontSize = 13.sp,
                        color = Color(0xFF94A3B8),
                        fontWeight = FontWeight.Bold
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 3, 5).forEach { sec ->
                            val sel = shakeReturnSec == sec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) Color(0xFF0284C7) else Color(0xFF1E293B))
                                    .clickable {
                                        shakeReturnSec = sec
                                        prefs.edit().putInt("media_shake_chain_sec_v2", sec).apply()
                                        vibeNow()
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${sec}秒", fontSize = 12.sp, color = Color(0xFFF8FAFC), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettings = false }) {
                    Text("完成", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun FlatBlockBtn(
    text: String,
    bg: Color,
    fontSizeSp: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color(0xFFF8FAFC),
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FlatDualBlockBtn(
    text: String,
    bg: Color,
    fontSizeSp: Float,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onLongPress = { onLongPress() }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color(0xFFF8FAFC),
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FlatInstantPressBtn(
    text: String,
    bg: Color,
    fontSizeSp: Float,
    modifier: Modifier = Modifier,
    onPressDown: () -> Unit
) {
    val latestDown by rememberUpdatedState(onPressDown)
    var pressed by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (pressed) bg.copy(alpha = 0.72f) else bg)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val anyPressed = event.changes.any { it.pressed }
                        if (event.type == PointerEventType.Press && !pressed) {
                            pressed = true
                            latestDown()
                        } else if (!anyPressed && pressed) {
                            pressed = false
                        }
                        event.changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color(0xFFF8FAFC),
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FlatVolumeSlideBar(
    repeatHz: Int,
    modifier: Modifier = Modifier,
    onVolDown: () -> Unit,
    onVolUp: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val latestHz by rememberUpdatedState(repeatHz)
    val latestDown by rememberUpdatedState(onVolDown)
    val latestUp by rememberUpdatedState(onVolUp)
    // 0 = idle, -1 = vol down (left), +1 = vol up (right)
    var activeSide by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                var repeatJob: Job? = null
                var curSide = 0

                fun activateSide(side: Int) {
                    if (side == curSide) return
                    curSide = side
                    activeSide = side
                    repeatJob?.cancel()
                    if (side == 0) return
                    if (side < 0) latestDown() else latestUp()
                    repeatJob = scope.launch {
                        delay(280L)
                        repeat(25) {
                            if (curSide != side) return@launch
                            val interval = (1000L / latestHz.coerceIn(1, 5)).coerceAtLeast(180L)
                            if (side < 0) latestDown() else latestUp()
                            delay(interval)
                        }
                        curSide = 0
                        activeSide = 0
                    }
                }

                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.filter { it.pressed }
                            if (active.isEmpty()) {
                                activateSide(0)
                            } else {
                                val x = active[0].position.x
                                val halfW = size.width / 2f
                                val targetSide = if (x < halfW) -1 else 1
                                activateSide(targetSide)
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                } finally {
                    activateSide(0)
                }
            }
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (activeSide == -1) Color(0xFFB45309) else Color(0xFF92400E)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("音量 -1", color = Color(0xFFF8FAFC), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("可左右滑动 · ${repeatHz}次/秒", color = Color(0xFFFDE68A), fontSize = 11.sp)
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (activeSide == 1) Color(0xFF047857) else Color(0xFF065F46)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("音量 +1", color = Color(0xFFF8FAFC), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("按住连加 · ${repeatHz}次/秒", color = Color(0xFFA7F3D0), fontSize = 11.sp)
                }
            }
        }
    }
}

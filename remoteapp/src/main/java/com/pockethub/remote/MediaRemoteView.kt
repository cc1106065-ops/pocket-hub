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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

private fun formatMediaEta(totalMins: Int): String {
    if (totalMins < 60) return "${totalMins}分钟"
    val h = totalMins / 60
    val m = totalMins % 60
    return if (m == 0) "${h}小时" else "${h}小时${m}分"
}

@Suppress("DEPRECATION")
@Composable
internal fun MediaRemoteView(
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var flashText by remember { mutableStateOf("") }
    var lastTapCode by remember { mutableStateOf("") }
    var lastTapAtMs by remember { mutableLongStateOf(0L) }
    var tapCount by remember { mutableIntStateOf(0) }
    var flashJob by remember { mutableStateOf<Job?>(null) }

    var pcConnected by remember { mutableStateOf(RemoteControlServer.hasConnectedClients()) }
    var batPct by remember { mutableIntStateOf(-1) }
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

    DisposableEffect(ctx) {
        fun updateBat(intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (level < 0) return
            val pct = (level * 100) / scale
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING
            val full = status == BatteryManager.BATTERY_STATUS_FULL || (charging && pct >= 100)
            batPct = pct
            val now = SystemClock.uptimeMillis()
            if (full) {
                batStartPct = -1; batStartMs = 0L
                batEtaText = "100% · 已充满"
                batColor = Color(0xFF34D399)
            } else if (charging) {
                batStartPct = -1; batStartMs = 0L
                val remMins = max(5, ((100 - pct) * 1.4f).roundToInt())
                batEtaText = "充电 ${pct}% · 约${formatMediaEta(remMins)}"
                batColor = Color(0xFF34D399)
            } else {
                if (batStartPct < 0 || pct > batStartPct) {
                    batStartPct = pct; batStartMs = now
                }
                var minsPerPct = 4.2f
                val dropped = batStartPct - pct
                val elapsedMs = now - batStartMs
                if (dropped >= 2 && elapsedMs >= 180_000L) {
                    val obs = ((elapsedMs / 60_000f) / dropped.toFloat()).coerceIn(0.8f, 12.0f)
                    minsPerPct = obs * 0.7f + minsPerPct * 0.3f
                }
                val estMins = max(1, (pct * minsPerPct).roundToInt())
                batEtaText = "${pct}% · 预计 ${formatMediaEta(estMins)}"
                batColor = when {
                    pct <= 15 -> Color(0xFFF87171)
                    pct <= 30 -> Color(0xFFFBBF24)
                    else -> Color(0xFFCBD5E1)
                }
            }
        }
        val sticky = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        updateBat(sticky)
        val recv = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                updateBat(intent)
            }
        }
        ctx.registerReceiver(recv, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { runCatching { ctx.unregisterReceiver(recv) } }
    }

    fun vibe(ms: Long = 16L) {
        runCatching {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (v == null || !v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(ms, 180))
            } else {
                v.vibrate(ms)
            }
        }
    }

    fun fireKey(code: String, label: String) {
        vibe(15L)
        RemoteControlServer.sendKey(code)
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090E1A))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // 顶部精简状态栏：连接灯 + 电量与预计可用时间 + 返回
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = batEtaText,
                    color = batColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1E293B))
                    .border(1.dp, Color(0xFFF87171), RoundedCornerShape(10.dp))
                    .clickable { onBack() }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text("← 返回", color = Color(0xFFF8FAFC), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 0.5 秒动态反馈条（点击即闪，0.5 秒自动消失）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
            contentAlignment = Alignment.Center
        ) {
            if (flashText.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0369A1))
                        .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = flashText,
                        color = Color(0xFFF8FAFC),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 视频播放主控区：-10秒 / 暂停播放 / +10秒
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF111827))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MediaBigBtn(
                    title = "⏪",
                    sub = "倒退 10 秒",
                    bg = Color(0xFF1E293B),
                    border = Color(0xFF38BDF8),
                    modifier = Modifier.weight(1f).height(116.dp),
                    onClick = { fireKey("VIDEO_REWIND_10", "⏪ 倒退 10 秒") }
                )
                MediaBigBtn(
                    title = "⏯",
                    sub = "播放 / 暂停",
                    bg = Color(0xFF0284C7),
                    border = Color(0xFF7DD3FC),
                    modifier = Modifier.weight(1.15f).height(116.dp),
                    onClick = { fireKey("MEDIA_PLAY_PAUSE", "⏯ 播放/暂停") }
                )
                MediaBigBtn(
                    title = "⏩",
                    sub = "快进 10 秒",
                    bg = Color(0xFF1E293B),
                    border = Color(0xFF38BDF8),
                    modifier = Modifier.weight(1f).height(116.dp),
                    onClick = { fireKey("VIDEO_FORWARD_10", "⏩ 快进 10 秒") }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MediaSmallBtn(
                    label = "空格",
                    modifier = Modifier.weight(1f),
                    onClick = { fireKey("SPACE", "␣ 空格暂停") }
                )
                MediaSmallBtn(
                    label = "全屏 F",
                    modifier = Modifier.weight(1f),
                    onClick = { fireKey("KEY_F", "⛶ 全屏切换") }
                )
                MediaSmallBtn(
                    label = "退出 ESC",
                    modifier = Modifier.weight(1f),
                    onClick = { fireKey("ESC", "⎋ 退出全屏") }
                )
                MediaSmallBtn(
                    label = "🔇 静音",
                    modifier = Modifier.weight(1f),
                    onClick = { fireKey("VOL_MUTE", "🔇 静音切换") }
                )
            }
        }

        // 精准音量调节区（0-100 逐格 ±1，支持点按与长按连发）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF111827))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VolumeRepeatBtn(
                    title = "🔉  -1",
                    sub = "音量减一格",
                    bg = Color(0xFF1E293B),
                    border = Color(0xFFF59E0B),
                    modifier = Modifier.weight(1f).height(112.dp),
                    onStep = { fireKey("VOL_DOWN_1", "🔉 音量 -1") }
                )
                VolumeRepeatBtn(
                    title = "🔊  +1",
                    sub = "音量加一格",
                    bg = Color(0xFF065F46),
                    border = Color(0xFF34D399),
                    modifier = Modifier.weight(1f).height(112.dp),
                    onStep = { fireKey("VOL_UP_1", "🔊 音量 +1") }
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun MediaBigBtn(
    title: String,
    sub: String,
    bg: Color,
    border: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.5.dp, border, RoundedCornerShape(16.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = title, fontSize = 30.sp, color = Color(0xFFF8FAFC))
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = sub, fontSize = 13.sp, color = Color(0xFFE2E8F0), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun MediaSmallBtn(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1E293B))
            .border(1.dp, Color(0xFF334155), RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, color = Color(0xFFF1F5F9), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun VolumeRepeatBtn(
    title: String,
    sub: String,
    bg: Color,
    border: Color,
    modifier: Modifier = Modifier,
    onStep: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (pressed) border.copy(alpha = 0.28f) else bg)
            .border(1.5.dp, border, RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onStep()
                        val job = scope.launch {
                            delay(340L)
                            while (true) {
                                onStep()
                                delay(110L)
                            }
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            job.cancel()
                            pressed = false
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = title, fontSize = 26.sp, color = Color(0xFFF8FAFC), fontWeight = FontWeight.ExtraBold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = sub, fontSize = 13.sp, color = Color(0xFFE2E8F0), fontWeight = FontWeight.Medium)
        }
    }
}

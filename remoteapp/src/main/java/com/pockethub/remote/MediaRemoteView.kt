package com.pockethub.remote

import android.content.Context
import android.os.Build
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

@Suppress("DEPRECATION")
@Composable
internal fun MediaRemoteView(
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var statusTip by remember { mutableStateOf("随时可连续点按 · 音量逐格 ±1") }
    var tipJob by remember { mutableStateOf<Job?>(null) }

    fun showTip(msg: String) {
        statusTip = msg
        tipJob?.cancel()
        tipJob = scope.launch {
            delay(1_200L)
            statusTip = "随时可连续点按 · 音量逐格 ±1"
        }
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

    fun fireKey(code: String, tip: String) {
        vibe(15L)
        RemoteControlServer.sendKey(code)
        showTip(tip)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090E1A))
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // 顶部栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "🎬 电脑影音遥控",
                    color = Color(0xFFF8FAFC),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = statusTip,
                    color = Color(0xFF38BDF8),
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1E293B))
                    .border(1.dp, Color(0xFFF87171), RoundedCornerShape(10.dp))
                    .clickable { onBack() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("← 返回", color = Color(0xFFF8FAFC), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 视频播放主控区：-10秒 / 暂停播放 / +10秒（支持无延迟连续狂点）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF111827))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "视频进度与播放（可连续快速点击）",
                color = Color(0xFF94A3B8),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MediaBigBtn(
                    title = "⏪",
                    sub = "倒退 10 秒",
                    bg = Color(0xFF1E293B),
                    border = Color(0xFF38BDF8),
                    modifier = Modifier.weight(1f).height(112.dp),
                    onClick = { fireKey("VIDEO_REWIND_10", "⏪ 已倒退 10 秒") }
                )
                MediaBigBtn(
                    title = "⏯",
                    sub = "播放 / 暂停",
                    bg = Color(0xFF0284C7),
                    border = Color(0xFF7DD3FC),
                    modifier = Modifier.weight(1.15f).height(112.dp),
                    onClick = { fireKey("MEDIA_PLAY_PAUSE", "⏯ 已切换播放 / 暂停") }
                )
                MediaBigBtn(
                    title = "⏩",
                    sub = "快进 10 秒",
                    bg = Color(0xFF1E293B),
                    border = Color(0xFF38BDF8),
                    modifier = Modifier.weight(1f).height(112.dp),
                    onClick = { fireKey("VIDEO_FORWARD_10", "⏩ 已快进 10 秒") }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MediaSmallBtn(
                    label = "空格暂停",
                    modifier = Modifier.weight(1f),
                    onClick = { fireKey("SPACE", "␣ 已发送空格暂停/播放") }
                )
                MediaSmallBtn(
                    label = "全屏 (F)",
                    modifier = Modifier.weight(1f),
                    onClick = { fireKey("KEY_F", "⛶ 已发送全屏切换 (F)") }
                )
                MediaSmallBtn(
                    label = "🔇 静音",
                    modifier = Modifier.weight(1f),
                    onClick = { fireKey("VOL_MUTE", "🔇 已切换静音") }
                )
            }
        }

        // 精准音量调节区（满格 100，每次严格 +1 / -1，支持点按与长按连发）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF111827))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "电脑精准音量（0–100 逐格 ±1 · 支持点按或按住连调）",
                color = Color(0xFF94A3B8),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VolumeRepeatBtn(
                    title = "🔉  -1",
                    sub = "音量减一格",
                    bg = Color(0xFF1E293B),
                    border = Color(0xFFF59E0B),
                    modifier = Modifier.weight(1f).height(108.dp),
                    onStep = { fireKey("VOL_DOWN_1", "🔉 电脑音量 -1") }
                )
                VolumeRepeatBtn(
                    title = "🔊  +1",
                    sub = "音量加一格",
                    bg = Color(0xFF065F46),
                    border = Color(0xFF34D399),
                    modifier = Modifier.weight(1f).height(108.dp),
                    onStep = { fireKey("VOL_UP_1", "🔊 电脑音量 +1") }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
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
            Text(title, color = Color(0xFFF8FAFC), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Text(sub, color = Color(0xFFE2E8F0), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1E293B))
            .border(1.dp, Color(0xFF334155), RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color(0xFFE2E8F0), fontSize = 13.sp, fontWeight = FontWeight.Medium)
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
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.5.dp, border, RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onStep()
                        val repeatJob = scope.launch {
                            delay(340L)
                            while (true) {
                                onStep()
                                delay(125L)
                            }
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            repeatJob.cancel()
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Color(0xFFF8FAFC), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Text(sub, color = Color(0xFFE2E8F0), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

package com.pockethub.remote

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Suppress("DEPRECATION")
@Composable
internal fun FullScreenPcTouchpadView(
    onExitToMain: () -> Unit,
    onSwitchToSunflower: () -> Unit,
    onSwitchToMedia: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
    val pointerSpeed = remember { prefs.getFloat("pad_cursor_speed", 2.0f).coerceIn(0.6f, 4.5f) }

    var fingerX by remember { mutableFloatStateOf(-1f) }
    var fingerY by remember { mutableFloatStateOf(-1f) }
    var isTouching by remember { mutableStateOf(false) }
    var isLeftDragging by remember { mutableStateOf(false) }
    var popupText by remember { mutableStateOf("") }
    var popupJob by remember { mutableStateOf<Job?>(null) }

    fun showPopup(msg: String) {
        popupText = msg
        popupJob?.cancel()
        popupJob = scope.launch {
            delay(900L)
            popupText = ""
        }
    }

    fun vibe(ms: Long) {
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

    DisposableEffect(Unit) {
        val act = ctx as? Activity
        act?.window?.decorView?.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )
        onDispose {
            if (isLeftDragging) {
                RemoteControlServer.sendMouseBtn("left", "up")
            }
            act?.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080D1A))
    ) {
        // 100% 全屏触摸板手势层（60fps 顺滑同步 + 向日葵逻辑：单击左键 / 双击右键 / 点两下第二下按住滑动=左键框选拖拽 / 双指滚轮）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(pointerSpeed) {
                    var lastTapUpMs = 0L
                    var pendingSingleClickJob: Job? = null
                    var longPressJob: Job? = null

                    awaitPointerEventScope {
                        var downPos = Offset.Zero
                        var lastPos = Offset.Zero
                        var moved = false
                        var secondTapArmed = false
                        var dragHeld = false
                        var longFired = false
                        var twoFingerMode = false
                        var twoFingerMoved = false
                        var lastTwoY = 0f
                        var scrollAccum = 0f

                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.filter { it.pressed }

                            when (event.type) {
                                PointerEventType.Press -> {
                                    if (active.size >= 2) {
                                        twoFingerMode = true
                                        twoFingerMoved = false
                                        lastTwoY = (active[0].position.y + active[1].position.y) * 0.5f
                                        scrollAccum = 0f
                                        pendingSingleClickJob?.cancel()
                                        longPressJob?.cancel()
                                        if (dragHeld) {
                                            dragHeld = false
                                            isLeftDragging = false
                                            RemoteControlServer.sendMouseBtn("left", "up")
                                        }
                                    } else if (active.size == 1) {
                                        val p = active[0].position
                                        downPos = p
                                        lastPos = p
                                        fingerX = p.x
                                        fingerY = p.y
                                        isTouching = true
                                        moved = false
                                        longFired = false
                                        twoFingerMode = false

                                        val now = SystemClock.uptimeMillis()
                                        if (now - lastTapUpMs <= 260L) {
                                            // Second tap down within 260ms: cancel pending single left click
                                            pendingSingleClickJob?.cancel()
                                            secondTapArmed = true
                                        } else {
                                            secondTapArmed = false
                                        }

                                        longPressJob?.cancel()
                                        longPressJob = scope.launch {
                                            delay(440L)
                                            if (!moved && !twoFingerMode && isTouching && !dragHeld) {
                                                longFired = true
                                                dragHeld = true
                                                isLeftDragging = true
                                                vibe(32L)
                                                RemoteControlServer.sendMouseBtn("left", "down")
                                                showPopup("✦ 左键按住 · 滑动选字/拖拽")
                                            }
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                }

                                PointerEventType.Move -> {
                                    if (active.size >= 2) {
                                        twoFingerMode = true
                                        val midY = (active[0].position.y + active[1].position.y) * 0.5f
                                        val dy = midY - lastTwoY
                                        lastTwoY = midY
                                        if (abs(dy) > 2f) {
                                            twoFingerMoved = true
                                            scrollAccum += dy
                                            val steps = (scrollAccum / 14f).toInt()
                                            if (steps != 0) {
                                                scrollAccum -= steps * 14f
                                                RemoteControlServer.sendScroll(steps * 40, false)
                                            }
                                        }
                                    } else if (active.size == 1 && !twoFingerMode) {
                                        val p = active[0].position
                                        val dx = p.x - lastPos.x
                                        val dy = p.y - lastPos.y
                                        lastPos = p
                                        fingerX = p.x
                                        fingerY = p.y

                                        if (!moved && (abs(p.x - downPos.x) > 9f || abs(p.y - downPos.y) > 9f)) {
                                            moved = true
                                            longPressJob?.cancel()
                                            // 核心向日葵选字逻辑：第一下轻点抬起后，第二下按下立刻滑动 -> 自动按住左键拖拽/选文字！
                                            if (secondTapArmed && !dragHeld) {
                                                dragHeld = true
                                                isLeftDragging = true
                                                secondTapArmed = false
                                                lastTapUpMs = 0L
                                                vibe(24L)
                                                RemoteControlServer.sendMouseBtn("left", "down")
                                                showPopup("✦ 左键按住 · 选字/拖拽中")
                                            }
                                        }

                                        if (moved) {
                                            val dist = sqrt(dx * dx + dy * dy)
                                            val accel = when {
                                                dist > 18f -> 1.48f
                                                dist > 8f -> 1.18f
                                                else -> 1.0f
                                            }
                                            val mx = (dx * pointerSpeed * accel).roundToInt()
                                            val my = (dy * pointerSpeed * accel).roundToInt()
                                            if (mx != 0 || my != 0) {
                                                RemoteControlServer.sendMouseMoveRel(mx, my)
                                            }
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                }

                                PointerEventType.Release -> {
                                    if (active.isEmpty()) {
                                        isTouching = false
                                        longPressJob?.cancel()

                                        if (dragHeld) {
                                            dragHeld = false
                                            isLeftDragging = false
                                            RemoteControlServer.sendMouseBtn("left", "up")
                                            if (longFired && !moved) {
                                                // 长按原地抬起 -> 右键
                                                vibe(24L)
                                                RemoteControlServer.sendMouseBtn("right", "click")
                                                showPopup("✓ 右键")
                                            } else {
                                                vibe(14L)
                                                showPopup("✓ 已松开左键")
                                            }
                                        } else if (twoFingerMode) {
                                            if (!twoFingerMoved) {
                                                vibe(20L)
                                                RemoteControlServer.sendMouseBtn("right", "click")
                                                showPopup("✓ 双指右键")
                                            }
                                        } else if (!moved && !longFired) {
                                            if (secondTapArmed) {
                                                // 快速双击抬起 -> 右键
                                                secondTapArmed = false
                                                lastTapUpMs = 0L
                                                pendingSingleClickJob?.cancel()
                                                vibe(22L)
                                                RemoteControlServer.sendMouseBtn("right", "click")
                                                showPopup("✓ 双击右键")
                                            } else {
                                                // 单击等待 220ms 窗口确认不是双击或双击拖拽
                                                lastTapUpMs = SystemClock.uptimeMillis()
                                                pendingSingleClickJob?.cancel()
                                                pendingSingleClickJob = scope.launch {
                                                    delay(220L)
                                                    vibe(14L)
                                                    RemoteControlServer.sendMouseBtn("left", "click")
                                                    showPopup("✓ 左键")
                                                }
                                            }
                                        }
                                        secondTapArmed = false
                                        twoFingerMode = false
                                    }
                                    event.changes.forEach { it.consume() }
                                }

                                else -> {}
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawLine(Color(0xFF1E293B), Offset(24f, h * 0.5f), Offset(w - 24f, h * 0.5f), strokeWidth = 1.5f)
                drawLine(Color(0xFF1E293B), Offset(w * 0.5f, 84f), Offset(w * 0.5f, h - 24f), strokeWidth = 1.5f)

                if (isTouching && fingerX >= 0f && fingerY >= 0f) {
                    val ringColor = if (isLeftDragging) Color(0xFF22C55E) else Color(0xAA38BDF8)
                    drawCircle(ringColor, radius = if (isLeftDragging) 26f else 20f, center = Offset(fingerX, fingerY), style = Stroke(width = 3f))
                    val path = Path().apply {
                        moveTo(fingerX, fingerY)
                        lineTo(fingerX, fingerY + 32f)
                        lineTo(fingerX + 8f, fingerY + 25f)
                        lineTo(fingerX + 14f, fingerY + 37f)
                        lineTo(fingerX + 19f, fingerY + 34f)
                        lineTo(fingerX + 13f, fingerY + 23f)
                        lineTo(fingerX + 23f, fingerY + 23f)
                        close()
                    }
                    drawPath(path, color = Color(0xFFF8FAFC))
                    drawPath(path, color = if (isLeftDragging) Color(0xFF16A34A) else Color(0xFF0284C7), style = Stroke(width = 2.4f))
                }
            }
        }

        // 左上角极简状态与手势提示
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp, top = 14.dp)
        ) {
            Text(
                text = if (isLeftDragging) "全屏触摸板 · 左键选字拖拽中" else "全屏电脑触摸板 (60Hz)",
                color = if (isLeftDragging) Color(0xFF4ADE80) else Color(0xFF38BDF8),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "单击左键 · 双击右键 · 点两下第二下滑动=选字 · 摇晃切向日葵",
                color = Color(0xFF94A3B8),
                fontSize = 10.sp
            )
        }

        // 右上角极简切换/返回按钮
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 12.dp, top = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC1E293B))
                    .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(8.dp))
                    .clickable { onSwitchToSunflower() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("向日葵", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC1E293B))
                    .border(1.dp, Color(0xFF34D399), RoundedCornerShape(8.dp))
                    .clickable { onSwitchToMedia() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("影音", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC1E293B))
                    .border(1.dp, Color(0xFFF87171), RoundedCornerShape(8.dp))
                    .clickable { onExitToMain() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("← 返回", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 中上方手势反馈气泡
        if (popupText.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 74.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xE80F172A))
                    .border(1.5.dp, if (isLeftDragging) Color(0xFF22C55E) else Color(0xFF38BDF8), RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(popupText, color = Color(0xFFF8FAFC), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

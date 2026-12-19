package com.pockethub.remote

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private fun computeSunflowerDiff(oldStr: String, newStr: String): Pair<Int, String> {
    var i = 0
    val minLen = minOf(oldStr.length, newStr.length)
    while (i < minLen && oldStr[i] == newStr[i]) i++
    if (i > 0 && i < oldStr.length && Character.isLowSurrogate(oldStr[i])) i--
    val delCount = Character.codePointCount(oldStr, i, oldStr.length)
    return delCount to newStr.substring(i)
}

@Composable
internal fun SunflowerRemoteView(
    p: RemotePalette,
    lanIp: String,
    onSwitchToTouchpad: () -> Unit,
    onCheckUpdate: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var frameTick by remember { mutableIntStateOf(0) }
    var statusTick by remember { mutableIntStateOf(0) }

    var qualityMode by remember { mutableStateOf(prefs.getString("rd_quality_mode", "fast") ?: "fast") }
    var pointerMode by remember { mutableStateOf(prefs.getBoolean("rd_pointer_mode", true)) }
    var dragHoldActive by remember { mutableStateOf(false) }

    var viewScale by remember { mutableFloatStateOf(1f) }
    var viewPanX by remember { mutableFloatStateOf(0f) }
    var viewPanY by remember { mutableFloatStateOf(0f) }

    var imeOpen by remember { mutableStateOf(false) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var lastSyncedText by remember { mutableStateOf("") }
    var lastInputAtMs by remember { mutableLongStateOf(0L) }

    var showMenu by remember { mutableStateOf(false) }
    var showGestureGuide by remember { mutableStateOf(false) }
    var showLatencyDiag by remember { mutableStateOf(false) }
    var confirmPowerAction by remember { mutableStateOf<String?>(null) }
    var actionToast by remember { mutableStateOf("") }

    var diagSamples by remember { mutableStateOf<List<Long>>(emptyList()) }
    var diagRunning by remember { mutableStateOf(false) }

    fun showBriefTip(msg: String) {
        actionToast = msg
        scope.launch {
            delay(1200L)
            if (actionToast == msg) actionToast = ""
        }
    }

    DisposableEffect(Unit) {
        val fListener: () -> Unit = { frameTick += 1 }
        val sListener: () -> Unit = { statusTick += 1 }
        RemoteStreamServer.addListener(fListener)
        RemoteControlServer.addStatusListener(sListener)
        RemoteControlServer.sendStreamCmd(true, qualityMode)
        onDispose {
            if (dragHoldActive) RemoteControlServer.sendMouseBtn("left", "up")
            RemoteControlServer.sendStreamCmd(false, qualityMode)
            RemoteStreamServer.removeListener(fListener)
            RemoteControlServer.removeStatusListener(sListener)
        }
    }

    LaunchedEffect(qualityMode) {
        while (true) {
            if (RemoteControlServer.connectedCount() > 0) {
                RemoteControlServer.sendStreamCmd(true, qualityMode)
                RemoteControlServer.sendRttPing()
            }
            delay(2_000L)
        }
    }

    LaunchedEffect(lastInputAtMs) {
        if (lastInputAtMs == 0L) return@LaunchedEffect
        delay(6_000L)
        if (textValue.text.isNotEmpty() && textValue.composition == null) {
            textValue = TextFieldValue("")
            lastSyncedText = ""
        }
    }

    val isConnected = remember(statusTick) { RemoteControlServer.connectedCount() > 0 }
    val rttMs = remember(statusTick) { RemoteControlServer.lastRttMs }
    val bmp = remember(frameTick) { RemoteStreamServer.latestBitmap }
    val fps = remember(frameTick) { RemoteStreamServer.currentFps }
    val curX = remember(frameTick) { RemoteStreamServer.cursorNormX }
    val curY = remember(frameTick) { RemoteStreamServer.cursorNormY }

    val rttColor = when {
        !isConnected -> Color(0xFFEF4444)
        rttMs in 0..30 -> Color(0xFF22C55E)
        rttMs in 31..80 -> Color(0xFFF59E0B)
        else -> Color(0xFFEF4444)
    }
    val modeLabel = when (qualityMode) {
        "game" -> "游戏"
        "balanced" -> "均衡"
        else -> "极速"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070B14))
            .imePadding()
    ) {
        BasicTextField(
            value = textValue,
            onValueChange = { newVal ->
                textValue = newVal
                lastInputAtMs = System.currentTimeMillis()
                val (delCount, insText) = computeSunflowerDiff(lastSyncedText, newVal.text)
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

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(pointerMode, viewScale, viewPanX, viewPanY, dragHoldActive) {
                    var lastTapUpTime = 0L
                    var lastTapPos = Offset.Zero
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val downTime = System.currentTimeMillis()
                        val startPos = firstDown.position
                        var prevPos = startPos
                        var moved = false
                        var multiTouchUsed = false
                        var twoFingerMoved = false
                        var longPressFired = false
                        var touchDraggingLeft = false
                        var prevTwoDist = 0f
                        var prevTwoMidY = 0f
                        var scrollAccum = 0f

                        val isDoubleHoldDrag = pointerMode && (downTime - lastTapUpTime < 280L) &&
                            hypot(startPos.x - lastTapPos.x, startPos.y - lastTapPos.y) < 90f

                        if (isDoubleHoldDrag) {
                            RemoteControlServer.sendMouseBtn("left", "down")
                            touchDraggingLeft = true
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.filter { it.pressed }
                            if (active.isEmpty()) break

                            if (active.size >= 2) {
                                multiTouchUsed = true
                                val p0 = active[0].position
                                val p1 = active[1].position
                                val dist = hypot(p1.x - p0.x, p1.y - p0.y)
                                val midY = (p0.y + p1.y) / 2f

                                if (prevTwoDist > 0f) {
                                    val dDist = dist - prevTwoDist
                                    val dMidY = midY - prevTwoMidY
                                    if (abs(dDist) > 12f) {
                                        twoFingerMoved = true
                                        viewScale = (viewScale * (dist / prevTwoDist)).coerceIn(1f, 3f)
                                        if (viewScale <= 1.02f) { viewPanX = 0f; viewPanY = 0f }
                                    } else if (abs(dMidY) > 2.5f) {
                                        twoFingerMoved = true
                                        scrollAccum += dMidY * 3.0f
                                        val delta = scrollAccum.roundToInt()
                                        if (abs(delta) >= 8) {
                                            RemoteControlServer.sendScroll(delta)
                                            scrollAccum -= delta
                                        }
                                    }
                                }
                                prevTwoDist = dist
                                prevTwoMidY = midY
                                active.forEach { it.consume() }
                            } else if (!multiTouchUsed) {
                                val cur = active[0]
                                val delta = cur.position - prevPos
                                val totalDist = hypot(cur.position.x - startPos.x, cur.position.y - startPos.y)

                                if (!moved && !longPressFired && !touchDraggingLeft &&
                                    System.currentTimeMillis() - downTime >= 420L && totalDist < 18f
                                ) {
                                    longPressFired = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (!pointerMode) {
                                        val nx = ((cur.position.x - viewPanX) / (size.width * viewScale)).coerceIn(0f, 1f)
                                        val ny = ((cur.position.y - viewPanY) / (size.height * viewScale)).coerceIn(0f, 1f)
                                        RemoteControlServer.sendMouseMoveAbs(nx, ny)
                                    }
                                    RemoteControlServer.sendMouseBtn("right", "click")
                                    showBriefTip("右键单击")
                                }

                                if (totalDist > 12f) moved = true

                                if (moved && !longPressFired) {
                                    if (pointerMode) {
                                        val dx = (delta.x * 1.45f).roundToInt()
                                        val dy = (delta.y * 1.45f).roundToInt()
                                        if (dx != 0 || dy != 0) RemoteControlServer.sendMouseMoveRel(dx, dy)
                                    } else {
                                        val nx = ((cur.position.x - viewPanX) / (size.width * viewScale)).coerceIn(0f, 1f)
                                        val ny = ((cur.position.y - viewPanY) / (size.height * viewScale)).coerceIn(0f, 1f)
                                        if (!touchDraggingLeft) {
                                            RemoteControlServer.sendMouseMoveAbs(nx, ny)
                                            RemoteControlServer.sendMouseBtn("left", "down")
                                            touchDraggingLeft = true
                                        } else {
                                            RemoteControlServer.sendMouseMoveAbs(nx, ny)
                                        }
                                    }
                                }
                                prevPos = cur.position
                                cur.consume()
                            }
                        }

                        val upTime = System.currentTimeMillis()
                        if (touchDraggingLeft) {
                            RemoteControlServer.sendMouseBtn("left", "up")
                        } else if (multiTouchUsed) {
                            if (!twoFingerMoved && (upTime - downTime) < 350L) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                RemoteControlServer.sendMouseBtn("right", "click")
                                showBriefTip("双指右键")
                            }
                        } else if (!moved && !longPressFired) {
                            if (!pointerMode) {
                                val nx = ((startPos.x - viewPanX) / (size.width * viewScale)).coerceIn(0f, 1f)
                                val ny = ((startPos.y - viewPanY) / (size.height * viewScale)).coerceIn(0f, 1f)
                                RemoteControlServer.sendMouseMoveAbs(nx, ny)
                            }
                            if (upTime - lastTapUpTime < 280L &&
                                hypot(startPos.x - lastTapPos.x, startPos.y - lastTapPos.y) < 80f
                            ) {
                                RemoteControlServer.sendMouseBtn("left", "click")
                                lastTapUpTime = 0L
                            } else {
                                RemoteControlServer.sendMouseBtn("left", "click")
                                lastTapUpTime = upTime
                                lastTapPos = startPos
                            }
                        }
                    }
                }
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "远程桌面",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = viewScale,
                            scaleY = viewScale,
                            translationX = viewPanX,
                            translationY = viewPanY
                        )
                )

                if (pointerMode) {
                    val density = LocalDensity.current
                    val wPx = with(density) { maxWidth.toPx() }
                    val hPx = with(density) { maxHeight.toPx() }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val px = curX * wPx * viewScale + viewPanX
                        val py = curY * hPx * viewScale + viewPanY
                        val path = Path().apply {
                            moveTo(px, py)
                            lineTo(px, py + 30f)
                            lineTo(px + 9f, py + 23f)
                            lineTo(px + 18f, py + 34f)
                            lineTo(px + 22f, py + 31f)
                            lineTo(px + 14f, py + 20f)
                            lineTo(px + 24f, py + 20f)
                            close()
                        }
                        drawPath(path, color = Color.White)
                        drawPath(path, color = Color.Black, style = Stroke(width = 2.5f))
                    }
                }
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isConnected) "正在接收电脑画面..." else "等待电脑 PocketHubInput v1.1.0 自动直连",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "本机局域网 IP：$lanIp · 端口 8099/8100",
                        fontSize = 12.sp,
                        color = Color(0xFF94A3B8)
                    )
                }
            }
        }

        // 左上角：实时延迟/帧率/VPN路由状态胶囊
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xAA0F172A))
                .border(1.dp, rttColor.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                .clickable { showLatencyDiag = true }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(rttColor))
            Text(
                text = when {
                    !isConnected -> "未连接"
                    rttMs >= 0 -> "${rttMs}ms · ${fps}fps · $modeLabel · ${if (pointerMode) "指针" else "触控"}"
                    else -> "已连 · ${fps}fps · $modeLabel"
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }

        // 右上角：一键切回「滑板直输」系统
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xAA0F172A))
                .border(1.dp, p.green.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                .clickable { onSwitchToTouchpad() }
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text("⌨ 切滑板", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.green)
        }

        if (actionToast.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC0F172A))
                    .border(1.dp, p.cyan, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(actionToast, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
            }
        }

        // 右下角：向日葵同款悬浮控制区（左键拖拽 + 输入法 + 向日葵菜单）
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (pointerMode) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (dragHoldActive) p.amber.copy(alpha = 0.9f) else Color(0xBB0F172A))
                        .border(1.5.dp, if (dragHoldActive) Color.White else p.amber.copy(alpha = 0.7f), CircleShape)
                        .clickable {
                            dragHoldActive = !dragHoldActive
                            RemoteControlServer.sendMouseBtn("left", if (dragHoldActive) "down" else "up")
                            showBriefTip(if (dragHoldActive) "左键已按住（可拖窗/框选）" else "已松开左键")
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (dragHoldActive) "拖中" else "拖拽",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (dragHoldActive) Color.Black else p.amber
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(if (imeOpen) p.cyan.copy(alpha = 0.9f) else Color(0xCC0F172A))
                    .border(1.5.dp, if (imeOpen) Color.White else p.cyan, CircleShape)
                    .clickable {
                        if (imeOpen) {
                            imeOpen = false
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        } else {
                            imeOpen = true
                            try { focusRequester.requestFocus() } catch (_: Throwable) {}
                            keyboardController?.show()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("⌨", fontSize = 18.sp, color = if (imeOpen) Color.Black else Color.White)
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color(0xDD0284C7))
                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                    .clickable { showMenu = true },
                contentAlignment = Alignment.Center
            ) {
                Text("☰", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }

    // 向日葵同款功能菜单弹窗
    if (showMenu) {
        AlertDialog(
            onDismissRequest = { showMenu = false },
            containerColor = p.card,
            title = { Text("向日葵控屏菜单（v${BuildConfig.VERSION_NAME}）", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("流畅度与画质模式", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("fast" to "极速模式", "game" to "游戏模式", "balanced" to "均衡模式").forEach { (k, label) ->
                            val sel = qualityMode == k
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.cyan.copy(alpha = 0.2f) else p.cardInner)
                                    .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        qualityMode = k
                                        prefs.edit().putString("rd_quality_mode", k).apply()
                                        RemoteControlServer.sendStreamCmd(true, k)
                                        showBriefTip("已切换：$label")
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain)
                            }
                        }
                    }

                    Text("操控模式", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(true to "指针模式（不挡视线）", false to "触控模式（指哪点哪）").forEach { (isPtr, label) ->
                            val sel = pointerMode == isPtr
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.green.copy(alpha = 0.2f) else p.cardInner)
                                    .border(1.dp, if (sel) p.green else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        pointerMode = isPtr
                                        prefs.edit().putBoolean("rd_pointer_mode", isPtr).apply()
                                        showBriefTip(if (isPtr) "已切指针模式" else "已切触控模式")
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.green else p.textMain)
                            }
                        }
                    }

                    Text("系统快捷控制", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SfMenuBtn("截屏复制", p.amber, p, Modifier.weight(1f)) {
                            RemoteControlServer.sendSysCmd("SCREENSHOT_FULL")
                            showMenu = false
                            showBriefTip("已截全屏并复制")
                        }
                        SfMenuBtn("返回桌面", p.cyan, p, Modifier.weight(1f)) {
                            RemoteControlServer.sendSysCmd("SHOW_DESKTOP")
                            showMenu = false
                        }
                        SfMenuBtn("锁定桌面", p.purple, p, Modifier.weight(1f)) {
                            RemoteControlServer.sendSysCmd("LOCK_PC")
                            showMenu = false
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SfMenuBtn("开启声音", p.textSub, p, Modifier.weight(1f)) {
                            Toast.makeText(context, "音频串流将在下个小包加入，当前专注最低画面延迟", Toast.LENGTH_SHORT).show()
                        }
                        SfMenuBtn("VPN测延迟", p.green, p, Modifier.weight(1f)) {
                            showMenu = false
                            showLatencyDiag = true
                        }
                        SfMenuBtn("手势指南", p.cyan, p, Modifier.weight(1f)) {
                            showMenu = false
                            showGestureGuide = true
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SfMenuBtn("还原缩放", p.textMain, p, Modifier.weight(1f)) {
                            viewScale = 1f; viewPanX = 0f; viewPanY = 0f
                            showMenu = false
                        }
                        SfMenuBtn("重启电脑", Color(0xFFF59E0B), p, Modifier.weight(1f)) {
                            showMenu = false
                            confirmPowerAction = "REBOOT_PC"
                        }
                        SfMenuBtn("关机", Color(0xFFEF4444), p, Modifier.weight(1f)) {
                            showMenu = false
                            confirmPowerAction = "SHUTDOWN_PC"
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SfMenuBtn("切到滑板直输", p.green, p, Modifier.weight(1f)) {
                            showMenu = false
                            onSwitchToTouchpad()
                        }
                        SfMenuBtn("秒速检查更新", p.cyan, p, Modifier.weight(1f)) {
                            showMenu = false
                            onCheckUpdate()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMenu = false }) {
                    Text("关闭菜单", color = p.cyan, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showGestureGuide) {
        AlertDialog(
            onDismissRequest = { showGestureGuide = false },
            containerColor = p.card,
            title = { Text("向日葵同款手势指南", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("• 单指单击：鼠标左键单击", fontSize = 13.sp, color = p.textMain)
                    Text("• 单指双击：鼠标左键双击", fontSize = 13.sp, color = p.textMain)
                    Text("• 单指长按：鼠标右键单击", fontSize = 13.sp, color = p.textMain)
                    Text("• 双指同时单击：鼠标右键单击", fontSize = 13.sp, color = p.textMain)
                    Text("• 触控模式单指移动 / 指针模式双击按住拖动（或点右下角「拖拽」）：左键框选多选 / 移窗", fontSize = 13.sp, color = p.textMain)
                    Text("• 双指同时上下滑动：鼠标滚轮滚动页面", fontSize = 13.sp, color = p.textMain)
                    Text("• 双指捏合：放大 / 缩小桌面画面", fontSize = 13.sp, color = p.textMain)
                }
            },
            confirmButton = {
                TextButton(onClick = { showGestureGuide = false }) {
                    Text("知道了", color = p.cyan, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showLatencyDiag) {
        AlertDialog(
            onDismissRequest = { showLatencyDiag = false },
            containerColor = p.card,
            title = { Text("VPN 与局域网延迟体检", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "实时 RTT：${if (rttMs >= 0) "${rttMs} ms" else "未测到"} · 实时帧率：${fps} fps",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = rttColor
                    )
                    val verdict = when {
                        !isConnected -> "当前未连接电脑，请确认双方在同一 Wi-Fi 且电脑已开 PocketHubInput v1.1.0。"
                        rttMs in 0..25 -> "✅ 局域网直连极速通道（未走 VPN 绕道），延迟极低！"
                        rttMs in 26..75 -> "⚠ 延迟偏高，可能是 Wi-Fi 信号波动或代理规则影响了局域网。"
                        else -> "❌ 延迟过高（疑似被 VPN/Clash TUN 劫持局域网流量）！请在代理软件开启「绕过局域网 (Bypass LAN / 192.168.0.0/16)」。"
                    }
                    Text(verdict, fontSize = 12.sp, color = p.textSub)
                    if (diagSamples.isNotEmpty()) {
                        val avg = diagSamples.average().roundToInt()
                        Text("连测 5 次：${diagSamples.joinToString("ms, ")}ms（平均 ${avg}ms）", fontSize = 12.sp, color = p.cyan)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.cyan.copy(alpha = 0.16f))
                            .border(1.dp, p.cyan, RoundedCornerShape(8.dp))
                            .clickable(enabled = !diagRunning && isConnected) {
                                diagRunning = true
                                diagSamples = emptyList()
                                scope.launch {
                                    val list = mutableListOf<Long>()
                                    repeat(5) {
                                        RemoteControlServer.sendRttPing()
                                        delay(280L)
                                        if (RemoteControlServer.lastRttMs >= 0) list.add(RemoteControlServer.lastRttMs)
                                    }
                                    diagSamples = list
                                    diagRunning = false
                                }
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (diagRunning) "正在连测 5 次..." else "立即连测 5 次延迟（核验 VPN 组合）",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.cyan
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLatencyDiag = false }) {
                    Text("关闭", color = p.cyan)
                }
            }
        )
    }

    val pwr = confirmPowerAction
    if (pwr != null) {
        val label = if (pwr == "REBOOT_PC") "重启电脑" else "关闭电脑"
        AlertDialog(
            onDismissRequest = { confirmPowerAction = null },
            containerColor = p.card,
            title = { Text("确认$label？", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF87171)) },
            text = { Text("电脑将在 3 秒后执行「$label」，请确认重要文件已保存。", fontSize = 13.sp, color = p.textSub) },
            confirmButton = {
                TextButton(onClick = {
                    RemoteControlServer.sendSysCmd(pwr)
                    confirmPowerAction = null
                    showBriefTip("已发送：$label")
                }) {
                    Text("确认执行", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPowerAction = null }) {
                    Text("取消", color = p.textSub)
                }
            }
        )
    }
}

@Composable
private fun SfMenuBtn(label: String, accent: Color, p: RemotePalette, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(p.cardInner)
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent, maxLines = 1)
    }
}

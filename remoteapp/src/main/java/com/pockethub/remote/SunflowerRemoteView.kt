package com.pockethub.remote

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private fun computeSunflowerDiff(oldStr: String, newStr: String): Pair<Int, String> {
    var i = 0
    val minLen = minOf(oldStr.length, newStr.length)
    while (i < minLen && oldStr[i] == newStr[i]) i++
    if (i > 0 && i < oldStr.length && Character.isLowSurrogate(oldStr[i])) i--
    val delCount = Character.codePointCount(oldStr, i, oldStr.length)
    return delCount to newStr.substring(i)
}

private data class VideoRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

private fun computeVideoRect(
    canvasW: Float,
    canvasH: Float,
    vidW: Int,
    vidH: Int,
    scale: Float,
    panX: Float,
    panY: Float
): VideoRect {
    if (canvasW <= 0f || canvasH <= 0f) return VideoRect(0f, 0f, 1f, 1f)
    val aspect = if (vidW > 0 && vidH > 0) vidW.toFloat() / vidH.toFloat() else (16f / 9f)
    val baseW: Float
    val baseH: Float
    if (canvasW / canvasH > aspect) {
        baseH = canvasH
        baseW = canvasH * aspect
    } else {
        baseW = canvasW
        baseH = canvasW / aspect
    }
    val w = baseW * scale
    val h = baseH * scale
    val left = (canvasW - w) * 0.5f + panX
    val top = (canvasH - h) * 0.5f + panY
    return VideoRect(left, top, w, h)
}

// 放大后光标防丢失 + 四周边缘自动推屏跟随：光标始终保持在可见屏幕范围内，靠近上下左右边缘自动平移画面
private fun followCursorInViewport(
    canvasW: Float,
    canvasH: Float,
    vidW: Int,
    vidH: Int,
    scale: Float,
    panX: Float,
    panY: Float,
    cursorNx: Float,
    cursorNy: Float
): Pair<Float, Float> {
    if (scale <= 1.01f || canvasW <= 0f || canvasH <= 0f) return 0f to 0f
    val rect = computeVideoRect(canvasW, canvasH, vidW, vidH, scale, panX, panY)
    val maxPanX = ((rect.width - canvasW) * 0.5f).coerceAtLeast(0f)
    val maxPanY = ((rect.height - canvasH) * 0.5f).coerceAtLeast(0f)
    val px = rect.left + cursorNx.coerceIn(0f, 1f) * rect.width
    val py = rect.top + cursorNy.coerceIn(0f, 1f) * rect.height
    val marginX = minOf(canvasW * 0.14f, 52f)
    val marginY = minOf(canvasH * 0.14f, 52f)

    var nextPanX = panX
    if (px < marginX) {
        nextPanX += (marginX - px)
    } else if (px > canvasW - marginX) {
        nextPanX -= (px - (canvasW - marginX))
    }

    var nextPanY = panY
    if (py < marginY) {
        nextPanY += (marginY - py)
    } else if (py > canvasH - marginY) {
        nextPanY -= (py - (canvasH - marginY))
    }

    return nextPanX.coerceIn(-maxPanX, maxPanX) to nextPanY.coerceIn(-maxPanY, maxPanY)
}

// 弹出输入法时自动把当前光标所在区域平滑居中到键盘上方的可见画布内（绝不被键盘遮挡或黑屏）
private fun centerCursorInViewport(
    canvasW: Float,
    canvasH: Float,
    vidW: Int,
    vidH: Int,
    scale: Float,
    cursorNx: Float,
    cursorNy: Float
): Pair<Float, Float> {
    if (canvasW <= 0f || canvasH <= 0f) return 0f to 0f
    val rect0 = computeVideoRect(canvasW, canvasH, vidW, vidH, scale, 0f, 0f)
    val maxPanX = ((rect0.width - canvasW) * 0.5f).coerceAtLeast(0f)
    val maxPanY = ((rect0.height - canvasH) * 0.5f).coerceAtLeast(0f)
    val curPx0 = rect0.left + cursorNx.coerceIn(0f, 1f) * rect0.width
    val curPy0 = rect0.top + cursorNy.coerceIn(0f, 1f) * rect0.height
    val desiredPanX = (canvasW * 0.5f - curPx0).coerceIn(-maxPanX, maxPanX)
    val desiredPanY = (canvasH * 0.5f - curPy0).coerceIn(-maxPanY, maxPanY)
    return desiredPanX to desiredPanY
}


@Composable
internal fun SunflowerRemoteView(
    p: RemotePalette,
    lanIp: String,
    onSwitchToTouchpad: () -> Unit,
    onCheckUpdate: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val prefs = remember { context.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var statusTick by remember { mutableIntStateOf(0) }
    var qualityMode by remember {
        mutableStateOf(
            when (val saved = prefs.getString("rd_quality_mode", "720p") ?: "720p") {
                "1080p", "720p", "360p", "240p" -> saved
                else -> "720p"
            }
        )
    }
    var targetFps by remember {
        mutableIntStateOf(
            when (val saved = prefs.getInt("rd_target_fps", 30)) {
                15, 30, 50, 60 -> saved
                else -> 30
            }
        )
    }
    var cursorScale by remember { mutableFloatStateOf(prefs.getFloat("rd_cursor_scale", 0.55f).coerceIn(0.35f, 1.4f)) }
    var pointerMode by remember { mutableStateOf(prefs.getBoolean("rd_pointer_mode", true)) }
    var isLandscape by remember { mutableStateOf(prefs.getBoolean("rd_landscape", false)) }
    var showWheelRing by remember { mutableStateOf(false) }
    var wheelAngleRad by remember { mutableFloatStateOf(-PI.toFloat() / 2f) }

    var viewScale by remember { mutableFloatStateOf(1f) }
    var viewPanX by remember { mutableFloatStateOf(0f) }
    var viewPanY by remember { mutableFloatStateOf(0f) }

    // 手机端常驻主导光标（100% 由手机端锁定位置，绝不因网络延迟/电脑卡顿回弹跳回电脑旧光标！）
    var localCurX by remember { mutableFloatStateOf(0.5f) }
    var localCurY by remember { mutableFloatStateOf(0.5f) }
    var localCurInitialized by remember { mutableStateOf(false) }

    var imeOpen by remember { mutableStateOf(false) }
    var imeEditRef by remember { mutableStateOf<EditText?>(null) }
    var lastSyncedText by remember { mutableStateOf("") }
    var lastInputAtMs by remember { mutableLongStateOf(0L) }
    var lastCanvasW by remember { mutableFloatStateOf(0f) }
    var lastCanvasH by remember { mutableFloatStateOf(0f) }

    var showMenu by remember { mutableStateOf(false) }
    var showGestureGuide by remember { mutableStateOf(false) }
    var showLatencyDiag by remember { mutableStateOf(false) }
    var confirmPowerAction by remember { mutableStateOf<String?>(null) }
    var actionToast by remember { mutableStateOf("") }

    var diagSamples by remember { mutableStateOf<List<Long>>(emptyList()) }
    var diagRunning by remember { mutableStateOf(false) }

    // 用 rememberUpdatedState 避免手势检测器在缩放/拖动/切模式时被重启打断！
    val curPointerMode by rememberUpdatedState(pointerMode)
    val curViewScale by rememberUpdatedState(viewScale)
    val curViewPanX by rememberUpdatedState(viewPanX)
    val curViewPanY by rememberUpdatedState(viewPanY)


    fun showBriefTip(msg: String) {
        actionToast = msg
        scope.launch {
            delay(1200L)
            if (actionToast == msg) actionToast = ""
        }
    }

    fun applyOrientation(land: Boolean) {
        isLandscape = land
        prefs.edit().putBoolean("rd_landscape", land).apply()
        activity?.requestedOrientation = if (land) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        // 向日葵控屏模式永久锁定横屏（支持左横/右横重力自动旋转）
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val sListener: () -> Unit = { statusTick += 1 }
        RemoteControlServer.addStatusListener(sListener)
        RemoteControlServer.sendStreamCmd(true, qualityMode, targetFps)
        val lcObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // 从后台切回时立刻踢掉半开旧流并重发拉流指令，彻底根治后台回来画面卡死不动！
                RemoteStreamServer.kickReconnect()
                RemoteControlServer.sendStreamCmd(true, qualityMode, targetFps)
                statusTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(lcObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lcObserver)
            RemoteControlServer.sendStreamCmd(false, qualityMode, targetFps)
            RemoteControlServer.removeStatusListener(sListener)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    val isConnected = remember(statusTick) { RemoteControlServer.connectedCount() > 0 }
    val rttMs = remember(statusTick) { RemoteControlServer.lastRttMs }

    val cloudSyncTick = CloudSyncManager.syncVersionTick.intValue
    LaunchedEffect(cloudSyncTick) {
        if (cloudSyncTick <= 0) return@LaunchedEffect
        val savedQ = prefs.getString("rd_quality_mode", "720p") ?: "720p"
        if (savedQ in listOf("1080p", "720p", "360p", "240p")) qualityMode = savedQ
        cursorScale = prefs.getFloat("rd_cursor_scale", 0.55f).coerceIn(0.35f, 1.4f)
        pointerMode = prefs.getBoolean("rd_pointer_mode", true)
    }

    // 连接状态、画质或帧率切换时下发 stream_cmd；同时带 3 秒卡死自愈看门狗
    LaunchedEffect(isConnected, qualityMode, targetFps) {
        if (isConnected) {
            RemoteControlServer.sendStreamCmd(true, qualityMode, targetFps)
            if (!localCurInitialized) {
                localCurX = RemoteStreamServer.cursorNormXState.floatValue.coerceIn(0f, 1f)
                localCurY = RemoteStreamServer.cursorNormYState.floatValue.coerceIn(0f, 1f)
                localCurInitialized = true
            }
            while (isConnected) {
                delay(1_800L)
                val lastMs = RemoteStreamServer.lastFrameAtMs
                if (lastMs > 0L && (System.currentTimeMillis() - lastMs) > 3_200L) {
                    RemoteStreamServer.kickReconnect()
                    RemoteControlServer.sendStreamCmd(true, qualityMode, targetFps)
                }
            }
        }
    }

    // 独立 2 秒测一次 RTT（轻量不干扰串流）
    LaunchedEffect(isConnected) {
        while (isConnected) {
            RemoteControlServer.sendRttPing()
            delay(2_000L)
        }
    }

    LaunchedEffect(lastInputAtMs) {
        if (lastInputAtMs == 0L) return@LaunchedEffect
        delay(6_000L)
        val ed = imeEditRef
        if (ed != null && ed.text.isNotEmpty()) {
            lastSyncedText = ""
            ed.setText("")
        }
    }

    // 弹出输入法或键盘撑起画布变矮时：自动把光标所在区域居中到键盘上方可见区，避免黑屏/看不到输入内容
    LaunchedEffect(imeOpen, lastCanvasW, lastCanvasH) {
        if (imeOpen && lastCanvasW > 10f && lastCanvasH > 10f) {
            val targetScale = if (viewScale < 1.35f) 1.55f else viewScale
            viewScale = targetScale
            val (cxPan, cyPan) = centerCursorInViewport(
                lastCanvasW, lastCanvasH,
                RemoteStreamServer.streamWidthState.intValue,
                RemoteStreamServer.streamHeightState.intValue,
                targetScale, localCurX, localCurY
            )
            viewPanX = cxPan
            viewPanY = cyPan
        }
    }

    val rttColor = when {
        !isConnected -> Color(0xFFEF4444)
        rttMs in 0..30 -> Color(0xFF22C55E)
        rttMs in 31..80 -> Color(0xFFF59E0B)
        else -> Color(0xFFEF4444)
    }
    val modeLabel = when (qualityMode) {
        "1080p" -> "1080P"
        "720p" -> "720P"
        "360p" -> "360P"
        "240p" -> "240P"
        else -> "720P"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050810))
            .imePadding()
    ) {
        // 原生 1dp EditText 强制禁用横屏全屏输入法（IME_FLAG_NO_EXTRACT_UI），彻底杜绝弹键盘黑屏遮挡画面！
        AndroidView(
            factory = { ctx ->
                EditText(ctx).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setTextColor(android.graphics.Color.TRANSPARENT)
                    isCursorVisible = false
                    isSingleLine = true
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            val curStr = s?.toString() ?: ""
                            if (curStr == lastSyncedText) return
                            lastInputAtMs = System.currentTimeMillis()
                            val (delCount, insText) = computeSunflowerDiff(lastSyncedText, curStr)
                            if (delCount > 0 || insText.isNotEmpty()) {
                                RemoteControlServer.sendDiff(delCount, insText)
                                lastSyncedText = curStr
                            }
                        }
                    })
                    imeEditRef = this
                }
            },
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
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
                        var prevTwoMid = Offset.Zero
                        var scrollAccum = 0f

                        // 长按 300ms：按住鼠标左键进入拖动模式（直接滑动挪动窗口/框选，松手自动释放左键）
                        val longPressJob: Job = scope.launch {
                            delay(300L)
                            if (!moved && !multiTouchUsed && !touchDraggingLeft) {
                                touchDraggingLeft = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (!curPointerMode) {
                                    val rect = computeVideoRect(
                                        size.width.toFloat(), size.height.toFloat(),
                                        RemoteStreamServer.streamWidthState.intValue,
                                        RemoteStreamServer.streamHeightState.intValue,
                                        curViewScale, curViewPanX, curViewPanY
                                    )
                                    val nx = ((startPos.x - rect.left) / rect.width).coerceIn(0f, 1f)
                                    val ny = ((startPos.y - rect.top) / rect.height).coerceIn(0f, 1f)
                                    localCurX = nx; localCurY = ny; localCurInitialized = true
                                    RemoteControlServer.sendMouseMoveAbs(nx, ny, immediate = true)
                                } else {
                                    RemoteControlServer.sendMouseMoveAbs(localCurX, localCurY, immediate = true)
                                }
                                RemoteControlServer.sendMouseBtn("left", "down")
                                showBriefTip("✊ 已按住左键（直接滑动拖窗，松手释放）")
                            }
                        }

                        val isDoubleHoldDrag = curPointerMode && (downTime - lastTapUpTime < 260L) &&
                            hypot(startPos.x - lastTapPos.x, startPos.y - lastTapPos.y) < 85f

                        if (isDoubleHoldDrag) {
                            longPressJob.cancel()
                            RemoteControlServer.sendMouseMoveAbs(localCurX, localCurY, immediate = true)
                            RemoteControlServer.sendMouseBtn("left", "down")
                            touchDraggingLeft = true
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.filter { it.pressed }
                            if (active.isEmpty()) break

                            if (active.size >= 2) {
                                if (!multiTouchUsed) {
                                    multiTouchUsed = true
                                    longPressJob.cancel()
                                }
                                val p0 = active[0].position
                                val p1 = active[1].position
                                val dist = hypot(p1.x - p0.x, p1.y - p0.y)
                                val mid = Offset((p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f)

                                if (prevTwoDist > 10f) {
                                    val dDist = dist - prevTwoDist
                                    val dMidX = mid.x - prevTwoMid.x
                                    val dMidY = mid.y - prevTwoMid.y
                                    val isPureScrollAt1x = curViewScale <= 1.02f && abs(dDist) < 5f &&
                                        abs(dMidY) > abs(dMidX) * 1.4f && abs(dMidY) > 2.2f
                                    if (isPureScrollAt1x) {
                                        // 1x 未放大状态下双指纯粹上下滑动 = 电脑滚轮滚动
                                        twoFingerMoved = true
                                        scrollAccum += dMidY * 3.2f
                                        val delta = scrollAccum.roundToInt()
                                        if (abs(delta) >= 12) {
                                            RemoteControlServer.sendScroll(delta)
                                            scrollAccum -= delta
                                        }
                                    } else if (abs(dDist) > 4.5f || abs(dMidX) > 3.5f || abs(dMidY) > 3.5f) {
                                        // 双指同帧兼容「同时缩放 + 同时平移」：以双指中点为锚点 60fps 丝滑跟手，绝不互斥卡顿！
                                        twoFingerMoved = true
                                        val scaleFactor = (dist / prevTwoDist).coerceIn(0.84f, 1.20f)
                                        val nextScale = (curViewScale * scaleFactor).coerceIn(1f, 4.0f)
                                        if (nextScale <= 1.02f) {
                                            viewScale = 1f
                                            viewPanX = 0f
                                            viewPanY = 0f
                                        } else {
                                            val actualRatio = nextScale / curViewScale
                                            val fx = mid.x - size.width.toFloat() * 0.5f
                                            val fy = mid.y - size.height.toFloat() * 0.5f
                                            val rawPanX = (curViewPanX - fx) * actualRatio + fx + dMidX
                                            val rawPanY = (curViewPanY - fy) * actualRatio + fy + dMidY
                                            val rectNext = computeVideoRect(
                                                size.width.toFloat(), size.height.toFloat(),
                                                RemoteStreamServer.streamWidthState.intValue,
                                                RemoteStreamServer.streamHeightState.intValue,
                                                nextScale, 0f, 0f
                                            )
                                            val maxPanX = ((rectNext.width - size.width.toFloat()) * 0.5f).coerceAtLeast(0f)
                                            val maxPanY = ((rectNext.height - size.height.toFloat()) * 0.5f).coerceAtLeast(0f)
                                            viewScale = nextScale
                                            viewPanX = rawPanX.coerceIn(-maxPanX, maxPanX)
                                            viewPanY = rawPanY.coerceIn(-maxPanY, maxPanY)
                                        }
                                    }
                                }
                                prevTwoDist = dist
                                prevTwoMid = mid
                                active.forEach { it.consume() }
                            } else if (!multiTouchUsed) {
                                val cur = active[0]
                                val delta = cur.position - prevPos
                                val totalDist = hypot(cur.position.x - startPos.x, cur.position.y - startPos.y)

                                if (!moved && totalDist > 10f) {
                                    moved = true
                                    longPressJob.cancel()
                                }

                                if (moved && !longPressFired) {
                                    val rect = computeVideoRect(
                                        size.width.toFloat(), size.height.toFloat(),
                                        RemoteStreamServer.streamWidthState.intValue,
                                        RemoteStreamServer.streamHeightState.intValue,
                                        curViewScale, curViewPanX, curViewPanY
                                    )
                                    if (curPointerMode) {
                                        // 指针模式：手机常驻光标 100% 主导（绝不被电脑延迟画面拉回），指哪到哪
                                        val sens = 1.35f
                                        val nextNx = (localCurX + (delta.x * sens) / rect.width).coerceIn(0f, 1f)
                                        val nextNy = (localCurY + (delta.y * sens) / rect.height).coerceIn(0f, 1f)
                                        localCurX = nextNx
                                        localCurY = nextNy
                                        localCurInitialized = true
                                        // 放大状态下光标靠近屏幕上下左右边缘时，自动平移画面跟随光标，彻底避免光标跑出屏幕找不到！
                                        if (curViewScale > 1.01f) {
                                            val (fpX, fpY) = followCursorInViewport(
                                                size.width.toFloat(), size.height.toFloat(),
                                                RemoteStreamServer.streamWidthState.intValue,
                                                RemoteStreamServer.streamHeightState.intValue,
                                                curViewScale, curViewPanX, curViewPanY, nextNx, nextNy
                                            )
                                            if (fpX != curViewPanX) viewPanX = fpX
                                            if (fpY != curViewPanY) viewPanY = fpY
                                        }
                                        // 用绝对归一化坐标同步，彻底消除 Windows 鼠标加速漂移，保证手机光标与电脑指针 100% 像素重合！
                                        RemoteControlServer.sendMouseMoveAbs(nextNx, nextNy)
                                    } else {
                                        // 触控模式：指哪点哪 + 单指拖选/移窗
                                        val nx = ((cur.position.x - rect.left) / rect.width).coerceIn(0f, 1f)
                                        val ny = ((cur.position.y - rect.top) / rect.height).coerceIn(0f, 1f)
                                        localCurX = nx
                                        localCurY = ny
                                        localCurInitialized = true
                                        if (!touchDraggingLeft) {
                                            RemoteControlServer.sendMouseMoveAbs(nx, ny, immediate = true)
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

                        longPressJob.cancel()
                        val upTime = System.currentTimeMillis()
                        if (moved && curPointerMode) {
                            // 松手瞬间立刻强制补发最终坐标，确保电脑光标精准落到手机光标所在像素，绝不漏尾帧
                            RemoteControlServer.sendMouseMoveAbs(localCurX, localCurY, immediate = true)
                        }
                        if (touchDraggingLeft) {
                            RemoteControlServer.sendMouseBtn("left", "up")
                        } else if (multiTouchUsed) {
                            if (!twoFingerMoved && (upTime - downTime) < 420L) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (curPointerMode) {
                                    RemoteControlServer.sendMouseMoveAbs(localCurX, localCurY, immediate = true)
                                }
                                RemoteControlServer.sendMouseBtn("right", "click")
                                showBriefTip("双指右键")
                            }
                        } else if (!moved && !longPressFired) {
                            if (!curPointerMode) {
                                val rect = computeVideoRect(
                                    size.width.toFloat(), size.height.toFloat(),
                                    RemoteStreamServer.streamWidthState.intValue,
                                    RemoteStreamServer.streamHeightState.intValue,
                                    curViewScale, curViewPanX, curViewPanY
                                )
                                val nx = ((startPos.x - rect.left) / rect.width).coerceIn(0f, 1f)
                                val ny = ((startPos.y - rect.top) / rect.height).coerceIn(0f, 1f)
                                localCurX = nx; localCurY = ny; localCurInitialized = true
                                RemoteControlServer.sendMouseMoveAbs(nx, ny, immediate = true)
                            } else {
                                RemoteControlServer.sendMouseMoveAbs(localCurX, localCurY, immediate = true)
                            }
                            if (upTime - lastTapUpTime < 260L &&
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
            // 纯 GPU Draw-Phase 渲染：外层仅读 hasFrameState（只变一次），彻底杜绝每帧触发整棵 Compose 树重组导致的卡顿与光标 1 秒延迟！
            val hasFrame = RemoteStreamServer.hasFrameState.value
            if (hasFrame) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (abs(size.width - lastCanvasW) > 4f || abs(size.height - lastCanvasH) > 4f) {
                        lastCanvasW = size.width
                        lastCanvasH = size.height
                    }
                    val img = RemoteStreamServer.latestImageState.value ?: return@Canvas
                    val rect = computeVideoRect(
                        size.width, size.height,
                        img.width, img.height,
                        viewScale, viewPanX, viewPanY
                    )
                    drawImage(
                        image = img,
                        dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                        dstSize = IntSize(rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1)),
                        filterQuality = FilterQuality.Medium
                    )

                    if (pointerMode) {
                        // 手机光标常驻锁定在本地坐标，同时实时同步电脑端光标形状（箭头 / I型输入 / 手指 / 等待转圈 / 十字 / 缩放等）
                        val px = rect.left + localCurX * rect.width
                        val py = rect.top + localCurY * rect.height
                        val s = cursorScale
                        val shape = RemoteStreamServer.cursorShapeState.intValue
                        val sw = (2.0f * s).coerceIn(1.2f, 2.8f)
                        when (shape) {
                            1 -> {
                                // I-Beam 输入光标（居中热点，高对比黑描边+纯白芯）
                                val hHalf = 13f * s
                                val capW = 5.5f * s
                                val outerW = (4.6f * s).coerceIn(3.0f, 6.2f)
                                val innerW = (2.2f * s).coerceIn(1.4f, 3.2f)
                                // 黑底描边
                                drawLine(Color.Black, Offset(px, py - hHalf), Offset(px, py + hHalf), strokeWidth = outerW, cap = StrokeCap.Round)
                                drawLine(Color.Black, Offset(px - capW, py - hHalf), Offset(px + capW, py - hHalf), strokeWidth = outerW, cap = StrokeCap.Round)
                                drawLine(Color.Black, Offset(px - capW, py + hHalf), Offset(px + capW, py + hHalf), strokeWidth = outerW, cap = StrokeCap.Round)
                                // 白芯
                                drawLine(Color.White, Offset(px, py - hHalf), Offset(px, py + hHalf), strokeWidth = innerW, cap = StrokeCap.Round)
                                drawLine(Color.White, Offset(px - capW, py - hHalf), Offset(px + capW, py - hHalf), strokeWidth = innerW, cap = StrokeCap.Round)
                                drawLine(Color.White, Offset(px - capW, py + hHalf), Offset(px + capW, py + hHalf), strokeWidth = innerW, cap = StrokeCap.Round)
                            }
                            2 -> {
                                // 手指点击光标（链接/按钮）
                                val handPath = Path().apply {
                                    moveTo(px, py)
                                    lineTo(px + 4.5f * s, py + 1.5f * s)
                                    lineTo(px + 5.0f * s, py + 12f * s)
                                    lineTo(px + 10f * s, py + 10.5f * s)
                                    lineTo(px + 15f * s, py + 12f * s)
                                    lineTo(px + 19f * s, py + 14.5f * s)
                                    lineTo(px + 17.5f * s, py + 25f * s)
                                    lineTo(px + 13f * s, py + 29f * s)
                                    lineTo(px + 2f * s, py + 29f * s)
                                    lineTo(px - 4.5f * s, py + 20f * s)
                                    lineTo(px - 2f * s, py + 16.5f * s)
                                    lineTo(px + 1f * s, py + 18.5f * s)
                                    lineTo(px - 1f * s, py + 1.5f * s)
                                    close()
                                }
                                drawPath(handPath, color = Color.White)
                                drawPath(handPath, color = Color.Black, style = Stroke(width = sw))
                            }
                            3 -> {
                                // 等待 / 后台加载光标（小箭头 + 旋转加载光环）
                                val arrowPath = Path().apply {
                                    moveTo(px, py)
                                    lineTo(px, py + 22f * s)
                                    lineTo(px + 6f * s, py + 16.5f * s)
                                    lineTo(px + 11.5f * s, py + 25f * s)
                                    lineTo(px + 15f * s, py + 23f * s)
                                    lineTo(px + 9.5f * s, py + 14.5f * s)
                                    lineTo(px + 16.5f * s, py + 14.5f * s)
                                    close()
                                }
                                drawPath(arrowPath, color = Color.White)
                                drawPath(arrowPath, color = Color.Black, style = Stroke(width = sw))
                                val ringR = 8.5f * s
                                val cx = px + 21f * s
                                val cy = py + 11f * s
                                drawCircle(Color(0xAA0F172A), radius = ringR + 2f * s, center = Offset(cx, cy))
                                drawCircle(Color(0xFF38BDF8).copy(alpha = 0.35f), radius = ringR, center = Offset(cx, cy), style = Stroke(width = (2.4f * s).coerceIn(1.6f, 3.4f)))
                                val spinDeg = ((System.currentTimeMillis() / 3L) % 360L).toFloat()
                                drawArc(
                                    color = Color(0xFF38BDF8),
                                    startAngle = spinDeg,
                                    sweepAngle = 210f,
                                    useCenter = false,
                                    topLeft = Offset(cx - ringR, cy - ringR),
                                    size = Size(ringR * 2f, ringR * 2f),
                                    style = Stroke(width = (2.8f * s).coerceIn(1.8f, 3.8f), cap = StrokeCap.Round)
                                )
                            }
                            4 -> {
                                // 十字准星光标
                                val r = 12f * s
                                drawLine(Color.Black, Offset(px - r, py), Offset(px + r, py), strokeWidth = (4.2f * s).coerceIn(2.6f, 5.5f), cap = StrokeCap.Round)
                                drawLine(Color.Black, Offset(px, py - r), Offset(px, py + r), strokeWidth = (4.2f * s).coerceIn(2.6f, 5.5f), cap = StrokeCap.Round)
                                drawLine(Color.White, Offset(px - r, py), Offset(px + r, py), strokeWidth = (2.0f * s).coerceIn(1.3f, 2.8f), cap = StrokeCap.Round)
                                drawLine(Color.White, Offset(px, py - r), Offset(px, py + r), strokeWidth = (2.0f * s).coerceIn(1.3f, 2.8f), cap = StrokeCap.Round)
                            }
                            5 -> {
                                // 四向移动 / 斜向缩放光标
                                val r = 13f * s
                                val aw = 4.5f * s
                                drawLine(Color.Black, Offset(px - r, py), Offset(px + r, py), strokeWidth = (4.2f * s).coerceIn(2.6f, 5.5f), cap = StrokeCap.Round)
                                drawLine(Color.Black, Offset(px, py - r), Offset(px, py + r), strokeWidth = (4.2f * s).coerceIn(2.6f, 5.5f), cap = StrokeCap.Round)
                                drawLine(Color.White, Offset(px - r, py), Offset(px + r, py), strokeWidth = (2.0f * s).coerceIn(1.3f, 2.8f), cap = StrokeCap.Round)
                                drawLine(Color.White, Offset(px, py - r), Offset(px, py + r), strokeWidth = (2.0f * s).coerceIn(1.3f, 2.8f), cap = StrokeCap.Round)
                                drawCircle(Color.Cyan, radius = aw * 0.55f, center = Offset(px, py))
                            }
                            6 -> {
                                // 上下双向缩放 ↕
                                val r = 14f * s
                                val aw = 5f * s
                                drawLine(Color.Black, Offset(px, py - r), Offset(px, py + r), strokeWidth = (4.2f * s).coerceIn(2.6f, 5.5f), cap = StrokeCap.Round)
                                drawLine(Color.White, Offset(px, py - r), Offset(px, py + r), strokeWidth = (2.0f * s).coerceIn(1.3f, 2.8f), cap = StrokeCap.Round)
                                val topTri = Path().apply { moveTo(px, py - r - 2f * s); lineTo(px - aw, py - r + aw); lineTo(px + aw, py - r + aw); close() }
                                val botTri = Path().apply { moveTo(px, py + r + 2f * s); lineTo(px - aw, py + r - aw); lineTo(px + aw, py + r - aw); close() }
                                drawPath(topTri, Color.White); drawPath(topTri, Color.Black, style = Stroke(width = sw * 0.8f))
                                drawPath(botTri, Color.White); drawPath(botTri, Color.Black, style = Stroke(width = sw * 0.8f))
                            }
                            7 -> {
                                // 左右双向缩放 ↔
                                val r = 14f * s
                                val aw = 5f * s
                                drawLine(Color.Black, Offset(px - r, py), Offset(px + r, py), strokeWidth = (4.2f * s).coerceIn(2.6f, 5.5f), cap = StrokeCap.Round)
                                drawLine(Color.White, Offset(px - r, py), Offset(px + r, py), strokeWidth = (2.0f * s).coerceIn(1.3f, 2.8f), cap = StrokeCap.Round)
                                val lTri = Path().apply { moveTo(px - r - 2f * s, py); lineTo(px - r + aw, py - aw); lineTo(px - r + aw, py + aw); close() }
                                val rTri = Path().apply { moveTo(px + r + 2f * s, py); lineTo(px + r - aw, py - aw); lineTo(px + r - aw, py + aw); close() }
                                drawPath(lTri, Color.White); drawPath(lTri, Color.Black, style = Stroke(width = sw * 0.8f))
                                drawPath(rTri, Color.White); drawPath(rTri, Color.Black, style = Stroke(width = sw * 0.8f))
                            }
                            8 -> {
                                // 禁止符号 ⊘
                                val r = 10.5f * s
                                drawCircle(Color(0xCC0F172A), radius = r + 1.5f * s, center = Offset(px, py))
                                drawCircle(Color(0xFFEF4444), radius = r, center = Offset(px, py), style = Stroke(width = (2.8f * s).coerceIn(1.8f, 3.8f)))
                                val d = r * 0.7f
                                drawLine(Color(0xFFEF4444), Offset(px - d, py - d), Offset(px + d, py + d), strokeWidth = (2.8f * s).coerceIn(1.8f, 3.8f), cap = StrokeCap.Round)
                            }
                            else -> {
                                // 默认经典白底黑边箭头
                                val path = Path().apply {
                                    moveTo(px, py)
                                    lineTo(px, py + 28f * s)
                                    lineTo(px + 7.5f * s, py + 21f * s)
                                    lineTo(px + 14.5f * s, py + 32f * s)
                                    lineTo(px + 19f * s, py + 29.5f * s)
                                    lineTo(px + 12f * s, py + 18.5f * s)
                                    lineTo(px + 21f * s, py + 18.5f * s)
                                    close()
                                }
                                drawPath(path, color = Color.White)
                                drawPath(path, color = Color.Black, style = Stroke(width = sw))
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isConnected) "正在接收 60 帧电脑画面..." else "等待电脑 PocketHubInput v1.9.3 自动直连",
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

        // 左上角常驻极简指示灯：仅显示红/黄/绿灯 + 毫秒数（超小不挡画面，点击可看诊断）
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x880F172A))
                .border(0.8.dp, rttColor.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                .clickable { showLatencyDiag = true }
                .padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(rttColor))
            Text(
                text = if (!isConnected) "--" else "${if (rttMs >= 0) rttMs else 0}ms · ${RemoteStreamServer.currentFpsState.intValue}fps",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }

        // 右上角：一键切回竖屏「滑板直输」
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x990F172A))
                .border(1.dp, p.green.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                .clickable { onSwitchToTouchpad() }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text("⌨ 切滑板", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.green)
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

        // 向日葵同款半透明环形虚拟滚轮：沿圆环逆时针滑动=向上滚动，顺时针滑动=向下滚动
        if (showWheelRing) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 82.dp)
                    .size(164.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            var prevAngle = atan2(down.position.y - cy, down.position.x - cx)
                            wheelAngleRad = prevAngle
                            var angleAccum = 0f
                            var tickCount = 0
                            down.consume()

                            while (true) {
                                val ev = awaitPointerEvent()
                                val active = ev.changes.firstOrNull { it.pressed } ?: break
                                val curAngle = atan2(active.position.y - cy, active.position.x - cx)
                                var dAngle = curAngle - prevAngle
                                val piF = PI.toFloat()
                                if (dAngle > piF) dAngle -= 2f * piF
                                if (dAngle < -piF) dAngle += 2f * piF
                                prevAngle = curAngle
                                wheelAngleRad = curAngle

                                // 屏幕坐标系 +X右/+Y下：逆时针 dAngle<0 -> 正值(向上滚)；顺时针 dAngle>0 -> 负值(向下滚)
                                angleAccum += -dAngle
                                val stepRad = 0.16f
                                val steps = (angleAccum / stepRad).toInt()
                                if (steps != 0) {
                                    angleAccum -= steps * stepRad
                                    RemoteControlServer.sendScroll(steps * 55)
                                    tickCount++
                                    if (tickCount % 2 == 0) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                                active.consume()
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val outerR = size.minDimension * 0.47f
                    val innerR = size.minDimension * 0.27f
                    val trackR = (outerR + innerR) * 0.5f
                    val trackW = outerR - innerR

                    // 半透明环形轨道底色（中间镂空不挡画面）
                    drawCircle(
                        color = Color(0x551E293B),
                        radius = trackR,
                        center = Offset(cx, cy),
                        style = Stroke(width = trackW)
                    )
                    // 外环与内环细描边（向日葵同款双同心圆环）
                    drawCircle(
                        color = Color(0xAAFFFFFF),
                        radius = outerR,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.4f)
                    )
                    drawCircle(
                        color = Color(0x88FFFFFF),
                        radius = innerR,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.0f)
                    )
                    // 跟随手指旋转的刻度光珠
                    val dotX = cx + trackR * cos(wheelAngleRad.toDouble()).toFloat()
                    val dotY = cy + trackR * sin(wheelAngleRad.toDouble()).toFloat()
                    drawCircle(
                        color = Color(0xFF38BDF8),
                        radius = 7.5f,
                        center = Offset(dotX, dotY)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 3.5f,
                        center = Offset(dotX, dotY)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("↺ 上", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xDDFFFFFF))
                    Text("↻ 下", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xDDFFFFFF))
                }
            }
        }

        // 右下角：向日葵同款悬浮控制区（环形滚轮开关 + 输入法 + 向日葵菜单）
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(if (showWheelRing) p.cyan.copy(alpha = 0.9f) else Color(0xCC0F172A))
                    .border(1.5.dp, if (showWheelRing) Color.White else p.cyan.copy(alpha = 0.85f), CircleShape)
                    .clickable {
                        showWheelRing = !showWheelRing
                        showBriefTip(if (showWheelRing) "环形滚轮已开启（逆时针上滚 / 顺时针下滚）" else "环形滚轮已关闭")
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(22.dp)) {
                    val strokeColor = if (showWheelRing) Color.Black else Color.White
                    drawCircle(color = strokeColor, radius = size.minDimension * 0.44f, style = Stroke(width = 3.2f))
                    drawCircle(color = strokeColor, radius = size.minDimension * 0.16f, style = Stroke(width = 2.0f))
                }
            }

            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(if (imeOpen) p.cyan.copy(alpha = 0.9f) else Color(0xCC0F172A))
                    .border(1.5.dp, if (imeOpen) Color.White else p.cyan, CircleShape)
                    .clickable {
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        val ed = imeEditRef
                        if (imeOpen) {
                            imeOpen = false
                            ed?.clearFocus()
                            if (ed != null) imm?.hideSoftInputFromWindow(ed.windowToken, 0)
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        } else {
                            imeOpen = true
                            if (ed != null) {
                                ed.requestFocus()
                                ed.post {
                                    ed.requestFocus()
                                    imm?.showSoftInput(ed, InputMethodManager.SHOW_IMPLICIT)
                                }
                            } else {
                                keyboardController?.show()
                            }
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
                    Text("画面分辨率（四档）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("1080p" to "1080P", "720p" to "720P", "360p" to "360P", "240p" to "240P").forEach { (k, label) ->
                            val sel = qualityMode == k
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.cyan.copy(alpha = 0.22f) else p.cardInner)
                                    .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        qualityMode = k
                                        prefs.edit().putString("rd_quality_mode", k).apply()
                                        RemoteControlServer.sendStreamCmd(true, k, targetFps)
                                        showBriefTip("已切换清晰度：$label")
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain)
                            }
                        }
                    }

                    Text("画面帧率（四档 · 同 Wi-Fi 直连）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.green)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(15 to "15帧", 30 to "30帧", 50 to "50帧", 60 to "60帧").forEach { (fpsVal, label) ->
                            val sel = targetFps == fpsVal
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.green.copy(alpha = 0.22f) else p.cardInner)
                                    .border(1.dp, if (sel) p.green else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        targetFps = fpsVal
                                        prefs.edit().putInt("rd_target_fps", fpsVal).apply()
                                        RemoteControlServer.sendStreamCmd(true, qualityMode, fpsVal)
                                        showBriefTip("已切换帧率：$label")
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.green else p.textMain)
                            }
                        }
                    }

                    Text("光标指针大小（当前 ${(cursorScale * 100).roundToInt()}%）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(0.4f to "极小", 0.55f to "小(默认)", 0.8f to "中", 1.1f to "大").forEach { (sc, lbl) ->
                            val sel = abs(cursorScale - sc) < 0.06f
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.amber.copy(alpha = 0.22f) else p.cardInner)
                                    .border(1.dp, if (sel) p.amber else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        cursorScale = sc
                                        prefs.edit().putFloat("rd_cursor_scale", sc).apply()
                                        showBriefTip("光标大小：$lbl")
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.amber else p.textMain, maxLines = 1)
                            }
                        }
                    }
                    Slider(
                        value = cursorScale,
                        onValueChange = { v ->
                            val sVal = (v * 20f).roundToInt() / 20f
                            cursorScale = sVal.coerceIn(0.35f, 1.4f)
                            prefs.edit().putFloat("rd_cursor_scale", cursorScale).apply()
                        },
                        valueRange = 0.35f..1.4f,
                        colors = SliderDefaults.colors(thumbColor = p.amber, activeTrackColor = p.amber)
                    )

                    Text("操控模式", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(true to "指针模式（60帧光标）", false to "触控模式（指哪点哪）").forEach { (isPtr, label) ->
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
                        SfMenuBtn(if (isLandscape) "切换竖屏" else "切换横屏", p.cyan, p, Modifier.weight(1f)) {
                            viewScale = 1f; viewPanX = 0f; viewPanY = 0f
                            applyOrientation(!isLandscape)
                            showMenu = false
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
                    Text("• 单指长按（原地按住 0.3 秒震动后直接滑动）：按住左键拖动窗口 / 框选，松手释放", fontSize = 13.sp, color = p.textMain)
                    Text("• 双指同时轻点：鼠标右键单击", fontSize = 13.sp, color = p.textMain)
                    Text("• 触控模式单指移动 / 指针模式双击按住拖动：同样支持左键拖窗", fontSize = 13.sp, color = p.textMain)
                    Text("• 点右下角环形按钮 ◎：呼出虚拟滚轮（逆时针上滚、顺时针下滚）；摇一摇手机可秒切滑板/控屏", fontSize = 13.sp, color = p.textMain)
                    Text("• 双指上下滑动（1x）：鼠标滚轮滚动；放大后双指拖动：平移画面", fontSize = 13.sp, color = p.textMain)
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
                        text = "实时 RTT：${if (rttMs >= 0) "${rttMs} ms" else "未测到"} · 实时帧率：${RemoteStreamServer.currentFpsState.intValue} fps",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = rttColor
                    )
                    val verdict = when {
                        !isConnected -> "当前未连接电脑，请确认双方在同一 Wi-Fi 且电脑已更新到 PocketHubInput v1.3.0。"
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

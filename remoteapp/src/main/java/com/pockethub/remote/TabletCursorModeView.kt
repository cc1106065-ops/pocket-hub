package com.pockethub.remote

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

internal object TabletMouseClient {
    private const val TCP_PORT = 8109
    private const val UDP_PORT = 18929
    private const val AUTH_TOKEN = "POCKETHUB_PAD_SECRET_2026"
    private const val PREF_NAME = "pockethub_pad_mouse"

    private val running = AtomicBoolean(false)
    private val sendQueue = LinkedBlockingQueue<String>(64)
    private val moveLock = Any()
    private var pendingDx = 0
    private var pendingDy = 0

    @Volatile private var activeSocket: Socket? = null
    @Volatile private var activeWriter: BufferedWriter? = null
    @Volatile private var appCtx: Context? = null
    @Volatile var manualIpOverride: String = ""

    val connectedState = mutableStateOf(false)
    val connectedIpState = mutableStateOf("")

    fun start(ctx: Context) {
        appCtx = ctx.applicationContext
        if (!running.compareAndSet(false, true)) return
        sendQueue.clear()

        Thread({ runConnectAndReadLoop() }, "PadMouse-Conn").apply { isDaemon = true; start() }
        Thread({ runSendLoop() }, "PadMouse-Send").apply { isDaemon = true; start() }
        Thread({ runMoveFlushLoop() }, "PadMouse-Move").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        closeActive()
        sendQueue.clear()
        sendQueue.offer("__STOP__")
    }

    fun setManualIp(ip: String) {
        val clean = ip.trim()
        manualIpOverride = clean
        appCtx?.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putString("last_pad_ip", clean)?.apply()
        closeActive()
    }

    private fun closeActive() {
        runCatching { activeSocket?.close() }
        activeSocket = null
        activeWriter = null
        connectedState.value = false
    }

    fun enqueue(cmd: String) {
        if (!running.get() || activeWriter == null) return
        if (!sendQueue.offer(cmd)) {
            sendQueue.poll()
            sendQueue.offer(cmd)
        }
    }

    fun queueMove(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        synchronized(moveLock) {
            pendingDx += dx
            pendingDy += dy
        }
    }

    fun sendLeftClick() = enqueue("C L")
    fun sendRightClick() = enqueue("C R")
    fun sendDoubleClick() = enqueue("C D")
    fun sendWheel(delta: Int) {
        if (delta != 0) enqueue("W $delta")
    }

    private fun runMoveFlushLoop() {
        while (running.get()) {
            runCatching { Thread.sleep(10L) }
            if (!running.get()) break
            var dx = 0
            var dy = 0
            synchronized(moveLock) {
                dx = pendingDx
                dy = pendingDy
                pendingDx = 0
                pendingDy = 0
            }
            if (dx != 0 || dy != 0) {
                enqueue("M $dx $dy")
            }
        }
    }

    private fun runSendLoop() {
        while (running.get()) {
            val line = runCatching { sendQueue.take() }.getOrNull() ?: break
            if (!running.get() || line == "__STOP__") break
            val w = activeWriter ?: continue
            runCatching {
                synchronized(w) {
                    w.write(line)
                    w.write("\n")
                    w.flush()
                }
            }.onFailure {
                closeActive()
            }
        }
    }

    private fun discoverTabletIp(): String? {
        var ds: DatagramSocket? = null
        return try {
            ds = DatagramSocket()
            VpnBypassNet.bindDatagramDirect(appCtx, ds)
            ds.broadcast = true
            ds.soTimeout = 900
            val payload = "POCKETHUB_PAD_DISCOVER".toByteArray(Charsets.UTF_8)
            val targets = LinkedHashSet<String>()
            targets.add("255.255.255.255")
            val local = RemoteNetUtils.getLocalIpAddress()
            val dot = local.lastIndexOf('.')
            if (dot > 0) targets.add(local.substring(0, dot) + ".255")

            for (t in targets) {
                runCatching {
                    val pkt = DatagramPacket(payload, payload.size, InetAddress.getByName(t), UDP_PORT)
                    ds.send(pkt)
                }
            }
            val buf = ByteArray(128)
            val resp = DatagramPacket(buf, buf.size)
            ds.receive(resp)
            val text = String(resp.data, 0, resp.length, Charsets.UTF_8).trim()
            if (text.startsWith("POCKETHUB_PAD_HOST")) {
                resp.address?.hostAddress
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { ds?.close() }
        }
    }

    private fun runConnectAndReadLoop() {
        while (running.get()) {
            val prefs = appCtx?.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val savedIp = prefs?.getString("last_pad_ip", "")?.trim().orEmpty()
            val targetIp = manualIpOverride.ifEmpty { discoverTabletIp() ?: savedIp }

            if (targetIp.isEmpty() || targetIp == "127.0.0.1") {
                runCatching { Thread.sleep(1_200L) }
                continue
            }

            VpnBypassNet.ensureProcessBypassesVpn(appCtx)
            val sock = Socket()
            try {
                VpnBypassNet.bindSocketDirect(appCtx, sock)
                sock.connect(InetSocketAddress(targetIp, TCP_PORT), 1_600)
                sock.tcpNoDelay = true
                runCatching { sock.trafficClass = 0x10 }
                sock.soTimeout = 8_000
                val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))

                writer.write("AUTH $AUTH_TOKEN\n")
                writer.flush()
                val reply = reader.readLine()?.trim()
                if (reply != "OK") {
                    sock.close()
                    runCatching { Thread.sleep(1_500L) }
                    continue
                }

                activeSocket = sock
                activeWriter = writer
                connectedIpState.value = targetIp
                connectedState.value = true
                prefs?.edit()?.putString("last_pad_ip", targetIp)?.apply()

                var lastPing = System.currentTimeMillis()
                while (running.get() && !sock.isClosed && activeSocket == sock) {
                    val now = System.currentTimeMillis()
                    if (now - lastPing >= 4_000L) {
                        lastPing = now
                        enqueue("PING")
                    }
                    try {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) continue
                    } catch (_: java.net.SocketTimeoutException) {
                        enqueue("PING")
                    }
                }
            } catch (_: Throwable) {
                runCatching { Thread.sleep(1_200L) }
            } finally {
                if (activeSocket == sock) closeActive()
                runCatching { sock.close() }
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
internal fun TabletCursorModeView(
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val prefs = remember { context.getSharedPreferences("pockethub_pad_mouse", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var speed by remember { mutableFloatStateOf(prefs.getFloat("pad_cursor_speed", 2.0f).coerceIn(0.5f, 5.0f)) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showIpDialog by remember { mutableStateOf(false) }
    var ipDraft by remember { mutableStateOf(prefs.getString("last_pad_ip", "") ?: "") }
    var feedbackText by remember { mutableStateOf<String?>(null) }
    var feedbackJob by remember { mutableStateOf<Job?>(null) }

    val isConnected by TabletMouseClient.connectedState
    val connectedIp by TabletMouseClient.connectedIpState

    fun showBadge(msg: String) {
        feedbackJob?.cancel()
        feedbackText = msg
        feedbackJob = scope.launch {
            delay(650L)
            feedbackText = null
        }
    }

    fun updateSpeed(next: Float) {
        val clamped = ((next * 10f).roundToInt() / 10f).coerceIn(0.5f, 5.0f)
        speed = clamped
        prefs.edit().putFloat("pad_cursor_speed", clamped).apply()
    }

    // 进入沉浸全屏防误触上下滑出系统栏 + 启动平板虚拟鼠标客户端
    DisposableEffect(Unit) {
        TabletMouseClient.start(context)
        val decor = activity?.window?.decorView
        val oldFlags = decor?.systemUiVisibility ?: 0
        runCatching {
            decor?.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                )
        }
        onDispose {
            feedbackJob?.cancel()
            TabletMouseClient.stop()
            runCatching {
                decor?.systemUiVisibility = oldFlags
            }
        }
    }

    val curSpeed by rememberUpdatedState(speed)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070B12))
    ) {
        // 100% 全屏纯净触摸板手势层
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    var lastTapUpMs = 0L
                    var remX = 0f
                    var remY = 0f
                    var wheelAccum = 0f

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val downTime = System.currentTimeMillis()
                        val downPos = down.position
                        var prevPos = downPos
                        var moved = false
                        var rightClickFired = false
                        val isSecondTapDown = (lastTapUpMs > 0L && (downTime - lastTapUpMs) <= 500L)
                        var inScrollMode = false
                        wheelAccum = 0f

                        // 非双击第二下时，长按 0.5 秒触发鼠标右键
                        var longPressJob: Job? = null
                        if (!isSecondTapDown) {
                            longPressJob = scope.launch {
                                delay(500L)
                                rightClickFired = true
                                lastTapUpMs = 0L
                                TabletMouseClient.sendRightClick()
                                triggerPadVibration(context, true, 2, strongBoost = true)
                                showBadge("🖱 鼠标右键")
                            }
                        }

                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            val p0 = pressed[0]
                            val curPos = p0.position
                            val dx = curPos.x - prevPos.x
                            val dy = curPos.y - prevPos.y
                            prevPos = curPos
                            p0.consume()

                            val distFromDown = abs(curPos.x - downPos.x) + abs(curPos.y - downPos.y)
                            if (!moved && distFromDown > 12f) {
                                moved = true
                                longPressJob?.cancel()
                                if (isSecondTapDown) {
                                    inScrollMode = true
                                    showBadge("↕ 滚动屏幕中")
                                }
                            }

                            if (moved && !rightClickFired) {
                                if (inScrollMode) {
                                    wheelAccum += dy
                                    val stepPx = 26f
                                    while (abs(wheelAccum) >= stepPx) {
                                        val dir = if (wheelAccum > 0f) 1 else -1
                                        TabletMouseClient.sendWheel(dir)
                                        wheelAccum -= dir * stepPx
                                    }
                                } else {
                                    val scaledX = dx * curSpeed + remX
                                    val scaledY = dy * curSpeed + remY
                                    val ix = scaledX.roundToInt()
                                    val iy = scaledY.roundToInt()
                                    remX = scaledX - ix
                                    remY = scaledY - iy
                                    if (ix != 0 || iy != 0) {
                                        TabletMouseClient.queueMove(ix, iy)
                                    }
                                }
                            }
                        }

                        longPressJob?.cancel()
                        val upTime = System.currentTimeMillis()
                        if (inScrollMode) {
                            lastTapUpMs = 0L
                        } else if (!moved && !rightClickFired) {
                            if (isSecondTapDown) {
                                lastTapUpMs = 0L
                                TabletMouseClient.sendDoubleClick()
                                triggerPadVibration(context, true, 1)
                                showBadge("🖱 左键双击")
                            } else {
                                lastTapUpMs = upTime
                                TabletMouseClient.sendLeftClick()
                                triggerPadVibration(context, true, 0)
                                showBadge("🖱 左键单击")
                            }
                        } else if (moved) {
                            lastTapUpMs = 0L
                        }
                    }
                }
        )

        // 顶部超紧凑悬浮状态栏（连接状态 + 小数速度微调，不挡触摸）
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC111827))
                    .border(
                        1.dp,
                        if (isConnected) Color(0xFF22C55E) else Color(0xFFEF4444),
                        RoundedCornerShape(10.dp)
                    )
                    .clickable { showIpDialog = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isConnected) Color(0xFF22C55E) else Color(0xFFEF4444))
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isConnected) "平板已连 · $connectedIp" else "搜索平板中(点设IP)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC111827))
                    .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(10.dp))
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = " − ",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF38BDF8),
                    modifier = Modifier
                        .clickable { updateSpeed(speed - 0.1f) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
                Text(
                    text = String.format(Locale.US, "%.1fx", speed),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    modifier = Modifier
                        .clickable { showSpeedDialog = true }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Text(
                    text = " + ",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF38BDF8),
                    modifier = Modifier
                        .clickable { updateSpeed(speed + 0.1f) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }

        // 中央极简提示与反馈
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val fb = feedbackText
            if (fb != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xD90F172A))
                        .border(1.2.dp, Color(0xFF38BDF8), RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = fb,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            } else {
                Text(
                    text = "全屏平板触摸板",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.18f)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "单击=左键 · 长按0.5秒=右键 · 双击按住滑=上下滚动",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.20f)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "已锁死返回键 · 甩一下手机退出",
                    fontSize = 11.sp,
                    color = Color(0xFF38BDF8).copy(alpha = 0.35f)
                )
            }
        }
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            containerColor = Color(0xFF0F172A),
            title = { Text("光标速度 (${String.format(Locale.US, "%.1f", speed)}x)", color = Color.White, fontSize = 16.sp) },
            text = {
                Column {
                    Text("范围 0.5 ~ 5.0（小数 0.1 步进）", color = Color(0xFF94A3B8), fontSize = 12.sp)
                    Slider(
                        value = speed,
                        onValueChange = { updateSpeed(it) },
                        valueRange = 0.5f..5.0f,
                        steps = 44,
                        colors = SliderDefaults.colors(thumbColor = Color(0xFF38BDF8), activeTrackColor = Color(0xFF38BDF8))
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text("确定", color = Color(0xFF38BDF8))
                }
            }
        )
    }

    if (showIpDialog) {
        AlertDialog(
            onDismissRequest = { showIpDialog = false },
            containerColor = Color(0xFF0F172A),
            title = { Text("手动指定平板 IP (可选)", color = Color.White, fontSize = 16.sp) },
            text = {
                Column {
                    Text("留空则自动局域网发现小米平板", color = Color(0xFF94A3B8), fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = ipDraft,
                        onValueChange = { ipDraft = it },
                        singleLine = true,
                        placeholder = { Text("例如 192.168.1.88") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    TabletMouseClient.setManualIp(ipDraft)
                    showIpDialog = false
                    Toast.makeText(context, "正在连接平板...", Toast.LENGTH_SHORT).show()
                }) {
                    Text("连接", color = Color(0xFF38BDF8))
                }
            },
            dismissButton = {
                TextButton(onClick = { showIpDialog = false }) {
                    Text("取消", color = Color(0xFF94A3B8))
                }
            }
        )
    }
}

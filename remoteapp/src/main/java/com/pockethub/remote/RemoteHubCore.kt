package com.pockethub.remote

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile


internal object VpnBypassNet {
    private val callbackRegistered = AtomicBoolean(false)
    @Volatile
    private var bypassPaused: Boolean = false

    fun setProcessBypassPaused(ctx: Context?, paused: Boolean) {
        bypassPaused = paused
        if (ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            val app = ctx.applicationContext
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            if (paused) {
                cm.bindProcessToNetwork(null)
            } else {
                findDirectWifiNetwork(app)?.let { cm.bindProcessToNetwork(it) }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun findDirectWifiNetwork(ctx: Context?): Network? {
        if (ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return runCatching {
            val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching null
            var fallbackNet: Network? = null
            val nets = cm.allNetworks
            for (net in nets) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    return@runCatching net
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) && fallbackNet == null) {
                    fallbackNet = net
                }
            }
            fallbackNet
        }.getOrNull()
    }

    fun ensureProcessBypassesVpn(ctx: Context?) {
        if (ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            val app = ctx.applicationContext
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            findDirectWifiNetwork(app)?.let { wifiNet ->
                cm.bindProcessToNetwork(wifiNet)
            }
            if (callbackRegistered.compareAndSet(false, true)) {
                val req = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build()
                cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (!bypassPaused) runCatching { cm.bindProcessToNetwork(network) }
                    }
                    override fun onLost(network: Network) {
                        if (!bypassPaused) runCatching {
                            val alt = findDirectWifiNetwork(app)
                            cm.bindProcessToNetwork(alt)
                        }
                    }
                })
            }
        }
    }

    fun bindSocketDirect(ctx: Context?, sock: Socket) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            findDirectWifiNetwork(ctx)?.bindSocket(sock)
        }
    }

    fun bindDatagramDirect(ctx: Context?, ds: DatagramSocket) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            findDirectWifiNetwork(ctx)?.bindSocket(ds)
        }
    }
}

internal data class RemotePalette(
    val bg: Color = Color(0xFF090E1A),
    val card: Color = Color(0xFF111827),
    val cardInner: Color = Color(0xFF1E293B),
    val border: Color = Color(0xFF334155),
    val textMain: Color = Color(0xFFF8FAFC),
    val textSub: Color = Color(0xFF94A3B8),
    val cyan: Color = Color(0xFF38BDF8),
    val green: Color = Color(0xFF34D399),
    val purple: Color = Color(0xFFA78BFA),
    val amber: Color = Color(0xFFFBBF24),
    val onAccent: Color = Color(0xFF090E1A)
)

internal object RemoteNetUtils {
    fun getLocalIpAddress(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var fallback: String? = null
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                val lname = intf.name.lowercase()
                if (!intf.isUp || intf.isLoopback || lname.startsWith("tun") || lname.startsWith("ppp") || lname.startsWith("wg")) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("172.19.")) continue
                        if (intf.name.startsWith("wlan") || ip.startsWith("192.168.")) return ip
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback ?: "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }
}

internal object RemoteControlServer {
    const val TCP_PORT = 8099
    const val UDP_DISCOVERY_PORT = 18921

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private val clients = CopyOnWriteArrayList<ClientSession>()
    private val statusListeners = CopyOnWriteArrayList<() -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())

    // 60Hz 鼠标移动合并缓冲区（防止高频触摸把 TCP 队列打爆导致卡顿）
    private val moveLock = Any()
    private var pendingRelDx = 0
    private var pendingRelDy = 0
    private var hasPendingAbs = false
    private var pendingAbsNx = 0.5f
    private var pendingAbsNy = 0.5f

    @Volatile var pcLockEnabled: Boolean = true
        private set
    @Volatile var pcLockedTitle: String = ""
        private set
    @Volatile var lastRttMs: Long = -1L
        private set
    @Volatile var lastPingSentMs: Long = 0L
        private set
    @Volatile var lastPongRecvMs: Long = 0L
        private set
    val lastRttMsState = mutableLongStateOf(-1L)
    @Volatile private var appCtx: Context? = null
    @Volatile private var wifiLock: WifiManager.WifiLock? = null

    @Suppress("DEPRECATION")
    private fun acquireHighPerfWifiLock() {
        val ctx = appCtx ?: return
        runCatching {
            if (wifiLock == null) {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return@runCatching
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "PocketHub:LowLatencyWifi").apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }
    @Volatile var onProfileDataReceived: ((String) -> Unit)? = null
    val pcHasSelectionState = mutableStateOf(false)

    fun initContext(ctx: Context) {
        if (appCtx == null) appCtx = ctx.applicationContext
        acquireHighPerfWifiLock()
    }

    fun effectiveRttMs(): Long {
        if (clients.isEmpty()) return -1L
        val sent = lastPingSentMs
        val recv = lastPongRecvMs
        val now = System.currentTimeMillis()
        if (sent > recv && (now - sent) >= 1000L) {
            return (now - sent).coerceAtMost(9999L)
        }
        return lastRttMs
    }
    private val ctrlMainHandler = Handler(Looper.getMainLooper())

    private class ClientSession(
        val socket: Socket,
        val remoteIp: String,
        val writer: BufferedWriter
    )

    fun connectedClients(): List<String> = clients.map { it.remoteIp }.distinct()
    fun connectedCount(): Int = clients.size
    fun addStatusListener(cb: () -> Unit) { statusListeners.add(cb) }
    fun removeStatusListener(cb: () -> Unit) { statusListeners.remove(cb) }
    private fun notifyStatus() {
        mainHandler.post { statusListeners.forEach { runCatching { it() } } }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acquireHighPerfWifiLock()
        VpnBypassNet.ensureProcessBypassesVpn(appCtx)
        Thread({
            runCatching {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(TCP_PORT))
                serverSocket = ss
                while (running.get()) {
                    val sock = runCatching { ss.accept() }.getOrNull() ?: break
                    handleNewClient(sock)
                }
            }.onFailure {
                running.set(false)
                notifyStatus()
            }
        }, "RemoteHub-TCP").start()

        Thread({ runUdpDiscoveryLoop() }, "RemoteHub-UDP").start()
        Thread({ runHeartbeatLoop() }, "RemoteHub-Ping").start()
        Thread({ runMouseFlushLoop60Hz() }, "RemoteHub-Mouse60Hz").start()
        Thread({ runReverseConnectLoop() }, "RemoteHub-RevConn").start()
    }

    private fun runMouseFlushLoop60Hz() {
        while (running.get()) {
            runCatching { Thread.sleep(16L) }
            if (!running.get()) break
            flushPendingMouseMove()
        }
    }

    fun flushPendingMouseMove() {
        if (clients.isEmpty()) return
        var dx = 0
        var dy = 0
        var sendAbs = false
        var nx = 0.5f
        var ny = 0.5f
        synchronized(moveLock) {
            if (hasPendingAbs) {
                sendAbs = true
                nx = pendingAbsNx
                ny = pendingAbsNy
                hasPendingAbs = false
                pendingRelDx = 0
                pendingRelDy = 0
            } else if (pendingRelDx != 0 || pendingRelDy != 0) {
                dx = pendingRelDx
                dy = pendingRelDy
                pendingRelDx = 0
                pendingRelDy = 0
            }
        }
        if (sendAbs) {
            broadcastLine("{\"type\":\"mouse_move\",\"mode\":\"abs\",\"nx\":${String.format(java.util.Locale.US, "%.5f", nx)},\"ny\":${String.format(java.util.Locale.US, "%.5f", ny)}}")
        } else if (dx != 0 || dy != 0) {
            broadcastLine("{\"type\":\"mouse_move\",\"mode\":\"rel\",\"dx\":$dx,\"dy\":$dy}")
        }
    }

    private fun handleNewClient(sock: Socket) {
        runCatching {
            sock.tcpNoDelay = true
            runCatching { sock.trafficClass = 0x10 }
            sock.soTimeout = 15_000
            val ip = sock.inetAddress?.hostAddress ?: "PC"
            // Close any stale duplicate session from same PC IP so dead sockets never stall sendExecutor
            clients.filter { it.remoteIp == ip }.forEach { old ->
                if (clients.remove(old)) {
                    runCatching { old.socket.close() }
                }
            }
            val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
            val session = ClientSession(sock, ip, writer)
            clients.add(session)
            notifyStatus()

            sendRawToSession(session, JSONObject().apply {
                put("type", "hello")
                put("device", Build.MODEL ?: "Android")
                put("port", TCP_PORT)
            }.toString())

            Thread({
                runCatching {
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                    while (running.get() && !sock.isClosed) {
                        val line = reader.readLine() ?: break
                        if (line.contains("\"ping\"")) {
                            sendRawToSession(session, "{\"type\":\"pong\"}")
                        } else if (line.contains("rtt_pong")) {
                            runCatching {
                                val obj = JSONObject(line)
                                val ts = obj.optLong("ts", 0L)
                                if (ts > 0L) {
                                    val nowMs = System.currentTimeMillis()
                                    val rtt = (nowMs - ts).coerceAtLeast(1L)
                                    lastRttMs = rtt
                                    lastPongRecvMs = nowMs
                                    ctrlMainHandler.post { lastRttMsState.longValue = rtt }
                                }
                            }
                        } else if (line.contains("\"pc_hello\"")) {
                            runCatching {
                                val obj = JSONObject(line)
                                val pcIp = obj.optString("ip", "").trim()
                                val rport = obj.optInt("rport", 8098)
                                if (pcIp.isNotEmpty() && pcIp != "127.0.0.1") {
                                    appCtx?.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE)
                                        ?.edit()?.putString("last_pc_ip", pcIp)?.putInt("last_pc_rport", rport)?.apply()
                                }
                            }
                        } else if (line.contains("lock_state")) {
                            runCatching {
                                val obj = JSONObject(line)
                                pcLockEnabled = obj.optBoolean("enabled", true)
                                pcLockedTitle = obj.optString("title", "")
                                notifyStatus()
                            }
                        } else if (line.contains("\"sel_state\"")) {
                            runCatching {
                                val obj = JSONObject(line)
                                val hasSel = obj.optBoolean("has_sel", false)
                                ctrlMainHandler.post { pcHasSelectionState.value = hasSel }
                            }
                        } else if (line.contains("\"profile_data\"")) {
                            onProfileDataReceived?.invoke(line)
                        }
                    }
                }
                removeClient(session)
            }, "RemoteHub-Read-$ip").start()
        }.onFailure { runCatching { sock.close() } }
    }

    private fun removeClient(session: ClientSession) {
        if (clients.remove(session)) {
            runCatching { session.socket.close() }
            if (clients.isEmpty()) { lastRttMs = -1L; lastPingSentMs = 0L; lastPongRecvMs = 0L; ctrlMainHandler.post { lastRttMsState.longValue = -1L; pcHasSelectionState.value = false } }
            notifyStatus()
        }
    }

    private fun sendRawToSession(session: ClientSession, jsonLine: String) {
        sendExecutor.execute {
            runCatching {
                session.writer.write(jsonLine)
                session.writer.write("\n")
                session.writer.flush()
            }.onFailure { removeClient(session) }
        }
    }

    private fun broadcastLine(jsonLine: String) {
        val snapshot = clients.toList()
        if (snapshot.isEmpty()) return
        sendExecutor.execute {
            snapshot.forEach { session ->
                runCatching {
                    session.writer.write(jsonLine)
                    session.writer.write("\n")
                    session.writer.flush()
                }.onFailure { removeClient(session) }
            }
        }
    }

    fun sendDiff(deleteCount: Int, insertText: String) {
        if ((deleteCount <= 0 && insertText.isEmpty()) || clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "diff")
            put("del", deleteCount.coerceAtLeast(0))
            put("ins", insertText)
        }.toString())
    }

    fun hasConnectedClients(): Boolean = clients.isNotEmpty()

    fun sendKey(keyCode: String) {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "key")
            put("code", keyCode)
        }.toString())
    }

    fun sendLockCmd(action: String) {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "lock_cmd")
            put("action", action)
        }.toString())
    }

    fun sendPadTouch(active: Boolean) {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "pad_touch")
            put("active", active)
        }.toString())
    }

    fun sendScroll(wheelDelta: Int, activateUnderCursor: Boolean = false) {
        if (wheelDelta == 0 || clients.isEmpty()) return
        broadcastLine("{\"type\":\"scroll\",\"dy\":$wheelDelta,\"activate\":$activateUnderCursor}")
    }

    fun sendMouseMoveRel(dx: Int, dy: Int) {
        if ((dx == 0 && dy == 0) || clients.isEmpty()) return
        synchronized(moveLock) {
            pendingRelDx += dx
            pendingRelDy += dy
        }
    }

    fun sendMouseMoveAbs(nx: Float, ny: Float, immediate: Boolean = false) {
        if (clients.isEmpty()) return
        if (immediate) {
            synchronized(moveLock) {
                hasPendingAbs = false
                pendingRelDx = 0
                pendingRelDy = 0
            }
            broadcastLine("{\"type\":\"mouse_move\",\"mode\":\"abs\",\"nx\":${String.format(java.util.Locale.US, "%.5f", nx)},\"ny\":${String.format(java.util.Locale.US, "%.5f", ny)}}")
        } else {
            synchronized(moveLock) {
                hasPendingAbs = true
                pendingAbsNx = nx
                pendingAbsNy = ny
            }
        }
    }

    fun sendMouseBtn(btn: String, action: String) {
        if (clients.isEmpty()) return
        flushPendingMouseMove()
        broadcastLine("{\"type\":\"mouse_btn\",\"btn\":\"$btn\",\"action\":\"$action\"}")
    }

    fun sendStreamCmd(active: Boolean, mode: String) {
        if (clients.isEmpty()) return
        broadcastLine("{\"type\":\"stream_cmd\",\"active\":$active,\"mode\":\"$mode\"}")
    }

    fun sendSysCmd(cmd: String) {
        if (clients.isEmpty()) return
        broadcastLine("{\"type\":\"sys_cmd\",\"cmd\":\"$cmd\"}")
    }

    fun sendRttPing() {
        if (clients.isEmpty()) return
        broadcastLine("{\"type\":\"rtt_ping\",\"ts\":${System.currentTimeMillis()}}")
    }

    fun sendProfilePush(updatedAt: Long, rawB64: String, force: Boolean = false) {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "profile_push")
            put("updatedAt", updatedAt)
            put("force", force)
            put("raw", rawB64)
        }.toString())
    }

    fun sendProfilePull(sinceTs: Long) {
        if (clients.isEmpty()) return
        broadcastLine("{\"type\":\"profile_pull\",\"since\":$sinceTs}")
    }

    private fun runHeartbeatLoop() {
        while (running.get()) {
            runCatching { Thread.sleep(1_000L) }
            if (!running.get()) break
            if (clients.isNotEmpty()) {
                val now = System.currentTimeMillis()
                if (lastPingSentMs > lastPongRecvMs && (now - lastPingSentMs) >= 1_000L) {
                    val stalled = (now - lastPingSentMs).coerceAtMost(9999L)
                    lastRttMs = stalled
                    ctrlMainHandler.post { lastRttMsState.longValue = stalled }
                }
                lastPingSentMs = now
                broadcastLine("{\"type\":\"rtt_ping\",\"ts\":$now}")
            }
        }
    }

    // 智能双路自动切换：同路由网段优先走低延迟局域网直连，跨路由/未检测到同网段时自动走默认流量/公网穿透线路
    private fun tryReverseConnect(host: String, port: Int, forceWifiLan: Boolean): Boolean {
        if (host.isEmpty() || host == "127.0.0.1") return false
        val sock = Socket()
        var handedOff = false
        runCatching {
            if (forceWifiLan) {
                VpnBypassNet.ensureProcessBypassesVpn(appCtx)
                VpnBypassNet.bindSocketDirect(appCtx, sock)
            }
            sock.connect(InetSocketAddress(host, port), if (forceWifiLan) 1_500 else 2_500)
            if (clients.isEmpty()) {
                handedOff = true
                handleNewClient(sock)
            }
        }
        if (!handedOff) {
            runCatching { sock.close() }
        }
        return handedOff
    }

    private fun runReverseConnectLoop() {
        while (running.get()) {
            runCatching { Thread.sleep(2_800L) }
            if (!running.get()) break
            if (clients.isNotEmpty()) continue
            val prefs = appCtx?.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) ?: continue
            val pcIp = prefs.getString("last_pc_ip", "")?.trim() ?: ""
            val rport = prefs.getInt("last_pc_rport", 8098)
            // 1. 优先尝试同路由器低延迟局域网线路
            if (tryReverseConnect(pcIp, rport, true)) continue
            // 2. 不在同路由网段时，自动切走流量/系统默认路由（支持移动数据/公网穿透/异地组网）
            val wanAddr = prefs.getString("wan_pc_addr", "")?.trim() ?: ""
            if (wanAddr.isNotEmpty()) {
                val parts = wanAddr.split(":")
                val wh = parts[0].trim()
                val wp = if (parts.size >= 2) (parts[1].trim().toIntOrNull() ?: rport) else rport
                if (tryReverseConnect(wh, wp, false)) continue
            }
            tryReverseConnect(pcIp, rport, false)
        }
    }

    private fun collectBroadcastTargets(): List<InetAddress> {
        val targets = LinkedHashSet<InetAddress>()
        runCatching {
            val intfs = NetworkInterface.getNetworkInterfaces()
            while (intfs.hasMoreElements()) {
                val intf = intfs.nextElement()
                val lname = intf.name.lowercase()
                if (!intf.isUp || intf.isLoopback || lname.startsWith("tun") || lname.startsWith("ppp") || lname.startsWith("wg")) continue
                intf.interfaceAddresses.forEach { ia -> ia.broadcast?.let { targets.add(it) } }
            }
        }
        runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
        return targets.toList()
    }

    private fun runUdpDiscoveryLoop() {
        runCatching {
            val ds = DatagramSocket(null)
            VpnBypassNet.bindDatagramDirect(appCtx, ds)
            ds.reuseAddress = true
            ds.broadcast = true
            ds.bind(InetSocketAddress(UDP_DISCOVERY_PORT))
            ds.soTimeout = 1_200
            udpSocket = ds
            val buf = ByteArray(256)
            while (running.get()) {
                runCatching {
                    val pkt = DatagramPacket(buf, buf.size)
                    ds.receive(pkt)
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                    if (msg.startsWith("POCKETHUB_INPUT_DISCOVER")) {
                        val ip = RemoteNetUtils.getLocalIpAddress()
                        val reply = "POCKETHUB_INPUT_HOST|$ip|$TCP_PORT|${Build.MODEL}".toByteArray(Charsets.UTF_8)
                        ds.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                    }
                }
                runCatching {
                    val ip = RemoteNetUtils.getLocalIpAddress()
                    if (ip != "127.0.0.1") {
                        val beacon = "POCKETHUB_INPUT_HOST|$ip|$TCP_PORT|${Build.MODEL}".toByteArray(Charsets.UTF_8)
                        collectBroadcastTargets().forEach { bcast ->
                            runCatching { ds.send(DatagramPacket(beacon, beacon.size, bcast, UDP_DISCOVERY_PORT)) }
                        }
                    }
                }
            }
        }
    }
}

internal object RemoteStreamServer {
    const val STREAM_PORT = 8100

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // 直接供 Canvas 绘制阶段读取的 Compose State（零重组、纯 60 FPS GPU 绘制）
    val latestImageState = mutableStateOf<ImageBitmap?>(null)
    val cursorNormXState = mutableFloatStateOf(0.5f)
    val cursorNormYState = mutableFloatStateOf(0.5f)
    val cursorShapeState = mutableIntStateOf(0)
    val currentFpsState = mutableIntStateOf(0)
    val streamWidthState = mutableIntStateOf(16)
    val streamHeightState = mutableIntStateOf(9)

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread({
            runCatching {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(STREAM_PORT))
                serverSocket = ss
                while (running.get()) {
                    val sock = runCatching { ss.accept() }.getOrNull() ?: break
                    handleStream(sock)
                }
            }.onFailure { running.set(false) }
        }, "RemoteHub-Stream-TCP").start()
    }

    private class PendingFrame(
        val data: ByteArray,
        val len: Int,
        val w: Int,
        val h: Int,
        val curX: Int,
        val curY: Int
    )

    private fun handleStream(sock: Socket) {
        val mailLock = Object()
        var latestPending: PendingFrame? = null
        val streamAlive = AtomicBoolean(true)

        // 独立解码线程：只解最新一帧，自动丢弃旧帧，彻底消除解码积压卡顿！
        val decoderThread = Thread({
            val pool = arrayOfNulls<Bitmap>(3)
            var slot = 0
            var fpsCount = 0
            var fpsStart = System.currentTimeMillis()
            while (streamAlive.get() && running.get()) {
                val frame: PendingFrame? = synchronized(mailLock) {
                    while (latestPending == null && streamAlive.get() && running.get()) {
                        runCatching { mailLock.wait(200L) }
                    }
                    val f = latestPending
                    latestPending = null
                    f
                }
                if (frame == null) continue

                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                    inMutable = true
                    inSampleSize = 1
                    val reuse = pool[slot]
                    if (reuse != null && !reuse.isRecycled && reuse.width == frame.w && reuse.height == frame.h) {
                        inBitmap = reuse
                    }
                }

                val bmp = try {
                    BitmapFactory.decodeByteArray(frame.data, 0, frame.len, opts)
                } catch (_: Throwable) {
                    val fallbackOpts = BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.RGB_565
                        inMutable = true
                    }
                    runCatching { BitmapFactory.decodeByteArray(frame.data, 0, frame.len, fallbackOpts) }.getOrNull()
                }

                if (bmp != null) {
                    pool[slot] = bmp
                    slot = (slot + 1) % 3
                    val imgBmp = bmp.asImageBitmap()
                    val rawCurX = frame.curX and 0x3FFF
                    val rawCurY = frame.curY and 0x3FFF
                    val curShape = ((frame.curX ushr 14) and 0x03) or (((frame.curY ushr 14) and 0x03) shl 2)
                    val nx = (rawCurX / 10000f).coerceIn(0f, 1f)
                    val ny = (rawCurY / 10000f).coerceIn(0f, 1f)
                    fpsCount++
                    val now = System.currentTimeMillis()
                    var fpsUpdate = -1
                    if (now - fpsStart >= 1000L) {
                        fpsUpdate = fpsCount
                        fpsCount = 0
                        fpsStart = now
                    }
                    mainHandler.post {
                        latestImageState.value = imgBmp
                        cursorNormXState.floatValue = nx
                        cursorNormYState.floatValue = ny
                        cursorShapeState.intValue = curShape
                        if (frame.w > 0 && frame.h > 0) {
                            streamWidthState.intValue = frame.w
                            streamHeightState.intValue = frame.h
                        }
                        if (fpsUpdate >= 0) {
                            currentFpsState.intValue = fpsUpdate
                        }
                    }
                }
            }
            mainHandler.post { currentFpsState.intValue = 0 }
        }, "RemoteHub-Stream-Decoder")
        decoderThread.start()

        // 独立收包线程：满速排空 TCP 缓冲并立刻回 ACK，绝不被解码阻塞！
        Thread({
            val recvBufs = arrayOf(ByteArray(128 * 1024), ByteArray(128 * 1024))
            var rSlot = 0
            runCatching {
                sock.tcpNoDelay = true
                sock.receiveBufferSize = 512 * 1024
                sock.soTimeout = 10_000
                val dis = DataInputStream(sock.getInputStream())
                val os = sock.getOutputStream()
                while (running.get() && !sock.isClosed) {
                    val jpegLen = dis.readInt()
                    val frameW = dis.readUnsignedShort()
                    val frameH = dis.readUnsignedShort()
                    val curX = dis.readUnsignedShort()
                    val curY = dis.readUnsignedShort()
                    if (jpegLen <= 0 || jpegLen > 8 * 1024 * 1024) break
                    if (recvBufs[rSlot].size < jpegLen) {
                        recvBufs[rSlot] = ByteArray(jpegLen + 32 * 1024)
                    }
                    val buf = recvBufs[rSlot]
                    dis.readFully(buf, 0, jpegLen)
                    rSlot = rSlot xor 1

                    runCatching {
                        os.write(1)
                        os.flush()
                    }

                    synchronized(mailLock) {
                        latestPending = PendingFrame(buf, jpegLen, frameW, frameH, curX, curY)
                        mailLock.notify()
                    }
                }
            }
            streamAlive.set(false)
            synchronized(mailLock) { mailLock.notifyAll() }
            runCatching { sock.close() }
        }, "RemoteHub-Stream-Reader").start()
    }
}

internal data class RemoteUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String
)

internal object RemoteSelfUpdater {
    private const val REPO = "cc1106065-ops/pocket-hub"
    private val MIRRORS = listOf("https://gh-proxy.com/", "https://ghfast.top/")

    suspend fun checkLatest(context: Context? = null): Result<RemoteUpdateInfo> = withContext(Dispatchers.IO) {
        val direct = "https://github.com/$REPO/releases/latest/download/version.json"
        val urls = listOf(MIRRORS[0] + direct, direct, MIRRORS[1] + direct)
        var lastErr: Exception? = null
        VpnBypassNet.setProcessBypassPaused(context, true)
        try {
            for (u in urls) {
                try {
                    val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000; readTimeout = 8000; instanceFollowRedirects = true; useCaches = false
                        setRequestProperty("User-Agent", "RemoteControl-Updater/1.2")
                    }
                    if (conn.responseCode in 200..299) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        conn.disconnect()
                        val obj = JSONObject(body)
                        val vc = obj.optInt("remoteVersionCode", 0)
                        val vn = obj.optString("remoteVersionName", "")
                        val apk = obj.optString("remoteApkUrl", "https://github.com/$REPO/releases/latest/download/RemoteControl.apk")
                        if (vc > 0 && apk.isNotBlank()) return@withContext Result.success(RemoteUpdateInfo(vc, vn, apk))
                    } else conn.disconnect()
                } catch (e: Exception) { lastErr = e }
            }
            Result.failure(lastErr ?: Exception("检查更新失败"))
        } finally {
            VpnBypassNet.setProcessBypassPaused(context, false)
        }
    }

    private fun isValidSignedApk(file: File): Boolean {
        return runCatching {
            if (!file.exists() || file.length() < 500_000L) return@runCatching false
            ZipFile(file).use { zf ->
                if (zf.getEntry("AndroidManifest.xml") == null) return@runCatching false
                var hasCert = false
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name.startsWith("META-INF/") && (name.endsWith(".RSA") || name.endsWith(".DSA") || name.endsWith(".EC"))) {
                        hasCert = true
                        break
                    }
                }
                hasCert
            }
        }.getOrDefault(false)
    }

    suspend fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        onProgress: (Int, Long, Long) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val urls = listOf(MIRRORS[0] + apkUrl, apkUrl, MIRRORS[1] + apkUrl)
        val updDir = File(context.externalCacheDir ?: context.cacheDir, "updates").apply { mkdirs() }
        val tmpFile = File(updDir, "RemoteControl_latest.apk.tmp")
        val outFile = File(updDir, "RemoteControl_latest.apk")
        var lastErr: Exception? = null
        VpnBypassNet.setProcessBypassPaused(context, true)
        try {
            for (u in urls) {
                try {
                    if (tmpFile.exists()) tmpFile.delete()
                    val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000; readTimeout = 25000; instanceFollowRedirects = true; useCaches = false
                        setRequestProperty("User-Agent", "RemoteControl-Updater/1.2")
                    }
                    if (conn.responseCode in 200..299) {
                        val total = conn.contentLengthLong
                        var done = 0L
                        var lastReportMs = 0L
                        withContext(Dispatchers.Main) { onProgress(0, 0L, total) }
                        conn.inputStream.use { inp ->
                            FileOutputStream(tmpFile).use { out ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val r = inp.read(buf)
                                    if (r <= 0) break
                                    out.write(buf, 0, r)
                                    done += r
                                    val now = System.currentTimeMillis()
                                    if (now - lastReportMs >= 100L || (total > 0L && done >= total)) {
                                        lastReportMs = now
                                        val pct = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
                                        val dSnap = done
                                        withContext(Dispatchers.Main) { onProgress(pct, dSnap, total) }
                                    }
                                }
                                out.flush()
                            }
                        }
                        conn.disconnect()
                        val sizeOk = if (total > 0L) (done == total && tmpFile.length() == total) else (tmpFile.length() > 500_000L)
                        if (sizeOk && isValidSignedApk(tmpFile)) {
                            if (outFile.exists()) outFile.delete()
                            if (!tmpFile.renameTo(outFile)) {
                                tmpFile.copyTo(outFile, overwrite = true)
                                tmpFile.delete()
                            }
                            val savedPublic = copyApkToPublicDownloads(context, outFile, "RemoteControl_latest.apk")
                            withContext(Dispatchers.Main) {
                                onProgress(100, outFile.length(), outFile.length())
                                if (savedPublic) {
                                    Toast.makeText(context, "安装包已保存到手机 Download/RemoteControl_latest.apk", Toast.LENGTH_LONG).show()
                                }
                                installApk(context, outFile)
                            }
                            return@withContext Result.success(Unit)
                        } else {
                            tmpFile.delete()
                            lastErr = Exception("安装包不完整或签名校验失败，自动切换线路重试")
                        }
                    } else {
                        conn.disconnect()
                    }
                } catch (e: Exception) {
                    runCatching { tmpFile.delete() }
                    lastErr = e
                }
            }
            Result.failure(lastErr ?: Exception("下载安装包失败"))
        } finally {
            VpnBypassNet.setProcessBypassPaused(context, false)
        }
    }

    @Suppress("DEPRECATION")
    private fun copyApkToPublicDownloads(context: Context, srcFile: File, displayName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                runCatching {
                    resolver.delete(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        "${MediaStore.Downloads.DISPLAY_NAME}=?",
                        arrayOf(displayName)
                    )
                }
                val cv = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { out ->
                    srcFile.inputStream().use { inp -> inp.copyTo(out) }
                } ?: return@runCatching false
                true
            } else {
                val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dlDir.exists()) dlDir.mkdirs()
                val dst = File(dlDir, displayName)
                srcFile.inputStream().use { inp ->
                    FileOutputStream(dst).use { out -> inp.copyTo(out) }
                }
                dst.exists() && dst.length() > 100_000L
            }
        }.getOrDefault(false)
    }

    private fun installApk(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        } else Uri.fromFile(apkFile)
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setDataAndType(uri, "application/vnd.android.package-archive")
        })
    }
}

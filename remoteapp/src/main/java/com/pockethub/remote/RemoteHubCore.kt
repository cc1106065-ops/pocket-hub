package com.pockethub.remote

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.graphics.Color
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

    @Volatile var pcLockEnabled: Boolean = true
        private set
    @Volatile var pcLockedTitle: String = ""
        private set
    @Volatile var lastRttMs: Long = -1L
        private set

    private class ClientSession(
        val socket: Socket,
        val remoteIp: String,
        val writer: BufferedWriter
    )

    fun connectedClients(): List<String> = clients.map { it.remoteIp }.distinct()
    fun connectedCount(): Int = clients.size
    fun addStatusListener(cb: () -> Unit) { statusListeners.add(cb) }
    fun removeStatusListener(cb: () -> Unit) { statusListeners.remove(cb) }
    private fun notifyStatus() { statusListeners.forEach { runCatching { it() } } }

    fun start() {
        if (!running.compareAndSet(false, true)) return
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
    }

    private fun handleNewClient(sock: Socket) {
        runCatching {
            sock.tcpNoDelay = true
            sock.soTimeout = 15_000
            val ip = sock.inetAddress?.hostAddress ?: "PC"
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
                                    lastRttMs = (System.currentTimeMillis() - ts).coerceAtLeast(1L)
                                    notifyStatus()
                                }
                            }
                        } else if (line.contains("lock_state")) {
                            runCatching {
                                val obj = JSONObject(line)
                                pcLockEnabled = obj.optBoolean("enabled", true)
                                pcLockedTitle = obj.optString("title", "")
                                notifyStatus()
                            }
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
            if (clients.isEmpty()) lastRttMs = -1L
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

    fun sendScroll(wheelDelta: Int) {
        if (wheelDelta == 0 || clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "scroll")
            put("dy", wheelDelta)
        }.toString())
    }

    fun sendMouseMoveRel(dx: Int, dy: Int) {
        if ((dx == 0 && dy == 0) || clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "mouse_move")
            put("mode", "rel")
            put("dx", dx)
            put("dy", dy)
        }.toString())
    }

    fun sendMouseMoveAbs(nx: Float, ny: Float) {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "mouse_move")
            put("mode", "abs")
            put("nx", nx.toDouble())
            put("ny", ny.toDouble())
        }.toString())
    }

    fun sendMouseBtn(btn: String, action: String) {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "mouse_btn")
            put("btn", btn)
            put("action", action)
        }.toString())
    }

    fun sendStreamCmd(active: Boolean, mode: String) {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "stream_cmd")
            put("active", active)
            put("mode", mode)
        }.toString())
    }

    fun sendSysCmd(cmd: String) {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "sys_cmd")
            put("cmd", cmd)
        }.toString())
    }

    fun sendRttPing() {
        if (clients.isEmpty()) return
        broadcastLine(JSONObject().apply {
            put("type", "rtt_ping")
            put("ts", System.currentTimeMillis())
        }.toString())
    }

    private fun runHeartbeatLoop() {
        while (running.get()) {
            runCatching { Thread.sleep(3_000L) }
            if (!running.get()) break
            if (clients.isNotEmpty()) broadcastLine("{\"type\":\"ping\"}")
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
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile var latestBitmap: Bitmap? = null
        private set
    @Volatile var cursorNormX: Float = 0.5f
        private set
    @Volatile var cursorNormY: Float = 0.5f
        private set
    @Volatile var currentFps: Int = 0
        private set

    fun addListener(cb: () -> Unit) { listeners.add(cb) }
    fun removeListener(cb: () -> Unit) { listeners.remove(cb) }
    private fun notifyListeners() { listeners.forEach { runCatching { it() } } }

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

    private fun handleStream(sock: Socket) {
        Thread({
            val decodeOpts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
            var fpsCount = 0
            var fpsStart = System.currentTimeMillis()
            runCatching {
                sock.tcpNoDelay = true
                sock.soTimeout = 10_000
                val dis = DataInputStream(sock.getInputStream())
                while (running.get() && !sock.isClosed) {
                    val jpegLen = dis.readInt()
                    dis.readUnsignedShort() // w
                    dis.readUnsignedShort() // h
                    val curX = dis.readUnsignedShort()
                    val curY = dis.readUnsignedShort()
                    if (jpegLen <= 0 || jpegLen > 8 * 1024 * 1024) break
                    val buf = ByteArray(jpegLen)
                    dis.readFully(buf)
                    val bmp = BitmapFactory.decodeByteArray(buf, 0, jpegLen, decodeOpts)
                    if (bmp != null) {
                        latestBitmap = bmp
                        cursorNormX = (curX / 10000f).coerceIn(0f, 1f)
                        cursorNormY = (curY / 10000f).coerceIn(0f, 1f)
                        fpsCount++
                        val now = System.currentTimeMillis()
                        if (now - fpsStart >= 1000L) {
                            currentFps = fpsCount
                            fpsCount = 0
                            fpsStart = now
                        }
                        notifyListeners()
                    }
                }
            }
            runCatching { sock.close() }
            currentFps = 0
            notifyListeners()
        }, "RemoteHub-Stream-Read").start()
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

    suspend fun checkLatest(): Result<RemoteUpdateInfo> = withContext(Dispatchers.IO) {
        val direct = "https://github.com/$REPO/releases/latest/download/version.json"
        val urls = MIRRORS.map { it + direct } + direct
        var lastErr: Exception? = null
        for (u in urls) {
            try {
                val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000; readTimeout = 7000; instanceFollowRedirects = true; useCaches = false
                    setRequestProperty("User-Agent", "RemoteControl-Updater/1.0")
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
    }

    suspend fun downloadAndInstall(context: Context, apkUrl: String, onProgress: (Int) -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        val urls = MIRRORS.map { it + apkUrl } + apkUrl
        val outFile = File(File(context.externalCacheDir ?: context.cacheDir, "updates").apply { mkdirs() }, "RemoteControl_latest.apk")
        var lastErr: Exception? = null
        for (u in urls) {
            try {
                val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 20000; instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "RemoteControl-Updater/1.0")
                }
                if (conn.responseCode in 200..299) {
                    val total = conn.contentLengthLong
                    var done = 0L
                    conn.inputStream.use { inp ->
                        FileOutputStream(outFile).use { out ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val r = inp.read(buf)
                                if (r <= 0) break
                                out.write(buf, 0, r)
                                done += r
                                if (total > 0L) onProgress(((done * 100L) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                    conn.disconnect()
                    if (outFile.exists() && outFile.length() > 100_000L) {
                        onProgress(100)
                        withContext(Dispatchers.Main) { installApk(context, outFile) }
                        return@withContext Result.success(Unit)
                    }
                } else conn.disconnect()
            } catch (e: Exception) { lastErr = e }
        }
        Result.failure(lastErr ?: Exception("下载安装包失败"))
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

package com.pockethub.app

import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object PcInputSyncServer {
    const val TCP_PORT = 8099
    const val UDP_DISCOVERY_PORT = 18921

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private val clients = CopyOnWriteArrayList<ClientSession>()
    private val statusListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    var lastStatusNote: String = "等待电脑端连接"
        private set

    @Volatile
    var pcLockEnabled: Boolean = true
        private set

    @Volatile
    var pcLockedTitle: String = ""
        private set

    private class ClientSession(
        val socket: Socket,
        val remoteIp: String,
        val writer: BufferedWriter
    )

    fun isRunning(): Boolean = running.get()

    fun connectedClients(): List<String> = clients.map { it.remoteIp }.distinct()

    fun connectedCount(): Int = clients.size

    fun addStatusListener(cb: () -> Unit) {
        statusListeners.add(cb)
    }

    fun removeStatusListener(cb: () -> Unit) {
        statusListeners.remove(cb)
    }

    private fun notifyStatus() {
        statusListeners.forEach { runCatching { it() } }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        lastStatusNote = "监听中 :$TCP_PORT"
        notifyStatus()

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
            }.onFailure { err ->
                if (running.get()) {
                    running.set(false)
                    lastStatusNote = "端口启动失败: ${err.message}"
                    notifyStatus()
                }
            }
        }, "PocketHub-PcInput-TCP").start()

        Thread({
            runUdpDiscoveryLoop()
        }, "PocketHub-PcInput-UDP").start()

        Thread({
            runHeartbeatLoop()
        }, "PocketHub-PcInput-Ping").start()
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket?.close() }
        runCatching { udpSocket?.close() }
        serverSocket = null
        udpSocket = null
        clients.forEach { runCatching { it.socket.close() } }
        clients.clear()
        lastStatusNote = "已停止"
        notifyStatus()
    }

    private fun handleNewClient(sock: Socket) {
        runCatching {
            sock.tcpNoDelay = true
            sock.soTimeout = 15_000
            val ip = sock.inetAddress?.hostAddress ?: "PC"
            val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
            val session = ClientSession(sock, ip, writer)
            clients.add(session)
            lastStatusNote = "已连接电脑 ($ip)"
            notifyStatus()

            sendRawToSession(session, JSONObject().apply {
                put("type", "hello")
                put("device", android.os.Build.MODEL ?: "Android")
                put("port", TCP_PORT)
            }.toString())

            Thread({
                runCatching {
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                    while (running.get() && !sock.isClosed) {
                        val line = reader.readLine() ?: break
                        if (line.contains("ping")) {
                            sendRawToSession(session, "{\"type\":\"pong\"}")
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
            }, "PocketHub-PcInput-Read-$ip").start()
        }.onFailure {
            runCatching { sock.close() }
        }
    }

    private fun removeClient(session: ClientSession) {
        if (clients.remove(session)) {
            runCatching { session.socket.close() }
            lastStatusNote = if (clients.isEmpty()) "等待电脑端连接" else "已连接 ${clients.size} 台电脑"
            notifyStatus()
        }
    }

    private fun sendRawToSession(session: ClientSession, jsonLine: String) {
        sendExecutor.execute {
            runCatching {
                session.writer.write(jsonLine)
                session.writer.write("\n")
                session.writer.flush()
            }.onFailure {
                removeClient(session)
            }
        }
    }

    fun sendDiff(deleteCount: Int, insertText: String) {
        if (deleteCount <= 0 && insertText.isEmpty()) return
        if (clients.isEmpty()) return
        val payload = JSONObject().apply {
            put("type", "diff")
            put("del", deleteCount.coerceAtLeast(0))
            put("ins", insertText)
        }.toString()
        broadcastLine(payload)
    }

    fun sendKey(keyCode: String) {
        if (clients.isEmpty()) return
        val payload = JSONObject().apply {
            put("type", "key")
            put("code", keyCode)
        }.toString()
        broadcastLine(payload)
    }

    fun sendLockCmd(action: String) {
        if (clients.isEmpty()) return
        val payload = JSONObject().apply {
            put("type", "lock_cmd")
            put("action", action)
        }.toString()
        broadcastLine(payload)
    }

    fun sendScroll(wheelDelta: Int) {
        if (wheelDelta == 0 || clients.isEmpty()) return
        val payload = JSONObject().apply {
            put("type", "scroll")
            put("dy", wheelDelta)
        }.toString()
        broadcastLine(payload)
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
                }.onFailure {
                    removeClient(session)
                }
            }
        }
    }

    private fun runHeartbeatLoop() {
        while (running.get()) {
            runCatching { Thread.sleep(3_000L) }
            if (!running.get()) break
            if (clients.isNotEmpty()) {
                broadcastLine("{\"type\":\"ping\"}")
            }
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
                intf.interfaceAddresses.forEach { ia ->
                    ia.broadcast?.let { targets.add(it) }
                }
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
                        val ip = NetworkUtils.getLocalIpAddress()
                        val reply = "POCKETHUB_INPUT_HOST|$ip|$TCP_PORT|${android.os.Build.MODEL}".toByteArray(Charsets.UTF_8)
                        ds.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                    }
                }
                runCatching {
                    val ip = NetworkUtils.getLocalIpAddress()
                    if (ip != "127.0.0.1") {
                        val beacon = "POCKETHUB_INPUT_HOST|$ip|$TCP_PORT|${android.os.Build.MODEL}".toByteArray(Charsets.UTF_8)
                        collectBroadcastTargets().forEach { bcast ->
                            runCatching {
                                ds.send(DatagramPacket(beacon, beacon.size, bcast, UDP_DISCOVERY_PORT))
                            }
                        }
                    }
                }
            }
        }
    }
}

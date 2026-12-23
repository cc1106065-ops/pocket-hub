package com.pockethub.aichat

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal object AiSyncSerializer {

    fun getOrCreateDeviceId(ctx: Context): String {
        val sp = ctx.getSharedPreferences("aichat_sync_meta", Context.MODE_PRIVATE)
        val existing = sp.getString("device_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString().take(12)
        sp.edit().putString("device_id", created).apply()
        return created
    }

    fun getLocalIpv4(): String {
        return runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching ""
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress.orEmpty()
                        if (host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172.")) {
                            return@runCatching host
                        }
                    }
                }
            }
            ""
        }.getOrDefault("")
    }

    fun buildSyncJson(data: AiAppStateData, deviceId: String): String {
        val s = data.settings
        val root = JSONObject()
        root.put("schema", 1)
        root.put("deviceId", deviceId)
        root.put("updatedAt", s.syncUpdatedAt)

        // 同步项勾选状态本身也会同步给其他设备
        root.put("syncFlags", JSONObject().apply {
            put("syncEnabled", s.syncEnabled)
            put("syncProviders", s.syncProviders)
            put("syncVoice", s.syncVoice)
            put("syncTypography", s.syncTypography)
            put("syncTheme", s.syncTheme)
            put("syncParams", s.syncParams)
        })

        if (s.syncProviders) {
            val pArr = JSONArray()
            data.providers.forEach { p ->
                pArr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("baseUrl", p.baseUrl)
                    put("apiKey", p.apiKey)
                    put("apiProtocol", p.apiProtocol)
                    put("defaultModel", p.defaultModel)
                    put("models", JSONArray(p.models))
                    put("enabled", p.enabled)
                })
            }
            root.put("providers", pArr)
        }

        if (s.syncVoice) {
            root.put("voice", JSONObject().apply {
                put("voiceEngine", s.voiceEngine)
                put("voiceApiKey", s.voiceApiKey)
            })
        }

        if (s.syncTypography) {
            root.put("typography", JSONObject().apply {
                put("fontScalePct", s.fontScalePct)
                put("bodyFontWeight", s.bodyFontWeight)
                put("boldFontWeight", s.boldFontWeight)
            })
        }

        if (s.syncTheme) {
            root.put("theme", JSONObject().apply {
                put("darkMode", s.darkMode)
                put("themePreset", s.themePreset)
                put("accentPreset", s.accentPreset)
            })
        }

        if (s.syncParams) {
            root.put("params", JSONObject().apply {
                put("reasoningEffort", s.reasoningEffort)
                put("temperature", s.temperature.toDouble())
                put("topP", s.topP.toDouble())
                put("contextTurns", s.contextTurns)
                put("maxTokens", s.maxTokens)
                put("showReasoningDetails", s.showReasoningDetails)
                put("cameraPrewarmMs", s.cameraPrewarmMs)
            })
        }

        return root.toString()
    }

    fun applySyncJson(
        local: AiAppStateData,
        rawJson: String,
        localDeviceId: String,
        force: Boolean = false
    ): AiAppStateData? {
        return runCatching {
            val root = JSONObject(rawJson)
            val remoteDev = root.optString("deviceId", "")
            val remoteTs = root.optLong("updatedAt", 0L)
            if (remoteTs <= 0L) return null
            if (!force && remoteDev == localDeviceId) return null
            if (!force && remoteTs <= local.settings.syncUpdatedAt) return null

            var nextSettings = local.settings.copy(syncUpdatedAt = remoteTs)
            var nextProviders = local.providers

            val flags = root.optJSONObject("syncFlags")
            val fProviders = flags?.optBoolean("syncProviders", nextSettings.syncProviders) ?: nextSettings.syncProviders
            val fVoice = flags?.optBoolean("syncVoice", nextSettings.syncVoice) ?: nextSettings.syncVoice
            val fTypo = flags?.optBoolean("syncTypography", nextSettings.syncTypography) ?: nextSettings.syncTypography
            val fTheme = flags?.optBoolean("syncTheme", nextSettings.syncTheme) ?: nextSettings.syncTheme
            val fParams = flags?.optBoolean("syncParams", nextSettings.syncParams) ?: nextSettings.syncParams
            val fEnabled = flags?.optBoolean("syncEnabled", nextSettings.syncEnabled) ?: nextSettings.syncEnabled

            // 同步对方的勾选/关闭状态
            nextSettings = nextSettings.copy(
                syncEnabled = fEnabled,
                syncProviders = fProviders,
                syncVoice = fVoice,
                syncTypography = fTypo,
                syncTheme = fTheme,
                syncParams = fParams
            )

            if (fProviders && root.has("providers")) {
                val pArr = root.optJSONArray("providers")
                if (pArr != null && pArr.length() > 0) {
                    val parsed = mutableListOf<AiProvider>()
                    for (i in 0 until pArr.length()) {
                        val o = pArr.optJSONObject(i) ?: continue
                        val mArr = o.optJSONArray("models")
                        val models = mutableListOf<String>()
                        if (mArr != null) {
                            for (j in 0 until mArr.length()) {
                                val mv = mArr.optString(j).trim()
                                if (mv.isNotEmpty()) models.add(mv)
                            }
                        }
                        val defM = o.optString("defaultModel", "").ifBlank { models.firstOrNull() ?: "gpt-4o-mini" }
                        if (models.isEmpty()) models.add(defM)
                        parsed.add(
                            AiProvider(
                                id = o.optString("id", UUID.randomUUID().toString()),
                                name = o.optString("name", "自定义接口"),
                                baseUrl = o.optString("baseUrl", ""),
                                apiKey = o.optString("apiKey", ""),
                                apiProtocol = o.optString("apiProtocol", "OPENAI_CHAT"),
                                defaultModel = defM,
                                models = models,
                                enabled = o.optBoolean("enabled", true)
                            )
                        )
                    }
                    if (parsed.isNotEmpty()) nextProviders = parsed
                }
            }

            if (fVoice && root.has("voice")) {
                val vo = root.optJSONObject("voice")
                if (vo != null) {
                    nextSettings = nextSettings.copy(
                        voiceEngine = vo.optString("voiceEngine", nextSettings.voiceEngine).ifBlank { nextSettings.voiceEngine },
                        voiceApiKey = vo.optString("voiceApiKey", nextSettings.voiceApiKey)
                    )
                }
            }

            if (fTypo && root.has("typography")) {
                val to = root.optJSONObject("typography")
                if (to != null) {
                    nextSettings = nextSettings.copy(
                        fontScalePct = to.optInt("fontScalePct", nextSettings.fontScalePct).coerceIn(60, 180),
                        bodyFontWeight = to.optInt("bodyFontWeight", nextSettings.bodyFontWeight).coerceIn(300, 1200),
                        boldFontWeight = to.optInt("boldFontWeight", nextSettings.boldFontWeight).coerceIn(300, 1200)
                    )
                }
            }

            if (fTheme && root.has("theme")) {
                val th = root.optJSONObject("theme")
                if (th != null) {
                    val preset = th.optString("themePreset", nextSettings.themePreset).ifBlank { nextSettings.themePreset }
                    val accent = th.optString("accentPreset", nextSettings.accentPreset).ifBlank { nextSettings.accentPreset }
                    val dark = th.optBoolean("darkMode", nextSettings.darkMode)
                    nextSettings = nextSettings.copy(
                        darkMode = dark,
                        themePreset = preset,
                        accentPreset = accent
                    )
                }
            }

            if (fParams && root.has("params")) {
                val po = root.optJSONObject("params")
                if (po != null) {
                    nextSettings = nextSettings.copy(
                        reasoningEffort = po.optString("reasoningEffort", nextSettings.reasoningEffort),
                        temperature = po.optDouble("temperature", nextSettings.temperature.toDouble()).toFloat(),
                        topP = po.optDouble("topP", nextSettings.topP.toDouble()).toFloat(),
                        contextTurns = po.optInt("contextTurns", nextSettings.contextTurns),
                        maxTokens = po.optInt("maxTokens", nextSettings.maxTokens),
                        showReasoningDetails = po.optBoolean("showReasoningDetails", nextSettings.showReasoningDetails),
                        cameraPrewarmMs = po.optInt("cameraPrewarmMs", nextSettings.cameraPrewarmMs)
                    )
                }
            }

            // 如果同步了服务商，顺手把当前会话对齐到首个有效服务商（若原服务商已不存在）
            val validIds = nextProviders.map { it.id }.toSet()
            val primaryProv = nextProviders.firstOrNull { it.apiKey.isNotBlank() } ?: nextProviders.first()
            val nextSessions = local.sessions.map { sess ->
                if (sess.providerId !in validIds) {
                    sess.copy(providerId = primaryProv.id, modelName = primaryProv.defaultModel)
                } else {
                    sess
                }
            }

            local.copy(
                providers = nextProviders,
                sessions = nextSessions,
                settings = nextSettings
            )
        }.getOrNull()
    }
}

internal class AiLanSyncEngine(
    private val deviceId: String,
    private val httpPort: Int = 8766,
    private val udpPort: Int = 8767,
    private val getLatestData: () -> AiAppStateData,
    private val onRemoteStateReceived: (String, String) -> Unit
) {
    private val running = AtomicBoolean(false)
    @Volatile
    private var udpSocket: DatagramSocket? = null
    val peers = ConcurrentHashMap<String, Long>() // peerIp -> lastSeenMs

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread({
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(java.net.InetSocketAddress(udpPort))
                }
                udpSocket = sock
                val buf = ByteArray(2048)
                while (running.get()) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                    } catch (_: Throwable) {
                        break
                    }
                    val peerIp = pkt.address?.hostAddress.orEmpty()
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                    handleUdpMessage(peerIp, msg)
                }
            } catch (_: Throwable) {
            } finally {
                stop()
            }
        }, "AiChat-UdpSync").start()

        // 启动后主动探测一次同局域网设备并拉取最新配置
        Thread({
            runCatching {
                Thread.sleep(600)
                broadcastPacket("HELLO", getLatestData().settings.syncUpdatedAt)
                val url = getLatestData().settings.syncServerUrl.trim()
                if (url.isNotEmpty() && getLatestData().settings.syncEnabled) {
                    pullFromCloud(url, getLatestData().settings.syncServerToken.trim())
                }
            }
        }, "AiChat-SyncBoot").start()
    }

    fun stop() {
        running.set(false)
        runCatching { udpSocket?.close() }
        udpSocket = null
    }

    private fun handleUdpMessage(peerIp: String, raw: String) {
        if (peerIp.isBlank()) return
        val localIp = AiSyncSerializer.getLocalIpv4()
        if (peerIp == localIp) return
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val remoteDev = obj.optString("deviceId", "")
        if (remoteDev.isBlank() || remoteDev == deviceId) return
        val remotePort = obj.optInt("port", httpPort)
        val remoteTs = obj.optLong("updatedAt", 0L)
        val kind = obj.optString("type", "")

        peers[peerIp] = System.currentTimeMillis()
        val local = getLatestData()

        if (kind == "HELLO") {
            if (local.settings.syncUpdatedAt > 0L) {
                sendUnicast(peerIp, "ANNOUNCE", local.settings.syncUpdatedAt)
            }
        }
        if (local.settings.syncEnabled && remoteTs > local.settings.syncUpdatedAt) {
            Thread({
                fetchFromPeer(peerIp, remotePort)
            }, "AiChat-PullPeer").start()
        }
    }

    fun pushToAll(data: AiAppStateData, onDone: ((String) -> Unit)? = null) {
        Thread({
            val payload = AiSyncSerializer.buildSyncJson(data, deviceId)
            broadcastPacket("ANNOUNCE", data.settings.syncUpdatedAt)
            var lanOk = 0
            val activePeers = peers.keys.toList()
            for (ip in activePeers) {
                if (postToPeer(ip, httpPort, payload)) lanOk++
            }
            var cloudStatus = ""
            val url = data.settings.syncServerUrl.trim()
            if (url.isNotEmpty()) {
                val ok = pushToCloud(url, data.settings.syncServerToken.trim(), payload)
                cloudStatus = if (ok) " · 云端已上传" else " · 云端上传失败"
            }
            onDone?.invoke("已广播同步 (直推 $lanOk 台局域网设备$cloudStatus)")
        }, "AiChat-PushAll").start()
    }

    fun pullFromAll(data: AiAppStateData, onDone: ((String) -> Unit)? = null) {
        Thread({
            broadcastPacket("HELLO", data.settings.syncUpdatedAt)
            var pulled = 0
            for (ip in peers.keys.toList()) {
                if (fetchFromPeer(ip, httpPort)) pulled++
            }
            val url = data.settings.syncServerUrl.trim()
            var cloudOk = false
            if (url.isNotEmpty()) {
                cloudOk = pullFromCloud(url, data.settings.syncServerToken.trim())
            }
            onDone?.invoke(
                when {
                    cloudOk -> "已从云端拉取最新配置"
                    pulled > 0 -> "已从局域网设备检查同步 ($pulled 台)"
                    else -> "已向局域网广播查找设备，如其他手机在线将自动同步"
                }
            )
        }, "AiChat-PullAll").start()
    }

    private fun broadcastPacket(type: String, updatedAt: Long) {
        runCatching {
            val payload = JSONObject().apply {
                put("type", type)
                put("deviceId", deviceId)
                put("port", httpPort)
                put("updatedAt", updatedAt)
            }.toString().toByteArray(Charsets.UTF_8)
            DatagramSocket().use { ds ->
                ds.broadcast = true
                val bcast = InetAddress.getByName("255.255.255.255")
                ds.send(DatagramPacket(payload, payload.size, bcast, udpPort))
                val localIp = AiSyncSerializer.getLocalIpv4()
                val parts = localIp.split(".")
                if (parts.size == 4) {
                    val sub = InetAddress.getByName("${parts[0]}.${parts[1]}.${parts[2]}.255")
                    ds.send(DatagramPacket(payload, payload.size, sub, udpPort))
                }
            }
        }
    }

    private fun sendUnicast(ip: String, type: String, updatedAt: Long) {
        runCatching {
            val payload = JSONObject().apply {
                put("type", type)
                put("deviceId", deviceId)
                put("port", httpPort)
                put("updatedAt", updatedAt)
            }.toString().toByteArray(Charsets.UTF_8)
            DatagramSocket().use { ds ->
                ds.send(DatagramPacket(payload, payload.size, InetAddress.getByName(ip), udpPort))
            }
        }
    }

    private fun fetchFromPeer(ip: String, port: Int): Boolean {
        return runCatching {
            val conn = (URL("http://$ip:$port/sync_state").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 4000
            }
            try {
                if (conn.responseCode in 200..299) {
                    val text = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    if (text.startsWith("{")) {
                        onRemoteStateReceived(text, "局域网 $ip")
                        true
                    } else false
                } else false
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun postToPeer(ip: String, port: Int, json: String): Boolean {
        return runCatching {
            val bytes = json.toByteArray(Charsets.UTF_8)
            val conn = (URL("http://$ip:$port/sync_push").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 2500
                readTimeout = 4000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                conn.outputStream.use { it.write(bytes) }
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun pushToCloud(url: String, token: String, json: String): Boolean {
        return runCatching {
            val bytes = json.toByteArray(Charsets.UTF_8)
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                connectTimeout = 6000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                if (token.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            try {
                conn.outputStream.use { it.write(bytes) }
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun pullFromCloud(url: String, token: String): Boolean {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 8000
                if (token.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            try {
                if (conn.responseCode in 200..299) {
                    val text = conn.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
                    if (text.startsWith("{")) {
                        onRemoteStateReceived(text, "云端服务器")
                        true
                    } else false
                } else false
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }
}

@Composable
internal fun SyncSettingsDialog(
    settings: AiGlobalSettings,
    peerCount: Int,
    onDismiss: () -> Unit,
    onSaveAndUpload: (AiGlobalSettings) -> Unit,
    onPullNow: (AiGlobalSettings) -> Unit
) {
    var syncEnabled by remember { mutableStateOf(settings.syncEnabled) }
    var syncProviders by remember { mutableStateOf(settings.syncProviders) }
    var syncVoice by remember { mutableStateOf(settings.syncVoice) }
    var syncTypography by remember { mutableStateOf(settings.syncTypography) }
    var syncTheme by remember { mutableStateOf(settings.syncTheme) }
    var syncParams by remember { mutableStateOf(settings.syncParams) }
    var serverUrl by remember { mutableStateOf(settings.syncServerUrl) }
    var serverToken by remember { mutableStateOf(settings.syncServerToken) }

    val localIp = remember { AiSyncSerializer.getLocalIpv4().ifBlank { "未连 Wi-Fi" } }
    val lastTimeStr = remember(settings.syncUpdatedAt) {
        if (settings.syncUpdatedAt <= 0L) "尚未同步"
        else SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(settings.syncUpdatedAt))
    }

    fun buildNextSettings(bumpTime: Boolean): AiGlobalSettings = settings.copy(
        syncEnabled = syncEnabled,
        syncProviders = syncProviders,
        syncVoice = syncVoice,
        syncTypography = syncTypography,
        syncTheme = syncTheme,
        syncParams = syncParams,
        syncServerUrl = serverUrl.trim(),
        syncServerToken = serverToken.trim(),
        syncUpdatedAt = if (bumpTime) System.currentTimeMillis() else settings.syncUpdatedAt
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.84f),
            shape = RoundedCornerShape(18.dp),
            color = SurfaceDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "☁ 多设备自动同步",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    SmallChipButton("关闭", ChipIdleBg, onDismiss)
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    "本机: $localIp:8766 · 已发现局域网设备: $peerCount 台 · 上次: $lastTimeStr",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SyncSwitchRow(
                        title = "开启自动上传 & 自动下载",
                        desc = "任一设备改完自动同步全设备，且同步勾选开关本身也会跟着同步",
                        checked = syncEnabled,
                        onCheckedChange = { syncEnabled = it }
                    )

                    Text("选择要同步的内容（关掉的项目不会覆盖其他设备）：", color = TextSecondary, fontSize = 11.sp)

                    SyncSwitchRow(
                        title = "API 接口、模型与密钥",
                        desc = "同步服务商地址、协议、API Key 与模型列表",
                        checked = syncProviders,
                        onCheckedChange = { syncProviders = it }
                    )
                    SyncSwitchRow(
                        title = "语音引擎与语音密钥",
                        desc = "同步 Groq / 硅基流动语音识别引擎及 Key",
                        checked = syncVoice,
                        onCheckedChange = { syncVoice = it }
                    )
                    SyncSwitchRow(
                        title = "字号大小与正文/加粗粗细",
                        desc = "同步实时调字的字号百分比、正文与加粗粗细",
                        checked = syncTypography,
                        onCheckedChange = { syncTypography = it }
                    )
                    SyncSwitchRow(
                        title = "背景主题与点缀配色",
                        desc = "同步 6 套背景主题和点缀强调色",
                        checked = syncTheme,
                        onCheckedChange = { syncTheme = it }
                    )
                    SyncSwitchRow(
                        title = "模型参数（温度/上下文/思考）",
                        desc = "同步温度、上下文轮数、思考强度与相机预热",
                        checked = syncParams,
                        onCheckedChange = { syncParams = it }
                    )

                    Spacer(Modifier.height(4.dp))
                    Text("跨网云端同步地址（可选，同 Wi-Fi 局域网留空即可自动互传）：", color = TextSecondary, fontSize = 11.sp)
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("云端 JSON 接口 URL (支持 PUT/GET)", fontSize = 12.sp) },
                        singleLine = true,
                        colors = darkFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serverToken,
                        onValueChange = { serverToken = it },
                        label = { Text("云端 Token (可选)", fontSize = 12.sp) },
                        singleLine = true,
                        colors = darkFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardDark)
                            .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
                            .clickable { onPullNow(buildNextSettings(bumpTime = false)) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⬇ 立即拉取最新", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AccentBlue)
                            .clickable { onSaveAndUpload(buildNextSettings(bumpTime = true)) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⬆ 保存并上传全设备", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncSwitchRow(
    title: String,
    desc: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardDark)
            .border(1.dp, BorderDark, RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, color = TextSecondary, fontSize = 10.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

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
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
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

    fun buildSyncJson(data: AiAppStateData, deviceId: String): String {
        val s = data.settings
        val root = JSONObject()
        root.put("schema", 2)
        root.put("deviceId", deviceId)
        root.put("updatedAt", s.syncUpdatedAt)

        // 勾选/关闭的同步开关本身也随云端同步到所有设备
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
                    put("protocol", p.protocol.name)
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
            if (remoteTs <= 0L) return@runCatching null
            if (!force && remoteDev == localDeviceId) return@runCatching null
            if (!force && remoteTs <= local.settings.syncUpdatedAt) return@runCatching null

            var nextSettings = local.settings.copy(syncUpdatedAt = remoteTs)
            var nextProviders = local.providers

            val flags = root.optJSONObject("syncFlags")
            val fProviders = flags?.optBoolean("syncProviders", nextSettings.syncProviders) ?: nextSettings.syncProviders
            val fVoice = flags?.optBoolean("syncVoice", nextSettings.syncVoice) ?: nextSettings.syncVoice
            val fTypo = flags?.optBoolean("syncTypography", nextSettings.syncTypography) ?: nextSettings.syncTypography
            val fTheme = flags?.optBoolean("syncTheme", nextSettings.syncTheme) ?: nextSettings.syncTheme
            val fParams = flags?.optBoolean("syncParams", nextSettings.syncParams) ?: nextSettings.syncParams
            val fEnabled = flags?.optBoolean("syncEnabled", nextSettings.syncEnabled) ?: nextSettings.syncEnabled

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
                                protocol = when (o.optString("protocol", o.optString("apiProtocol", "OPENAI")).uppercase(Locale.US)) {
                                    "GEMINI" -> ApiProtocol.GEMINI
                                    "OPENAI_RESPONSES", "RESPONSES" -> ApiProtocol.OPENAI_RESPONSES
                                    else -> ApiProtocol.OPENAI
                                },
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

/**
 * 纯云端中转跨网自动同步引擎：
 * - 不限制局域网/同一 Wi-Fi，任何手机开流量或异地 Wi-Fi 打开即自动检测云端最新配置
 * - 支持自定义云端中转地址（Cloudflare Worker / 自建 HTTP PUT+GET 接口）或 GitHub Gist API
 */
internal class AiCloudSyncEngine(
    private val deviceId: String,
    private val getLatestData: () -> AiAppStateData,
    private val onRemoteStateReceived: (String, String) -> Unit
) {
    private val running = AtomicBoolean(false)

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread({
            try {
                // 启动后立刻检测一次云端中转
                Thread.sleep(700L)
                while (running.get()) {
                    val data = getLatestData()
                    val url = data.settings.syncServerUrl.trim()
                    if (data.settings.syncEnabled && url.isNotEmpty()) {
                        pullFromCloud(
                            rawUrl = url,
                            token = data.settings.syncServerToken.trim(),
                            roomId = data.settings.syncRoomId.trim().ifBlank { "default" }
                        )
                    }
                    // 每 30 秒轻量轮询一次云端中转
                    for (i in 0 until 30) {
                        if (!running.get()) break
                        Thread.sleep(1000L)
                    }
                }
            } catch (_: Throwable) {
            }
        }, "AiChat-CloudSync").start()
    }

    fun stop() {
        running.set(false)
    }

    private fun isGitHubGistUrl(url: String): Boolean =
        url.contains("api.github.com/gists/", ignoreCase = true)

    private fun resolveCustomUrl(rawUrl: String, roomId: String): String {
        if (isGitHubGistUrl(rawUrl)) return rawUrl
        val sep = if (rawUrl.contains("?")) "&" else "?"
        val enc = runCatching { URLEncoder.encode(roomId, "UTF-8") }.getOrDefault(roomId)
        return "${rawUrl}${sep}room=$enc"
    }

    fun pushToCloudAsync(data: AiAppStateData, onDone: ((String) -> Unit)? = null) {
        Thread({
            val url = data.settings.syncServerUrl.trim()
            if (url.isEmpty()) {
                onDone?.invoke("请先填入云端中转地址")
            } else {
                val token = data.settings.syncServerToken.trim()
                val roomId = data.settings.syncRoomId.trim().ifBlank { "default" }
                val payload = AiSyncSerializer.buildSyncJson(data, deviceId)
                val err = pushToCloud(url, token, roomId, payload)
                if (err == null) {
                    onDone?.invoke("☁ 已上传到云端中转，其他手机打开将自动同步")
                } else {
                    onDone?.invoke("云端上传失败：$err")
                }
            }
        }, "AiChat-CloudPush").start()
    }

    fun pullFromCloudAsync(data: AiAppStateData, force: Boolean = false, onDone: ((String) -> Unit)? = null) {
        Thread({
            val url = data.settings.syncServerUrl.trim()
            if (url.isEmpty()) {
                onDone?.invoke("请先填入云端中转地址")
            } else {
                val token = data.settings.syncServerToken.trim()
                val roomId = data.settings.syncRoomId.trim().ifBlank { "default" }
                val (ok, msg) = pullFromCloud(url, token, roomId, force)
                onDone?.invoke(if (ok) msg else "云端拉取提示：$msg")
            }
        }, "AiChat-CloudPull").start()
    }

    private fun pushToCloud(rawUrl: String, token: String, roomId: String, json: String): String? {
        return runCatching {
            val isGist = isGitHubGistUrl(rawUrl)
            val targetUrl = resolveCustomUrl(rawUrl, roomId)
            val bodyStr = if (isGist) {
                val fileName = "aichat_sync_${roomId.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json"
                JSONObject().apply {
                    put("files", JSONObject().apply {
                        put(fileName, JSONObject().apply {
                            put("content", json)
                        })
                    })
                }.toString()
            } else {
                json
            }
            val bytes = bodyStr.toByteArray(Charsets.UTF_8)
            val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = if (isGist) "PATCH" else "PUT"
                connectTimeout = 8000
                readTimeout = 10000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-Sync-Room", roomId)
                if (isGist) {
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                if (token.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            try {
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                if (code in 200..299) null else "HTTP $code"
            } finally {
                conn.disconnect()
            }
        }.getOrElse { it.message ?: "网络异常" }
    }

    private fun pullFromCloud(
        rawUrl: String,
        token: String,
        roomId: String,
        force: Boolean = false
    ): Pair<Boolean, String> {
        return runCatching {
            val isGist = isGitHubGistUrl(rawUrl)
            val targetUrl = resolveCustomUrl(rawUrl, roomId)
            val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("X-Sync-Room", roomId)
                if (isGist) {
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                if (token.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) return@runCatching false to "HTTP $code"
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
                val syncJson = if (isGist) {
                    val fileName = "aichat_sync_${roomId.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json"
                    val root = JSONObject(text)
                    val files = root.optJSONObject("files")
                    val target = files?.optJSONObject(fileName)
                        ?: files?.keys()?.let { ks -> if (ks.hasNext()) files.optJSONObject(ks.next()) else null }
                    target?.optString("content", "").orEmpty().trim()
                } else {
                    text
                }
                if (syncJson.startsWith("{")) {
                    onRemoteStateReceived(syncJson, if (force) "云端手动拉取" else "云端中转")
                    true to "☁ 已检测云端最新配置"
                } else {
                    false to "云端暂无同步记录"
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { false to (it.message ?: "连接失败") }
    }
}

@Composable
internal fun SyncSettingsDialog(
    settings: AiGlobalSettings,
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
    var roomId by remember { mutableStateOf(settings.syncRoomId.ifBlank { "default" }) }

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
        syncRoomId = roomId.trim().ifBlank { "default" },
        syncUpdatedAt = if (bumpTime) System.currentTimeMillis() else settings.syncUpdatedAt
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.86f),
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
                        "☁ 云端中转跨网同步",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    SmallChipButton("关闭", ChipIdleBg, onDismiss)
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    "不限局域网/流量 · 打开即自动检测云端最新配置 · 上次: $lastTimeStr",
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
                    Text("云端中转器配置（所有手机填同一地址 + 房间号即可跨网自动互通）：", color = TextSecondary, fontSize = 11.sp)
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("云端中转 URL（自建 Worker 或 GitHub Gist API）", fontSize = 11.sp) },
                        singleLine = true,
                        colors = darkFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = roomId,
                            onValueChange = { roomId = it },
                            label = { Text("同步房间号", fontSize = 11.sp) },
                            singleLine = true,
                            colors = darkFieldColors(),
                            modifier = Modifier.weight(0.45f)
                        )
                        OutlinedTextField(
                            value = serverToken,
                            onValueChange = { serverToken = it },
                            label = { Text("中转密钥/Token(可选)", fontSize = 11.sp) },
                            singleLine = true,
                            colors = darkFieldColors(),
                            modifier = Modifier.weight(0.55f)
                        )
                    }

                    SyncSwitchRow(
                        title = "开启自动上传 & 打开自动下载",
                        desc = "任一手机改完自动传云端，别的手机一打开就自动同步最新配置",
                        checked = syncEnabled,
                        onCheckedChange = { syncEnabled = it }
                    )

                    Text("勾选要同步的项目（勾选/关闭状态本身也会同步给其他手机）：", color = TextSecondary, fontSize = 11.sp)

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
                        desc = "同步字号百分比、正文与加粗粗细（0%-150%）",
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
                        Text("⬇ 立即检测拉取", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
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
                        Text("⬆ 保存并上传云端", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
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

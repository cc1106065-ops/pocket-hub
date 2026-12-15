package com.pockethub.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ApiChannel(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val protocol: String = "OPENAI", // OPENAI or GEMINI
    val baseUrl: String,
    val apiKey: String,
    val defaultModel: String = "deepseek-chat",
    val models: List<String> = emptyList(),
    val enabled: Boolean = true,
    val priority: Int = 1,
    val totalRequests: Int = 0,
    val failedRequests: Int = 0,
    val totalTokens: Long = 0L
)

data class ApiLogEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val channelName: String,
    val model: String,
    val statusCode: Int,
    val latencyMs: Long,
    val tokens: Int,
    val summary: String
)

data class ChatAttachment(
    val name: String,
    val mimeType: String,
    val isImage: Boolean,
    val base64Data: String = "",
    val textContent: String = "",
    val sizeBytes: Long = 0L
)

data class ChatMessage(
    val role: String,
    val content: String,
    val model: String = "",
    val thinking: String = "",
    val attachmentLabel: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class ChatSession(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String = "新对话",
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList()
)

data class ClipItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val text: String,
    val source: String = "本机",
    val timestamp: Long = System.currentTimeMillis()
)

data class GlueTask(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val type: String, // GITHUB_ACTIONS, HTTP_CHECK, WEBHOOK_POST
    val url: String,
    val bodyJson: String = "",
    val intervalMinutes: Int = 2,
    val enabled: Boolean = true,
    val lastRunAt: Long = 0L,
    val lastStatus: String = "等待首次执行",
    val lastSignature: String = ""
)

data class GlueLogEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val taskName: String,
    val success: Boolean,
    val message: String
)


data class MacroButton(
    val id: String = UUID.randomUUID().toString().take(8),
    val label: String,
    val actionType: String = "CLIP", // CLIP, HTTP_GET, HTTP_POST
    val payload: String
)

data class WebBookmark(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String,
    val url: String
)

data class QuickMemo(
    val id: String = UUID.randomUUID().toString().take(8),
    val content: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class CountdownItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String,
    val targetDate: String = "",
    val streakDays: Int = 0,
    val lastCheckDate: String = ""
)

data class TallyCounter(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val count: Int = 0
)

data class HubConfig(
    val apiPort: Int = 8080,
    val filePort: Int = 8090,
    val apiEnabled: Boolean = true,
    val glueEnabled: Boolean = false,
    val fileEnabled: Boolean = true,
    val githubRepo: String = "cc1106065-ops/pocket-hub",
    val useChinaMirror: Boolean = true,
    val autoCheckUpdate: Boolean = true,
    val autoDownloadPromptInstall: Boolean = true,
    val updateCheckSeconds: Int = 5,
    val batteryAlertTempC: Float = 42.0f,
    val keepScreenOnAi: Boolean = true,
    val darkMode: Boolean = false,
    val selectedModel: String = "auto",
    val thinkingLevel: String = "off",
    val chatMode: String = "平衡",
    val fontScalePercent: Int = 100
)

object PromptPresets {
    val roles = listOf(
        "普通快问" to "",
        "科研助手" to "你是一位严谨的科研与学术助手。回答问题时请逻辑清晰、分点阐述核心原理、方法、公式或实验思路，直接给出可落地结论，不废话。",
        "论文润色" to "你是一位专业学术编辑。请帮我将文本润色或翻译为地道、流畅、严谨的学术表达，保留专业术语准确性。",
        "代码调试" to "你是一位资深全栈工程师。直接定位问题根因并给出完整可运行代码，避免空泛解释。"
    )

    fun systemPromptFor(roleName: String): String {
        return roles.firstOrNull { it.first == roleName }?.second ?: ""
    }
}

object HubStore {
    private const val PREF = "pockethub_store_v1"
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(cb: () -> Unit) {
        synchronized(listeners) { listeners.add(cb) }
    }

    fun removeListener(cb: () -> Unit) {
        synchronized(listeners) { listeners.remove(cb) }
    }

    private fun notifyChanged() {
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { runCatching { it() } }
    }

    fun formatTime(ms: Long): String {
        if (ms <= 0L) return "--:--:--"
        return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
    }

    fun loadConfig(context: Context): HubConfig {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        return HubConfig(
            apiPort = sp.getInt("api_port", 8080),
            filePort = sp.getInt("file_port", 8090),
            apiEnabled = sp.getBoolean("api_enabled", true),
            glueEnabled = sp.getBoolean("glue_enabled", false),
            fileEnabled = sp.getBoolean("file_enabled", true),
            githubRepo = sp.getString("github_repo", "cc1106065-ops/pocket-hub") ?: "cc1106065-ops/pocket-hub",
            useChinaMirror = sp.getBoolean("use_china_mirror", true),
            autoCheckUpdate = sp.getBoolean("auto_check_update", true),
            autoDownloadPromptInstall = sp.getBoolean("auto_download_install", true),
            updateCheckSeconds = sp.getInt("update_check_sec", 5).coerceIn(5, 600),
            batteryAlertTempC = sp.getFloat("battery_alert_temp", 42.0f),
            keepScreenOnAi = sp.getBoolean("keep_screen_on_ai", true),
            darkMode = sp.getBoolean("dark_mode", false),
            selectedModel = sp.getString("chat_selected_model", "auto") ?: "auto",
            thinkingLevel = sp.getString("chat_thinking_level", "off") ?: "off",
            chatMode = sp.getString("chat_mode", "平衡") ?: "平衡",
            fontScalePercent = sp.getInt("font_scale_percent", 100).coerceIn(50, 150)
        )
    }

    fun saveConfig(context: Context, cfg: HubConfig) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putInt("api_port", cfg.apiPort)
            .putInt("file_port", cfg.filePort)
            .putBoolean("api_enabled", cfg.apiEnabled)
            .putBoolean("glue_enabled", cfg.glueEnabled)
            .putBoolean("file_enabled", cfg.fileEnabled)
            .putString("github_repo", cfg.githubRepo.trim().ifEmpty { "cc1106065-ops/pocket-hub" })
            .putBoolean("use_china_mirror", cfg.useChinaMirror)
            .putBoolean("auto_check_update", cfg.autoCheckUpdate)
            .putBoolean("auto_download_install", cfg.autoDownloadPromptInstall)
            .putInt("update_check_sec", cfg.updateCheckSeconds.coerceIn(5, 600))
            .putFloat("battery_alert_temp", cfg.batteryAlertTempC)
            .putBoolean("keep_screen_on_ai", cfg.keepScreenOnAi)
            .putBoolean("dark_mode", cfg.darkMode)
            .putString("chat_selected_model", cfg.selectedModel)
            .putString("chat_thinking_level", cfg.thinkingLevel)
            .putString("chat_mode", cfg.chatMode)
            .putInt("font_scale_percent", cfg.fontScalePercent.coerceIn(50, 150))
            .apply()
        notifyChanged()
    }

    fun loadChannels(context: Context): List<ApiChannel> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("api_channels", null)
        if (raw.isNullOrBlank()) return emptyList()
        val list = mutableListOf<ApiChannel>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    ApiChannel(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        name = o.optString("name", "未命名通道"),
                        protocol = o.optString("protocol", "OPENAI"),
                        baseUrl = o.optString("baseUrl", ""),
                        apiKey = o.optString("apiKey", ""),
                        defaultModel = o.optString("defaultModel", "deepseek-chat"),
                        models = run {
                            val mArr = o.optJSONArray("models")
                            if (mArr != null) {
                                (0 until mArr.length()).mapNotNull { idx ->
                                    mArr.optString(idx, "").trim().takeIf { it.isNotEmpty() }
                                }
                            } else emptyList()
                        },
                        enabled = o.optBoolean("enabled", true),
                        priority = o.optInt("priority", i + 1),
                        totalRequests = o.optInt("totalRequests", 0),
                        failedRequests = o.optInt("failedRequests", 0),
                        totalTokens = o.optLong("totalTokens", 0L)
                    )
                )
            }
        }
        return list.sortedBy { it.priority }
    }

    fun saveChannels(context: Context, channels: List<ApiChannel>) {
        val arr = JSONArray()
        channels.forEachIndexed { idx, ch ->
            arr.put(JSONObject().apply {
                put("id", ch.id)
                put("name", ch.name)
                put("protocol", ch.protocol)
                put("baseUrl", ch.baseUrl.trim())
                put("apiKey", ch.apiKey.trim())
                put("defaultModel", ch.defaultModel.trim().ifEmpty { "deepseek-chat" })
                put("models", JSONArray().apply { ch.models.distinct().forEach { put(it) } })
                put("enabled", ch.enabled)
                put("priority", idx + 1)
                put("totalRequests", ch.totalRequests)
                put("failedRequests", ch.failedRequests)
                put("totalTokens", ch.totalTokens)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("api_channels", arr.toString())
            .apply()
        notifyChanged()
    }

    fun recordChannelStat(context: Context, channelId: String, success: Boolean, tokens: Int) {
        synchronized(this) {
            val list = loadChannels(context).map { ch ->
                if (ch.id == channelId) {
                    ch.copy(
                        totalRequests = ch.totalRequests + 1,
                        failedRequests = ch.failedRequests + if (success) 0 else 1,
                        totalTokens = ch.totalTokens + tokens.coerceAtLeast(0)
                    )
                } else ch
            }
            saveChannels(context, list)
        }
    }

    fun loadApiLogs(context: Context): List<ApiLogEntry> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("api_logs", null)
        if (raw.isNullOrBlank()) return emptyList()
        val list = mutableListOf<ApiLogEntry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    ApiLogEntry(
                        timestamp = o.optLong("timestamp", 0L),
                        channelName = o.optString("channelName", ""),
                        model = o.optString("model", ""),
                        statusCode = o.optInt("statusCode", 0),
                        latencyMs = o.optLong("latencyMs", 0L),
                        tokens = o.optInt("tokens", 0),
                        summary = o.optString("summary", "")
                    )
                )
            }
        }
        return list
    }

    fun appendApiLog(context: Context, entry: ApiLogEntry) {
        synchronized(this) {
            val current = (listOf(entry) + loadApiLogs(context)).take(60)
            val arr = JSONArray()
            current.forEach {
                arr.put(JSONObject().apply {
                    put("timestamp", it.timestamp)
                    put("channelName", it.channelName)
                    put("model", it.model)
                    put("statusCode", it.statusCode)
                    put("latencyMs", it.latencyMs)
                    put("tokens", it.tokens)
                    put("summary", it.summary)
                })
            }
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("api_logs", arr.toString())
                .apply()
            notifyChanged()
        }
    }

    fun loadClips(context: Context): List<ClipItem> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString("lan_clips", null)
        if (raw.isNullOrBlank()) return emptyList()
        val now = System.currentTimeMillis()
        val ttlMs = 24L * 60L * 60L * 1000L
        val list = mutableListOf<ClipItem>()
        var expiredAny = false
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ts = o.optLong("timestamp", 0L)
                if (ts > 0L && now - ts >= ttlMs) {
                    expiredAny = true
                    continue
                }
                list.add(
                    ClipItem(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        text = o.optString("text", ""),
                        source = o.optString("source", "局域网"),
                        timestamp = ts
                    )
                )
            }
        }
        if (expiredAny) {
            val cleanArr = JSONArray()
            list.forEach {
                cleanArr.put(JSONObject().apply {
                    put("id", it.id)
                    put("text", it.text)
                    put("source", it.source)
                    put("timestamp", it.timestamp)
                })
            }
            sp.edit().putString("lan_clips", cleanArr.toString()).apply()
        }
        return list
    }

    fun addClip(context: Context, text: String, source: String): ClipItem {
        val item = ClipItem(text = text, source = source)
        synchronized(this) {
            val existing = loadClips(context).filterNot { it.text == text }
            val next = (listOf(item) + existing).take(40)
            val arr = JSONArray()
            next.forEach {
                arr.put(JSONObject().apply {
                    put("id", it.id)
                    put("text", it.text)
                    put("source", it.source)
                    put("timestamp", it.timestamp)
                })
            }
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("lan_clips", arr.toString())
                .apply()
            notifyChanged()
        }
        return item
    }

    fun deleteClip(context: Context, id: String) {
        synchronized(this) {
            val next = loadClips(context).filterNot { it.id == id }
            val arr = JSONArray()
            next.forEach {
                arr.put(JSONObject().apply {
                    put("id", it.id)
                    put("text", it.text)
                    put("source", it.source)
                    put("timestamp", it.timestamp)
                })
            }
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("lan_clips", arr.toString())
                .apply()
            notifyChanged()
        }
    }

    fun loadGlueTasks(context: Context): List<GlueTask> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString("glue_tasks", null)
        if (raw == null) {
            val defaults = listOf(
                GlueTask(
                    id = "gh_focusflow",
                    name = "盯 FocusFlow 编译绿勾",
                    type = "GITHUB_ACTIONS",
                    url = "https://api.github.com/repos/cc1106065-ops/1j/actions/runs?per_page=1",
                    intervalMinutes = 2,
                    enabled = true
                ),
                GlueTask(
                    id = "gh_pockethub",
                    name = "盯极客中枢自身编译",
                    type = "GITHUB_ACTIONS",
                    url = "https://api.github.com/repos/cc1106065-ops/pocket-hub/actions/runs?per_page=1",
                    intervalMinutes = 2,
                    enabled = true
                )
            )
            saveGlueTasks(context, defaults)
            return defaults
        }
        val list = mutableListOf<GlueTask>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    GlueTask(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        name = o.optString("name", "未命名任务"),
                        type = o.optString("type", "HTTP_CHECK"),
                        url = o.optString("url", ""),
                        bodyJson = o.optString("bodyJson", ""),
                        intervalMinutes = o.optInt("intervalMinutes", 5).coerceAtLeast(1),
                        enabled = o.optBoolean("enabled", true),
                        lastRunAt = o.optLong("lastRunAt", 0L),
                        lastStatus = o.optString("lastStatus", "等待执行"),
                        lastSignature = o.optString("lastSignature", "")
                    )
                )
            }
        }
        return list
    }

    fun saveGlueTasks(context: Context, tasks: List<GlueTask>) {
        val arr = JSONArray()
        tasks.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("name", t.name)
                put("type", t.type)
                put("url", t.url.trim())
                put("bodyJson", t.bodyJson)
                put("intervalMinutes", t.intervalMinutes.coerceAtLeast(1))
                put("enabled", t.enabled)
                put("lastRunAt", t.lastRunAt)
                put("lastStatus", t.lastStatus)
                put("lastSignature", t.lastSignature)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("glue_tasks", arr.toString())
            .apply()
        notifyChanged()
    }

    fun loadGlueLogs(context: Context): List<GlueLogEntry> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("glue_logs", null)
        if (raw.isNullOrBlank()) return emptyList()
        val list = mutableListOf<GlueLogEntry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    GlueLogEntry(
                        timestamp = o.optLong("timestamp", 0L),
                        taskName = o.optString("taskName", ""),
                        success = o.optBoolean("success", true),
                        message = o.optString("message", "")
                    )
                )
            }
        }
        return list
    }

    fun appendGlueLog(context: Context, entry: GlueLogEntry) {
        synchronized(this) {
            val current = (listOf(entry) + loadGlueLogs(context)).take(60)
            val arr = JSONArray()
            current.forEach {
                arr.put(JSONObject().apply {
                    put("timestamp", it.timestamp)
                    put("taskName", it.taskName)
                    put("success", it.success)
                    put("message", it.message)
                })
            }
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("glue_logs", arr.toString())
                .apply()
            notifyChanged()
        }
    }

    fun loadChatHistory(context: Context): List<ChatMessage> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("chat_history_v1", null)
        if (raw.isNullOrBlank()) return emptyList()
        val list = mutableListOf<ChatMessage>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    ChatMessage(
                        role = o.optString("role", "assistant"),
                        content = o.optString("content", ""),
                        model = o.optString("model", ""),
                        thinking = o.optString("thinking", ""),
                        attachmentLabel = o.optString("attachmentLabel", ""),
                        timestamp = o.optLong("timestamp", 0L)
                    )
                )
            }
        }
        return list
    }

    fun saveChatHistory(context: Context, messages: List<ChatMessage>) {
        val arr = JSONArray()
        messages.takeLast(80).forEach { msg ->
            arr.put(JSONObject().apply {
                put("role", msg.role)
                put("content", msg.content)
                put("model", msg.model)
                put("thinking", msg.thinking)
                put("attachmentLabel", msg.attachmentLabel)
                put("timestamp", msg.timestamp)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("chat_history_v1", arr.toString())
            .apply()
    }


    fun saveChatPrefs(context: Context, selectedModel: String, thinkingLevel: String, chatMode: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("chat_selected_model", selectedModel)
            .putString("chat_thinking_level", thinkingLevel)
            .putString("chat_mode", chatMode)
            .apply()
    }

    fun getActiveSessionId(context: Context): String {
        return context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString("chat_active_session_id", "") ?: ""
    }

    fun setActiveSessionId(context: Context, sessionId: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("chat_active_session_id", sessionId)
            .apply()
    }

    fun loadChatSessions(context: Context): List<ChatSession> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString("chat_sessions_v1", null)
        val list = mutableListOf<ChatSession>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val msgArr = o.optJSONArray("messages") ?: JSONArray()
                    val msgs = mutableListOf<ChatMessage>()
                    for (j in 0 until msgArr.length()) {
                        val mo = msgArr.getJSONObject(j)
                        msgs.add(
                            ChatMessage(
                                role = mo.optString("role", "assistant"),
                                content = mo.optString("content", ""),
                                model = mo.optString("model", ""),
                                thinking = mo.optString("thinking", ""),
                                attachmentLabel = mo.optString("attachmentLabel", ""),
                                timestamp = mo.optLong("timestamp", 0L)
                            )
                        )
                    }
                    list.add(
                        ChatSession(
                            id = o.optString("id", UUID.randomUUID().toString().take(8)),
                            title = o.optString("title", "历史对话"),
                            updatedAt = o.optLong("updatedAt", 0L),
                            messages = msgs
                        )
                    )
                }
            }
        }
        // 兼容迁移旧版单条历史记录
        if (list.isEmpty()) {
            val legacy = loadChatHistory(context)
            if (legacy.any { it.role == "user" }) {
                val firstUser = legacy.firstOrNull { it.role == "user" }?.content?.take(22) ?: "历史对话"
                val migrated = ChatSession(
                    id = "legacy01",
                    title = firstUser,
                    updatedAt = System.currentTimeMillis(),
                    messages = legacy
                )
                list.add(migrated)
                saveChatSessionsList(context, list)
                setActiveSessionId(context, migrated.id)
            }
        }
        return list.sortedByDescending { it.updatedAt }
    }

    private fun saveChatSessionsList(context: Context, sessions: List<ChatSession>) {
        val arr = JSONArray()
        sessions.sortedByDescending { it.updatedAt }.take(40).forEach { s ->
            val msgArr = JSONArray()
            s.messages.takeLast(80).forEach { msg ->
                msgArr.put(JSONObject().apply {
                    put("role", msg.role)
                    put("content", msg.content)
                    put("model", msg.model)
                    put("thinking", msg.thinking)
                    put("attachmentLabel", msg.attachmentLabel)
                    put("timestamp", msg.timestamp)
                })
            }
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("title", s.title)
                put("updatedAt", s.updatedAt)
                put("messages", msgArr)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("chat_sessions_v1", arr.toString())
            .apply()
    }

    fun upsertChatSession(context: Context, session: ChatSession) {
        synchronized(this) {
            val current = loadChatSessions(context).filterNot { it.id == session.id }
            saveChatSessionsList(context, listOf(session) + current)
            setActiveSessionId(context, session.id)
        }
    }

    fun deleteChatSession(context: Context, sessionId: String) {
        synchronized(this) {
            val next = loadChatSessions(context).filterNot { it.id == sessionId }
            saveChatSessionsList(context, next)
        }
    }


    fun loadReaderText(context: Context): Pair<String, String> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val title = sp.getString("reader_title", "极简阅读") ?: "极简阅读"
        val body = sp.getString("reader_body", "") ?: ""
        return title to body
    }

    fun saveReaderText(context: Context, title: String, body: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("reader_title", title)
            .putString("reader_body", body.take(120_000))
            .apply()
    }

    fun loadMacros(context: Context): List<MacroButton> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString("macro_buttons_v1", null)
        if (raw == null) {
            val defaults = listOf(
                MacroButton(id = "m1", label = "常用回复：收到", actionType = "CLIP", payload = "收到，马上处理，稍等一会儿回你。"),
                MacroButton(id = "m2", label = "AI 精简总结指令", actionType = "CLIP", payload = "请用最通俗的大白话，分 3 点总结下面这段内容的核心重点："),
                MacroButton(id = "m3", label = "打开 GitHub 编译页", actionType = "CLIP", payload = "am start -a android.intent.action.VIEW -d \"https://github.com/cc1106065-ops/pocket-hub/actions\" -p com.android.chrome"),
                MacroButton(id = "m4", label = "查本机中转服务状态", actionType = "HTTP_GET", payload = "http://127.0.0.1:8080/v1/models")
            )
            saveMacros(context, defaults)
            return defaults
        }
        val list = mutableListOf<MacroButton>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    MacroButton(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        label = o.optString("label", "按键"),
                        actionType = o.optString("actionType", "CLIP"),
                        payload = o.optString("payload", "")
                    )
                )
            }
        }
        return list
    }

    fun saveMacros(context: Context, list: List<MacroButton>) {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("label", b.label)
                put("actionType", b.actionType)
                put("payload", b.payload)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("macro_buttons_v1", arr.toString())
            .apply()
    }

    fun loadBookmarks(context: Context): List<WebBookmark> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString("web_bookmarks_v1", null)
        if (raw == null) {
            val defaults = listOf(
                WebBookmark(id = "b1", title = "DeepSeek 官方网页版", url = "https://chat.deepseek.com"),
                WebBookmark(id = "b2", title = "PocketHub 编译进度 (Actions)", url = "https://github.com/cc1106065-ops/pocket-hub/actions"),
                WebBookmark(id = "b3", title = "PocketHub 发布页 (Releases)", url = "https://github.com/cc1106065-ops/pocket-hub/releases"),
                WebBookmark(id = "b4", title = "必应搜索", url = "https://www.bing.com"),
                WebBookmark(id = "b5", title = "维基百科", url = "https://zh.m.wikipedia.org")
            )
            saveBookmarks(context, defaults)
            return defaults
        }
        val list = mutableListOf<WebBookmark>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    WebBookmark(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        title = o.optString("title", "网站"),
                        url = o.optString("url", "https://")
                    )
                )
            }
        }
        return list
    }

    fun saveBookmarks(context: Context, list: List<WebBookmark>) {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("title", b.title)
                put("url", b.url)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("web_bookmarks_v1", arr.toString())
            .apply()
    }


    fun loadMemos(context: Context): List<QuickMemo> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString("quick_memos_v1", null) ?: return emptyList()
        val list = mutableListOf<QuickMemo>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    QuickMemo(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        content = o.optString("content", ""),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
        }
        return list
    }

    fun saveMemos(context: Context, list: List<QuickMemo>) {
        val arr = JSONArray()
        list.take(100).forEach { m ->
            arr.put(JSONObject().apply {
                put("id", m.id)
                put("content", m.content)
                put("updatedAt", m.updatedAt)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("quick_memos_v1", arr.toString())
            .apply()
    }

    fun loadCountdowns(context: Context): List<CountdownItem> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString("countdown_habits_v1", null)
        if (raw == null) {
            val defaults = listOf(
                CountdownItem(id = "cd1", title = "每日阅读 30 分钟", targetDate = "", streakDays = 0, lastCheckDate = ""),
                CountdownItem(id = "cd2", title = "每日喝水 / 拉伸打卡", targetDate = "", streakDays = 0, lastCheckDate = "")
            )
            saveCountdowns(context, defaults)
            return defaults
        }
        val list = mutableListOf<CountdownItem>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    CountdownItem(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        title = o.optString("title", "项目"),
                        targetDate = o.optString("targetDate", ""),
                        streakDays = o.optInt("streakDays", 0),
                        lastCheckDate = o.optString("lastCheckDate", "")
                    )
                )
            }
        }
        return list
    }

    fun saveCountdowns(context: Context, list: List<CountdownItem>) {
        val arr = JSONArray()
        list.take(60).forEach { it ->
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("title", it.title)
                put("targetDate", it.targetDate)
                put("streakDays", it.streakDays)
                put("lastCheckDate", it.lastCheckDate)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("countdown_habits_v1", arr.toString())
            .apply()
    }

    fun loadCounters(context: Context): List<TallyCounter> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString("tally_counters_v1", null)
        if (raw == null) {
            val defaults = listOf(
                TallyCounter(id = "c1", name = "电子木鱼（功德）", count = 0),
                TallyCounter(id = "c2", name = "每日喝水杯数", count = 0),
                TallyCounter(id = "c3", name = "俯卧撑 / 运动", count = 0)
            )
            saveCounters(context, defaults)
            return defaults
        }
        val list = mutableListOf<TallyCounter>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    TallyCounter(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        name = o.optString("name", "计数器"),
                        count = o.optInt("count", 0)
                    )
                )
            }
        }
        return if (list.isEmpty()) listOf(TallyCounter(id = "c1", name = "电子木鱼（功德）", count = 0)) else list
    }

    fun saveCounters(context: Context, list: List<TallyCounter>) {
        val arr = JSONArray()
        list.take(30).forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("name", c.name)
                put("count", c.count)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("tally_counters_v1", arr.toString())
            .apply()
    }

}

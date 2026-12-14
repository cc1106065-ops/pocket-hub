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
    val baseUrl: String,
    val apiKey: String,
    val defaultModel: String = "deepseek-chat",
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

data class ChatMessage(
    val role: String,
    val content: String,
    val model: String = "",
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

data class HubConfig(
    val apiPort: Int = 8080,
    val filePort: Int = 8090,
    val apiEnabled: Boolean = false,
    val glueEnabled: Boolean = false,
    val fileEnabled: Boolean = false,
    val githubRepo: String = "cc1106065-ops/pocket-hub",
    val useChinaMirror: Boolean = true,
    val autoCheckUpdate: Boolean = true,
    val autoDownloadPromptInstall: Boolean = true
)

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
            apiEnabled = sp.getBoolean("api_enabled", false),
            glueEnabled = sp.getBoolean("glue_enabled", false),
            fileEnabled = sp.getBoolean("file_enabled", false),
            githubRepo = sp.getString("github_repo", "cc1106065-ops/pocket-hub") ?: "cc1106065-ops/pocket-hub",
            useChinaMirror = sp.getBoolean("use_china_mirror", true),
            autoCheckUpdate = sp.getBoolean("auto_check_update", true),
            autoDownloadPromptInstall = sp.getBoolean("auto_download_install", true)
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
                        baseUrl = o.optString("baseUrl", ""),
                        apiKey = o.optString("apiKey", ""),
                        defaultModel = o.optString("defaultModel", "deepseek-chat"),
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
                put("baseUrl", ch.baseUrl.trim())
                put("apiKey", ch.apiKey.trim())
                put("defaultModel", ch.defaultModel.trim().ifEmpty { "deepseek-chat" })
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
                    intervalMinutes = 3,
                    enabled = false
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
}

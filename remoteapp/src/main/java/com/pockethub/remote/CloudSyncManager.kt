package com.pockethub.remote

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.widget.Toast
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object CloudSyncManager {
    private const val SYNC_PREFS = "remote_cloud_sync_prefs"
    private const val REPO = "cc1106065-ops/pocket-hub"
    private const val SYNC_BRANCH = "sync-data"
    private const val SYNC_FILE = "sync_profile.json"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val started = AtomicBoolean(false)
    @Volatile private var isApplyingRemote = false
    @Volatile private var appCtx: Context? = null
    @Volatile private var lastEtag: String = ""
    private var debounceRunnable: Runnable? = null

    // UI 响应式状态：每次收到云端/电脑新配置时 syncVersionTick + 1，所有页面立刻热重载配置无需重启！
    val syncVersionTick = mutableIntStateOf(0)
    val syncStatusText = mutableStateOf("待同步")

    private val padStringKeys = listOf(
        "pad_buttons_v2", "pad_single_tap", "pad_double_tap", "pad_long_press",
        "pad_after_double_tap", "pad_btn_lp_action_v2"
    )
    private val padIntKeys = listOf(
        "pad_double_tap_ms", "pad_after_double_tap_ms", "pad_vibrate_level", "pad_btn_lp_ms"
    )
    private val padBoolKeys = listOf(
        "sync_enabled", "natural_scroll", "auto_clear_idle",
        "pad_vibrate_enabled", "pad_auto_focus_scroll", "pad_voice_mode"
    )
    private val padFloatKeys = listOf("scroll_speed", "pad_voice_height_pct")

    private val hubStringKeys = listOf("rd_quality_mode")
    private val hubFloatKeys = listOf("rd_cursor_scale")
    private val hubBoolKeys = listOf("rd_pointer_mode", "rd_landscape", "shake_switch_enabled")

    private val voiceStringKeys = listOf("voice_style_mode", "voice_engine", "voice_api_url", "voice_api_model")
    private val voiceBoolKeys = listOf("voice_tap_toggle", "voice_auto_enter")

    private val allWatchedKeys: Set<String> = (
        padStringKeys + padIntKeys + padBoolKeys + padFloatKeys +
        hubStringKeys + hubFloatKeys + hubBoolKeys +
        voiceStringKeys + voiceBoolKeys
    ).toSet()

    // 必须持有强引用，否则 SharedPreferences 内部的 WeakHashMap 会回收监听器
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (isApplyingRemote || key == null || key !in allWatchedKeys) return@OnSharedPreferenceChangeListener
        val ctx = appCtx ?: return@OnSharedPreferenceChangeListener
        if (!isAutoSyncEnabled(ctx)) return@OnSharedPreferenceChangeListener
        scheduleDebouncedUpload(ctx)
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appCtx = ctx
        if (!started.compareAndSet(false, true)) return

        ctx.getSharedPreferences(PC_INPUT_PREFS, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefListener)
        ctx.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefListener)
        ctx.getSharedPreferences("remote_voice_prefs", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefListener)

        RemoteControlServer.onProfileDataReceived = { line ->
            ioExecutor.execute {
                handleIncomingPcProfileLine(ctx, line)
            }
        }

        // 每 5 秒自动在线检测云端 & 电脑中枢配置更新
        Thread({
            while (true) {
                runCatching { Thread.sleep(5_000L) }
                if (!isAutoSyncEnabled(ctx)) continue
                runCatching {
                    val localTs = getLocalUpdatedAt(ctx)
                    // 通道 1：向已连接的电脑中枢请求更新（零配置秒同步）
                    if (RemoteControlServer.connectedCount() > 0) {
                        RemoteControlServer.sendProfilePull(localTs)
                    }
                    // 通道 2：向公网云端（GitHub sync-data 分支，ETag 304 零限额消耗）检测更新
                    pullFromCloudInternal(ctx, force = false, silent = true)
                }
            }
        }, "CloudSync-Poll5s").apply {
            isDaemon = true
            start()
        }
    }

    fun isAutoSyncEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE).getBoolean("auto_sync_enabled", true)

    fun setAutoSyncEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE).edit().putBoolean("auto_sync_enabled", enabled).apply()
    }

    fun getGithubToken(ctx: Context): String =
        ctx.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE).getString("github_token", "") ?: ""

    fun setGithubToken(ctx: Context, token: String) {
        ctx.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE).edit().putString("github_token", token.trim()).apply()
    }

    fun getLocalUpdatedAt(ctx: Context): Long =
        ctx.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE).getLong("local_updated_at", 0L)

    private fun setLocalUpdatedAt(ctx: Context, ts: Long, device: String) {
        ctx.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE).edit()
            .putLong("local_updated_at", ts)
            .putString("last_sync_device", device)
            .apply()
    }

    private fun scheduleDebouncedUpload(ctx: Context) {
        debounceRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            uploadNow(ctx, force = false, showToast = false)
        }
        debounceRunnable = r
        mainHandler.postDelayed(r, 450L)
    }

    fun uploadNow(ctx: Context, force: Boolean, showToast: Boolean = true) {
        ioExecutor.execute {
            val now = System.currentTimeMillis()
            val dev = Build.MODEL ?: "Android"
            val json = exportProfileJson(ctx, now, dev)
            val b64 = Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            setLocalUpdatedAt(ctx, now, dev)

            var pcSent = false
            if (RemoteControlServer.connectedCount() > 0) {
                RemoteControlServer.sendProfilePush(now, b64, force)
                pcSent = true
            }

            val token = getGithubToken(ctx)
            var cloudOk = false
            var cloudErr = ""
            if (token.isNotBlank()) {
                val res = pushToGithubCloud(json, token)
                cloudOk = res.first
                cloudErr = res.second
            }

            val msg = when {
                cloudOk && pcSent -> "☁ 已同步上传至云端与电脑"
                cloudOk -> "☁ 已上传至云端（其它手机 5 秒内同步）"
                pcSent && token.isBlank() -> "💻 已同步至电脑中枢（填 GitHub Token 可开启公网云同步）"
                token.isBlank() -> "⚠ 未连电脑且未填 Token，暂未上传"
                else -> "⚠ 云端上传失败：$cloudErr"
            }
            mainHandler.post {
                syncStatusText.value = msg
                if (showToast) Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun pullNow(ctx: Context, showToast: Boolean = true) {
        ioExecutor.execute {
            if (RemoteControlServer.connectedCount() > 0) {
                RemoteControlServer.sendProfilePull(0L)
            }
            pullFromCloudInternal(ctx, force = true, silent = !showToast)
        }
    }

    private fun exportProfileJson(ctx: Context, updatedAt: Long, device: String): String {
        val pad = ctx.getSharedPreferences(PC_INPUT_PREFS, Context.MODE_PRIVATE)
        val hub = ctx.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE)
        val voice = ctx.getSharedPreferences("remote_voice_prefs", Context.MODE_PRIVATE)

        val padObj = JSONObject().apply {
            padStringKeys.forEach { k -> if (pad.contains(k)) put(k, pad.getString(k, "")) }
            padIntKeys.forEach { k -> if (pad.contains(k)) put(k, pad.getInt(k, 0)) }
            padBoolKeys.forEach { k -> if (pad.contains(k)) put(k, pad.getBoolean(k, false)) }
            padFloatKeys.forEach { k -> if (pad.contains(k)) put(k, pad.getFloat(k, 0f).toDouble()) }
        }
        val hubObj = JSONObject().apply {
            hubStringKeys.forEach { k -> if (hub.contains(k)) put(k, hub.getString(k, "")) }
            hubFloatKeys.forEach { k -> if (hub.contains(k)) put(k, hub.getFloat(k, 0f).toDouble()) }
            hubBoolKeys.forEach { k -> if (hub.contains(k)) put(k, hub.getBoolean(k, false)) }
        }
        val voiceObj = JSONObject().apply {
            voiceStringKeys.forEach { k -> if (voice.contains(k)) put(k, voice.getString(k, "")) }
            voiceBoolKeys.forEach { k -> if (voice.contains(k)) put(k, voice.getBoolean(k, false)) }
        }

        return JSONObject().apply {
            put("updatedAt", updatedAt)
            put("device", device)
            put("pad", padObj)
            put("hub", hubObj)
            put("voice", voiceObj)
        }.toString()
    }

    private fun applyProfileJson(ctx: Context, jsonStr: String, force: Boolean, showToast: Boolean): Boolean {
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return false
        val remoteTs = obj.optLong("updatedAt", 0L)
        val localTs = getLocalUpdatedAt(ctx)
        if (!force && remoteTs <= localTs) return false

        val device = obj.optString("device", "云端")
        isApplyingRemote = true
        try {
            obj.optJSONObject("pad")?.let { padObj ->
                val ed = ctx.getSharedPreferences(PC_INPUT_PREFS, Context.MODE_PRIVATE).edit()
                padStringKeys.forEach { k -> if (padObj.has(k)) ed.putString(k, padObj.optString(k)) }
                padIntKeys.forEach { k -> if (padObj.has(k)) ed.putInt(k, padObj.optInt(k)) }
                padBoolKeys.forEach { k -> if (padObj.has(k)) ed.putBoolean(k, padObj.optBoolean(k)) }
                padFloatKeys.forEach { k -> if (padObj.has(k)) ed.putFloat(k, padObj.optDouble(k).toFloat()) }
                ed.apply()
            }
            obj.optJSONObject("hub")?.let { hubObj ->
                val ed = ctx.getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE).edit()
                hubStringKeys.forEach { k -> if (hubObj.has(k)) ed.putString(k, hubObj.optString(k)) }
                hubFloatKeys.forEach { k -> if (hubObj.has(k)) ed.putFloat(k, hubObj.optDouble(k).toFloat()) }
                hubBoolKeys.forEach { k -> if (hubObj.has(k)) ed.putBoolean(k, hubObj.optBoolean(k)) }
                ed.apply()
            }
            obj.optJSONObject("voice")?.let { voiceObj ->
                val ed = ctx.getSharedPreferences("remote_voice_prefs", Context.MODE_PRIVATE).edit()
                voiceStringKeys.forEach { k -> if (voiceObj.has(k)) ed.putString(k, voiceObj.optString(k)) }
                voiceBoolKeys.forEach { k -> if (voiceObj.has(k)) ed.putBoolean(k, voiceObj.optBoolean(k)) }
                ed.apply()
            }
            setLocalUpdatedAt(ctx, remoteTs, device)
        } finally {
            isApplyingRemote = false
        }

        mainHandler.post {
            syncVersionTick.intValue += 1
            val msg = "☁ 已同步来自 $device 的最新配置"
            syncStatusText.value = msg
            if (showToast) Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
        return true
    }

    private fun handleIncomingPcProfileLine(ctx: Context, line: String) {
        runCatching {
            val obj = JSONObject(line)
            val b64 = obj.optString("raw", "")
            if (b64.isBlank()) return
            val jsonStr = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            applyProfileJson(ctx, jsonStr, force = false, showToast = true)
        }
    }

    private fun pullFromCloudInternal(ctx: Context, force: Boolean, silent: Boolean) {
        val token = getGithubToken(ctx)
        val apiUrl = "https://api.github.com/repos/$REPO/contents/$SYNC_FILE?ref=$SYNC_BRANCH"
        val rawUrls = listOf(
            "https://gh-proxy.com/https://raw.githubusercontent.com/$REPO/$SYNC_BRANCH/$SYNC_FILE",
            "https://raw.githubusercontent.com/$REPO/$SYNC_BRANCH/$SYNC_FILE"
        )

        // 优先走 GitHub Contents API + ETag（304 零限额，且即时无 CDN 缓存延迟）
        var applied = false
        var errMsg = ""
        runCatching {
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 8000
                useCaches = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "RemoteControl-CloudSync/1.5")
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
                if (!force && lastEtag.isNotBlank()) setRequestProperty("If-None-Match", lastEtag)
            }
            val code = conn.responseCode
            if (code == 304) {
                conn.disconnect()
                return
            }
            if (code in 200..299) {
                conn.getHeaderField("ETag")?.let { lastEtag = it }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val obj = JSONObject(body)
                val contentB64 = obj.optString("content", "").replace("\n", "").replace("\r", "")
                if (contentB64.isNotBlank()) {
                    val jsonStr = String(Base64.decode(contentB64, Base64.DEFAULT), Charsets.UTF_8)
                    applied = applyProfileJson(ctx, jsonStr, force = force, showToast = true)
                    if (!applied && !silent) {
                        mainHandler.post {
                            syncStatusText.value = "✓ 云端已是最新配置"
                            Toast.makeText(ctx, "云端已是最新配置", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return
                }
            } else {
                errMsg = "HTTP $code"
                conn.disconnect()
            }
        }.onFailure { errMsg = it.message ?: "网络异常" }

        // 备用：走国内加速镜像读取 raw 文件（无需 Token 也能公网拉取！）
        for (u in rawUrls) {
            runCatching {
                val conn = (URL("$u?t=${System.currentTimeMillis() / 5000}").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 8000
                    useCaches = false
                    setRequestProperty("User-Agent", "RemoteControl-CloudSync/1.5")
                }
                if (conn.responseCode in 200..299) {
                    val jsonStr = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    conn.disconnect()
                    if (jsonStr.trim().startsWith("{")) {
                        applied = applyProfileJson(ctx, jsonStr, force = force, showToast = true)
                        if (!applied && !silent) {
                            mainHandler.post {
                                syncStatusText.value = "✓ 云端已是最新配置"
                                Toast.makeText(ctx, "云端已是最新配置", Toast.LENGTH_SHORT).show()
                            }
                        }
                        return
                    }
                } else {
                    conn.disconnect()
                }
            }
        }

        if (!silent && !applied) {
            mainHandler.post {
                val msg = if (errMsg == "HTTP 404") "云端暂无配置，请先在华为手机点「立即上传」" else "拉取失败：$errMsg"
                syncStatusText.value = msg
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun ensureSyncBranchExists(token: String) {
        val checkUrl = "https://api.github.com/repos/$REPO/git/ref/heads/$SYNC_BRANCH"
        val c1 = (URL(checkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("User-Agent", "RemoteControl-CloudSync/1.5")
        }
        val code1 = c1.responseCode
        c1.disconnect()
        if (code1 in 200..299) return

        // 读取 main 分支最新 SHA 并创建独立 sync-data 分支（绝不触发 Actions 构建！）
        val mainUrl = "https://api.github.com/repos/$REPO/git/ref/heads/main"
        val c2 = (URL(mainUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("User-Agent", "RemoteControl-CloudSync/1.5")
        }
        if (c2.responseCode !in 200..299) {
            c2.disconnect()
            return
        }
        val mainBody = c2.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        c2.disconnect()
        val sha = JSONObject(mainBody).optJSONObject("object")?.optString("sha", "").orEmpty()
        if (sha.isBlank()) return

        val createUrl = "https://api.github.com/repos/$REPO/git/refs"
        val c3 = (URL(createUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 6000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", "RemoteControl-CloudSync/1.5")
        }
        OutputStreamWriter(c3.outputStream, Charsets.UTF_8).use {
            it.write(JSONObject().apply {
                put("ref", "refs/heads/$SYNC_BRANCH")
                put("sha", sha)
            }.toString())
        }
        c3.responseCode
        c3.disconnect()
    }

    private fun pushToGithubCloud(jsonStr: String, token: String): Pair<Boolean, String> {
        return runCatching {
            ensureSyncBranchExists(token)
            val apiUrl = "https://api.github.com/repos/$REPO/contents/$SYNC_FILE?ref=$SYNC_BRANCH"
            var existingSha = ""
            val getConn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("User-Agent", "RemoteControl-CloudSync/1.5")
            }
            if (getConn.responseCode in 200..299) {
                val b = getConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                existingSha = JSONObject(b).optString("sha", "")
            }
            getConn.disconnect()

            val putUrl = "https://api.github.com/repos/$REPO/contents/$SYNC_FILE"
            val putConn = (URL(putUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                doOutput = true
                connectTimeout = 6000
                readTimeout = 10000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "RemoteControl-CloudSync/1.5")
            }
            val payload = JSONObject().apply {
                put("message", "cloud sync profile")
                put("branch", SYNC_BRANCH)
                put("content", Base64.encodeToString(jsonStr.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                if (existingSha.isNotBlank()) put("sha", existingSha)
            }
            OutputStreamWriter(putConn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = putConn.responseCode
            val err = if (code !in 200..299) putConn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty().take(90) else ""
            putConn.getHeaderField("ETag")?.let { lastEtag = it }
            putConn.disconnect()
            if (code in 200..299) true to "" else false to "HTTP $code $err"
        }.getOrElse { false to (it.message ?: "网络错误") }
    }
}

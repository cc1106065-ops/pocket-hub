package com.pockethub.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class GlueAutomationEngine(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun isRunning(): Boolean = job?.isActive == true

    fun start() {
        if (isRunning()) return
        job = scope.launch {
            while (isActive) {
                runDueTasks()
                delay(30_000L)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun runTaskNow(taskId: String) {
        scope.launch {
            val tasks = HubStore.loadGlueTasks(context)
            val target = tasks.firstOrNull { it.id == taskId } ?: return@launch
            executeSingleTask(target, force = true)
        }
    }

    private fun runDueTasks() {
        val now = System.currentTimeMillis()
        val tasks = HubStore.loadGlueTasks(context)
        tasks.filter { it.enabled && it.url.isNotBlank() }.forEach { task ->
            val intervalMs = task.intervalMinutes.coerceAtLeast(1) * 60_000L
            if (now - task.lastRunAt >= intervalMs) {
                executeSingleTask(task, force = false)
            }
        }
    }

    private fun executeSingleTask(task: GlueTask, force: Boolean) {
        val now = System.currentTimeMillis()
        var success = false
        var statusText = ""
        var newSig = task.lastSignature
        var shouldNotify = false
        var notifyTitle = task.name
        var notifyText = ""

        try {
            when (task.type) {
                "GITHUB_ACTIONS" -> {
                    val conn = (URL(task.url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12_000
                        readTimeout = 15_000
                        setRequestProperty("User-Agent", "PocketHub-Glue/1.0")
                        setRequestProperty("Accept", "application/vnd.github+json")
                    }
                    val code = conn.responseCode
                    val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
                    conn.disconnect()
                    if (code in 200..299) {
                        val runs = JSONObject(body).optJSONArray("workflow_runs")
                        if (runs != null && runs.length() > 0) {
                            val run = runs.getJSONObject(0)
                            val runId = run.optLong("id", 0L).toString()
                            val st = run.optString("status", "")
                            val conc = run.optString("conclusion", "")
                            val title = run.optString("display_title", run.optString("name", ""))
                            val sig = "$runId:$st:$conc"
                            success = true
                            statusText = if (st == "completed") {
                                "已完成 ($conc) · ${title.take(24)}"
                            } else {
                                "进行中 ($st) · ${title.take(24)}"
                            }
                            if (sig != task.lastSignature && task.lastSignature.isNotBlank() && st == "completed") {
                                shouldNotify = true
                                notifyTitle = if (conc == "success") "✅ 编译绿勾：${task.name}" else "❌ 编译失败：${task.name}"
                                notifyText = "$title ($conc)"
                            }
                            newSig = sig
                        } else {
                            success = true
                            statusText = "暂无运行记录"
                        }
                    } else {
                        statusText = "HTTP $code"
                    }
                }
                "WEBHOOK_POST" -> {
                    val conn = (URL(task.url).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 12_000
                        readTimeout = 15_000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("User-Agent", "PocketHub-Glue/1.0")
                    }
                    val payload = task.bodyJson.ifBlank { """{"source":"PocketHub","time":$now}""" }
                    conn.outputStream.use { it.write(payload.toByteArray(StandardCharsets.UTF_8)) }
                    val code = conn.responseCode
                    conn.disconnect()
                    success = code in 200..299
                    statusText = if (success) "Webhook 推送成功 ($code)" else "Webhook 失败 (HTTP $code)"
                }
                else -> {
                    val t0 = System.currentTimeMillis()
                    val conn = (URL(task.url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12_000
                        readTimeout = 15_000
                        setRequestProperty("User-Agent", "PocketHub-Glue/1.0")
                    }
                    val code = conn.responseCode
                    conn.disconnect()
                    val ms = System.currentTimeMillis() - t0
                    success = code in 200..299
                    statusText = if (success) "在线 HTTP $code (${ms}ms)" else "异常 HTTP $code"
                    if (!success && task.lastSignature != "ERR:$code") {
                        shouldNotify = true
                        notifyTitle = "⚠️ 监控告警：${task.name}"
                        notifyText = "返回状态码 HTTP $code"
                        newSig = "ERR:$code"
                    } else if (success) {
                        newSig = "OK"
                    }
                }
            }
        } catch (e: Exception) {
            success = false
            statusText = "出错: ${(e.message ?: "网络异常").take(45)}"
        }

        val updated = HubStore.loadGlueTasks(context).map {
            if (it.id == task.id) it.copy(lastRunAt = now, lastStatus = statusText, lastSignature = newSig) else it
        }
        HubStore.saveGlueTasks(context, updated)
        HubStore.appendGlueLog(
            context,
            GlueLogEntry(
                timestamp = now,
                taskName = task.name,
                success = success,
                message = (if (force) "[手动] " else "") + statusText
            )
        )
        if (shouldNotify) {
            sendAlertNotification(notifyTitle, notifyText)
        }
    }

    private fun sendAlertNotification(title: String, text: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chId = "pockethub_alerts"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(chId, "自动化胶水提醒", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val n = NotificationCompat.Builder(context, chId)
            .setSmallIcon(R.drawable.ic_stat_hub)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify((System.currentTimeMillis() % 100000).toInt(), n)
    }
}

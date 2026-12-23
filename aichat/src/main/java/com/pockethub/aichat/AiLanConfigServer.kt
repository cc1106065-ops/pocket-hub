package com.pockethub.aichat

import java.io.BufferedInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

internal class AiLanConfigServer(
    private val port: Int = 8766,
    private val onPushConfig: (Map<String, String>) -> Int,
    private val onGetSyncState: () -> String = { "{}" },
    private val onReceiveSyncPush: (String) -> Boolean = { false }
) {
    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread({
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(port))
                serverSocket = ss
                while (running.get()) {
                    val client = try {
                        ss.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    handleClient(client)
                }
            } catch (_: Throwable) {
            } finally {
                stop()
            }
        }, "AiChat-Cfg8766").start()
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        Thread({
            try {
                socket.soTimeout = 6000
                val bis = BufferedInputStream(socket.getInputStream())
                val hdr = StringBuilder()
                while (true) {
                    val b = bis.read()
                    if (b == -1) break
                    hdr.append(b.toChar())
                    val l = hdr.length
                    if (l >= 4 && hdr[l - 4] == '\r' && hdr[l - 3] == '\n' &&
                        hdr[l - 2] == '\r' && hdr[l - 1] == '\n'
                    ) {
                        break
                    }
                    if (l > 8192) break
                }
                val lines = hdr.toString().split("\r\n")
                val firstLine = lines.firstOrNull().orEmpty()
                val parts = firstLine.split(" ")
                val method = parts.getOrNull(0)?.uppercase(Locale.US).orEmpty()
                val path = parts.getOrNull(1).orEmpty().ifBlank { "/" }

                var contentLen = 0
                for (i in 1 until lines.size) {
                    val low = lines[i].lowercase(Locale.US)
                    if (low.startsWith("content-length:")) {
                        contentLen = lines[i].substring(15).trim().toIntOrNull() ?: 0
                    }
                }
                val bodyCap = contentLen.coerceIn(0, 524288)
                val bodyBytes = ByteArray(bodyCap)
                var got = 0
                while (got < bodyCap) {
                    val r = bis.read(bodyBytes, got, bodyCap - got)
                    if (r <= 0) break
                    got += r
                }
                val body = String(bodyBytes, 0, got, Charsets.UTF_8).trim()

                if (method == "GET" && path.startsWith("/sync_state")) {
                    val jsonBytes = onGetSyncState().toByteArray(Charsets.UTF_8)
                    val outHdr = "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${jsonBytes.size}\r\nConnection: close\r\n\r\n"
                    socket.getOutputStream().write(outHdr.toByteArray(Charsets.US_ASCII))
                    socket.getOutputStream().write(jsonBytes)
                    socket.getOutputStream().flush()
                    return@Thread
                }

                if (method == "POST" && path.startsWith("/sync_push")) {
                    val applied = runCatching { onReceiveSyncPush(body) }.getOrDefault(false)
                    val respText = if (applied) "SYNC_APPLIED" else "SYNC_IGNORED"
                    val respBytes = respText.toByteArray(Charsets.UTF_8)
                    val outHdr = "HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${respBytes.size}\r\nConnection: close\r\n\r\n"
                    socket.getOutputStream().write(outHdr.toByteArray(Charsets.US_ASCII))
                    socket.getOutputStream().write(respBytes)
                    socket.getOutputStream().flush()
                    return@Thread
                }

                if (method == "GET" && (path == "/" || path.startsWith("/index"))) {
                    val html = buildWebFormHtml().toByteArray(Charsets.UTF_8)
                    val outHdr = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${html.size}\r\nConnection: close\r\n\r\n"
                    socket.getOutputStream().write(outHdr.toByteArray(Charsets.US_ASCII))
                    socket.getOutputStream().write(html)
                    socket.getOutputStream().flush()
                    return@Thread
                }

                val respText = if (path.startsWith("/config")) {
                    val map = parseForm(body)
                    val saved = onPushConfig(map)
                    "CONFIG_SAVED:$saved"
                } else {
                    "OK"
                }
                val rb = respText.toByteArray(Charsets.UTF_8)
                val outHdr = "HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${rb.size}\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(outHdr.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().write(rb)
                socket.getOutputStream().flush()
            } catch (_: Throwable) {
            } finally {
                try {
                    socket.close()
                } catch (_: Throwable) {
                }
            }
        }, "AiChat-CfgClient").start()
    }

    private fun parseForm(body: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (body.isBlank()) return out
        for (pair in body.split("&")) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8").trim() }.getOrDefault("")
            val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8").trim() }.getOrDefault("")
            if (k.isNotEmpty()) out[k] = v
        }
        return out
    }

    private fun buildWebFormHtml(): String = """
        <!DOCTYPE html>
        <html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>AI软件 8766 无线配置推送</title>
        <style>body{font-family:sans-serif;max-width:520px;margin:24px auto;padding:0 16px;background:#0f172a;color:#e2e8f0}
        input,select,button{width:100%;padding:10px;margin:6px 0 14px;border-radius:8px;border:1px solid #334155;background:#1e293b;color:#fff;box-sizing:border-box}
        button{background:#2563eb;border:none;font-weight:bold;cursor:pointer}h2{margin-bottom:8px}</style></head>
        <body><h2>AI软件 · 8766 无线配置推送</h2>
        <form method="POST" action="/config">
        <label>服务商名称</label><input name="name" placeholder="OmniAI (Responses)">
        <label>API 地址 (Base URL)</label><input name="base_url" placeholder="https://sub.omniai.cc/v1">
        <label>API 密钥 (Key)</label><input name="api_key" placeholder="sk-...">
        <label>接口协议</label><select name="api_protocol"><option value="OPENAI_RESPONSES">OPENAI_RESPONSES (Responses API)</option><option value="OPENAI">OPENAI (Chat Completions)</option><option value="GEMINI">GEMINI</option></select>
        <label>默认模型</label><input name="model" placeholder="gpt-6.3-astra">
        <label>语音引擎 (可选)</label><select name="voice_engine"><option value="">不修改</option><option value="SILICON_SENSEVOICE">硅基流动 SenseVoice (云端高精度)</option><option value="GROQ_TURBO">Groq Whisper-Turbo (云端极速)</option><option value="GROQ_V3">Groq Whisper-V3 (云端最准)</option><option value="SYSTEM">系统内置语音</option></select>
        <label>语音 API Key (可选)</label><input name="voice_key" placeholder="留空不修改">
        <button type="submit">一键推送到手机并生效</button></form></body></html>
    """.trimIndent()
}

package com.pockethub.remote

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 免 Termux 内置 8787 极简AI 局域网 HTTPS 中转桥 + 真流式 SSE + OTA 代理 + 24h 跨设备剪贴板
 * 与 ai_relay_a278t.py 协议 100% 兼容，开机/打开软件即后台常驻。
 */
object RetroAiRelayServer {
    const val PORT = 8787
    private const val DEFAULT_BASE = "https://openminds.one/v1"
    private const val VOICE_TARGET_SF = "https://api.siliconflow.cn/v1/audio/transcriptions"
    private const val VOICE_TARGET_GROQ = "https://api.groq.com/openai/v1/audio/transcriptions"
    private const val GITHUB_RELEASE_BASE = "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download"
    private val OTA_MIRRORS = listOf("https://gh-proxy.com/", "https://ghfast.top/", "")
    private const val CLIP_TTL_MS = 24L * 3600L * 1000L

    data class ClipItem(val id: String, val text: String, val tsSec: Double)

    private val clips = CopyOnWriteArrayList<ClipItem>()
    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun isRunning(): Boolean = running.get() && serverSocket != null && serverSocket?.isClosed == false

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val t = Thread({
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress("0.0.0.0", PORT), 64)
                serverSocket = ss
                while (running.get()) {
                    val client = try {
                        ss.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    pool.execute { handleClient(client) }
                }
            } catch (_: Throwable) {
                // 若同设备另一个软件已占用 8787，静默跳过避免冲突闪退
            } finally {
                running.set(false)
                runCatching { serverSocket?.close() }
                serverSocket = null
            }
        }, "RetroAiRelay-8787")
        t.isDaemon = true
        t.start()
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun pruneClips() {
        val nowSec = System.currentTimeMillis() / 1000.0
        val cutoff = nowSec - (CLIP_TTL_MS / 1000.0)
        clips.removeAll { it.tsSec < cutoff }
    }

    private fun resolveUpstreamUrl(reqPath: String, targetHdr: String?): String {
        val th = targetHdr?.trim() ?: ""
        if (th.startsWith("http://") || th.startsWith("https://")) return th
        val base = DEFAULT_BASE.trimEnd('/')
        if (reqPath.startsWith("/v1/")) {
            return if (base.endsWith("/v1")) base.substring(0, base.length - 3) + reqPath else base + reqPath
        }
        if (reqPath == "/models" || reqPath.startsWith("/models?")) return base + reqPath
        if (reqPath.startsWith("/chat/completions") || reqPath.startsWith("/responses")) return base + reqPath
        return "$base/responses"
    }

    private fun readLineCrlf(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (buf.size() == 0) null else String(buf.toByteArray(), StandardCharsets.ISO_8859_1)
            }
            if (b == '\n'.code) {
                val arr = buf.toByteArray()
                val len = if (prev == '\r'.code && arr.isNotEmpty()) arr.size - 1 else arr.size
                return String(arr, 0, len, StandardCharsets.ISO_8859_1)
            }
            buf.write(b)
            prev = b
        }
    }

    private fun readExact(input: InputStream, len: Int): ByteArray {
        if (len <= 0) return ByteArray(0)
        val out = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = input.read(out, off, len - off)
            if (n <= 0) break
            off += n
        }
        return if (off == len) out else out.copyOf(off)
    }

    private fun writeSimple(out: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            502 -> "Bad Gateway"
            else -> "Status"
        }
        val hdr = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(hdr.toByteArray(StandardCharsets.ISO_8859_1))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }

    private fun handleClient(sock: Socket) {
        try {
            sock.soTimeout = 180_000
            val input = BufferedInputStream(sock.getInputStream(), 16384)
            val out = sock.getOutputStream()

            val reqLine = readLineCrlf(input) ?: return
            val parts = reqLine.trim().split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1]

            val headers = LinkedHashMap<String, String>()
            while (true) {
                val line = readLineCrlf(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }

            if (headers["expect"]?.lowercase()?.contains("100-continue") == true) {
                out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                out.flush()
            }

            val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
            val body = if (method == "POST" && contentLen > 0) readExact(input, contentLen) else ByteArray(0)

            pruneClips()

            if (method == "GET") {
                if (path.startsWith("/retro_version.json")) {
                    proxyOtaFile(out, "retro_version.json", "application/json; charset=utf-8")
                    return
                }
                if (path.startsWith("/ota_apk")) {
                    var target = "retroai"
                    val qIdx = path.indexOf('?')
                    if (qIdx >= 0) {
                        val qs = path.substring(qIdx + 1).split("&")
                        for (kv in qs) {
                            val eq = kv.indexOf('=')
                            if (eq > 0 && kv.substring(0, eq) == "target") {
                                target = runCatching { URLDecoder.decode(kv.substring(eq + 1), "UTF-8") }.getOrDefault("retroai").lowercase()
                            }
                        }
                    }
                    val fname = when (target) {
                        "retroclock" -> "RetroClock-Android2.3.apk"
                        "retroupdater" -> "RetroUpdater-Android2.3.apk"
                        else -> "RetroAi-Android2.3.apk"
                    }
                    proxyOtaFile(out, fname, "application/vnd.android.package-archive")
                    return
                }
                if (path.startsWith("/clip")) {
                    val arr = JSONArray()
                    for (c in clips) {
                        val o = JSONObject()
                        o.put("id", c.id)
                        o.put("text", c.text)
                        o.put("ts", c.tsSec)
                        arr.put(o)
                    }
                    writeSimple(out, 200, "application/json; charset=utf-8", arr.toString().toByteArray(StandardCharsets.UTF_8))
                    return
                }
                if (path.startsWith("/v1/models") || path.startsWith("/models") || !headers["x-target-url"].isNullOrBlank()) {
                    val targetUrl = resolveUpstreamUrl(path, headers["x-target-url"])
                    proxyUpstream(out, "GET", targetUrl, headers, null)
                    return
                }
                val sb = StringBuilder()
                sb.append("<!doctype html><html><head><meta charset=\"utf-8\"><title>极简AI 跨设备剪贴板</title>")
                sb.append("<style>body{background:#0f172a;color:#e2e8f0;font-family:sans-serif;max-width:640px;margin:20px auto;padding:0 14px;}")
                sb.append("textarea{width:100%;height:90px;background:#1e293b;color:#fff;border:1px solid #334155;border-radius:8px;padding:10px;}")
                sb.append("button{background:#0d9488;color:#fff;border:none;border-radius:8px;padding:9px 16px;margin-top:8px;cursor:pointer;}")
                sb.append(".c{background:#1e293b;padding:10px;border-radius:8px;margin-top:8px;word-break:break-all;}</style></head><body>")
                sb.append("<h3>极简AI 内置免Termux中转 (:8787) · 跨设备剪贴板</h3>")
                sb.append("<textarea id=\"t\" placeholder=\"粘贴密钥/文字，小破手机点「剪贴板」自动同步...\"></textarea>")
                sb.append("<button onclick=\"fetch('/clip',{method:'POST',body:t.value}).then(()=>location.reload())\">上传到剪贴板</button>")
                for (c in clips) {
                    val safe = c.text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    sb.append("<div class='c'>").append(safe).append("</div>")
                }
                sb.append("</body></html>")
                writeSimple(out, 200, "text/html; charset=utf-8", sb.toString().toByteArray(StandardCharsets.UTF_8))
                return
            }

            if (method == "POST") {
                if (path.startsWith("/clip")) {
                    val txt = String(body, StandardCharsets.UTF_8).trim()
                    if (txt.isNotEmpty()) {
                        val nowMs = System.currentTimeMillis()
                        clips.add(0, ClipItem(nowMs.toString(), txt, nowMs / 1000.0))
                        while (clips.size > 40) clips.removeAt(clips.size - 1)
                    }
                    writeSimple(out, 200, "text/plain; charset=utf-8", "OK".toByteArray(StandardCharsets.UTF_8))
                    return
                }
                val authHdr = headers["authorization"] ?: ""
                val targetUrl = if (path.startsWith("/voice")) {
                    if (authHdr.contains("gsk_")) VOICE_TARGET_GROQ else VOICE_TARGET_SF
                } else {
                    resolveUpstreamUrl(path, headers["x-target-url"])
                }
                proxyUpstream(out, "POST", targetUrl, headers, body)
                return
            }

            writeSimple(out, 404, "text/plain; charset=utf-8", "Not Found".toByteArray(StandardCharsets.UTF_8))
        } catch (_: Throwable) {
        } finally {
            runCatching { sock.close() }
        }
    }

    private fun proxyOtaFile(out: OutputStream, filename: String, contentType: String) {
        var lastErr = "unknown"
        for (prefix in OTA_MIRRORS) {
            var conn: HttpURLConnection? = null
            try {
                val u = URL("$prefix$GITHUB_RELEASE_BASE/$filename")
                conn = (u.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "PocketHub-RetroAi-Relay/4.0.10")
                }
                val code = conn.responseCode
                if (code in 200..299) {
                    val cl = conn.contentLengthLong
                    val hdr = StringBuilder()
                    hdr.append("HTTP/1.1 200 OK\r\n")
                    hdr.append("Content-Type: ").append(contentType).append("\r\n")
                    if (cl >= 0) hdr.append("Content-Length: ").append(cl).append("\r\n")
                    hdr.append("Connection: close\r\n\r\n")
                    out.write(hdr.toString().toByteArray(StandardCharsets.ISO_8859_1))
                    val inp = conn.inputStream
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                    return
                }
                lastErr = "HTTP $code"
            } catch (e: Throwable) {
                lastErr = e.message ?: e.javaClass.simpleName
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        writeSimple(out, 502, "text/plain; charset=utf-8", "OTA proxy failed: $lastErr".toByteArray(StandardCharsets.UTF_8))
    }

    private fun proxyUpstream(
        out: OutputStream,
        method: String,
        targetUrl: String,
        reqHeaders: Map<String, String>,
        body: ByteArray?
    ) {
        var conn: HttpURLConnection? = null
        try {
            val u = URL(targetUrl)
            conn = (u.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 25_000
                readTimeout = 180_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
                setRequestProperty("Accept", reqHeaders["accept"] ?: "application/json")
                val auth = reqHeaders["authorization"]
                if (!auth.isNullOrBlank()) setRequestProperty("Authorization", auth)
                if (method == "POST") {
                    doOutput = true
                    setRequestProperty("Content-Type", reqHeaders["content-type"] ?: "application/json")
                    if (body != null) {
                        setFixedLengthStreamingMode(body.size)
                        outputStream.use { it.write(body) }
                    }
                }
            }
            val code = conn.responseCode
            val ctype = conn.contentType ?: "application/json"
            val acceptHdr = reqHeaders["accept"] ?: ""
            val isSse = ctype.lowercase().contains("text/event-stream") || acceptHdr.lowercase().contains("text/event-stream")
            val stream = if (code in 200..399) conn.inputStream else (conn.errorStream ?: conn.inputStream)

            if (isSse && code in 200..299) {
                val hdr = "HTTP/1.1 $code OK\r\n" +
                    "Content-Type: $ctype\r\n" +
                    "Cache-Control: no-cache\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(hdr.toByteArray(StandardCharsets.ISO_8859_1))
                out.flush()
                val buf = ByteArray(1024)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    out.flush()
                }
                return
            }

            val respBytes = stream?.readBytes() ?: ByteArray(0)
            writeSimple(out, code, ctype, respBytes)
        } catch (e: Throwable) {
            val msg = (e.message ?: e.javaClass.simpleName).toByteArray(StandardCharsets.UTF_8)
            writeSimple(out, 502, "text/plain; charset=utf-8", msg)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}

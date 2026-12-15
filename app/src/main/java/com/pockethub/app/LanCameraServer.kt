package com.pockethub.app

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class LanCameraServer {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    private val latestJpeg = AtomicReference<ByteArray?>(null)
    private val frameSeq = AtomicLong(0L)
    private val frameLock = Object()

    fun isRunning(): Boolean = running.get()

    fun updateFrame(jpegBytes: ByteArray) {
        latestJpeg.set(jpegBytes)
        frameSeq.incrementAndGet()
        synchronized(frameLock) {
            frameLock.notifyAll()
        }
    }

    fun start(port: Int = 8091) {
        if (running.getAndSet(true)) return
        pool.execute {
            try {
                val ss = ServerSocket(port)
                serverSocket = ss
                while (running.get()) {
                    val client = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    pool.execute { handleClient(client) }
                }
            } catch (_: Exception) {
                running.set(false)
            }
        }
    }

    fun stop() {
        running.set(false)
        synchronized(frameLock) {
            frameLock.notifyAll()
        }
        runCatching { serverSocket?.close() }
        serverSocket = null
        latestJpeg.set(null)
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            runCatching { sock.tcpNoDelay = true }
            sock.soTimeout = 30_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()

            val headerBytes = readHeaders(input) ?: return
            val firstLine = String(headerBytes, StandardCharsets.UTF_8).lineSequence().firstOrNull() ?: return
            val parts = firstLine.split(" ")
            if (parts.size < 2) return
            val path = parts[1].substringBefore("?")

            when (path) {
                "/", "/index.html" -> {
                    val html = """
                        <!DOCTYPE html>
                        <html lang="zh-CN">
                        <head>
                        <meta charset="UTF-8">
                        <meta name="viewport" content="width=device-width,initial-scale=1.0">
                        <title>极客中枢 · 高清实时监控</title>
                        <style>
                          * { box-sizing:border-box; }
                          body { margin:0; background:#0b1220; color:#f1f5f9; font-family:-apple-system,sans-serif; display:flex; flex-direction:column; align-items:center; padding:12px; }
                          h2 { font-size:16px; color:#38bdf8; margin:4px 0 10px; }
                          img { width:100%; max-width:960px; border-radius:12px; border:1px solid #26354f; background:#000; display:block; }
                          .bar { margin-top:12px; display:flex; gap:10px; flex-wrap:wrap; justify-content:center; }
                          a, button { background:#0284c7; color:#fff; border:none; border-radius:8px; padding:9px 16px; font-size:13px; text-decoration:none; cursor:pointer; font-weight:600; }
                          button.sec { background:#1e293b; border:1px solid #334155; }
                        </style>
                        </head>
                        <body>
                          <h2>极客中枢 · 局域网高清实时监控</h2>
                          <img id="cam" src="/stream" alt="正在连接高清画面..." />
                          <div class="bar">
                            <a href="/snap" download="pockethub_hd_snap.jpg">抓拍高清照片</a>
                            <button class="sec" onclick="document.getElementById('cam').src='/stream?t='+Date.now()">刷新重连</button>
                          </div>
                        </body>
                        </html>
                    """.trimIndent()
                    sendBytes(output, 200, "OK", "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8))
                }
                "/snap" -> {
                    val frame = latestJpeg.get()
                    if (frame != null) {
                        sendBytes(output, 200, "OK", "image/jpeg", frame)
                    } else {
                        sendBytes(output, 503, "Service Unavailable", "text/plain; charset=utf-8", "摄像头画面准备中".toByteArray(StandardCharsets.UTF_8))
                    }
                }
                "/stream" -> {
                    val header = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: multipart/x-mixed-replace; boundary=frame\r\n" +
                        "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                        "Pragma: no-cache\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Connection: close\r\n\r\n"
                    output.write(header.toByteArray(StandardCharsets.UTF_8))
                    output.flush()
                    var lastSentSeq = -1L
                    while (running.get()) {
                        var curSeq = frameSeq.get()
                        if (curSeq == lastSentSeq) {
                            synchronized(frameLock) {
                                if (running.get() && frameSeq.get() == lastSentSeq) {
                                    runCatching { frameLock.wait(120L) }
                                }
                            }
                            curSeq = frameSeq.get()
                            if (curSeq == lastSentSeq) continue
                        }
                        val frame = latestJpeg.get() ?: continue
                        lastSentSeq = curSeq
                        val partHeader = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame.size}\r\n\r\n"
                        try {
                            output.write(partHeader.toByteArray(StandardCharsets.UTF_8))
                            output.write(frame)
                            output.write("\r\n".toByteArray(StandardCharsets.UTF_8))
                            output.flush()
                        } catch (_: Exception) {
                            break
                        }
                    }
                }
                else -> {
                    sendBytes(output, 404, "Not Found", "text/plain", "Not Found".toByteArray(StandardCharsets.UTF_8))
                }
            }
        }
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var state = 0
        while (baos.size() < 16384) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return baos.toByteArray()
                else -> 0
            }
        }
        return baos.toByteArray()
    }

    private fun sendBytes(output: OutputStream, code: Int, status: String, contentType: String, body: ByteArray) {
        val hdr = "HTTP/1.1 $code $status\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        output.write(hdr.toByteArray(StandardCharsets.UTF_8))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }
}

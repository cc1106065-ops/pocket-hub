package com.pockethub.cam

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class LanCameraServer(
    private val recorder: LoopVideoRecorder? = null,
    private val onSpeakText: ((String) -> Unit)? = null
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    private val latestJpeg = AtomicReference<ByteArray?>(null)
    private val frameSeq = AtomicLong(0L)
    private val frameLock = Object()
    private val audioSubscribers = CopyOnWriteArrayList<LinkedBlockingQueue<ByteArray>>()

    fun isRunning(): Boolean = running.get()

    fun updateFrame(jpegBytes: ByteArray) {
        latestJpeg.set(jpegBytes)
        frameSeq.incrementAndGet()
        synchronized(frameLock) {
            frameLock.notifyAll()
        }
    }

    fun pushAudioPcm16kMono(pcmBytes: ByteArray, length: Int) {
        if (audioSubscribers.isEmpty() || length <= 0) return
        val chunk = pcmBytes.copyOf(length)
        for (q in audioSubscribers) {
            if (!q.offer(chunk)) {
                q.poll()
                q.offer(chunk)
            }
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
        audioSubscribers.clear()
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
            val headerText = String(headerBytes, StandardCharsets.UTF_8)
            val lines = headerText.lines()
            val firstLine = lines.firstOrNull() ?: return
            val parts = firstLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore("?")
            val query = fullTarget.substringAfter("?", "")

            val contentLength = lines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                ?.substringAfter(":")?.trim()?.toIntOrNull()?.coerceIn(0, 65536) ?: 0
            val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)

            val rangeHeader = lines.firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                ?.substringAfter(":")?.trim()

            when {
                path == "/" || path == "/index.html" -> {
                    sendBytes(output, 200, "OK", "text/html; charset=utf-8", buildWebPageHtml().toByteArray(StandardCharsets.UTF_8))
                }
                path == "/snap" -> {
                    val frame = latestJpeg.get()
                    if (frame != null) {
                        sendBytes(output, 200, "OK", "image/jpeg", frame)
                    } else {
                        sendBytes(output, 503, "Service Unavailable", "text/plain; charset=utf-8", "摄像头画面准备中".toByteArray(StandardCharsets.UTF_8))
                    }
                }
                path == "/stream" -> {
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
                path == "/audio" -> {
                    // Live 16kHz 16-bit mono WAV stream
                    val queue = LinkedBlockingQueue<ByteArray>(32)
                    audioSubscribers.add(queue)
                    try {
                        val hdr = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: audio/wav\r\n" +
                            "Cache-Control: no-cache, no-store\r\n" +
                            "Access-Control-Allow-Origin: *\r\n" +
                            "Connection: close\r\n\r\n"
                        output.write(hdr.toByteArray(StandardCharsets.UTF_8))
                        output.write(buildStreamingWavHeader(LoopVideoRecorder.AUDIO_SAMPLE_RATE, 1, 16))
                        output.flush()
                        val silence = ByteArray(1600)
                        while (running.get()) {
                            val chunk = queue.poll(300L, TimeUnit.MILLISECONDS) ?: silence
                            try {
                                output.write(chunk)
                                output.flush()
                            } catch (_: Exception) {
                                break
                            }
                        }
                    } finally {
                        audioSubscribers.remove(queue)
                    }
                }
                path == "/api/speak" && method == "POST" -> {
                    val bodyStr = String(bodyBytes, StandardCharsets.UTF_8)
                    val text = runCatching { JSONObject(bodyStr).optString("text", "") }.getOrDefault("").trim()
                    if (text.isNotEmpty()) {
                        onSpeakText?.invoke(text.take(120))
                    }
                    sendBytes(output, 200, "OK", "application/json; charset=utf-8", """{"ok":true}""".toByteArray(StandardCharsets.UTF_8))
                }
                path == "/api/recordings" -> {
                    val rec = recorder
                    val st = rec?.getStatus()
                    val itemsArr = JSONArray()
                    rec?.listRecordings()?.forEach { item ->
                        itemsArr.put(JSONObject().apply {
                            put("name", item.name)
                            put("label", item.label)
                            put("locked", item.locked)
                            put("sizeBytes", item.sizeBytes)
                            put("sizeText", CamUtils.formatBytes(item.sizeBytes))
                            put("mtime", item.mtimeMs)
                        })
                    }
                    val alertsArr = JSONArray()
                    rec?.listAlerts()?.take(20)?.forEach { al ->
                        alertsArr.put(JSONObject().apply {
                            put("name", al.name)
                            put("label", al.label)
                            put("reason", al.reason)
                        })
                    }
                    val resp = JSONObject().apply {
                        put("active", st?.active ?: false)
                        put("modeName", st?.modeName ?: "家庭监控")
                        put("audioEnabled", st?.audioEnabled ?: false)
                        put("currentLocked", st?.currentLocked ?: false)
                        put("currentFileLabel", st?.currentFileLabel ?: "未开启录像")
                        put("elapsedSec", st?.elapsedSec ?: 0L)
                        put("segmentMinutes", st?.segmentMinutes ?: 60)
                        put("retentionDays", st?.retentionDays ?: 1)
                        put("presetLabel", st?.presetLabel ?: "")
                        put("totalCount", st?.totalCount ?: 0)
                        put("lockedCount", st?.lockedCount ?: 0)
                        put("totalText", CamUtils.formatBytes(st?.totalBytes ?: 0L))
                        put("freeText", CamUtils.formatBytes(st?.freeBytes ?: 0L))
                        put("items", itemsArr)
                        put("alerts", alertsArr)
                    }.toString()
                    sendBytes(output, 200, "OK", "application/json; charset=utf-8", resp.toByteArray(StandardCharsets.UTF_8))
                }
                path == "/api/delete" && (method == "POST" || method == "GET") -> {
                    val rawName = query.split("&").firstOrNull { it.startsWith("name=") }
                        ?.substringAfter("name=") ?: ""
                    val decoded = runCatching { URLDecoder.decode(rawName, "UTF-8") }.getOrDefault(rawName)
                    val ok = recorder?.deleteRecording(decoded) ?: false
                    sendBytes(output, 200, "OK", "application/json; charset=utf-8", """{"ok":$ok}""".toByteArray(StandardCharsets.UTF_8))
                }
                path.startsWith("/alert/") -> {
                    val rawName = path.removePrefix("/alert/")
                    val decoded = runCatching { URLDecoder.decode(rawName, "UTF-8") }.getOrDefault(rawName)
                    val rec = recorder
                    if (rec == null || decoded.contains("/") || decoded.contains("\\") || decoded.contains("..") || !decoded.endsWith(".jpg")) {
                        sendBytes(output, 404, "Not Found", "text/plain", "Not Found".toByteArray(StandardCharsets.UTF_8))
                        return
                    }
                    val file = File(rec.getAlertDir(), decoded)
                    if (!file.exists()) {
                        sendBytes(output, 404, "Not Found", "text/plain", "Not Found".toByteArray(StandardCharsets.UTF_8))
                        return
                    }
                    sendBytes(output, 200, "OK", "image/jpeg", file.readBytes())
                }
                path.startsWith("/video/") || path.startsWith("/download/") -> {
                    val isDownload = path.startsWith("/download/")
                    val rawName = path.removePrefix(if (isDownload) "/download/" else "/video/")
                    val decoded = runCatching { URLDecoder.decode(rawName, "UTF-8") }.getOrDefault(rawName)
                    val rec = recorder
                    if (rec == null || decoded.contains("/") || decoded.contains("\\") || decoded.contains("..") || !decoded.endsWith(".mp4")) {
                        sendBytes(output, 404, "Not Found", "text/plain", "Not Found".toByteArray(StandardCharsets.UTF_8))
                        return
                    }
                    val file = File(rec.getRecordDir(), decoded)
                    if (!file.exists() || !file.isFile) {
                        sendBytes(output, 404, "Not Found", "text/plain", "File Not Found".toByteArray(StandardCharsets.UTF_8))
                        return
                    }
                    serveMp4WithRange(output, file, rangeHeader, isDownload)
                }
                else -> {
                    sendBytes(output, 404, "Not Found", "text/plain", "Not Found".toByteArray(StandardCharsets.UTF_8))
                }
            }
        }
    }

    private fun buildStreamingWavHeader(sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = 0x7FFF0000
        val riffSize = dataSize + 36
        val h = ByteArray(44)
        h[0] = 'R'.code.toByte(); h[1] = 'I'.code.toByte(); h[2] = 'F'.code.toByte(); h[3] = 'F'.code.toByte()
        writeIntLE(h, 4, riffSize)
        h[8] = 'W'.code.toByte(); h[9] = 'A'.code.toByte(); h[10] = 'V'.code.toByte(); h[11] = 'E'.code.toByte()
        h[12] = 'f'.code.toByte(); h[13] = 'm'.code.toByte(); h[14] = 't'.code.toByte(); h[15] = ' '.code.toByte()
        writeIntLE(h, 16, 16)
        writeShortLE(h, 20, 1)
        writeShortLE(h, 22, channels)
        writeIntLE(h, 24, sampleRate)
        writeIntLE(h, 28, byteRate)
        writeShortLE(h, 32, blockAlign)
        writeShortLE(h, 34, bitsPerSample)
        h[36] = 'd'.code.toByte(); h[37] = 'a'.code.toByte(); h[38] = 't'.code.toByte(); h[39] = 'a'.code.toByte()
        writeIntLE(h, 40, dataSize)
        return h
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun serveMp4WithRange(
        output: OutputStream,
        file: File,
        rangeHeader: String?,
        asDownload: Boolean
    ) {
        val fileLen = file.length()
        if (fileLen <= 0L) {
            sendBytes(output, 404, "Not Found", "text/plain", "Empty".toByteArray(StandardCharsets.UTF_8))
            return
        }
        var start = 0L
        var end = fileLen - 1L
        var isPartial = false
        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
            val spec = rangeHeader.removePrefix("bytes=").substringBefore(",").trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val sPart = spec.substring(0, dash).trim()
                val ePart = spec.substring(dash + 1).trim()
                val parsedStart = sPart.toLongOrNull()
                val parsedEnd = ePart.toLongOrNull()
                if (parsedStart != null) {
                    start = parsedStart.coerceIn(0L, fileLen - 1L)
                    end = (parsedEnd ?: (fileLen - 1L)).coerceIn(start, fileLen - 1L)
                    isPartial = true
                } else if (parsedEnd != null) {
                    val suffix = parsedEnd.coerceAtMost(fileLen)
                    start = (fileLen - suffix).coerceAtLeast(0L)
                    end = fileLen - 1L
                    isPartial = true
                }
            }
        }
        val contentLen = (end - start + 1L).coerceAtLeast(0L)
        val dispLine = if (asDownload) "Content-Disposition: attachment; filename=\"${file.name}\"\r\n" else ""
        val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n"
        val rangeLine = if (isPartial) "Content-Range: bytes $start-$end/$fileLen\r\n" else ""
        val hdr = statusLine +
            "Content-Type: video/mp4\r\n" +
            "Accept-Ranges: bytes\r\n" +
            rangeLine +
            dispLine +
            "Content-Length: $contentLen\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        output.write(hdr.toByteArray(StandardCharsets.UTF_8))
        output.flush()

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(32 * 1024)
            var remaining = contentLen
            while (remaining > 0L) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val read = raf.read(buf, 0, toRead)
                if (read <= 0) break
                output.write(buf, 0, read)
                remaining -= read
            }
            output.flush()
        }
    }

    private fun buildWebPageHtml(): String = """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head>
        <meta charset="UTF-8">
        <meta name="viewport" content="width=device-width,initial-scale=1.0">
        <title>监控软件 · 实时画面 · 监听声音 · 录像回放</title>
        <style>
          * { box-sizing:border-box; }
          body { margin:0; background:#0b1220; color:#f1f5f9; font-family:-apple-system,sans-serif; padding:12px; display:flex; flex-direction:column; align-items:center; }
          .wrap { width:100%; max-width:900px; display:flex; flex-direction:column; gap:12px; }
          h2 { font-size:16px; color:#38bdf8; margin:2px 0; text-align:center; }
          .card { background:#111b2e; border:1px solid #24344d; border-radius:14px; padding:12px; }
          img.live { width:100%; border-radius:10px; background:#000; display:block; border:1px solid #1e293b; }
          .bar { margin-top:10px; display:flex; gap:8px; flex-wrap:wrap; justify-content:center; }
          a.btn, button.btn { background:#0284c7; color:#fff; border:none; border-radius:8px; padding:8px 13px; font-size:13px; text-decoration:none; cursor:pointer; font-weight:600; display:inline-block; }
          button.sec { background:#1e293b; border:1px solid #334155; }
          button.danger { background:#991b1b; }
          button.play { background:#059669; }
          button.amber { background:#d97706; }
          .status { font-size:12px; color:#94a3b8; line-height:1.6; display:flex; flex-wrap:wrap; gap:8px; justify-content:space-between; align-items:center; }
          .dot { display:inline-block; width:8px; height:8px; border-radius:50%; background:#ef4444; margin-right:6px; vertical-align:middle; }
          .dot.off { background:#64748b; }
          .talk-row { display:flex; gap:8px; margin-top:8px; }
          .talk-row input { flex:1; background:#0f172a; border:1px solid #334155; border-radius:8px; color:#f8fafc; padding:8px 10px; font-size:13px; }
          .quick-talk { display:flex; gap:6px; flex-wrap:wrap; margin-top:8px; }
          .quick-talk button { background:#1e293b; color:#cbd5e1; border:1px solid #334155; border-radius:6px; padding:5px 9px; font-size:11px; cursor:pointer; }
          #playerBox { display:none; }
          #playerBox video { width:100%; max-height:60vh; border-radius:10px; background:#000; }
          .sec-title { font-size:14px; font-weight:700; color:#f8fafc; margin-bottom:8px; display:flex; justify-content:space-between; align-items:center; }
          .alert-strip { display:flex; gap:8px; overflow-x:auto; padding-bottom:4px; }
          .alert-card { min-width:130px; max-width:130px; background:#0f172a; border:1px solid #7f1d1d; border-radius:8px; overflow:hidden; text-decoration:none; color:#f8fafc; }
          .alert-card img { width:100%; height:82px; object-fit:cover; display:block; }
          .alert-cap { padding:5px 6px; font-size:10px; line-height:1.35; color:#fca5a5; }
          .rec-list { display:flex; flex-direction:column; gap:8px; }
          .rec-item { background:#0f172a; border:1px solid #1e293b; border-radius:10px; padding:10px; display:flex; justify-content:space-between; align-items:center; gap:8px; flex-wrap:wrap; }
          .rec-item.locked { border-color:#f59e0b; background:#1c1917; }
          .rec-info { display:flex; flex-direction:column; gap:2px; }
          .rec-label { font-size:14px; font-weight:600; color:#e2e8f0; }
          .rec-meta { font-size:11px; color:#94a3b8; }
          .rec-ops { display:flex; gap:6px; }
          .empty { text-align:center; color:#64748b; font-size:13px; padding:14px 0; }
        </style>
        </head>
        <body>
          <div class="wrap">
            <h2>监控软件 · 实时画面 · 监听声音 · 录像回放</h2>

            <div class="card">
              <img id="cam" class="live" src="/stream" alt="正在连接实时监控画面..." />
              <audio id="liveAudio" style="display:none;"></audio>
              <div class="bar">
                <button class="btn play" id="audioBtn" onclick="toggleAudio()">🔊 开启实时听声音</button>
                <a class="btn" href="/snap" download="pockethub_snap.jpg">抓拍照片</a>
                <button class="btn sec" onclick="document.getElementById('cam').src='/stream?t='+Date.now()">刷新画面</button>
              </div>
              <div class="talk-row">
                <input id="speakInput" placeholder="输入文字，让华为监控手机立刻大声语音喊话..." />
                <button class="btn amber" onclick="sendSpeak()">📢 喊话</button>
              </div>
              <div class="quick-talk">
                <button onclick="quickSpeak('请把快递放门口，谢谢')">放门口</button>
                <button onclick="quickSpeak('有人吗，我马上就到')">马上到</button>
                <button onclick="quickSpeak('警告，您已进入监控区域，正在全程录像')">警告提示</button>
              </div>
            </div>

            <div class="card">
              <div class="status" id="recStatus">正在读取状态...</div>
            </div>

            <div class="card" id="alertBox" style="display:none;">
              <div class="sec-title">
                <span>🚨 移动侦测 / 异响抓拍</span>
                <span id="alertCount" style="font-size:12px;color:#f87171;">0 条</span>
              </div>
              <div class="alert-strip" id="alertStrip"></div>
            </div>

            <div class="card" id="playerBox">
              <div class="sec-title">
                <span id="playingLabel">正在回放</span>
                <button class="btn sec" style="padding:4px 10px;font-size:12px;" onclick="closePlayer()">关闭回放</button>
              </div>
              <video id="videoPlayer" controls playsinline preload="metadata"></video>
            </div>

            <div class="card">
              <div class="sec-title">
                <span>📼 历史录像回放（含锁存与分段录像）</span>
                <span id="recCount" style="font-size:12px;color:#38bdf8;font-weight:500;">0 段</span>
              </div>
              <div class="rec-list" id="recList">
                <div class="empty">加载中...</div>
              </div>
            </div>
          </div>

        <script>
        let audioOn = false;
        function toggleAudio() {
          const a = document.getElementById('liveAudio');
          const b = document.getElementById('audioBtn');
          if (!audioOn) {
            a.src = '/audio?t=' + Date.now();
            a.play().then(function() {
              audioOn = true;
              b.textContent = '🔇 关闭声音监听';
              b.className = 'btn danger';
            }).catch(function() {
              alert('请先在华为手机监控软件中开启“声音监听/录音”权限');
            });
          } else {
            a.pause();
            a.removeAttribute('src');
            a.load();
            audioOn = false;
            b.textContent = '🔊 开启实时听声音';
            b.className = 'btn play';
          }
        }

        async function sendSpeak() {
          const inp = document.getElementById('speakInput');
          const text = inp.value.trim();
          if (!text) return;
          inp.value = '';
          await fetch('/api/speak', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ text: text })
          });
        }

        function quickSpeak(text) {
          document.getElementById('speakInput').value = text;
          sendSpeak();
        }

        function fmtSec(s) {
          s = Math.max(0, Math.floor(s || 0));
          const m = Math.floor(s / 60);
          const r = s % 60;
          return (m < 10 ? '0' : '') + m + ':' + (r < 10 ? '0' : '') + r;
        }

        function playVideo(name, label) {
          const box = document.getElementById('playerBox');
          const v = document.getElementById('videoPlayer');
          document.getElementById('playingLabel').textContent = '回放：' + label;
          box.style.display = 'block';
          v.src = '/video/' + encodeURIComponent(name);
          v.play().catch(function(){});
          box.scrollIntoView({ behavior: 'smooth', block: 'start' });
        }

        function closePlayer() {
          const box = document.getElementById('playerBox');
          const v = document.getElementById('videoPlayer');
          v.pause();
          v.removeAttribute('src');
          v.load();
          box.style.display = 'none';
        }

        async function delVideo(name, label) {
          if (!confirm('确认删除录像：' + label + ' ？')) return;
          await fetch('/api/delete?name=' + encodeURIComponent(name), { method: 'POST' });
          loadRecordings();
        }

        async function loadRecordings() {
          try {
            const r = await fetch('/api/recordings');
            const d = await r.json();
            const stEl = document.getElementById('recStatus');
            const dotCls = d.active ? 'dot' : 'dot off';
            const audioTxt = d.audioEnabled ? '含声音' : '纯画面';
            const lockTxt = d.currentLocked ? ' · 🔒当前段已锁定' : '';
            const stateTxt = d.active
              ? (d.modeName + '录像中（' + audioTxt + ' · 已录 ' + fmtSec(d.elapsedSec) + ' / 每' + d.segmentMinutes + '分切段' + lockTxt + '）')
              : '当前未开启录像（可在监控软件中开启）';
            stEl.innerHTML = '<div><span class="' + dotCls + '"></span><strong>' + stateTxt + '</strong></div>'
              + '<div>保留 ' + d.retentionDays + ' 天 · 锁定 ' + (d.lockedCount || 0) + ' 段 · 已存 ' + d.totalText + ' · 剩余 ' + d.freeText + '</div>';

            const alerts = d.alerts || [];
            const alertBox = document.getElementById('alertBox');
            if (alerts.length > 0) {
              alertBox.style.display = 'block';
              document.getElementById('alertCount').textContent = alerts.length + ' 条';
              const strip = document.getElementById('alertStrip');
              strip.innerHTML = '';
              alerts.forEach(function(al) {
                const a = document.createElement('a');
                a.className = 'alert-card';
                a.href = '/alert/' + encodeURIComponent(al.name);
                a.target = '_blank';
                const img = document.createElement('img');
                img.src = '/alert/' + encodeURIComponent(al.name);
                const cap = document.createElement('div');
                cap.className = 'alert-cap';
                cap.textContent = al.reason + ' · ' + al.label;
                a.appendChild(img);
                a.appendChild(cap);
                strip.appendChild(a);
              });
            } else {
              alertBox.style.display = 'none';
            }

            const items = d.items || [];
            document.getElementById('recCount').textContent = items.length + ' 段录像';
            const listEl = document.getElementById('recList');
            if (items.length === 0) {
              listEl.innerHTML = '<div class="empty">暂无已完成的历史录像（当前正在录的段会在切段或停止后出现）</div>';
              return;
            }
            listEl.innerHTML = '';
            items.forEach(function(it) {
              const row = document.createElement('div');
              row.className = it.locked ? 'rec-item locked' : 'rec-item';

              const info = document.createElement('div');
              info.className = 'rec-info';
              const lb = document.createElement('div');
              lb.className = 'rec-label';
              lb.textContent = it.label;
              const mt = document.createElement('div');
              mt.className = 'rec-meta';
              mt.textContent = it.sizeText + ' · ' + it.name;
              info.appendChild(lb);
              info.appendChild(mt);

              const ops = document.createElement('div');
              ops.className = 'rec-ops';
              const pBtn = document.createElement('button');
              pBtn.className = 'btn play';
              pBtn.textContent = '播放';
              pBtn.onclick = function() { playVideo(it.name, it.label); };

              const dl = document.createElement('a');
              dl.className = 'btn sec';
              dl.textContent = '下载';
              dl.href = '/download/' + encodeURIComponent(it.name);
              dl.setAttribute('download', it.name);

              const dBtn = document.createElement('button');
              dBtn.className = 'btn danger';
              dBtn.textContent = '删除';
              dBtn.onclick = function() { delVideo(it.name, it.label); };

              ops.appendChild(pBtn);
              ops.appendChild(dl);
              ops.appendChild(dBtn);
              row.appendChild(info);
              row.appendChild(ops);
              listEl.appendChild(row);
            });
          } catch (e) {}
        }

        loadRecordings();
        setInterval(loadRecordings, 8000);
        </script>
        </body>
        </html>
    """.trimIndent()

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

    private fun readExact(input: BufferedInputStream, len: Int): ByteArray {
        val out = ByteArray(len)
        var pos = 0
        while (pos < len) {
            val r = input.read(out, pos, len - pos)
            if (r <= 0) break
            pos += r
        }
        return out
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

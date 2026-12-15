package com.pockethub.app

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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class LanCameraServer(
    private val recorder: LoopVideoRecorder? = null
) {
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
            val headerText = String(headerBytes, StandardCharsets.UTF_8)
            val lines = headerText.lines()
            val firstLine = lines.firstOrNull() ?: return
            val parts = firstLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore("?")
            val query = fullTarget.substringAfter("?", "")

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
                path == "/api/recordings" -> {
                    val rec = recorder
                    val st = rec?.getStatus()
                    val itemsArr = JSONArray()
                    rec?.listRecordings()?.forEach { item ->
                        itemsArr.put(JSONObject().apply {
                            put("name", item.name)
                            put("label", item.label)
                            put("sizeBytes", item.sizeBytes)
                            put("sizeText", NetworkUtils.formatBytes(item.sizeBytes))
                            put("mtime", item.mtimeMs)
                        })
                    }
                    val resp = JSONObject().apply {
                        put("active", st?.active ?: false)
                        put("currentFileLabel", st?.currentFileLabel ?: "未开启录像")
                        put("elapsedSec", st?.elapsedSec ?: 0L)
                        put("segmentMinutes", st?.segmentMinutes ?: 60)
                        put("retentionDays", st?.retentionDays ?: 1)
                        put("presetLabel", st?.presetLabel ?: "")
                        put("totalCount", st?.totalCount ?: 0)
                        put("totalText", NetworkUtils.formatBytes(st?.totalBytes ?: 0L))
                        put("freeText", NetworkUtils.formatBytes(st?.freeBytes ?: 0L))
                        put("items", itemsArr)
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
        <title>极客中枢 · 实时监控与录像回放</title>
        <style>
          * { box-sizing:border-box; }
          body { margin:0; background:#0b1220; color:#f1f5f9; font-family:-apple-system,sans-serif; padding:12px; display:flex; flex-direction:column; align-items:center; }
          .wrap { width:100%; max-width:900px; display:flex; flex-direction:column; gap:12px; }
          h2 { font-size:16px; color:#38bdf8; margin:2px 0; text-align:center; }
          .card { background:#111b2e; border:1px solid #24344d; border-radius:14px; padding:12px; }
          img.live { width:100%; border-radius:10px; background:#000; display:block; border:1px solid #1e293b; }
          .bar { margin-top:10px; display:flex; gap:8px; flex-wrap:wrap; justify-content:center; }
          a.btn, button.btn { background:#0284c7; color:#fff; border:none; border-radius:8px; padding:8px 14px; font-size:13px; text-decoration:none; cursor:pointer; font-weight:600; display:inline-block; }
          button.sec { background:#1e293b; border:1px solid #334155; }
          button.danger { background:#991b1b; }
          button.play { background:#059669; }
          .status { font-size:12px; color:#94a3b8; line-height:1.6; display:flex; flex-wrap:wrap; gap:8px; justify-content:space-between; align-items:center; }
          .dot { display:inline-block; width:8px; height:8px; border-radius:50%; background:#ef4444; margin-right:6px; vertical-align:middle; }
          .dot.off { background:#64748b; }
          #playerBox { display:none; margin-bottom:10px; }
          #playerBox video { width:100%; max-height:60vh; border-radius:10px; background:#000; }
          .rec-title { font-size:14px; font-weight:700; color:#f8fafc; margin-bottom:8px; display:flex; justify-content:space-between; align-items:center; }
          .rec-list { display:flex; flex-direction:column; gap:8px; }
          .rec-item { background:#0f172a; border:1px solid #1e293b; border-radius:10px; padding:10px; display:flex; justify-content:space-between; align-items:center; gap:8px; flex-wrap:wrap; }
          .rec-info { display:flex; flex-direction:column; gap:2px; }
          .rec-label { font-size:14px; font-weight:600; color:#e2e8f0; }
          .rec-meta { font-size:11px; color:#94a3b8; }
          .rec-ops { display:flex; gap:6px; }
          .empty { text-align:center; color:#64748b; font-size:13px; padding:16px 0; }
        </style>
        </head>
        <body>
          <div class="wrap">
            <h2>极客中枢 · 实时监控与录像回放</h2>

            <div class="card">
              <img id="cam" class="live" src="/stream" alt="正在连接实时监控画面..." />
              <div class="bar">
                <a class="btn" href="/snap" download="pockethub_snap.jpg">抓拍高清照片</a>
                <button class="btn sec" onclick="document.getElementById('cam').src='/stream?t='+Date.now()">刷新画面</button>
                <button class="btn sec" onclick="loadRecordings()">刷新录像列表</button>
              </div>
            </div>

            <div class="card">
              <div class="status" id="recStatus">正在读取循环录像状态...</div>
            </div>

            <div class="card" id="playerBox">
              <div class="rec-title">
                <span id="playingLabel">正在回放</span>
                <button class="btn sec" style="padding:4px 10px;font-size:12px;" onclick="closePlayer()">关闭回放</button>
              </div>
              <video id="videoPlayer" controls playsinline preload="metadata"></video>
            </div>

            <div class="card">
              <div class="rec-title">
                <span>历史录像回放（按小时分段）</span>
                <span id="recCount" style="font-size:12px;color:#38bdf8;font-weight:500;">0 段</span>
              </div>
              <div class="rec-list" id="recList">
                <div class="empty">加载中...</div>
              </div>
            </div>
          </div>

        <script>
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
            const stateTxt = d.active
              ? ('录像中（当前段已录 ' + fmtSec(d.elapsedSec) + ' / 每 ' + d.segmentMinutes + ' 分钟切段）')
              : '当前未开启循环录像（可在华为手机模式七开启）';
            stEl.innerHTML = '<div><span class="' + dotCls + '"></span><strong>' + stateTxt + '</strong></div>'
              + '<div>保留 ' + d.retentionDays + ' 天自动删旧 · 已存 ' + d.totalText + ' · 手机剩余 ' + d.freeText + '</div>';

            const items = d.items || [];
            document.getElementById('recCount').textContent = items.length + ' 段录像';
            const listEl = document.getElementById('recList');
            if (items.length === 0) {
              listEl.innerHTML = '<div class="empty">暂无已完成的历史录像（当前正在录的段会在切段或停止后自动出现）</div>';
              return;
            }
            listEl.innerHTML = '';
            items.forEach(function(it) {
              const row = document.createElement('div');
              row.className = 'rec-item';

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
        setInterval(loadRecordings, 10000);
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

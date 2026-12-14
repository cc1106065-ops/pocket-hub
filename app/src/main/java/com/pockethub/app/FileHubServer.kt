package com.pockethub.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class FileHubServer(private val context: Context) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun isRunning(): Boolean = running.get()

    fun start(port: Int) {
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
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun resolveSafeFile(relPath: String): File? {
        val root = NetworkUtils.getVaultDir(context).canonicalFile
        val clean = relPath.trim().trimStart('/')
        val target = if (clean.isEmpty()) root else File(root, clean).canonicalFile
        return if (target.path == root.path || target.path.startsWith(root.path + File.separator)) {
            target
        } else null
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        rawQuery.split("&").forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                map[k] = v
            }
        }
        return map
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 120_000
            val input = BufferedInputStream(sock.getInputStream(), 32 * 1024)
            val output = sock.getOutputStream()

            val headerBytes = readHeaders(input) ?: return
            val headerText = String(headerBytes, StandardCharsets.UTF_8)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return
            val parts = lines[0].split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore("?")
            val query = parseQuery(fullTarget.substringAfter("?", ""))

            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                sendText(output, 204, "No Content", "text/plain", "")
                return
            }

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    sendText(output, 200, "OK", "text/html; charset=utf-8", buildWebFileManagerHtml())
                }
                method == "GET" && path == "/api/list" -> {
                    val dir = resolveSafeFile(query["path"] ?: "")
                    if (dir == null || !dir.exists() || !dir.isDirectory) {
                        sendText(output, 400, "Bad Request", "application/json", """{"error":"目录不存在"}""")
                        return
                    }
                    val root = NetworkUtils.getVaultDir(context).canonicalFile
                    val (avail, total) = NetworkUtils.getStorageInfo(root)
                    val items = JSONArray()
                    val children = dir.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }) ?: emptyList()
                    children.forEach { f ->
                        val rel = f.canonicalPath.removePrefix(root.path).trimStart(File.separatorChar)
                        items.put(JSONObject().apply {
                            put("name", f.name)
                            put("path", rel)
                            put("isDir", f.isDirectory)
                            put("size", if (f.isDirectory) 0L else f.length())
                            put("sizeText", if (f.isDirectory) "文件夹" else NetworkUtils.formatBytes(f.length()))
                            put("mtime", f.lastModified())
                        })
                    }
                    val resp = JSONObject().apply {
                        put("path", query["path"] ?: "")
                        put("availText", NetworkUtils.formatBytes(avail))
                        put("totalText", NetworkUtils.formatBytes(total))
                        put("items", items)
                    }.toString()
                    sendText(output, 200, "OK", "application/json; charset=utf-8", resp)
                }
                method == "POST" && path == "/api/upload" -> {
                    val dirPath = query["path"] ?: ""
                    val fileName = (query["name"] ?: "upload_${System.currentTimeMillis()}").replace("/", "_").replace("\\", "_")
                    val dir = resolveSafeFile(dirPath)
                    if (dir == null || !dir.exists()) {
                        sendText(output, 400, "Bad Request", "application/json", """{"error":"目标目录无效"}""")
                        return
                    }
                    val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
                    if (contentLength < 0L) {
                        sendText(output, 411, "Length Required", "application/json", """{"error":"缺少 Content-Length"}""")
                        return
                    }
                    val dest = File(dir, fileName)
                    var remaining = contentLength
                    val buf = ByteArray(32 * 1024)
                    FileOutputStream(dest).use { fos ->
                        while (remaining > 0L) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val r = input.read(buf, 0, toRead)
                            if (r <= 0) break
                            fos.write(buf, 0, r)
                            remaining -= r
                        }
                    }
                    sendText(output, 200, "OK", "application/json; charset=utf-8", JSONObject().put("ok", true).put("name", dest.name).toString())
                }
                method == "GET" && path == "/api/download" -> {
                    val file = resolveSafeFile(query["path"] ?: "")
                    if (file == null || !file.exists() || file.isDirectory) {
                        sendText(output, 404, "Not Found", "text/plain; charset=utf-8", "文件不存在")
                        return
                    }
                    val inline = query["inline"] == "1"
                    val mime = guessMime(file.name)
                    val encodedName = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
                    val disp = if (inline) "inline" else "attachment; filename*=UTF-8''$encodedName"
                    val hdr = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: $mime\r\n")
                        append("Content-Length: ${file.length()}\r\n")
                        append("Content-Disposition: $disp\r\n")
                        append("Access-Control-Allow-Origin: *\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    output.write(hdr.toByteArray(StandardCharsets.UTF_8))
                    FileInputStream(file).use { fis ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val r = fis.read(buf)
                            if (r <= 0) break
                            output.write(buf, 0, r)
                        }
                    }
                    output.flush()
                }
                method == "POST" && path == "/api/mkdir" -> {
                    val target = resolveSafeFile(query["path"] ?: "")
                    if (target == null) {
                        sendText(output, 400, "Bad Request", "application/json", """{"error":"非法路径"}""")
                        return
                    }
                    target.mkdirs()
                    sendText(output, 200, "OK", "application/json", """{"ok":true}""")
                }
                method == "POST" && path == "/api/delete" -> {
                    val target = resolveSafeFile(query["path"] ?: "")
                    val root = NetworkUtils.getVaultDir(context).canonicalFile
                    if (target == null || target.canonicalPath == root.path) {
                        sendText(output, 400, "Bad Request", "application/json", """{"error":"无法删除"}""")
                        return
                    }
                    target.deleteRecursively()
                    sendText(output, 200, "OK", "application/json", """{"ok":true}""")
                }
                else -> {
                    sendText(output, 404, "Not Found", "text/plain", "Not Found")
                }
            }
        }
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "txt", "md", "kt", "java", "py", "json", "xml", "log" -> "text/plain; charset=utf-8"
            "html", "htm" -> "text/html; charset=utf-8"
            "pdf" -> "application/pdf"
            "mp3" -> "audio/mpeg"
            "mp4" -> "video/mp4"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var state = 0
        while (baos.size() < 65536) {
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

    private fun sendText(output: OutputStream, code: Int, statusText: String, contentType: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        if (bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }

    private fun buildWebFileManagerHtml(): String = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1.0">
<title>极客中枢 · 局域网秒传文件库</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { background: #0f172a; color: #e2e8f0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; padding: 16px; max-width: 960px; margin: 0 auto; }
  h1 { font-size: 20px; color: #34d399; margin-bottom: 6px; }
  .sub { font-size: 13px; color: #94a3b8; margin-bottom: 16px; }
  .toolbar { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 14px; }
  button, label.btn { background: #1e293b; color: #e2e8f0; border: 1px solid #334155; border-radius: 10px; padding: 8px 14px; font-size: 13px; cursor: pointer; }
  label.btn.primary { background: #059669; border-color: #059669; color: #fff; font-weight: 600; }
  .dropzone { border: 2px dashed #334155; border-radius: 14px; padding: 20px; text-align: center; color: #94a3b8; margin-bottom: 14px; transition: 0.2s; }
  .dropzone.over { border-color: #34d399; background: rgba(52,211,153,0.08); color: #34d399; }
  #progress { font-size: 13px; color: #38bdf8; margin-bottom: 10px; min-height: 18px; }
  .list { display: flex; flex-direction: column; gap: 8px; }
  .item { background: #1e293b; border: 1px solid #334155; border-radius: 12px; padding: 12px 14px; display: flex; align-items: center; justify-content: space-between; gap: 10px; }
  .name { font-size: 14px; font-weight: 500; word-break: break-all; cursor: pointer; }
  .meta { font-size: 12px; color: #94a3b8; }
  .actions { display: flex; gap: 6px; flex-shrink: 0; }
  .actions a, .actions button { font-size: 12px; padding: 5px 10px; border-radius: 8px; text-decoration: none; background: #0f172a; color: #38bdf8; border: 1px solid #334155; }
  .actions button.del { color: #f87171; }
</style>
</head>
<body>
  <h1>局域网秒传文件库</h1>
  <div class="sub" id="storage">正在读取机身 32GB 存储空间...</div>
  <div class="toolbar">
    <label class="btn primary">选择文件秒传<input type="file" id="fileInput" multiple style="display:none"></label>
    <button onclick="mkdir()">新建文件夹</button>
    <button onclick="goUp()">返回上一级</button>
    <button onclick="loadList()">刷新</button>
  </div>
  <div class="dropzone" id="dropzone">电脑可直接把文件拖拽到这里，局域网零限速秒传（支持多文件）</div>
  <div id="progress"></div>
  <div class="list" id="list"></div>
<script>
let curPath = '';
const listEl = document.getElementById('list');
const storageEl = document.getElementById('storage');
const progressEl = document.getElementById('progress');

async function loadList() {
  const r = await fetch('/api/list?path=' + encodeURIComponent(curPath));
  const j = await r.json();
  storageEl.textContent = '当前目录: /' + (curPath || '') + '  |  机身可用空间: ' + j.availText + ' / ' + j.totalText;
  listEl.innerHTML = '';
  if (!j.items || j.items.length === 0) {
    listEl.innerHTML = '<div class="item"><span class="meta">当前目录为空，拖个文件进来试试秒传速度！</span></div>';
    return;
  }
  j.items.forEach(it => {
    const row = document.createElement('div');
    row.className = 'item';
    const left = document.createElement('div');
    left.innerHTML = '<div class="name">' + (it.isDir ? '📁 ' : '📄 ') + it.name + '</div><div class="meta">' + it.sizeText + '</div>';
    if (it.isDir) {
      left.onclick = () => { curPath = it.path; loadList(); };
    }
    const right = document.createElement('div');
    right.className = 'actions';
    if (!it.isDir) {
      right.innerHTML = '<a href="/api/download?path=' + encodeURIComponent(it.path) + '&inline=1" target="_blank">预览</a>'
        + '<a href="/api/download?path=' + encodeURIComponent(it.path) + '">下载</a>';
    }
    const delBtn = document.createElement('button');
    delBtn.className = 'del';
    delBtn.textContent = '删除';
    delBtn.onclick = async () => {
      if (!confirm('确定删除 ' + it.name + ' ?')) return;
      await fetch('/api/delete?path=' + encodeURIComponent(it.path), { method: 'POST' });
      loadList();
    };
    right.appendChild(delBtn);
    row.appendChild(left);
    row.appendChild(right);
    listEl.appendChild(row);
  });
}

function goUp() {
  if (!curPath) return;
  const parts = curPath.split('/').filter(Boolean);
  parts.pop();
  curPath = parts.join('/');
  loadList();
}

async function mkdir() {
  const name = prompt('输入新文件夹名称：');
  if (!name) return;
  const full = curPath ? (curPath + '/' + name) : name;
  await fetch('/api/mkdir?path=' + encodeURIComponent(full), { method: 'POST' });
  loadList();
}

async function uploadFiles(files) {
  for (let i = 0; i < files.length; i++) {
    const f = files[i];
    await new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      xhr.open('POST', '/api/upload?path=' + encodeURIComponent(curPath) + '&name=' + encodeURIComponent(f.name));
      xhr.upload.onprogress = e => {
        if (e.lengthComputable) {
          const pct = Math.round(e.loaded * 100 / e.total);
          progressEl.textContent = '正在秒传 (' + (i+1) + '/' + files.length + ') ' + f.name + ' : ' + pct + '%';
        }
      };
      xhr.onload = () => resolve();
      xhr.onerror = () => reject();
      xhr.send(f);
    });
  }
  progressEl.textContent = '上传完成！';
  loadList();
}

document.getElementById('fileInput').addEventListener('change', e => uploadFiles(e.target.files));
const dz = document.getElementById('dropzone');
dz.addEventListener('dragover', e => { e.preventDefault(); dz.classList.add('over'); });
dz.addEventListener('dragleave', () => dz.classList.remove('over'));
dz.addEventListener('drop', e => { e.preventDefault(); dz.classList.remove('over'); uploadFiles(e.dataTransfer.files); });
loadList();
setInterval(() => { if (!document.hidden) loadList(); }, 3000);
</script>
</body>
</html>
""".trimIndent()
}

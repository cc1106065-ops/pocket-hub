package com.pockethub.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class ApiRelayServer(private val context: Context) {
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

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 90_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()

            val headerBytes = readHeaders(input) ?: return
            val headerText = String(headerBytes, StandardCharsets.UTF_8)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return
            val parts = lines[0].split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore("?")

            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                sendResponse(output, 204, "No Content", "text/plain", ByteArray(0))
                return
            }

            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            val bodyBytes = if (contentLength > 0 && contentLength < 8 * 1024 * 1024) {
                readFixedBytes(input, contentLength)
            } else {
                ByteArray(0)
            }

            when {
                method == "GET" && (rawPath == "/" || rawPath == "/index.html" || rawPath == "/clip") -> {
                    val html = buildWebHubHtml(defaultTab = if (rawPath == "/clip") "clip" else "chat")
                    sendResponse(output, 200, "OK", "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8))
                }
                method == "GET" && rawPath == "/api/clip" -> {
                    val arr = JSONArray()
                    HubStore.loadClips(context).forEach {
                        arr.put(JSONObject().apply {
                            put("id", it.id)
                            put("text", it.text)
                            put("source", it.source)
                            put("time", HubStore.formatTime(it.timestamp))
                        })
                    }
                    val resp = JSONObject().put("items", arr).toString()
                    sendResponse(output, 200, "OK", "application/json; charset=utf-8", resp.toByteArray(StandardCharsets.UTF_8))
                }
                method == "POST" && rawPath == "/api/clip" -> {
                    val reqStr = String(bodyBytes, StandardCharsets.UTF_8)
                    val obj = runCatching { JSONObject(reqStr) }.getOrNull()
                    val text = obj?.optString("text", "")?.trim() ?: ""
                    val source = obj?.optString("source", "电脑/网页") ?: "电脑/网页"
                    if (text.isNotEmpty()) {
                        HubStore.addClip(context, text, source)
                        // Also write directly into the Android phone's system clipboard!
                        Handler(Looper.getMainLooper()).post {
                            runCatching {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("PocketHub", text))
                            }
                        }
                    }
                    sendResponse(output, 200, "OK", "application/json; charset=utf-8", """{"ok":true}""".toByteArray(StandardCharsets.UTF_8))
                }
                method == "GET" && (rawPath == "/v1/models" || rawPath == "/models") -> {
                    val channels = HubStore.loadChannels(context).filter { it.enabled && it.baseUrl.isNotBlank() }
                    val data = JSONArray()
                    val seen = mutableSetOf<String>()
                    channels.forEach { ch ->
                        val m = ch.defaultModel.ifBlank { if (ch.protocol == "GEMINI") "gemini-2.5-flash" else "deepseek-chat" }
                        if (seen.add(m)) {
                            data.put(JSONObject().apply {
                                put("id", m)
                                put("object", "model")
                                put("owned_by", "${ch.name} (${ch.protocol})")
                            })
                        }
                    }
                    if (data.length() == 0) {
                        data.put(JSONObject().apply {
                            put("id", "deepseek-chat")
                            put("object", "model")
                            put("owned_by", "pockethub")
                        })
                    }
                    val resp = JSONObject().apply {
                        put("object", "list")
                        put("data", data)
                    }.toString()
                    sendResponse(output, 200, "OK", "application/json; charset=utf-8", resp.toByteArray(StandardCharsets.UTF_8))
                }
                method == "POST" && (rawPath == "/v1/chat/completions" || rawPath == "/chat/completions") -> {
                    val reqStr = String(bodyBytes, StandardCharsets.UTF_8)
                    val (code, respBody) = forwardChatCompletion(context, reqStr)
                    sendResponse(
                        output,
                        code,
                        if (code in 200..299) "OK" else "Error",
                        "application/json; charset=utf-8",
                        respBody.toByteArray(StandardCharsets.UTF_8)
                    )
                }
                else -> {
                    val err = JSONObject().put("error", "Not Found: $rawPath").toString()
                    sendResponse(output, 404, "Not Found", "application/json; charset=utf-8", err.toByteArray(StandardCharsets.UTF_8))
                }
            }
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

    private fun readFixedBytes(input: BufferedInputStream, len: Int): ByteArray {
        val out = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val r = input.read(out, offset, len - offset)
            if (r <= 0) break
            offset += r
        }
        return if (offset == len) out else out.copyOf(offset)
    }

    private fun sendResponse(output: OutputStream, code: Int, statusText: String, contentType: String, body: ByteArray) {
        val header = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun buildWebHubHtml(defaultTab: String): String = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1.0">
<title>极客中枢 · AI 科研聊天 & 秒传剪贴板</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { background: #0b1220; color: #f1f5f9; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; height: 100vh; display: flex; flex-direction: column; }
  header { background: #151f32; padding: 12px 16px; border-bottom: 1px solid #26354f; display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
  .tabs { display: flex; gap: 8px; }
  .tab { background: #0b1220; color: #94a3b8; border: 1px solid #334155; border-radius: 10px; padding: 7px 14px; font-size: 13px; cursor: pointer; font-weight: 600; }
  .tab.active { background: #38bdf8; color: #0b1220; border-color: #38bdf8; }
  .controls { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
  select, button { background: #0b1220; color: #e2e8f0; border: 1px solid #475569; border-radius: 8px; padding: 6px 10px; font-size: 13px; cursor: pointer; }
  button.primary { background: #0284c7; border-color: #0284c7; color: #fff; font-weight: 600; }
  button.green { background: #059669; border-color: #059669; color: #fff; font-weight: 600; }
  .panel { flex: 1; display: none; flex-direction: column; overflow: hidden; }
  .panel.active { display: flex; }
  #chat { flex: 1; overflow-y: auto; padding: 16px; display: flex; flex-direction: column; gap: 12px; max-width: 920px; width: 100%; margin: 0 auto; }
  .msg { padding: 12px 14px; border-radius: 12px; line-height: 1.65; white-space: pre-wrap; word-break: break-word; max-width: 88%; font-size: 14px; }
  .user { align-self: flex-end; background: #0284c7; color: #fff; }
  .assistant { align-self: flex-start; background: #151f32; border: 1px solid #26354f; }
  footer { background: #151f32; border-top: 1px solid #26354f; padding: 12px 16px; }
  .input-wrap { max-width: 920px; margin: 0 auto; display: flex; gap: 8px; }
  textarea { flex: 1; background: #0b1220; color: #e2e8f0; border: 1px solid #475569; border-radius: 10px; padding: 10px 12px; font-size: 14px; resize: none; height: 50px; }
  .clip-wrap { max-width: 920px; width: 100%; margin: 0 auto; padding: 16px; display: flex; flex-direction: column; gap: 12px; overflow-y: auto; flex: 1; }
  .clip-box { display: flex; gap: 8px; }
  .clip-card { background: #151f32; border: 1px solid #26354f; border-radius: 12px; padding: 12px 14px; display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; }
  .clip-text { white-space: pre-wrap; word-break: break-all; font-size: 14px; flex: 1; }
  .clip-meta { font-size: 11px; color: #94a3b8; margin-top: 4px; }
</style>
</head>
<body>
<header>
  <div class="tabs">
    <button class="tab" id="tabChat" onclick="switchTab('chat')">AI 科研聊天 (Gemini / DeepSeek)</button>
    <button class="tab" id="tabClip" onclick="switchTab('clip')">跨设备 1 秒剪贴板</button>
  </div>
  <div class="controls" id="chatControls">
    <select id="roleSelect">
      <option value="">普通快问</option>
      <option value="你是一位严谨的科研与学术助手。回答问题时请逻辑清晰、分点阐述核心原理、方法、公式或实验思路，直接给出可落地结论，不废话。">科研助手</option>
      <option value="你是一位专业学术编辑。请帮我将文本润色或翻译为地道、流畅、严谨的学术表达。">论文润色/翻译</option>
      <option value="你是一位资深全栈工程师。直接定位问题根因并给出完整可运行代码。">代码调试</option>
    </select>
    <select id="modelSelect"></select>
    <button onclick="clearChat()">清空</button>
  </div>
</header>

<div class="panel" id="panelChat">
  <div id="chat"></div>
  <footer>
    <div class="input-wrap">
      <textarea id="input" placeholder="直接提问（支持 Gemini + DeepSeek 自动切换，Enter 发送）"></textarea>
      <button class="primary" id="sendBtn" onclick="send()">发送</button>
    </div>
  </footer>
</div>

<div class="panel" id="panelClip">
  <div class="clip-wrap">
    <div style="font-size:13px;color:#94a3b8;">电脑/主力机/平板打开此页：粘贴并发送后，1 秒同步到所有设备并自动写入华为手机系统剪贴板！</div>
    <div class="clip-box">
      <textarea id="clipInput" placeholder="在这里粘贴文字、链接、代码或验证码..."></textarea>
      <button class="green" onclick="pushClip()">1 秒同步</button>
    </div>
    <div id="clipList" style="display:flex;flex-direction:column;gap:8px;"></div>
  </div>
</div>

<script>
const chatEl = document.getElementById('chat');
const modelEl = document.getElementById('modelSelect');
const roleEl = document.getElementById('roleSelect');
const inputEl = document.getElementById('input');
const sendBtn = document.getElementById('sendBtn');
const clipListEl = document.getElementById('clipList');
const clipInputEl = document.getElementById('clipInput');
let history = JSON.parse(localStorage.getItem('pockethub_chat_v2') || '[]');

function switchTab(t) {
  document.getElementById('tabChat').classList.toggle('active', t === 'chat');
  document.getElementById('tabClip').classList.toggle('active', t === 'clip');
  document.getElementById('panelChat').classList.toggle('active', t === 'chat');
  document.getElementById('panelClip').classList.toggle('active', t === 'clip');
  document.getElementById('chatControls').style.display = t === 'chat' ? 'flex' : 'none';
  if (t === 'clip') loadClips();
}

async function loadModels() {
  try {
    const r = await fetch('/v1/models');
    const j = await r.json();
    modelEl.innerHTML = '';
    (j.data || []).forEach(m => {
      const opt = document.createElement('option');
      opt.value = m.id;
      opt.textContent = m.id + ' · ' + (m.owned_by || '');
      modelEl.appendChild(opt);
    });
  } catch (e) {
    modelEl.innerHTML = '<option value="deepseek-chat">deepseek-chat</option>';
  }
}

function render() {
  chatEl.innerHTML = '';
  if (history.length === 0) {
    const d = document.createElement('div');
    d.className = 'msg assistant';
    d.textContent = '已连接极客中枢（支持 Google Gemini + DeepSeek 聚合切换）！选好上方角色和模型直接问即可。';
    chatEl.appendChild(d);
  }
  history.forEach(m => {
    const d = document.createElement('div');
    d.className = 'msg ' + (m.role === 'user' ? 'user' : 'assistant');
    d.textContent = m.content;
    chatEl.appendChild(d);
  });
  chatEl.scrollTop = chatEl.scrollHeight;
}

function clearChat() {
  history = [];
  localStorage.removeItem('pockethub_chat_v2');
  render();
}

async function send() {
  const text = inputEl.value.trim();
  if (!text) return;
  inputEl.value = '';
  history.push({ role: 'user', content: text });
  render();
  sendBtn.disabled = true;
  sendBtn.textContent = '思考中...';
  try {
    const msgs = [];
    if (roleEl.value) msgs.push({ role: 'system', content: roleEl.value });
    history.slice(-16).forEach(m => msgs.push(m));
    const r = await fetch('/v1/chat/completions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ model: modelEl.value || 'auto', messages: msgs, stream: false })
    });
    const j = await r.json();
    const reply = j.choices && j.choices[0] && j.choices[0].message ? j.choices[0].message.content : JSON.stringify(j);
    history.push({ role: 'assistant', content: reply });
    localStorage.setItem('pockethub_chat_v2', JSON.stringify(history.slice(-30)));
  } catch (e) {
    history.push({ role: 'assistant', content: '请求失败：' + e.message });
  } finally {
    sendBtn.disabled = false;
    sendBtn.textContent = '发送';
    render();
  }
}

async function loadClips() {
  try {
    const r = await fetch('/api/clip');
    const j = await r.json();
    clipListEl.innerHTML = '';
    (j.items || []).forEach(it => {
      const card = document.createElement('div');
      card.className = 'clip-card';
      const left = document.createElement('div');
      left.style.flex = '1';
      const t = document.createElement('div');
      t.className = 'clip-text';
      t.textContent = it.text;
      const meta = document.createElement('div');
      meta.className = 'clip-meta';
      meta.textContent = it.source + ' · ' + it.time;
      left.appendChild(t);
      left.appendChild(meta);
      const btn = document.createElement('button');
      btn.className = 'primary';
      btn.textContent = '复制';
      btn.onclick = () => {
        navigator.clipboard.writeText(it.text).then(() => { btn.textContent = '已复制'; setTimeout(() => btn.textContent = '复制', 1200); });
      };
      card.appendChild(left);
      card.appendChild(btn);
      clipListEl.appendChild(card);
    });
  } catch (e) {}
}

async function pushClip() {
  const text = clipInputEl.value.trim();
  if (!text) return;
  clipInputEl.value = '';
  await fetch('/api/clip', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ text, source: '电脑/网页' })
  });
  loadClips();
}

inputEl.addEventListener('keydown', e => {
  if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(); }
});
setInterval(() => {
  if (document.getElementById('panelClip').classList.contains('active')) loadClips();
}, 1500);
loadModels();
render();
switchTab('""" + defaultTab + """');
</script>
</body>
</html>
""".trimIndent()

    companion object {
        fun normalizeOpenAiEndpoint(baseUrl: String): String {
            val clean = baseUrl.trim().trimEnd('/')
            return when {
                clean.endsWith("/chat/completions") -> clean
                clean.endsWith("/v1") -> "$clean/chat/completions"
                else -> "$clean/v1/chat/completions"
            }
        }

        private fun callGeminiNative(ch: ApiChannel, reqObj: JSONObject, targetModel: String): Pair<Int, String> {
            val cleanBase = ch.baseUrl.trim().trimEnd('/').ifEmpty { "https://generativelanguage.googleapis.com" }
            val modelId = targetModel.removePrefix("models/")
            val encodedKey = URLEncoder.encode(ch.apiKey.trim(), "UTF-8")
            val endpoint = "$cleanBase/v1beta/models/$modelId:generateContent?key=$encodedKey"

            val messages = reqObj.optJSONArray("messages") ?: JSONArray()
            val contents = JSONArray()
            val systemParts = mutableListOf<String>()

            for (i in 0 until messages.length()) {
                val m = messages.getJSONObject(i)
                val role = m.optString("role", "user")
                val text = m.optString("content", "")
                if (role == "system") {
                    if (text.isNotBlank()) systemParts.add(text)
                } else {
                    val gRole = if (role == "assistant") "model" else "user"
                    contents.put(JSONObject().apply {
                        put("role", gRole)
                        put("parts", JSONArray().put(JSONObject().put("text", text)))
                    })
                }
            }

            val gemBody = JSONObject().put("contents", contents)
            if (systemParts.isNotEmpty()) {
                gemBody.put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemParts.joinToString("\n"))))
                )
            }

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 90_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "PocketHub-Gemini/1.1")
            }
            conn.outputStream.use { it.write(gemBody.toString().toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val respText = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            conn.disconnect()

            if (code !in 200..299) return code to respText

            // Translate Gemini response back to OpenAI-compatible JSON!
            val gemObj = JSONObject(respText)
            val candText = runCatching {
                val parts = gemObj.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                buildString {
                    for (i in 0 until parts.length()) {
                        append(parts.getJSONObject(i).optString("text", ""))
                    }
                }
            }.getOrDefault(respText)
            val totalTok = gemObj.optJSONObject("usageMetadata")?.optInt("totalTokenCount", 0) ?: 0

            val openAiCompat = JSONObject().apply {
                put("id", "gem-${System.currentTimeMillis()}")
                put("object", "chat.completion")
                put("model", modelId)
                put("choices", JSONArray().put(JSONObject().apply {
                    put("index", 0)
                    put("message", JSONObject().put("role", "assistant").put("content", candText))
                    put("finish_reason", "stop")
                }))
                put("usage", JSONObject().put("total_tokens", totalTok))
            }.toString()
            return 200 to openAiCompat
        }

        fun forwardChatCompletion(context: Context, rawRequestJson: String): Pair<Int, String> {
            val allEnabled = HubStore.loadChannels(context).filter { it.enabled && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank() }
            if (allEnabled.isEmpty()) {
                val msg = JSONObject().put("error", JSONObject().put("message", "尚未配置可用的 AI API 通道，请先添加 Google Gemini 或 DeepSeek Key")).toString()
                return 503 to msg
            }

            val reqObj = runCatching { JSONObject(rawRequestJson) }.getOrNull()
                ?: return 400 to JSONObject().put("error", JSONObject().put("message", "无效的 JSON 请求体")).toString()

            val requestedModel = reqObj.optString("model", "")
            // Prefer channel matching requested model first, then failover to others
            val ordered = if (requestedModel.isNotBlank() && requestedModel != "auto") {
                allEnabled.sortedByDescending { it.defaultModel.equals(requestedModel, ignoreCase = true) }
            } else {
                allEnabled
            }

            var lastCode = 502
            var lastError = "所有通道均请求失败"

            for (ch in ordered) {
                val t0 = System.currentTimeMillis()
                val targetModel = if (requestedModel.isBlank() || requestedModel == "auto" || !ch.defaultModel.equals(requestedModel, ignoreCase = true)) {
                    ch.defaultModel
                } else requestedModel

                try {
                    val (code, respText) = if (ch.protocol.equals("GEMINI", ignoreCase = true)) {
                        callGeminiNative(ch, reqObj, targetModel)
                    } else {
                        val forwardObj = JSONObject(reqObj.toString())
                        forwardObj.put("stream", false)
                        forwardObj.put("model", targetModel)
                        val endpoint = normalizeOpenAiEndpoint(ch.baseUrl)
                        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 15_000
                            readTimeout = 90_000
                            doOutput = true
                            setRequestProperty("Content-Type", "application/json")
                            setRequestProperty("Authorization", "Bearer ${ch.apiKey}")
                            setRequestProperty("User-Agent", "PocketHub-Relay/1.1")
                        }
                        conn.outputStream.use { it.write(forwardObj.toString().toByteArray(StandardCharsets.UTF_8)) }
                        val c = conn.responseCode
                        val stream = if (c in 200..299) conn.inputStream else conn.errorStream
                        val txt = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
                        conn.disconnect()
                        c to txt
                    }

                    val latency = System.currentTimeMillis() - t0
                    if (code in 200..299) {
                        val tokens = runCatching {
                            JSONObject(respText).optJSONObject("usage")?.optInt("total_tokens", 0) ?: 0
                        }.getOrDefault(0)
                        HubStore.recordChannelStat(context, ch.id, true, tokens)
                        HubStore.appendApiLog(
                            context,
                            ApiLogEntry(
                                channelName = ch.name,
                                model = targetModel,
                                statusCode = code,
                                latencyMs = latency,
                                tokens = tokens,
                                summary = "成功"
                            )
                        )
                        return code to respText
                    } else {
                        lastCode = code
                        lastError = respText.take(200)
                        HubStore.recordChannelStat(context, ch.id, false, 0)
                        HubStore.appendApiLog(
                            context,
                            ApiLogEntry(
                                channelName = ch.name,
                                model = targetModel,
                                statusCode = code,
                                latencyMs = latency,
                                tokens = 0,
                                summary = "失败自动切换: HTTP $code"
                            )
                        )
                    }
                } catch (e: Exception) {
                    val latency = System.currentTimeMillis() - t0
                    lastCode = 502
                    lastError = e.message ?: "网络异常"
                    HubStore.recordChannelStat(context, ch.id, false, 0)
                    HubStore.appendApiLog(
                        context,
                        ApiLogEntry(
                            channelName = ch.name,
                            model = targetModel,
                            statusCode = 0,
                            latencyMs = latency,
                            tokens = 0,
                            summary = "异常自动切换: ${lastError.take(60)}"
                        )
                    )
                }
            }
            val errJson = JSONObject().put("error", JSONObject().put("message", lastError)).toString()
            return lastCode to errJson
        }

        suspend fun directChat(
            context: Context,
            messages: List<ChatMessage>,
            model: String = "auto",
            systemPrompt: String = ""
        ): Result<String> = withContext(Dispatchers.IO) {
            val arr = JSONArray()
            if (systemPrompt.isNotBlank()) {
                arr.put(JSONObject().put("role", "system").put("content", systemPrompt))
            }
            messages.takeLast(14).forEach {
                arr.put(JSONObject().put("role", it.role).put("content", it.content))
            }
            val req = JSONObject()
                .put("model", model)
                .put("messages", arr)
                .put("stream", false)
            val (code, resp) = forwardChatCompletion(context, req.toString())
            if (code in 200..299) {
                val content = runCatching {
                    JSONObject(resp)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                }.getOrElse { resp }
                Result.success(content)
            } else {
                val errMsg = runCatching {
                    JSONObject(resp).optJSONObject("error")?.optString("message") ?: resp
                }.getOrDefault(resp)
                Result.failure(Exception("HTTP $code: $errMsg"))
            }
        }
    }
}

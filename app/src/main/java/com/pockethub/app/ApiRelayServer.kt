package com.pockethub.app

import android.content.Context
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
            sock.soTimeout = 60_000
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
                method == "GET" && (rawPath == "/" || rawPath == "/index.html") -> {
                    val html = buildWebChatHtml()
                    sendResponse(output, 200, "OK", "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8))
                }
                method == "GET" && (rawPath == "/v1/models" || rawPath == "/models") -> {
                    val channels = HubStore.loadChannels(context).filter { it.enabled && it.baseUrl.isNotBlank() }
                    val data = JSONArray()
                    val seen = mutableSetOf<String>()
                    channels.forEach { ch ->
                        val m = ch.defaultModel.ifBlank { "deepseek-chat" }
                        if (seen.add(m)) {
                            data.put(JSONObject().apply {
                                put("id", m)
                                put("object", "model")
                                put("owned_by", ch.name)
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
                method == "GET" && rawPath == "/api/status" -> {
                    val channels = HubStore.loadChannels(context)
                    val obj = JSONObject().apply {
                        put("ok", true)
                        put("channels", channels.size)
                        put("enabledChannels", channels.count { it.enabled })
                        put("ip", NetworkUtils.getLocalIpAddress())
                    }
                    sendResponse(output, 200, "OK", "application/json; charset=utf-8", obj.toString().toByteArray(StandardCharsets.UTF_8))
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

    private fun buildWebChatHtml(): String = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1.0">
<title>极客中枢 · 私人 AI 聊天</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { background: #0f172a; color: #e2e8f0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; height: 100vh; display: flex; flex-direction: column; }
  header { background: #1e293b; padding: 12px 16px; border-bottom: 1px solid #334155; display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
  header h1 { font-size: 16px; color: #38bdf8; }
  .controls { display: flex; gap: 8px; align-items: center; }
  select, button { background: #0f172a; color: #e2e8f0; border: 1px solid #475569; border-radius: 8px; padding: 6px 10px; font-size: 13px; cursor: pointer; }
  button.primary { background: #0284c7; border-color: #0284c7; color: #fff; font-weight: 600; }
  #chat { flex: 1; overflow-y: auto; padding: 16px; display: flex; flex-direction: column; gap: 12px; max-width: 900px; width: 100%; margin: 0 auto; }
  .msg { padding: 12px 14px; border-radius: 12px; line-height: 1.6; white-space: pre-wrap; word-break: break-word; max-width: 88%; font-size: 14px; }
  .user { align-self: flex-end; background: #0284c7; color: #fff; }
  .assistant { align-self: flex-start; background: #1e293b; border: 1px solid #334155; }
  .meta { font-size: 11px; color: #94a3b8; margin-top: 4px; }
  footer { background: #1e293b; border-top: 1px solid #334155; padding: 12px 16px; }
  .input-wrap { max-width: 900px; margin: 0 auto; display: flex; gap: 8px; }
  textarea { flex: 1; background: #0f172a; color: #e2e8f0; border: 1px solid #475569; border-radius: 10px; padding: 10px 12px; font-size: 14px; resize: none; height: 48px; }
</style>
</head>
<body>
<header>
  <h1>极客中枢 · 私人 AI 聚合中转站</h1>
  <div class="controls">
    <select id="modelSelect"></select>
    <button onclick="clearChat()">清空对话</button>
  </div>
</header>
<div id="chat"></div>
<footer>
  <div class="input-wrap">
    <textarea id="input" placeholder="直接问问题... (Enter 发送，Shift+Enter 换行)"></textarea>
    <button class="primary" id="sendBtn" onclick="send()">发送</button>
  </div>
</footer>
<script>
const chatEl = document.getElementById('chat');
const modelEl = document.getElementById('modelSelect');
const inputEl = document.getElementById('input');
const sendBtn = document.getElementById('sendBtn');
let history = JSON.parse(localStorage.getItem('pockethub_chat') || '[]');

async function loadModels() {
  try {
    const r = await fetch('/v1/models');
    const j = await r.json();
    modelEl.innerHTML = '';
    (j.data || []).forEach(m => {
      const opt = document.createElement('option');
      opt.value = m.id;
      opt.textContent = m.id + ' (' + (m.owned_by || 'auto') + ')';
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
    d.textContent = '已连上华为畅享 7 Plus 私人 AI 中转站！直接提问即可，后端自动轮询和故障切换。';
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
  localStorage.removeItem('pockethub_chat');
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
    const r = await fetch('/v1/chat/completions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ model: modelEl.value || 'deepseek-chat', messages: history.slice(-16), stream: false })
    });
    const j = await r.json();
    const reply = j.choices && j.choices[0] && j.choices[0].message ? j.choices[0].message.content : JSON.stringify(j);
    history.push({ role: 'assistant', content: reply });
    localStorage.setItem('pockethub_chat', JSON.stringify(history.slice(-30)));
  } catch (e) {
    history.push({ role: 'assistant', content: '请求失败：' + e.message });
  } finally {
    sendBtn.disabled = false;
    sendBtn.textContent = '发送';
    render();
  }
}

inputEl.addEventListener('keydown', e => {
  if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(); }
});
loadModels();
render();
</script>
</body>
</html>
""".trimIndent()

    companion object {
        fun normalizeEndpoint(baseUrl: String): String {
            val clean = baseUrl.trim().trimEnd('/')
            return when {
                clean.endsWith("/chat/completions") -> clean
                clean.endsWith("/v1") -> "$clean/chat/completions"
                else -> "$clean/v1/chat/completions"
            }
        }

        fun forwardChatCompletion(context: Context, rawRequestJson: String): Pair<Int, String> {
            val channels = HubStore.loadChannels(context).filter { it.enabled && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank() }
            if (channels.isEmpty()) {
                val msg = JSONObject().put("error", JSONObject().put("message", "尚未配置可用的 AI API 通道，请先在手机 App 里添加 DeepSeek 或中转站 Key")).toString()
                return 503 to msg
            }

            val reqObj = runCatching { JSONObject(rawRequestJson) }.getOrNull()
                ?: return 400 to JSONObject().put("error", JSONObject().put("message", "无效的 JSON 请求体")).toString()

            val requestedModel = reqObj.optString("model", "")
            var lastCode = 502
            var lastError = "所有通道均请求失败"

            for (ch in channels) {
                val t0 = System.currentTimeMillis()
                try {
                    val forwardObj = JSONObject(reqObj.toString())
                    forwardObj.put("stream", false)
                    val targetModel = if (requestedModel.isBlank() || requestedModel == "auto") ch.defaultModel else requestedModel
                    forwardObj.put("model", targetModel)

                    val endpoint = normalizeEndpoint(ch.baseUrl)
                    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15_000
                        readTimeout = 90_000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Authorization", "Bearer ${ch.apiKey}")
                        setRequestProperty("User-Agent", "PocketHub-Relay/1.0")
                    }
                    conn.outputStream.use { it.write(forwardObj.toString().toByteArray(StandardCharsets.UTF_8)) }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val respText = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
                    conn.disconnect()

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
                            model = requestedModel.ifBlank { ch.defaultModel },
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

        suspend fun directChat(context: Context, messages: List<ChatMessage>, model: String = "auto"): Result<String> =
            withContext(Dispatchers.IO) {
                val arr = JSONArray()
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

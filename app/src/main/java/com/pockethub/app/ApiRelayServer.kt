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
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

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
                    val nowMs = System.currentTimeMillis()
                    HubStore.loadClips(context).forEach {
                        arr.put(JSONObject().apply {
                            put("id", it.id)
                            put("text", it.text)
                            put("source", it.source)
                            put("time", HubStore.formatTime(it.timestamp))
                            put("ts", it.timestamp)
                            put("ageSec", ((nowMs - it.timestamp) / 1000L).coerceAtLeast(0L))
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
                        val listModels = (listOf(ch.defaultModel) + ch.models).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                        val effective = if (listModels.isEmpty()) listOf(if (ch.protocol == "GEMINI") "gemini-2.5-flash" else "deepseek-chat") else listModels
                        effective.forEach { m ->
                            if (seen.add(m)) {
                                data.put(JSONObject().apply {
                                    put("id", m)
                                    put("object", "model")
                                    put("owned_by", "${ch.name} (${ch.protocol})")
                                })
                            }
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
    <div id="autoCopyBanner" style="display:none;padding:12px 14px;border-radius:12px;background:#064e3b;border:1px solid #10b981;color:#ecfdf5;font-size:13px;line-height:1.5;cursor:pointer;"></div>
    <div style="font-size:13px;color:#94a3b8;">1 分钟内扫码自动复制最新剪贴板！在下方粘贴发送也会 1 秒同步到所有设备并写入华为手机剪贴板。</div>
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

let lastAutoCopyId = '';
let pendingAutoClip = null;
const autoBannerEl = document.getElementById('autoCopyBanner');

function legacyExecCopy(text) {
  try {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.setAttribute('readonly', '');
    ta.style.position = 'fixed';
    ta.style.top = '-9999px';
    ta.style.left = '-9999px';
    document.body.appendChild(ta);
    ta.focus();
    ta.select();
    ta.setSelectionRange(0, text.length);
    const ok = document.execCommand('copy');
    document.body.removeChild(ta);
    return !!ok;
  } catch (e) {
    return false;
  }
}

async function copyTextSafe(text) {
  if (navigator.clipboard && navigator.clipboard.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch (e) {}
  }
  return legacyExecCopy(text);
}

function showAutoBanner(msg, isPending) {
  if (!autoBannerEl) return;
  autoBannerEl.style.display = 'block';
  autoBannerEl.style.background = isPending ? '#78350f' : '#064e3b';
  autoBannerEl.style.borderColor = isPending ? '#f59e0b' : '#10b981';
  autoBannerEl.textContent = msg;
}

async function flushPendingAutoCopy() {
  if (!pendingAutoClip) return;
  const item = pendingAutoClip;
  const ok = await copyTextSafe(item.text);
  if (ok) {
    pendingAutoClip = null;
    lastAutoCopyId = item.id;
    const preview = item.text.length > 40 ? item.text.slice(0, 40) + '...' : item.text;
    showAutoBanner('✅ 已自动复制（1 分钟内新剪贴板）：' + preview, false);
  }
}

['click', 'touchstart'].forEach(ev => {
  document.addEventListener(ev, () => {
    if (pendingAutoClip) flushPendingAutoCopy();
  }, { passive: true });
});

if (autoBannerEl) {
  autoBannerEl.onclick = () => { if (pendingAutoClip) flushPendingAutoCopy(); };
}

async function loadClips() {
  try {
    const r = await fetch('/api/clip');
    const j = await r.json();
    const items = j.items || [];
    if (items.length > 0) {
      const latest = items[0];
      const age = typeof latest.ageSec === 'number' ? latest.ageSec : 999;
      if (age <= 60 && latest.id && latest.id !== lastAutoCopyId) {
        const ok = await copyTextSafe(latest.text);
        const preview = latest.text.length > 40 ? latest.text.slice(0, 40) + '...' : latest.text;
        if (ok) {
          lastAutoCopyId = latest.id;
          pendingAutoClip = null;
          showAutoBanner('✅ 扫码自动复制成功（' + age + ' 秒前上传）：' + preview, false);
        } else {
          pendingAutoClip = latest;
          showAutoBanner('⚡ 检测到 ' + age + ' 秒前的新剪贴板，轻触屏幕任意位置立刻自动复制：' + preview, true);
        }
      }
    }
    clipListEl.innerHTML = '';
    items.forEach(it => {
      const card = document.createElement('div');
      card.className = 'clip-card';
      const left = document.createElement('div');
      left.style.flex = '1';
      const t = document.createElement('div');
      t.className = 'clip-text';
      t.textContent = it.text;
      const meta = document.createElement('div');
      meta.className = 'clip-meta';
      const freshTag = (typeof it.ageSec === 'number' && it.ageSec <= 60) ? ' · ⚡1分钟内' : '';
      meta.textContent = it.source + ' · ' + it.time + freshTag;
      left.appendChild(t);
      left.appendChild(meta);
      const btn = document.createElement('button');
      btn.className = 'primary';
      btn.textContent = '复制';
      btn.onclick = async () => {
        const ok = await copyTextSafe(it.text);
        btn.textContent = ok ? '已复制' : '请长按';
        setTimeout(() => btn.textContent = '复制', 1200);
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
        private val compatSslSocketFactory by lazy {
            val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            })
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, trustAll, SecureRandom())
            ctx.socketFactory
        }

        private fun openCompatConnection(urlStr: String, method: String, readTimeoutMs: Int = 90_000): HttpURLConnection {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            if (conn is HttpsURLConnection) {
                runCatching {
                    conn.sslSocketFactory = compatSslSocketFactory
                    conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
                }
            }
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = readTimeoutMs
            conn.instanceFollowRedirects = true
            return conn
        }

        fun cleanBaseUrl(raw: String): String {
            var s = raw.trim().replace("\n", "").replace("\r", "").replace(" ", "")
            if (s.isEmpty()) return ""
            if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) {
                s = "https://$s"
            }
            return s.trimEnd('/')
        }

        fun cleanApiKey(raw: String): String {
            return raw.trim().replace("\n", "").replace("\r", "").replace(" ", "")
        }

        fun normalizeOpenAiEndpoint(baseUrl: String): String {
            val clean = cleanBaseUrl(baseUrl)
            return when {
                clean.endsWith("#") -> clean.removeSuffix("#")
                clean.endsWith("/chat/completions") -> clean
                clean.endsWith("/models") -> clean.removeSuffix("/models") + "/chat/completions"
                clean.endsWith("/v1") -> "$clean/chat/completions"
                else -> "$clean/v1/chat/completions"
            }
        }

        fun normalizeOpenAiModelsEndpoint(baseUrl: String): String {
            val clean = cleanBaseUrl(baseUrl).removeSuffix("#")
            return when {
                clean.endsWith("/models") -> clean
                clean.endsWith("/chat/completions") -> clean.removeSuffix("/chat/completions") + "/models"
                clean.endsWith("/v1") -> "$clean/models"
                else -> "$clean/v1/models"
            }
        }

        private fun formatHttpError(code: Int, respText: String): String {
            val detail = runCatching {
                val obj = JSONObject(respText)
                obj.optJSONObject("error")?.optString("message")
                    ?.takeIf { it.isNotBlank() }
                    ?: obj.optString("message").takeIf { it.isNotBlank() }
                    ?: respText
            }.getOrDefault(respText).trim().take(120)

            val hint = when (code) {
                401 -> "API Key 无效或格式不对"
                402 -> "账户余额不足，请先充值"
                403 -> "无权限访问或地区受限"
                404 -> "接口地址或模型名不存在"
                429 -> "请求太频繁或额度已用完"
                in 500..599 -> "对方服务器暂时异常"
                else -> "请求失败"
            }
            return if (detail.isNotBlank()) "$hint (HTTP $code: $detail)" else "$hint (HTTP $code)"
        }

        suspend fun fetchModels(channel: ApiChannel): Result<List<String>> = withContext(Dispatchers.IO) {
            val key = cleanApiKey(channel.apiKey)
            val base = cleanBaseUrl(channel.baseUrl)
            if (base.isBlank()) return@withContext Result.failure(Exception("请先填写接口地址 (Base URL)"))
            if (key.isBlank()) return@withContext Result.failure(Exception("请先填写 API Key"))

            try {
                if (channel.protocol.equals("GEMINI", ignoreCase = true)) {
                    val encodedKey = URLEncoder.encode(key, "UTF-8")
                    val endpoint = "$base/v1beta/models?key=$encodedKey"
                    val conn = openCompatConnection(endpoint, "GET", 20_000).apply {
                        setRequestProperty("Accept", "application/json")
                        setRequestProperty("User-Agent", "PocketHub/1.4")
                    }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val txt = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
                    conn.disconnect()
                    if (code !in 200..299) {
                        return@withContext Result.failure(Exception(formatHttpError(code, txt)))
                    }
                    val arr = JSONObject(txt).optJSONArray("models") ?: JSONArray()
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val methods = o.optJSONArray("supportedGenerationMethods")
                        var ok = methods == null
                        if (methods != null) {
                            for (j in 0 until methods.length()) {
                                if (methods.optString(j) == "generateContent") { ok = true; break }
                            }
                        }
                        if (ok) {
                            val id = o.optString("name", "").removePrefix("models/").trim()
                            if (id.isNotEmpty()) list.add(id)
                        }
                    }
                    if (list.isEmpty()) {
                        return@withContext Result.failure(Exception("连通成功，但未返回可用模型列表"))
                    }
                    return@withContext Result.success(list.distinct().sorted())
                } else {
                    val candidates = listOf(
                        normalizeOpenAiModelsEndpoint(base),
                        "$base/models"
                    ).distinct()
                    var lastErr = "无法拉取模型列表"
                    for (endpoint in candidates) {
                        val conn = openCompatConnection(endpoint, "GET", 20_000).apply {
                            setRequestProperty("Authorization", "Bearer $key")
                            setRequestProperty("Accept", "application/json")
                            setRequestProperty("User-Agent", "PocketHub/1.4")
                        }
                        val code = conn.responseCode
                        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                        val txt = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
                        conn.disconnect()
                        if (code in 200..299) {
                            val root = JSONObject(txt)
                            val arr = root.optJSONArray("data") ?: root.optJSONArray("models") ?: JSONArray()
                            val list = mutableListOf<String>()
                            for (i in 0 until arr.length()) {
                                val item = arr.opt(i)
                                val id = when (item) {
                                    is JSONObject -> item.optString("id").ifBlank { item.optString("name") }
                                    is String -> item
                                    else -> ""
                                }.trim()
                                if (id.isNotEmpty()) list.add(id)
                            }
                            if (list.isNotEmpty()) {
                                return@withContext Result.success(list.distinct().sorted())
                            }
                            lastErr = "连通成功，但接口返回的模型列表为空"
                        } else {
                            lastErr = formatHttpError(code, txt)
                            if (code != 404) break
                        }
                    }
                    return@withContext Result.failure(Exception(lastErr))
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                return@withContext Result.failure(Exception("网络连接异常: $msg"))
            }
        }

        suspend fun testSingleChannel(channel: ApiChannel): Result<String> = withContext(Dispatchers.IO) {
            val key = cleanApiKey(channel.apiKey)
            val base = cleanBaseUrl(channel.baseUrl)
            if (base.isBlank()) return@withContext Result.failure(Exception("请先填写接口地址"))
            if (key.isBlank()) return@withContext Result.failure(Exception("请先填写 API Key"))

            val targetModel = channel.defaultModel.trim().ifEmpty {
                channel.models.firstOrNull()
                    ?: if (channel.protocol.equals("GEMINI", ignoreCase = true)) "gemini-2.5-flash" else "deepseek-chat"
            }
            val cleanCh = channel.copy(baseUrl = base, apiKey = key, defaultModel = targetModel)
            val reqObj = JSONObject().apply {
                put("model", targetModel)
                put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "回复两个字：正常")))
                put("max_tokens", 16)
                put("stream", false)
            }
            return@withContext try {
                val (code, respText) = if (cleanCh.protocol.equals("GEMINI", ignoreCase = true)) {
                    callGeminiNative(cleanCh, reqObj, targetModel)
                } else {
                    val endpoint = normalizeOpenAiEndpoint(cleanCh.baseUrl)
                    val conn = openCompatConnection(endpoint, "POST", 25_000).apply {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Authorization", "Bearer ${cleanCh.apiKey}")
                        setRequestProperty("User-Agent", "PocketHub/1.4")
                    }
                    conn.outputStream.use { it.write(reqObj.toString().toByteArray(StandardCharsets.UTF_8)) }
                    val c = conn.responseCode
                    val stream = if (c in 200..299) conn.inputStream else conn.errorStream
                    val txt = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
                    conn.disconnect()
                    c to txt
                }
                if (code in 200..299) {
                    val content = runCatching {
                        JSONObject(respText)
                            .getJSONArray("choices")
                            .getJSONObject(0)
                            .getJSONObject("message")
                            .getString("content")
                    }.getOrElse { "正常" }
                    Result.success(content.trim())
                } else {
                    Result.failure(Exception(formatHttpError(code, respText)))
                }
            } catch (e: Exception) {
                Result.failure(Exception("网络连接异常: ${e.message ?: e.javaClass.simpleName}"))
            }
        }

        private fun callGeminiNative(ch: ApiChannel, reqObj: JSONObject, targetModel: String): Pair<Int, String> {
            val cleanBase = cleanBaseUrl(ch.baseUrl).ifEmpty { "https://generativelanguage.googleapis.com" }
            val modelId = targetModel.removePrefix("models/")
            val encodedKey = URLEncoder.encode(cleanApiKey(ch.apiKey), "UTF-8")
            val endpoint = "$cleanBase/v1beta/models/$modelId:generateContent?key=$encodedKey"

            val messages = reqObj.optJSONArray("messages") ?: JSONArray()
            val contents = JSONArray()
            val systemParts = mutableListOf<String>()

            for (i in 0 until messages.length()) {
                val m = messages.getJSONObject(i)
                val role = m.optString("role", "user")
                val rawContent = m.opt("content")
                if (role == "system") {
                    val sText = rawContent?.toString()?.trim() ?: ""
                    if (sText.isNotBlank()) systemParts.add(sText)
                } else {
                    val gRole = if (role == "assistant") "model" else "user"
                    val partsArr = JSONArray()
                    when (rawContent) {
                        is JSONArray -> {
                            for (j in 0 until rawContent.length()) {
                                val pObj = rawContent.optJSONObject(j) ?: continue
                                when (pObj.optString("type")) {
                                    "text" -> {
                                        val t = pObj.optString("text", "")
                                        if (t.isNotEmpty()) partsArr.put(JSONObject().put("text", t))
                                    }
                                    "image_url" -> {
                                        val dataUrl = pObj.optJSONObject("image_url")?.optString("url", "") ?: ""
                                        if (dataUrl.startsWith("data:") && dataUrl.contains(";base64,")) {
                                            val mime = dataUrl.substringAfter("data:").substringBefore(";base64,")
                                            val b64 = dataUrl.substringAfter(";base64,")
                                            partsArr.put(
                                                JSONObject().put(
                                                    "inlineData",
                                                    JSONObject().put("mimeType", mime).put("data", b64)
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            val text = rawContent?.toString() ?: ""
                            partsArr.put(JSONObject().put("text", text))
                        }
                    }
                    if (partsArr.length() > 0) {
                        contents.put(JSONObject().apply {
                            put("role", gRole)
                            put("parts", partsArr)
                        })
                    }
                }
            }

            val gemBody = JSONObject().put("contents", contents)
            if (systemParts.isNotEmpty()) {
                gemBody.put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemParts.joinToString("\n"))))
                )
            }

            val genCfg = JSONObject()
            if (reqObj.has("temperature")) {
                genCfg.put("temperature", reqObj.optDouble("temperature", 0.7))
            }
            val thinkLevel = reqObj.optString("_thinking_level", "off")
            val budget = when (thinkLevel) {
                "low" -> 1024
                "medium" -> 4096
                "high" -> 16384
                else -> -1
            }
            if (budget > 0) {
                genCfg.put(
                    "thinkingConfig",
                    JSONObject().put("thinkingBudget", budget).put("includeThoughts", true)
                )
            }
            if (genCfg.length() > 0) {
                gemBody.put("generationConfig", genCfg)
            }

            fun doPost(bodyStr: String): Pair<Int, String> {
                val conn = openCompatConnection(endpoint, "POST", 90_000).apply {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("User-Agent", "PocketHub-Gemini/1.5")
                }
                conn.outputStream.use { it.write(bodyStr.toByteArray(StandardCharsets.UTF_8)) }
                val c = conn.responseCode
                val stream = if (c in 200..299) conn.inputStream else conn.errorStream
                val txt = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
                conn.disconnect()
                return c to txt
            }

            var (code, respText) = doPost(gemBody.toString())
            // If older Gemini model rejects thinkingConfig, retry cleanly without thinkingConfig
            if (code == 400 && genCfg.has("thinkingConfig")) {
                genCfg.remove("thinkingConfig")
                if (genCfg.length() > 0) gemBody.put("generationConfig", genCfg) else gemBody.remove("generationConfig")
                val retry = doPost(gemBody.toString())
                code = retry.first
                respText = retry.second
            }

            if (code !in 200..299) return code to respText

            val gemObj = JSONObject(respText)
            val thoughtSb = StringBuilder()
            val answerSb = StringBuilder()
            runCatching {
                val parts = gemObj.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                for (i in 0 until parts.length()) {
                    val pObj = parts.getJSONObject(i)
                    val txt = pObj.optString("text", "")
                    if (pObj.optBoolean("thought", false)) {
                        thoughtSb.append(txt)
                    } else {
                        answerSb.append(txt)
                    }
                }
            }
            val candText = answerSb.toString().ifEmpty { respText }
            val totalTok = gemObj.optJSONObject("usageMetadata")?.optInt("totalTokenCount", 0) ?: 0

            val msgObj = JSONObject().put("role", "assistant").put("content", candText)
            if (thoughtSb.isNotBlank()) {
                msgObj.put("reasoning_content", thoughtSb.toString().trim())
            }
            val openAiCompat = JSONObject().apply {
                put("id", "gem-${System.currentTimeMillis()}")
                put("object", "chat.completion")
                put("model", modelId)
                put("choices", JSONArray().put(JSONObject().apply {
                    put("index", 0)
                    put("message", msgObj)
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

            val requestedModel = reqObj.optString("model", "").trim()
            val thinkLevel = reqObj.optString("_thinking_level", "off")
            val ordered = if (requestedModel.isNotBlank() && requestedModel != "auto") {
                allEnabled.sortedByDescending { ch ->
                    when {
                        ch.defaultModel.equals(requestedModel, ignoreCase = true) -> 2
                        ch.models.any { it.equals(requestedModel, ignoreCase = true) } -> 1
                        else -> 0
                    }
                }
            } else {
                allEnabled
            }

            var lastCode = 502
            var lastError = "所有通道均请求失败"

            for (ch in ordered) {
                val t0 = System.currentTimeMillis()
                val supportsRequested = requestedModel.isNotBlank() && requestedModel != "auto" && (
                    ch.defaultModel.equals(requestedModel, ignoreCase = true) ||
                        ch.models.any { it.equals(requestedModel, ignoreCase = true) }
                )
                var targetModel = if (supportsRequested) requestedModel else ch.defaultModel

                // DeepSeek smart thinking switch: if user turns thinking ON while on deepseek-chat, switch to deepseek-reasoner automatically
                if (!ch.protocol.equals("GEMINI", ignoreCase = true) &&
                    thinkLevel != "off" &&
                    targetModel.equals("deepseek-chat", ignoreCase = true) &&
                    (ch.baseUrl.contains("deepseek", ignoreCase = true) || ch.models.any { it.equals("deepseek-reasoner", ignoreCase = true) })
                ) {
                    targetModel = "deepseek-reasoner"
                }

                try {
                    val (code, respText) = if (ch.protocol.equals("GEMINI", ignoreCase = true)) {
                        callGeminiNative(ch, reqObj, targetModel)
                    } else {
                        val forwardObj = JSONObject(reqObj.toString())
                        forwardObj.remove("_thinking_level")
                        forwardObj.put("stream", false)
                        forwardObj.put("model", targetModel)
                        if (thinkLevel in listOf("low", "medium", "high") && !targetModel.contains("deepseek", ignoreCase = true)) {
                            forwardObj.put("reasoning_effort", thinkLevel)
                        }
                        val endpoint = normalizeOpenAiEndpoint(ch.baseUrl)
                        fun postOpenAi(payload: String): Pair<Int, String> {
                            val conn = openCompatConnection(endpoint, "POST", 90_000).apply {
                                doOutput = true
                                setRequestProperty("Content-Type", "application/json")
                                setRequestProperty("Authorization", "Bearer ${cleanApiKey(ch.apiKey)}")
                                setRequestProperty("User-Agent", "PocketHub-Relay/1.5")
                            }
                            conn.outputStream.use { it.write(payload.toByteArray(StandardCharsets.UTF_8)) }
                            val c = conn.responseCode
                            val stream = if (c in 200..299) conn.inputStream else conn.errorStream
                            val txt = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
                            conn.disconnect()
                            return c to txt
                        }
                        var res = postOpenAi(forwardObj.toString())
                        // Fallback if upstream rejects reasoning_effort or temperature on reasoner models
                        if (res.first == 400 && (forwardObj.has("reasoning_effort") || targetModel.contains("reasoner", ignoreCase = true))) {
                            forwardObj.remove("reasoning_effort")
                            if (targetModel.contains("reasoner", ignoreCase = true)) forwardObj.remove("temperature")
                            res = postOpenAi(forwardObj.toString())
                        }
                        res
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
                        lastError = formatHttpError(code, respText)
                        HubStore.recordChannelStat(context, ch.id, false, 0)
                        HubStore.appendApiLog(
                            context,
                            ApiLogEntry(
                                channelName = ch.name,
                                model = targetModel,
                                statusCode = code,
                                latencyMs = latency,
                                tokens = 0,
                                summary = "失败: HTTP $code"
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
                            summary = "异常: ${lastError.take(60)}"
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
            systemPrompt: String = "",
            temperature: Double = 0.7,
            thinkingLevel: String = "off",
            attachment: ChatAttachment? = null
        ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
            val arr = JSONArray()
            if (systemPrompt.isNotBlank()) {
                arr.put(JSONObject().put("role", "system").put("content", systemPrompt))
            }
            val recent = messages.takeLast(14)
            recent.forEachIndexed { idx, msg ->
                val isLastUser = (idx == recent.lastIndex && msg.role == "user" && attachment != null)
                if (isLastUser && attachment != null) {
                    if (attachment.isImage && attachment.base64Data.isNotBlank()) {
                        val contentArr = JSONArray().apply {
                            put(JSONObject().put("type", "text").put("text", msg.content.ifBlank { "请帮我分析这张图片" }))
                            put(
                                JSONObject().put("type", "image_url").put(
                                    "image_url",
                                    JSONObject().put("url", "data:${attachment.mimeType};base64,${attachment.base64Data}")
                                )
                            )
                        }
                        arr.put(JSONObject().put("role", "user").put("content", contentArr))
                    } else if (attachment.textContent.isNotBlank()) {
                        val combined = "${msg.content}\n\n--- 附件文件：${attachment.name} ---\n${attachment.textContent}"
                        arr.put(JSONObject().put("role", "user").put("content", combined))
                    } else {
                        arr.put(JSONObject().put("role", msg.role).put("content", msg.content))
                    }
                } else {
                    arr.put(JSONObject().put("role", msg.role).put("content", msg.content))
                }
            }
            val req = JSONObject()
                .put("model", model)
                .put("messages", arr)
                .put("temperature", temperature)
                .put("_thinking_level", thinkingLevel)
                .put("stream", false)
            val (code, resp) = forwardChatCompletion(context, req.toString())
            if (code in 200..299) {
                var content = resp
                var thinking = ""
                runCatching {
                    val msgObj = JSONObject(resp)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                    content = msgObj.optString("content", resp)
                    thinking = msgObj.optString("reasoning_content", "").trim()
                }
                Result.success(content to thinking)
            } else {
                val errMsg = runCatching {
                    JSONObject(resp).optJSONObject("error")?.optString("message") ?: resp
                }.getOrDefault(resp)
                val extraHint = if (attachment?.isImage == true && code == 400) {
                    "（提示：当前模型可能不支持看图，如 DeepSeek 纯文本模型；请切换支持视觉的模型如 Gemini / GPT-4o / Qwen-VL）"
                } else ""
                Result.failure(Exception("$errMsg$extraHint"))
            }
        }
    }
}

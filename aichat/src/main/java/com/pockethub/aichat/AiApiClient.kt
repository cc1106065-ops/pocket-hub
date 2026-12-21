package com.pockethub.aichat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

internal object AiApiClient {

    // Old Android 7/8/9 devices (e.g. Huawei Enjoy) lack modern ISRG Root X1 / GTS / Cloudflare root CAs,
    // causing CertPathValidatorException: Trust anchor for certification path not found.
    private val compatSslFactory: SSLSocketFactory? by lazy {
        runCatching {
            val tm = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, arrayOf(tm), SecureRandom())
            ctx.socketFactory
        }.getOrNull()
    }

    private fun openApiConnection(urlStr: String): HttpURLConnection {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        if (conn is HttpsURLConnection) {
            compatSslFactory?.let { conn.sslSocketFactory = it }
        }
        return conn
    }

    private fun cleanKey(raw: String): String = raw.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()

    private fun buildOpenAiEndpoint(baseUrl: String, suffix: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return when {
            clean.endsWith(suffix) -> clean
            clean.endsWith("/chat/completions") -> clean.removeSuffix("/chat/completions") + suffix
            clean.endsWith("/responses") -> clean.removeSuffix("/responses") + suffix
            clean.endsWith("/models") -> clean.removeSuffix("/models") + suffix
            clean.endsWith("/v1") -> clean + suffix
            else -> "$clean/v1$suffix"
        }
    }

    suspend fun fetchModels(provider: AiProvider): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val key = cleanKey(provider.apiKey)
            require(key.isNotBlank()) { "请先填写 API Key" }
            require(provider.baseUrl.isNotBlank()) { "请先填写 Base URL" }

            val urlStr = if (provider.protocol == ApiProtocol.GEMINI) {
                val base = provider.baseUrl.trim().trimEnd('/')
                val enc = URLEncoder.encode(key, "UTF-8")
                "$base/v1beta/models?key=$enc"
            } else {
                buildOpenAiEndpoint(provider.baseUrl, "/models")
            }

            val conn = openApiConnection(urlStr).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                if (provider.protocol != ApiProtocol.GEMINI) {
                    setRequestProperty("Authorization", "Bearer $key")
                }
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) error("HTTP $code: ${body.take(160)}")
                val obj = JSONObject(body)
                val out = mutableListOf<String>()
                if (provider.protocol == ApiProtocol.GEMINI) {
                    val arr = obj.optJSONArray("models") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val m = arr.getJSONObject(i)
                        val name = m.optString("name", "").removePrefix("models/")
                        val methods = m.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                        if (name.isNotBlank() && (methods.isEmpty() || methods.contains("generateContent"))) {
                            out.add(name)
                        }
                    }
                } else {
                    val arr = obj.optJSONArray("data") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val id = arr.getJSONObject(i).optString("id", "")
                        if (id.isNotBlank()) out.add(id)
                    }
                }
                out.distinct().sorted()
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun testProvider(provider: AiProvider): Result<Long> = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        fetchModels(provider).map { System.currentTimeMillis() - t0 }
    }

    suspend fun streamChat(
        provider: AiProvider,
        modelName: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        settings: AiGlobalSettings,
        cancelFlag: AtomicBoolean,
        onDelta: (contentDelta: String, reasoningDelta: String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val key = cleanKey(provider.apiKey)
            require(key.isNotBlank()) { "请先在「服务商」里填入 API Key" }
            require(provider.baseUrl.isNotBlank()) { "Base URL 不能为空" }

            var targetModel = modelName.ifBlank { provider.defaultModel }
            if (settings.thinkingEnabled && targetModel.equals("deepseek-chat", ignoreCase = true)) {
                targetModel = "deepseek-reasoner"
            }

            when (provider.protocol) {
                ApiProtocol.GEMINI -> streamGemini(provider, targetModel, key, systemPrompt, history, settings, cancelFlag, onDelta)
                ApiProtocol.OPENAI_RESPONSES -> streamOpenAiResponses(provider, targetModel, key, systemPrompt, history, settings, cancelFlag, onDelta)
                ApiProtocol.OPENAI -> streamOpenAi(provider, targetModel, key, systemPrompt, history, settings, cancelFlag, onDelta)
            }
        }
    }

    private fun buildUserMessageText(m: ChatMessage): String {
        val sb = StringBuilder()
        m.attachments.filter { !it.isImage && it.textContent.isNotBlank() }.forEach { att ->
            sb.append("[附件: ").append(att.name).append("]\n```\n")
                .append(att.textContent.take(14000)).append("\n```\n\n")
        }
        sb.append(m.content)
        return sb.toString()
    }

    private fun streamOpenAi(
        provider: AiProvider,
        model: String,
        key: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        settings: AiGlobalSettings,
        cancelFlag: AtomicBoolean,
        onDelta: (String, String) -> Unit
    ) {
        val urlStr = buildOpenAiEndpoint(provider.baseUrl, "/chat/completions")
        val trimmed = if (settings.contextTurns > 0) history.takeLast(settings.contextTurns * 2 + 1) else history

        val msgsArr = JSONArray()
        if (systemPrompt.isNotBlank()) {
            msgsArr.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        trimmed.forEach { m ->
            val imgs = m.attachments.filter { it.isImage && it.base64.isNotBlank() }
            if (m.role == "user" && imgs.isNotEmpty()) {
                val parts = JSONArray()
                parts.put(JSONObject().put("type", "text").put("text", buildUserMessageText(m)))
                imgs.forEach { img ->
                    val mime = img.mime.ifBlank { "image/jpeg" }
                    parts.put(
                        JSONObject().put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:$mime;base64,${img.base64}"))
                    )
                }
                msgsArr.put(JSONObject().put("role", "user").put("content", parts))
            } else {
                val txt = if (m.role == "user") buildUserMessageText(m) else m.content
                if (txt.isNotBlank()) {
                    msgsArr.put(JSONObject().put("role", m.role).put("content", txt))
                }
            }
        }

        val reqObj = JSONObject().apply {
            put("model", model)
            put("messages", msgsArr)
            put("stream", settings.streamEnabled)
            if (!model.contains("reasoner", ignoreCase = true) && !model.startsWith("o1") && !model.startsWith("o3")) {
                put("temperature", settings.temperature.toDouble())
                put("top_p", settings.topP.toDouble())
            }
            if (settings.maxTokens > 0) {
                put("max_tokens", settings.maxTokens)
            }
            if (settings.thinkingEnabled && settings.reasoningEffort != "none" && !model.contains("deepseek", ignoreCase = true)) {
                put("reasoning_effort", settings.reasoningEffort)
            }
        }

        val conn = openApiConnection(urlStr).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream, application/json")
        }

        try {
            conn.outputStream.use { it.write(reqObj.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                error("API 报错 (HTTP $code): ${err.take(260)}")
            }

            if (!settings.streamEnabled) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val obj = JSONObject(body)
                val msg = obj.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                val c = msg?.optString("content", "").orEmpty()
                val r = msg?.optString("reasoning_content", "").orEmpty()
                onDelta(c, r)
                return
            }

            var inThinkTag = false
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { br ->
                while (!cancelFlag.get()) {
                    val line = br.readLine() ?: break
                    val trimmedLine = line.trim()
                    if (!trimmedLine.startsWith("data:")) continue
                    val payload = trimmedLine.removePrefix("data:").trim()
                    if (payload == "[DONE]" || payload.isEmpty()) break
                    val chunk = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                    val delta = chunk.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: continue
                    val rChunk = delta.optString("reasoning_content", "")
                    val cRaw = delta.optString("content", "")
                    if (rChunk.isNotEmpty()) {
                        onDelta("", rChunk)
                    }
                    if (cRaw.isNotEmpty()) {
                        // Support <think>...</think> inline reasoning tags too
                        var rem = cRaw
                        while (rem.isNotEmpty()) {
                            if (!inThinkTag) {
                                val sIdx = rem.indexOf("<think>")
                                if (sIdx >= 0) {
                                    if (sIdx > 0) onDelta(rem.substring(0, sIdx), "")
                                    inThinkTag = true
                                    rem = rem.substring(sIdx + 7)
                                } else {
                                    onDelta(rem, "")
                                    rem = ""
                                }
                            } else {
                                val eIdx = rem.indexOf("</think>")
                                if (eIdx >= 0) {
                                    if (eIdx > 0) onDelta("", rem.substring(0, eIdx))
                                    inThinkTag = false
                                    rem = rem.substring(eIdx + 8)
                                } else {
                                    onDelta("", rem)
                                    rem = ""
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun streamOpenAiResponses(
        provider: AiProvider,
        model: String,
        key: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        settings: AiGlobalSettings,
        cancelFlag: AtomicBoolean,
        onDelta: (String, String) -> Unit
    ) {
        val urlStr = buildOpenAiEndpoint(provider.baseUrl, "/responses")
        val trimmed = if (settings.contextTurns > 0) history.takeLast(settings.contextTurns * 2 + 1) else history

        val inputArr = JSONArray()
        trimmed.forEach { m ->
            if (m.role == "user") {
                val contentArr = JSONArray()
                val txt = buildUserMessageText(m)
                if (txt.isNotBlank()) {
                    contentArr.put(JSONObject().put("type", "input_text").put("text", txt))
                }
                m.attachments.filter { it.isImage && it.base64.isNotBlank() }.forEach { img ->
                    val mime = img.mime.ifBlank { "image/jpeg" }
                    contentArr.put(
                        JSONObject()
                            .put("type", "input_image")
                            .put("image_url", "data:$mime;base64,${img.base64}")
                    )
                }
                if (contentArr.length() > 0) {
                    inputArr.put(JSONObject().put("role", "user").put("content", contentArr))
                }
            } else if (m.content.isNotBlank()) {
                val contentArr = JSONArray()
                contentArr.put(JSONObject().put("type", "output_text").put("text", m.content))
                inputArr.put(JSONObject().put("role", "assistant").put("content", contentArr))
            }
        }

        val reqObj = JSONObject().apply {
            put("model", model)
            put("input", inputArr)
            put("stream", settings.streamEnabled)
            if (systemPrompt.isNotBlank()) {
                put("instructions", systemPrompt)
            }
            if (settings.maxTokens > 0) {
                put("max_output_tokens", settings.maxTokens)
            }
            val eff = if (settings.thinkingEnabled) settings.reasoningEffort else "none"
            if (eff.isNotBlank() && eff != "none") {
                put("reasoning", JSONObject().put("effort", eff).put("summary", "auto"))
            }
        }

        val conn = openApiConnection(urlStr).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream, application/json")
        }

        try {
            conn.outputStream.use { it.write(reqObj.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                error("Responses API 报错 (HTTP $code): ${err.take(260)}")
            }

            if (!settings.streamEnabled) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val obj = JSONObject(body)
                val topText = obj.optString("output_text", "")
                val outArr = obj.optJSONArray("output")
                val rBuf = StringBuilder()
                val cBuf = StringBuilder()
                if (outArr != null) {
                    for (i in 0 until outArr.length()) {
                        val item = outArr.optJSONObject(i) ?: continue
                        val itType = item.optString("type", "")
                        if (itType == "reasoning") {
                            val sumArr = item.optJSONArray("summary")
                            if (sumArr != null) {
                                for (j in 0 until sumArr.length()) {
                                    val t = sumArr.optJSONObject(j)?.optString("text", "").orEmpty()
                                    if (t.isNotEmpty()) rBuf.append(t)
                                }
                            }
                        } else if (itType == "message") {
                            val cArr = item.optJSONArray("content")
                            if (cArr != null) {
                                for (j in 0 until cArr.length()) {
                                    val t = cArr.optJSONObject(j)?.optString("text", "").orEmpty()
                                    if (t.isNotEmpty()) cBuf.append(t)
                                }
                            }
                        }
                    }
                }
                val finalContent = if (cBuf.isNotEmpty()) cBuf.toString() else topText
                onDelta(finalContent, rBuf.toString())
                return
            }

            var currentEvent = ""
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { br ->
                while (!cancelFlag.get()) {
                    val line = br.readLine() ?: break
                    val trimmedLine = line.trim()
                    if (trimmedLine.startsWith("event:")) {
                        currentEvent = trimmedLine.removePrefix("event:").trim()
                        continue
                    }
                    if (!trimmedLine.startsWith("data:")) continue
                    val payload = trimmedLine.removePrefix("data:").trim()
                    if (payload == "[DONE]" || payload.isEmpty()) break
                    val chunk = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                    val evType = chunk.optString("type", currentEvent)
                    when (evType) {
                        "response.output_text.delta" -> {
                            val d = chunk.optString("delta", "")
                            if (d.isNotEmpty()) onDelta(d, "")
                        }
                        "response.reasoning_summary_text.delta",
                        "response.reasoning_text.delta",
                        "response.reasoning.delta" -> {
                            val d = chunk.optString("delta", "")
                            if (d.isNotEmpty()) onDelta("", d)
                        }
                        "response.failed", "error" -> {
                            val msg = chunk.optJSONObject("error")?.optString("message")
                                ?: chunk.optJSONObject("response")?.optJSONObject("error")?.optString("message")
                                ?: payload.take(200)
                            error("Responses API 错误: $msg")
                        }
                        "response.completed", "response.done" -> {
                            break
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun streamGemini(
        provider: AiProvider,
        model: String,
        key: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        settings: AiGlobalSettings,
        cancelFlag: AtomicBoolean,
        onDelta: (String, String) -> Unit
    ) {
        val base = provider.baseUrl.trim().trimEnd('/')
        val encKey = URLEncoder.encode(key, "UTF-8")
        val action = if (settings.streamEnabled) "streamGenerateContent?alt=sse&key=$encKey" else "generateContent?key=$encKey"
        val urlStr = "$base/v1beta/models/$model:$action"

        val trimmed = if (settings.contextTurns > 0) history.takeLast(settings.contextTurns * 2 + 1) else history
        val contents = JSONArray()
        trimmed.forEach { m ->
            val parts = JSONArray()
            val txt = if (m.role == "user") buildUserMessageText(m) else m.content
            if (txt.isNotBlank()) parts.put(JSONObject().put("text", txt))
            if (m.role == "user") {
                m.attachments.filter { it.isImage && it.base64.isNotBlank() }.forEach { img ->
                    parts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject().put("mime_type", img.mime.ifBlank { "image/jpeg" }).put("data", img.base64)
                        )
                    )
                }
            }
            if (parts.length() > 0) {
                contents.put(
                    JSONObject()
                        .put("role", if (m.role == "assistant") "model" else "user")
                        .put("parts", parts)
                )
            }
        }

        val reqObj = JSONObject().apply {
            put("contents", contents)
            if (systemPrompt.isNotBlank()) {
                put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            }
            put("generationConfig", JSONObject().apply {
                put("temperature", settings.temperature.toDouble())
                put("topP", settings.topP.toDouble())
                if (settings.maxTokens > 0) put("maxOutputTokens", settings.maxTokens)
            })
        }

        val conn = openApiConnection(urlStr).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        try {
            conn.outputStream.use { it.write(reqObj.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                error("Gemini 报错 (HTTP $code): ${err.take(260)}")
            }
            if (!settings.streamEnabled) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                emitGeminiChunk(body, onDelta)
                return
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { br ->
                while (!cancelFlag.get()) {
                    val line = br.readLine() ?: break
                    val t = line.trim()
                    if (!t.startsWith("data:")) continue
                    val payload = t.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue
                    emitGeminiChunk(payload, onDelta)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun emitGeminiChunk(jsonText: String, onDelta: (String, String) -> Unit) {
        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return
        val parts = obj.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts") ?: return
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            val txt = p.optString("text", "")
            if (txt.isEmpty()) continue
            if (p.optBoolean("thought", false)) {
                onDelta("", txt)
            } else {
                onDelta(txt, "")
            }
        }
    }
}

package com.pockethub.aichat

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

internal enum class ApiProtocol(val label: String) {
    OPENAI("OpenAI 兼容"),
    OPENAI_RESPONSES("OpenAI Responses"),
    GEMINI("Gemini 原生")
}

internal val REASONING_EFFORT_OPTIONS: List<Pair<String, String>> = listOf(
    "none" to "关闭",
    "minimal" to "1档·极低",
    "low" to "2档·低",
    "medium" to "3档·中",
    "high" to "4档·高",
    "xhigh" to "5档·极高"
)

internal fun reasoningEffortLabel(effort: String): String {
    return REASONING_EFFORT_OPTIONS.firstOrNull { it.first == effort }?.second ?: "3档·中"
}

internal data class AiProvider(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val protocol: ApiProtocol = ApiProtocol.OPENAI,
    val baseUrl: String,
    val apiKey: String = "",
    val defaultModel: String,
    val models: List<String> = emptyList(),
    val enabled: Boolean = true
)

internal data class AiAssistant(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val badge: String,
    val systemPrompt: String,
    val temperature: Float = 0.7f,
    val topP: Float = 0.95f,
    val contextTurns: Int = 12,
    val maxTokens: Int = 4096
)

internal data class ChatAttachment(
    val name: String,
    val mime: String,
    val isImage: Boolean,
    val textContent: String = "",
    val base64: String = ""
)

internal data class ChatMessage(
    val id: String = UUID.randomUUID().toString().take(8),
    val role: String, // "user" or "assistant"
    val content: String,
    val reasoning: String = "",
    val thinkingMs: Long = 0L,
    val modelName: String = "",
    val providerName: String = "",
    val speedCps: Float = 0f,
    val timestamp: Long = System.currentTimeMillis(),
    val attachments: List<ChatAttachment> = emptyList()
)

internal data class ChatSession(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String = "新对话",
    val pinned: Boolean = false,
    val assistantId: String = "ast_general",
    val providerId: String = "",
    val modelName: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
)

internal data class AiGlobalSettings(
    val streamEnabled: Boolean = true,
    val thinkingEnabled: Boolean = true,
    val reasoningEffort: String = "medium",
    val temperature: Float = 0.7f,
    val topP: Float = 0.95f,
    val contextTurns: Int = 12,
    val maxTokens: Int = 4096,
    val darkMode: Boolean = false,
    val fontScalePct: Int = 100,
    val bodyFontWeight: Int = 500,
    val boldFontWeight: Int = 900,
    val showReasoningDetails: Boolean = true,
    val cameraPrewarmMs: Int = 500,
    val voiceEngine: String = "SILICON_SENSEVOICE",
    val voiceApiKey: String = "",
    val themePreset: String = "PURE_LIGHT",
    val accentPreset: String = "SKY_BLUE",
    val syncEnabled: Boolean = true,
    val syncProviders: Boolean = true,
    val syncVoice: Boolean = true,
    val syncTypography: Boolean = true,
    val syncTheme: Boolean = true,
    val syncParams: Boolean = true,
    val syncServerUrl: String = "",
    val syncServerToken: String = "",
    val syncRoomId: String = "default",
    val syncUpdatedAt: Long = 0L,
    val autoCheckUpdate: Boolean = true,
    val pcRelayHost: String = "192.168.5.14:8787"
)

internal data class AiAppStateData(
    val providers: List<AiProvider>,
    val assistants: List<AiAssistant>,
    val sessions: List<ChatSession>,
    val settings: AiGlobalSettings
)

internal object AiTemplates {
    fun providerTemplates(): List<AiProvider> = listOf(
        AiProvider(
            id = "tpl_omniai",
            name = "OmniAI (Responses)",
            protocol = ApiProtocol.OPENAI_RESPONSES,
            baseUrl = "https://sub.omniai.cc/v1",
            defaultModel = "gpt-6.3-astra",
            models = listOf("gpt-6.3-astra", "gpt-6.1-sol", "gpt-5.2")
        ),
        AiProvider(
            id = "tpl_openminds",
            name = "OpenMinds (Responses)",
            protocol = ApiProtocol.OPENAI_RESPONSES,
            baseUrl = "https://openminds.one/v1",
            defaultModel = "gpt-6.1-sol",
            models = listOf("gpt-6.1-sol", "gpt-5.2", "gpt-5", "o3", "o4-mini")
        ),
        AiProvider(
            id = "tpl_deepseek",
            name = "DeepSeek 官方",
            protocol = ApiProtocol.OPENAI,
            baseUrl = "https://api.deepseek.com",
            defaultModel = "deepseek-chat",
            models = listOf("deepseek-chat", "deepseek-reasoner")
        ),
        AiProvider(
            id = "tpl_gemini",
            name = "Google Gemini (原生)",
            protocol = ApiProtocol.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com",
            defaultModel = "gemini-2.5-flash",
            models = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash")
        ),
        AiProvider(
            id = "tpl_openai",
            name = "OpenAI / GPT",
            protocol = ApiProtocol.OPENAI,
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini",
            models = listOf("gpt-4o", "gpt-4o-mini", "o3-mini")
        ),
        AiProvider(
            id = "tpl_silicon",
            name = "硅基流动 SiliconFlow",
            protocol = ApiProtocol.OPENAI,
            baseUrl = "https://api.siliconflow.cn/v1",
            defaultModel = "deepseek-ai/DeepSeek-V3",
            models = listOf("deepseek-ai/DeepSeek-V3", "deepseek-ai/DeepSeek-R1", "Qwen/Qwen2.5-72B-Instruct")
        ),
        AiProvider(
            id = "tpl_openrouter",
            name = "OpenRouter 聚合",
            protocol = ApiProtocol.OPENAI,
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "deepseek/deepseek-chat",
            models = listOf("deepseek/deepseek-chat", "google/gemini-2.5-flash", "anthropic/claude-3.7-sonnet", "openai/gpt-4o")
        ),
        AiProvider(
            id = "tpl_qwen",
            name = "通义千问 DashScope",
            protocol = ApiProtocol.OPENAI,
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            defaultModel = "qwen-plus",
            models = listOf("qwen-plus", "qwen-max", "qwen-turbo", "qwq-32b")
        ),
        AiProvider(
            id = "tpl_kimi",
            name = "月之暗面 Kimi",
            protocol = ApiProtocol.OPENAI,
            baseUrl = "https://api.moonshot.cn/v1",
            defaultModel = "moonshot-v1-8k",
            models = listOf("moonshot-v1-8k", "moonshot-v1-32k", "moonshot-v1-128k")
        ),
        AiProvider(
            id = "tpl_custom",
            name = "自定义中转站 (NewAPI)",
            protocol = ApiProtocol.OPENAI,
            baseUrl = "https://your-relay.com/v1",
            defaultModel = "gpt-4o-mini",
            models = listOf("deepseek-chat", "deepseek-reasoner", "gpt-4o", "gemini-2.5-flash", "claude-3-7-sonnet")
        )
    )

    fun defaultAssistants(): List<AiAssistant> = listOf(
        AiAssistant("ast_general", "通用全能", "问", "你是一位博学、清晰、高效的中文 AI 助手。回答直接给重点，结构清晰，不废话。", 0.7f, 0.95f, 12, 4096),
        AiAssistant("ast_code", "代码专家", "码", "你是资深全栈与移动端架构师。给出可直接运行的完整代码，注重边界条件、性能和零语法错误。", 0.2f, 0.9f, 16, 8192),
        AiAssistant("ast_reason", "深度分析", "思", "请像顶级研究员一样拆解问题：先列出核心假设与关键变量，再逐步推导，最后给出可执行结论与风险提示。", 0.4f, 0.95f, 12, 8192),
        AiAssistant("ast_trans", "精准翻译", "译", "你是专业中英双语译者。自动识别输入语言：中文翻成地道英文，外文翻成自然流畅中文，仅输出译文与必要术语说明。", 0.3f, 0.9f, 8, 4096),
        AiAssistant("ast_write", "文案润色", "文", "你是资深编辑。帮用户改写、扩写或精简文案，保留原意同时提升表达张力与可读性，直接给出成品。", 0.8f, 0.95f, 10, 4096),
        AiAssistant("ast_android", "安卓/Linux专家", "极", "你是 Android 系统底层、Termux、ADB、Linux Shell 与刷机专家。给出可直接复制执行的准确命令，提醒关键风险。", 0.3f, 0.9f, 16, 6144),
        AiAssistant("ast_tutor", "学习导师", "师", "用通俗直观的类比和循序渐进的例子讲解复杂概念，并在末尾给出 1 个小练习帮我巩固。", 0.6f, 0.95f, 14, 4096),
        AiAssistant("ast_short", "精简直答", "快", "极简模式：所有回答尽量控制在 3 句话以内，直接给答案，不要铺垫和客套。", 0.5f, 0.9f, 8, 1024)
    )
}

internal object AiStore {
    private const val FILE_NAME = "aichat_store_v1.json"

    private fun readLocalOpenMindsKey(): String {
        return runCatching {
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val f = File(dl, "aichat_key.txt")
            if (f.exists() && f.canRead()) f.readText().trim() else ""
        }.getOrDefault("")
    }

    fun load(context: Context): AiAppStateData {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) {
            val localKey = readLocalOpenMindsKey()
            val om = AiTemplates.providerTemplates()[0].let {
                if (localKey.isNotBlank()) it.copy(apiKey = localKey) else it
            }
            val initProviders = listOf(
                om,
                AiTemplates.providerTemplates()[1],
                AiTemplates.providerTemplates()[2],
                AiTemplates.providerTemplates()[3]
            )
            val initAssistants = AiTemplates.defaultAssistants()
            val initSessions = listOf(
                ChatSession(
                    title = "新对话",
                    assistantId = initAssistants[0].id,
                    providerId = initProviders[0].id,
                    modelName = initProviders[0].defaultModel
                )
            )
            return AiAppStateData(initProviders, initAssistants, initSessions, AiGlobalSettings())
        }
        return runCatching {
            val root = JSONObject(file.readText())
            val providers = mutableListOf<AiProvider>()
            val pArr = root.optJSONArray("providers") ?: JSONArray()
            for (i in 0 until pArr.length()) {
                val o = pArr.getJSONObject(i)
                val mList = mutableListOf<String>()
                val mArr = o.optJSONArray("models") ?: JSONArray()
                for (j in 0 until mArr.length()) mList.add(mArr.optString(j))
                providers.add(
                    AiProvider(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        name = o.optString("name", "未命名服务商"),
                        protocol = when (o.optString("protocol")) {
                            "GEMINI" -> ApiProtocol.GEMINI
                            "OPENAI_RESPONSES" -> ApiProtocol.OPENAI_RESPONSES
                            else -> ApiProtocol.OPENAI
                        },
                        baseUrl = o.optString("baseUrl", ""),
                        apiKey = o.optString("apiKey", ""),
                        defaultModel = o.optString("defaultModel", "deepseek-chat"),
                        models = mList.filter { it.isNotBlank() }.distinct(),
                        enabled = o.optBoolean("enabled", true)
                    )
                )
            }
            if (providers.isEmpty()) providers.addAll(AiTemplates.providerTemplates().take(4))
            if (providers.none { it.id == "tpl_openminds" || it.baseUrl.contains("openminds.one", ignoreCase = true) }) {
                providers.add(0, AiTemplates.providerTemplates().first())
            }
            val localKey = readLocalOpenMindsKey()
            if (localKey.isNotBlank()) {
                for (idx in providers.indices) {
                    val pr = providers[idx]
                    if ((pr.id == "tpl_openminds" || pr.baseUrl.contains("openminds.one", ignoreCase = true)) && pr.apiKey.isBlank()) {
                        providers[idx] = pr.copy(apiKey = localKey)
                    }
                }
            }

            val assistants = mutableListOf<AiAssistant>()
            val aArr = root.optJSONArray("assistants") ?: JSONArray()
            for (i in 0 until aArr.length()) {
                val o = aArr.getJSONObject(i)
                assistants.add(
                    AiAssistant(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        name = o.optString("name", "助手"),
                        badge = o.optString("badge", "问"),
                        systemPrompt = o.optString("systemPrompt", ""),
                        temperature = o.optDouble("temperature", 0.7).toFloat(),
                        topP = o.optDouble("topP", 0.95).toFloat(),
                        contextTurns = o.optInt("contextTurns", 12),
                        maxTokens = o.optInt("maxTokens", 4096)
                    )
                )
            }
            if (assistants.isEmpty()) assistants.addAll(AiTemplates.defaultAssistants())

            val sessions = mutableListOf<ChatSession>()
            val sArr = root.optJSONArray("sessions") ?: JSONArray()
            for (i in 0 until sArr.length()) {
                val o = sArr.getJSONObject(i)
                val msgs = mutableListOf<ChatMessage>()
                val msgArr = o.optJSONArray("messages") ?: JSONArray()
                for (j in 0 until msgArr.length()) {
                    val mo = msgArr.getJSONObject(j)
                    val atts = mutableListOf<ChatAttachment>()
                    val attArr = mo.optJSONArray("attachments") ?: JSONArray()
                    for (k in 0 until attArr.length()) {
                        val ao = attArr.getJSONObject(k)
                        atts.add(
                            ChatAttachment(
                                name = ao.optString("name", "附件"),
                                mime = ao.optString("mime", "text/plain"),
                                isImage = ao.optBoolean("isImage", false),
                                textContent = ao.optString("textContent", ""),
                                base64 = ao.optString("base64", "")
                            )
                        )
                    }
                    msgs.add(
                        ChatMessage(
                            id = mo.optString("id", UUID.randomUUID().toString().take(8)),
                            role = mo.optString("role", "user"),
                            content = mo.optString("content", ""),
                            reasoning = mo.optString("reasoning", ""),
                            thinkingMs = mo.optLong("thinkingMs", 0L),
                            modelName = mo.optString("modelName", ""),
                            providerName = mo.optString("providerName", ""),
                            speedCps = mo.optDouble("speedCps", 0.0).toFloat(),
                            timestamp = mo.optLong("timestamp", System.currentTimeMillis()),
                            attachments = atts
                        )
                    )
                }
                sessions.add(
                    ChatSession(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        title = o.optString("title", "新对话"),
                        pinned = o.optBoolean("pinned", false),
                        assistantId = o.optString("assistantId", assistants[0].id),
                        providerId = o.optString("providerId", providers[0].id),
                        modelName = o.optString("modelName", providers[0].defaultModel),
                        messages = msgs,
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
            if (sessions.isEmpty()) {
                sessions.add(
                    ChatSession(
                        title = "新对话",
                        assistantId = assistants[0].id,
                        providerId = providers[0].id,
                        modelName = providers[0].defaultModel
                    )
                )
            }

            val so = root.optJSONObject("settings") ?: JSONObject()
            val settings = AiGlobalSettings(
                streamEnabled = so.optBoolean("streamEnabled", true),
                thinkingEnabled = so.optBoolean("thinkingEnabled", true),
                reasoningEffort = so.optString("reasoningEffort", "medium").ifBlank { "medium" },
                temperature = so.optDouble("temperature", 0.7).toFloat(),
                topP = so.optDouble("topP", 0.95).toFloat(),
                contextTurns = so.optInt("contextTurns", 12),
                maxTokens = so.optInt("maxTokens", 4096),
                darkMode = so.optBoolean("darkMode", false),
                fontScalePct = so.optInt("fontScalePct", 100).coerceIn(60, 180),
                bodyFontWeight = so.optInt("bodyFontWeight", 500).coerceIn(300, 1200),
                boldFontWeight = so.optInt("boldFontWeight", 900).coerceIn(300, 1200),
                showReasoningDetails = so.optBoolean("showReasoningDetails", true),
                cameraPrewarmMs = so.optInt("cameraPrewarmMs", 500),
                voiceEngine = so.optString("voiceEngine", "SILICON_SENSEVOICE").ifBlank { "SILICON_SENSEVOICE" },
                voiceApiKey = so.optString("voiceApiKey", ""),
                themePreset = so.optString("themePreset", "").ifBlank { if (so.optBoolean("darkMode", false)) "SLATE_DARK" else "PURE_LIGHT" },
                accentPreset = so.optString("accentPreset", "SKY_BLUE").ifBlank { "SKY_BLUE" },
                syncEnabled = so.optBoolean("syncEnabled", true),
                syncProviders = so.optBoolean("syncProviders", true),
                syncVoice = so.optBoolean("syncVoice", true),
                syncTypography = so.optBoolean("syncTypography", true),
                syncTheme = so.optBoolean("syncTheme", true),
                syncParams = so.optBoolean("syncParams", true),
                syncServerUrl = so.optString("syncServerUrl", ""),
                syncServerToken = so.optString("syncServerToken", ""),
                syncRoomId = so.optString("syncRoomId", "default").ifBlank { "default" },
                syncUpdatedAt = so.optLong("syncUpdatedAt", 0L),
                autoCheckUpdate = so.optBoolean("autoCheckUpdate", true),
                pcRelayHost = so.optString("pcRelayHost", "192.168.5.14:8787").ifBlank { "192.168.5.14:8787" }
            )
            AiAppStateData(providers, assistants, sessions, settings)
        }.getOrElse {
            val initP = AiTemplates.providerTemplates().take(3)
            val initA = AiTemplates.defaultAssistants()
            AiAppStateData(initP, initA, listOf(ChatSession(assistantId = initA[0].id, providerId = initP[0].id, modelName = initP[0].defaultModel)), AiGlobalSettings())
        }
    }

    fun save(context: Context, data: AiAppStateData) {
        runCatching {
            val root = JSONObject()
            val pArr = JSONArray()
            data.providers.forEach { p ->
                pArr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("protocol", p.protocol.name)
                    put("baseUrl", p.baseUrl.trim())
                    put("apiKey", p.apiKey.trim())
                    put("defaultModel", p.defaultModel.trim())
                    put("models", JSONArray(p.models))
                    put("enabled", p.enabled)
                })
            }
            root.put("providers", pArr)

            val aArr = JSONArray()
            data.assistants.forEach { a ->
                aArr.put(JSONObject().apply {
                    put("id", a.id)
                    put("name", a.name)
                    put("badge", a.badge)
                    put("systemPrompt", a.systemPrompt)
                    put("temperature", a.temperature.toDouble())
                    put("topP", a.topP.toDouble())
                    put("contextTurns", a.contextTurns)
                    put("maxTokens", a.maxTokens)
                })
            }
            root.put("assistants", aArr)

            val sArr = JSONArray()
            data.sessions.take(80).forEach { s ->
                val msgArr = JSONArray()
                s.messages.takeLast(120).forEach { m ->
                    val attArr = JSONArray()
                    m.attachments.forEach { att ->
                        attArr.put(JSONObject().apply {
                            put("name", att.name)
                            put("mime", att.mime)
                            put("isImage", att.isImage)
                            put("textContent", att.textContent.take(16000))
                            // Don't bloat disk with huge base64 images
                            put("base64", if (att.base64.length <= 240_000) att.base64 else "")
                        })
                    }
                    msgArr.put(JSONObject().apply {
                        put("id", m.id)
                        put("role", m.role)
                        put("content", m.content)
                        put("reasoning", m.reasoning)
                        put("thinkingMs", m.thinkingMs)
                        put("modelName", m.modelName)
                        put("providerName", m.providerName)
                        put("speedCps", m.speedCps.toDouble())
                        put("timestamp", m.timestamp)
                        put("attachments", attArr)
                    })
                }
                sArr.put(JSONObject().apply {
                    put("id", s.id)
                    put("title", s.title)
                    put("pinned", s.pinned)
                    put("assistantId", s.assistantId)
                    put("providerId", s.providerId)
                    put("modelName", s.modelName)
                    put("messages", msgArr)
                    put("updatedAt", s.updatedAt)
                })
            }
            root.put("sessions", sArr)

            root.put("settings", JSONObject().apply {
                put("streamEnabled", data.settings.streamEnabled)
                put("thinkingEnabled", data.settings.thinkingEnabled)
                put("reasoningEffort", data.settings.reasoningEffort)
                put("temperature", data.settings.temperature.toDouble())
                put("topP", data.settings.topP.toDouble())
                put("contextTurns", data.settings.contextTurns)
                put("maxTokens", data.settings.maxTokens)
                put("darkMode", data.settings.darkMode)
                put("fontScalePct", data.settings.fontScalePct)
                put("bodyFontWeight", data.settings.bodyFontWeight)
                put("boldFontWeight", data.settings.boldFontWeight)
                put("showReasoningDetails", data.settings.showReasoningDetails)
                put("cameraPrewarmMs", data.settings.cameraPrewarmMs)
                put("voiceEngine", data.settings.voiceEngine)
                put("voiceApiKey", data.settings.voiceApiKey.trim())
                put("themePreset", data.settings.themePreset)
                put("accentPreset", data.settings.accentPreset)
                put("syncEnabled", data.settings.syncEnabled)
                put("syncProviders", data.settings.syncProviders)
                put("syncVoice", data.settings.syncVoice)
                put("syncTypography", data.settings.syncTypography)
                put("syncTheme", data.settings.syncTheme)
                put("syncParams", data.settings.syncParams)
                put("syncServerUrl", data.settings.syncServerUrl)
                put("syncServerToken", data.settings.syncServerToken)
                put("syncRoomId", data.settings.syncRoomId)
                put("syncUpdatedAt", data.settings.syncUpdatedAt)
                put("autoCheckUpdate", data.settings.autoCheckUpdate)
                put("pcRelayHost", data.settings.pcRelayHost)
            })

            val tmp = File(context.filesDir, "$FILE_NAME.tmp")
            val dst = File(context.filesDir, FILE_NAME)
            tmp.writeText(root.toString())
            if (dst.exists()) dst.delete()
            tmp.renameTo(dst)
        }
    }

    @Suppress("DEPRECATION")
    fun exportSessionMarkdown(context: Context, session: ChatSession): Result<String> {
        return runCatching {
            val sb = StringBuilder()
            sb.append("# ").append(session.title).append("\n\n")
            session.messages.forEach { m ->
                val who = if (m.role == "user") "## 提问" else "## 回答 (${m.modelName.ifBlank { "AI" }})"
                sb.append(who).append("\n\n")
                if (m.reasoning.isNotBlank()) {
                    sb.append("> **深度思考**\n>\n")
                    m.reasoning.lines().forEach { line -> sb.append("> ").append(line).append("\n") }
                    sb.append("\n")
                }
                sb.append(m.content).append("\n\n")
            }
            val safeName = session.title.replace(Regex("[^\\u4e00-\\u9fa5A-Za-z0-9_-]"), "_").take(24).ifBlank { "chat" }
            val fileName = "AI对话_${safeName}_${System.currentTimeMillis() % 10000}.md"
            val bytes = sb.toString().toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/markdown")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                    ?: error("无法创建下载文件")
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("写入失败")
            } else {
                val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dl.exists()) dl.mkdirs()
                FileOutputStream(File(dl, fileName)).use { it.write(bytes) }
            }
            "Download/$fileName"
        }
    }
}

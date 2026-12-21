package com.pockethub.aichat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.provider.OpenableColumns
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = if (aiIsDarkTheme) {
                    darkColorScheme(
                        primary = AccentBlue,
                        secondary = AccentCyan,
                        background = BgDark,
                        surface = SurfaceDark,
                        onBackground = TextPrimary,
                        onSurface = TextPrimary
                    )
                } else {
                    lightColorScheme(
                        primary = AccentBlue,
                        secondary = AccentCyan,
                        background = BgDark,
                        surface = SurfaceDark,
                        onBackground = TextPrimary,
                        onSurface = TextPrimary
                    )
                }
            ) {
                AiChatRootScreen()
            }
        }
    }
}

@Composable
internal fun AiChatRootScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var appData by remember { mutableStateOf(AiStore.load(ctx)) }
    SideEffect {
        aiIsDarkTheme = appData.settings.darkMode
    }
    var activeSessionId by remember {
        mutableStateOf(appData.sessions.firstOrNull()?.id.orEmpty())
    }

    var compareEnabled by remember { mutableStateOf(false) }
    var compareTargets by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    var inputText by remember { mutableStateOf("") }
    var pendingAttachments by remember { mutableStateOf<List<ChatAttachment>>(emptyList()) }
    var drawerSearch by remember { mutableStateOf("") }

    var showProvidersDialog by remember { mutableStateOf(false) }
    var showModelDialog by remember { mutableStateOf(false) }
    var showAssistantDialog by remember { mutableStateOf(false) }
    var showParamsDialog by remember { mutableStateOf(false) }

    val multiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        val grantedCount = res.values.count { it }
        Toast.makeText(ctx, "已授权 $grantedCount/${res.size} 项权限", Toast.LENGTH_SHORT).show()
    }

    fun requestAllAppPermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        multiPermLauncher.launch(perms.toTypedArray())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            runCatching {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${ctx.packageName}")
                }
                ctx.startActivity(intent)
            }
        }
    }
    var renameSessionTarget by remember { mutableStateOf<ChatSession?>(null) }

    var isGenerating by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var cancelFlag by remember { mutableStateOf(AtomicBoolean(false)) }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val listState = rememberLazyListState()

    fun persist(updated: AiAppStateData) {
        appData = updated
        AiStore.save(ctx, updated)
    }

    val currentSession = appData.sessions.firstOrNull { it.id == activeSessionId }
        ?: appData.sessions.firstOrNull()
        ?: ChatSession(
            id = "s_" + UUID.randomUUID().toString().take(8),
            title = "新对话",
            assistantId = appData.assistants.firstOrNull()?.id ?: "ast_general",
            providerId = appData.providers.firstOrNull()?.id ?: "p_deepseek",
            modelName = appData.providers.firstOrNull()?.defaultModel ?: "deepseek-chat"
        )

    val activeProvider = appData.providers.firstOrNull { it.id == currentSession.providerId }
        ?: appData.providers.firstOrNull { it.enabled }
        ?: appData.providers.first()

    val activeModel = currentSession.modelName.ifBlank { activeProvider.defaultModel }
    val activeAssistant = appData.assistants.firstOrNull { it.id == currentSession.assistantId }
        ?: appData.assistants.first()

    fun updateSession(sessionId: String, transform: (ChatSession) -> ChatSession) {
        val nextSessions = appData.sessions.map { if (it.id == sessionId) transform(it) else it }
        persist(appData.copy(sessions = nextSessions))
    }

    fun createNewSession(assistantId: String = activeAssistant.id) {
        val s = ChatSession(
            id = "s_" + UUID.randomUUID().toString().take(8),
            title = "新对话",
            assistantId = assistantId,
            providerId = activeProvider.id,
            modelName = activeModel,
            updatedAt = System.currentTimeMillis()
        )
        persist(appData.copy(sessions = listOf(s) + appData.sessions))
        activeSessionId = s.id
    }

    fun stopGeneration() {
        cancelFlag.set(true)
        activeJob?.cancel()
        activeJob = null
        isGenerating = false
    }

    fun runGeneration(sessionId: String, historyForApi: List<ChatMessage>) {
        stopGeneration()
        val flag = AtomicBoolean(false)
        cancelFlag = flag
        isGenerating = true

        val targets: List<Pair<AiProvider, String>> = if (compareEnabled && compareTargets.size >= 2) {
            compareTargets.mapNotNull { (pid, m) ->
                val p = appData.providers.firstOrNull { it.id == pid }
                if (p != null) p to m else null
            }.ifEmpty { listOf(activeProvider to activeModel) }
        } else {
            listOf(activeProvider to activeModel)
        }

        val sessionObj = appData.sessions.firstOrNull { it.id == sessionId } ?: currentSession
        val assistantObj = appData.assistants.firstOrNull { it.id == sessionObj.assistantId } ?: activeAssistant
        val settingsSnapshot = appData.settings

        val placeholderIds = targets.map { (prov, mdl) ->
            val msgId = "m_" + UUID.randomUUID().toString().take(8)
            val displayModel = if (settingsSnapshot.thinkingEnabled && mdl.equals("deepseek-chat", ignoreCase = true)) {
                "deepseek-reasoner"
            } else {
                mdl
            }
            val placeholder = ChatMessage(
                id = msgId,
                role = "assistant",
                content = "",
                reasoning = "",
                modelName = displayModel,
                providerName = prov.name
            )
            updateSession(sessionId) { s ->
                s.copy(messages = s.messages + placeholder, updatedAt = System.currentTimeMillis())
            }
            Triple(msgId, prov, mdl)
        }

        activeJob = scope.launch {
            try {
                placeholderIds.map { (msgId, prov, mdl) ->
                    async {
                        val contentBuf = StringBuilder()
                        val reasonBuf = StringBuilder()
                        val startNs = System.nanoTime()
                        var reasonStartNs = 0L
                        var reasonMs = 0L
                        var lastUiFlush = 0L

                        fun flushMessage(force: Boolean = false) {
                            val now = System.currentTimeMillis()
                            if (!force && now - lastUiFlush < 55L) return
                            lastUiFlush = now
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                            val totalChars = contentBuf.length + reasonBuf.length
                            val speed = (totalChars / elapsedSec).toFloat()
                            val curContent = contentBuf.toString()
                            val curReason = reasonBuf.toString()
                            val curReasonMs = reasonMs
                            updateSession(sessionId) { s ->
                                s.copy(
                                    messages = s.messages.map { m ->
                                        if (m.id == msgId) m.copy(
                                            content = curContent,
                                            reasoning = curReason,
                                            thinkingMs = curReasonMs,
                                            speedCps = speed
                                        ) else m
                                    },
                                    updatedAt = System.currentTimeMillis()
                                )
                            }
                        }

                        val res = AiApiClient.streamChat(
                            provider = prov,
                            modelName = mdl,
                            systemPrompt = assistantObj.systemPrompt,
                            history = historyForApi,
                            settings = settingsSnapshot,
                            cancelFlag = flag
                        ) { contentDelta, reasoningDelta ->
                            if (reasoningDelta.isNotEmpty()) {
                                if (reasonStartNs == 0L) reasonStartNs = System.nanoTime()
                                reasonBuf.append(reasoningDelta)
                                reasonMs = (System.nanoTime() - reasonStartNs) / 1_000_000L
                            }
                            if (contentDelta.isNotEmpty()) {
                                contentBuf.append(contentDelta)
                            }
                            scope.launch(Dispatchers.Main) { flushMessage(false) }
                        }

                        withContext(Dispatchers.Main) {
                            res.onFailure { err ->
                                if (contentBuf.isEmpty()) {
                                    contentBuf.append("⚠️ 请求失败：${err.message ?: "未知错误"}")
                                } else {
                                    contentBuf.append("\n\n⚠️ [中断: ${err.message}]")
                                }
                            }
                            if (contentBuf.isEmpty() && reasonBuf.isEmpty()) {
                                contentBuf.append(if (flag.get()) "（已停止生成）" else "（模型返回空内容）")
                            }
                            flushMessage(true)
                        }
                    }
                }.awaitAll()
            } finally {
                isGenerating = false
                activeJob = null
            }
        }
    }

    fun sendUserMessage(overrideText: String? = null) {
        val text = (overrideText ?: inputText).trim()
        val atts = pendingAttachments
        if (text.isBlank() && atts.isEmpty()) return
        if (isGenerating) {
            Toast.makeText(ctx, "正在生成中，可先点击停止", Toast.LENGTH_SHORT).show()
            return
        }

        val userMsg = ChatMessage(
            id = "u_" + UUID.randomUUID().toString().take(8),
            role = "user",
            content = text.ifBlank { "请分析我上传的附件内容。" },
            attachments = atts
        )

        val sid = currentSession.id
        val newTitle = if (currentSession.messages.isEmpty() && currentSession.title == "新对话") {
            userMsg.content.replace("\n", " ").take(20)
        } else {
            currentSession.title
        }

        val updatedMessages = currentSession.messages + userMsg
        updateSession(sid) { s ->
            s.copy(
                title = newTitle,
                messages = updatedMessages,
                updatedAt = System.currentTimeMillis()
            )
        }
        if (overrideText == null) {
            inputText = ""
            pendingAttachments = emptyList()
        }
        runGeneration(sid, updatedMessages)
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val att = loadImageAttachment(ctx, uri)
                withContext(Dispatchers.Main) {
                    if (att != null) {
                        pendingAttachments = pendingAttachments + att
                    } else {
                        Toast.makeText(ctx, "读取图片失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val att = loadTextAttachment(ctx, uri)
                withContext(Dispatchers.Main) {
                    if (att != null) {
                        pendingAttachments = pendingAttachments + att
                    } else {
                        Toast.makeText(ctx, "仅支持文本/代码类文件（如 txt/md/json/py/kt/log）", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(currentSession.messages.size) {
        if (currentSession.messages.isNotEmpty()) {
            listState.animateScrollToItem(currentSession.messages.lastIndex)
        }
    }

    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, appData.settings.fontScalePct) {
        Density(
            density = baseDensity.density,
            fontScale = baseDensity.fontScale * (appData.settings.fontScalePct.coerceIn(50, 150) / 100f)
        )
    }

    CompositionLocalProvider(LocalDensity provides scaledDensity) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = SurfaceDark,
                modifier = Modifier.width(296.dp)
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AccentBlue),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("问", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("AI软件", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("v1.0 · 多模型工作台", color = TextSecondary, fontSize = 10.sp)
                            }
                        }
                        SmallChipButton("＋ 新对话", AccentBlue) {
                            createNewSession()
                            scope.launch { drawerState.close() }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = drawerSearch,
                        onValueChange = { drawerSearch = it },
                        placeholder = { Text("搜索历史对话...", fontSize = 12.sp, color = TextSecondary) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = darkFieldColors()
                    )
                    Spacer(Modifier.height(8.dp))

                    val sortedSessions = remember(appData.sessions, drawerSearch) {
                        appData.sessions
                            .filter { s ->
                                drawerSearch.isBlank() ||
                                    s.title.contains(drawerSearch, ignoreCase = true) ||
                                    s.messages.any { it.content.contains(drawerSearch, ignoreCase = true) }
                            }
                            .sortedWith(compareByDescending<ChatSession> { it.pinned }.thenByDescending { it.updatedAt })
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(sortedSessions, key = { it.id }) { s ->
                            val selected = s.id == currentSession.id
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) ActiveCardBg else CardDark)
                                    .border(1.dp, if (selected) AccentCyan else BorderDark, RoundedCornerShape(10.dp))
                                    .clickable {
                                        activeSessionId = s.id
                                        scope.launch { drawerState.close() }
                                    }
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        (if (s.pinned) "📌 " else "") + s.title,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("${s.messages.size}条", color = TextSecondary, fontSize = 10.sp)
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        if (s.pinned) "取消置顶" else "置顶",
                                        color = AccentCyan,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable {
                                            updateSession(s.id) { it.copy(pinned = !it.pinned) }
                                        }
                                    )
                                    Text(
                                        "改名",
                                        color = TextSecondary,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable { renameSessionTarget = s }
                                    )
                                    Text(
                                        "导出MD",
                                        color = AccentTeal,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable {
                                            val r = AiStore.exportSessionMarkdown(ctx, s)
                                            r.onSuccess { path ->
                                                Toast.makeText(ctx, "已导出：$path", Toast.LENGTH_LONG).show()
                                            }.onFailure { err ->
                                                Toast.makeText(ctx, "导出失败：${err.message}", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                    Text(
                                        "删除",
                                        color = AccentRose,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable {
                                            val remain = appData.sessions.filterNot { it.id == s.id }
                                            if (remain.isEmpty()) {
                                                val fresh = ChatSession(
                                                    id = "s_" + UUID.randomUUID().toString().take(8),
                                                    title = "新对话",
                                                    assistantId = activeAssistant.id,
                                                    providerId = activeProvider.id,
                                                    modelName = activeModel
                                                )
                                                persist(appData.copy(sessions = listOf(fresh)))
                                                activeSessionId = fresh.id
                                            } else {
                                                persist(appData.copy(sessions = remain))
                                                if (activeSessionId == s.id) {
                                                    activeSessionId = remain.first().id
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = BorderDark)
                    Spacer(Modifier.height(8.dp))
                    val curEff = if (appData.settings.thinkingEnabled) appData.settings.reasoningEffort else "none"
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SmallChipButton(
                                if (curEff == "none") "🧠 思考:关" else "🧠 ${reasoningEffortLabel(curEff)}",
                                if (curEff != "none") Color(0xFF7C3AED) else Color(0xFF1E293B)
                            ) {
                                val keys = REASONING_EFFORT_OPTIONS.map { it.first }
                                val idx = keys.indexOf(curEff)
                                val nextKey = keys[(idx + 1) % keys.size]
                                persist(
                                    appData.copy(
                                        settings = appData.settings.copy(
                                            thinkingEnabled = nextKey != "none",
                                            reasoningEffort = nextKey
                                        )
                                    )
                                )
                            }
                            SmallChipButton(
                                if (compareEnabled && compareTargets.size >= 2) "⚖ 多答(${compareTargets.size})" else "⚖ 一问多答",
                                if (compareEnabled && compareTargets.size >= 2) AccentTeal else Color(0xFF1E293B)
                            ) {
                                scope.launch { drawerState.close() }
                                showModelDialog = true
                            }
                            SmallChipButton("🤖 助手", Color(0xFF1E293B)) {
                                scope.launch { drawerState.close() }
                                showAssistantDialog = true
                            }
                            SmallChipButton("🖼 图片", Color(0xFF1E293B)) {
                                scope.launch { drawerState.close() }
                                imagePicker.launch("image/*")
                            }
                            SmallChipButton("📎 文件", Color(0xFF1E293B)) {
                                scope.launch { drawerState.close() }
                                filePicker.launch("*/*")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SmallChipButton("＋ 新对话", AccentBlue) {
                                scope.launch { drawerState.close() }
                                createNewSession()
                            }
                            SmallChipButton("🔑 服务商", if (activeProvider.apiKey.isBlank()) AccentAmber else Color(0xFF1E3A5F)) {
                                scope.launch { drawerState.close() }
                                showProvidersDialog = true
                            }
                            SmallChipButton(if (appData.settings.darkMode) "☀ 白天" else "🌙 夜间", ChipIdleBg) {
                                val nextDark = !appData.settings.darkMode
                                aiIsDarkTheme = nextDark
                                persist(appData.copy(settings = appData.settings.copy(darkMode = nextDark)))
                            }
                            SmallChipButton("⚙ 设置", Color(0xFF1E293B)) {
                                scope.launch { drawerState.close() }
                                showParamsDialog = true
                            }
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            containerColor = BgDark,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceDark)
                        .border(0.5.dp, BorderDark)
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CardDark)
                            .clickable { scope.launch { drawerState.open() } },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("☰", color = TextPrimary, fontSize = 16.sp)
                    }

                    Spacer(Modifier.width(8.dp))

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CardDark)
                            .border(1.dp, if (compareEnabled) AccentTeal else BorderDark, RoundedCornerShape(8.dp))
                            .clickable { showModelDialog = true }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (compareEnabled && compareTargets.size >= 2) {
                                "一问多答 (${compareTargets.size})"
                            } else {
                                activeModel
                            },
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(" ▾", color = AccentCyan, fontSize = 12.sp)
                    }
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceDark)
                        .border(0.5.dp, BorderDark)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    if (pendingAttachments.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pendingAttachments.forEachIndexed { idx, att ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF1E293B))
                                        .border(1.dp, AccentCyan, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        (if (att.isImage) "🖼 " else "📎 ") + att.name.take(16),
                                        color = TextPrimary,
                                        fontSize = 11.sp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "✕",
                                        color = AccentRose,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable {
                                            pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != idx }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 34.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(CardDark)
                                .border(1.dp, BorderDark, RoundedCornerShape(18.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (inputText.isEmpty()) {
                                Text(
                                    "给 AI 发消息...",
                                    fontSize = 13.sp,
                                    color = TextSecondary,
                                    maxLines = 1
                                )
                            }
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                textStyle = TextStyle(
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp
                                ),
                                cursorBrush = SolidColor(AccentBlue),
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(17.dp))
                                .background(if (isGenerating) AccentRose else AccentBlue)
                                .clickable {
                                    if (isGenerating) stopGeneration() else sendUserMessage()
                                }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (isGenerating) "停止" else "发送",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (currentSession.messages.isEmpty()) {
                    WelcomeEmptyState(
                        provider = activeProvider,
                        model = activeModel,
                        assistant = activeAssistant,
                        onOpenProviders = { showProvidersDialog = true },
                        onQuickPrompt = { prompt -> sendUserMessage(prompt) }
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(currentSession.messages, key = { it.id }) { msg ->
                            ChatMessageCard(
                                msg = msg,
                                onCopy = {
                                    copyToClipboard(ctx, msg.content)
                                    Toast.makeText(ctx, "已复制内容", Toast.LENGTH_SHORT).show()
                                },
                                onRegenerate = {
                                    val idx = currentSession.messages.indexOfFirst { it.id == msg.id }
                                    if (idx >= 0) {
                                        val lastUserIdx = currentSession.messages.take(idx).indexOfLast { it.role == "user" }
                                        if (lastUserIdx >= 0) {
                                            val trimmed = currentSession.messages.take(lastUserIdx + 1)
                                            updateSession(currentSession.id) { it.copy(messages = trimmed) }
                                            runGeneration(currentSession.id, trimmed)
                                        }
                                    }
                                },
                                onEditResend = {
                                    if (msg.role == "user") {
                                        inputText = msg.content
                                        val idx = currentSession.messages.indexOfFirst { it.id == msg.id }
                                        if (idx >= 0) {
                                            val before = currentSession.messages.take(idx)
                                            updateSession(currentSession.id) { it.copy(messages = before) }
                                        }
                                    }
                                },
                                onDelete = {
                                    updateSession(currentSession.id) { s ->
                                        s.copy(messages = s.messages.filterNot { it.id == msg.id })
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showProvidersDialog) {
        ProviderManagerDialog(
            providers = appData.providers,
            activeProviderId = activeProvider.id,
            onDismiss = { showProvidersDialog = false },
            onSaveProviders = { updatedProviders, selectedPid ->
                val nextSessions = if (selectedPid != null) {
                    val chosen = updatedProviders.firstOrNull { it.id == selectedPid }
                    appData.sessions.map { s ->
                        if (s.id == currentSession.id && chosen != null) {
                            s.copy(providerId = chosen.id, modelName = chosen.defaultModel)
                        } else s
                    }
                } else appData.sessions
                persist(appData.copy(providers = updatedProviders, sessions = nextSessions))
            }
        )
    }

    if (showModelDialog) {
        ModelPickerDialog(
            providers = appData.providers,
            activeProviderId = activeProvider.id,
            activeModel = activeModel,
            compareEnabled = compareEnabled,
            compareTargets = compareTargets,
            onDismiss = { showModelDialog = false },
            onSelectSingle = { pid, m ->
                updateSession(currentSession.id) { it.copy(providerId = pid, modelName = m) }
            },
            onUpdateCompare = { en, targets ->
                compareEnabled = en
                compareTargets = targets
            }
        )
    }

    if (showAssistantDialog) {
        AssistantMarketDialog(
            assistants = appData.assistants,
            activeAssistantId = activeAssistant.id,
            onDismiss = { showAssistantDialog = false },
            onSelect = { ast ->
                updateSession(currentSession.id) { it.copy(assistantId = ast.id) }
            },
            onSaveAssistants = { updated ->
                persist(appData.copy(assistants = updated))
            }
        )
    }

    if (showParamsDialog) {
        ParamsTuningDialog(
            settings = appData.settings,
            onDismiss = { showParamsDialog = false },
            onOpenProviders = { showProvidersDialog = true },
            onNewSession = { createNewSession() },
            onRequestAllPermissions = { requestAllAppPermissions() },
            onLiveFontScale = { pct ->
                persist(appData.copy(settings = appData.settings.copy(fontScalePct = pct)))
            },
            onSave = { nextSettings ->
                persist(appData.copy(settings = nextSettings))
            }
        )
    }

    val renameTarget = renameSessionTarget
    if (renameTarget != null) {
        var titleText by remember(renameTarget.id) { mutableStateOf(renameTarget.title) }
        AlertDialog(
            onDismissRequest = { renameSessionTarget = null },
            containerColor = SurfaceDark,
            title = { Text("重命名对话", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = darkFieldColors()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val t = titleText.trim().ifBlank { "新对话" }
                    updateSession(renameTarget.id) { it.copy(title = t) }
                    renameSessionTarget = null
                }, colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameSessionTarget = null }) { Text("取消", color = TextSecondary) }
            }
        )
    }
    }
}

@Composable
private fun WelcomeEmptyState(
    provider: AiProvider,
    model: String,
    assistant: AiAssistant,
    onOpenProviders: () -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AccentBlue),
            contentAlignment = Alignment.Center
        ) {
            Text("问", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(12.dp))
        Text("AI软件 · 随身多模型工作台", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "当前：${provider.name} / $model · 助手：${assistant.name}",
            color = TextSecondary,
            fontSize = 12.sp
        )

        if (provider.apiKey.isBlank()) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (aiIsDarkTheme) Color(0xFF2B1D0E) else Color(0xFFFEF3C7))
                    .border(1.dp, AccentAmber, RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenProviders)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("尚未配置 ${provider.name} 的 API Key", color = AccentAmber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("点此填入 DeepSeek / Gemini / OpenAI 等任意密钥即可开始对话", color = if (aiIsDarkTheme) Color(0xFFFDE68A) else Color(0xFF92400E), fontSize = 11.sp)
                }
                Text("去配置 →", color = AccentAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(18.dp))
        val quickPrompts = listOf(
            "帮我写一段高效清晰的 Python 脚本来批量整理文件",
            "对比 DeepSeek、Gemini 和 GPT 各自最擅长的场景",
            "帮我把这段想法润色成逻辑清晰、有说服力的表达",
            "用通俗的比喻讲清楚 Transformer 注意力机制"
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            quickPrompts.forEach { q ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardDark)
                        .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
                        .clickable { onQuickPrompt(q) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(q, color = TextPrimary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ChatMessageCard(
    msg: ChatMessage,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onEditResend: () -> Unit,
    onDelete: () -> Unit
) {
    val isUser = msg.role == "user"
    var expandReasoning by remember(msg.id) { mutableStateOf(false) }
    var showUserActions by remember(msg.id) { mutableStateOf(false) }

    if (isUser) {
        // 正版 ChatGPT 用户消息样式：右对齐、自适应内容宽度、浅灰圆角气泡，点一下才展开操作
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.End
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 290.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardDark)
                    .clickable { showUserActions = !showUserActions }
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                if (msg.attachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        msg.attachments.forEach { att ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(BorderDark)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    (if (att.isImage) "🖼 " else "📎 ") + att.name,
                                    color = TextPrimary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
                Text(
                    text = msg.content,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }
            if (showUserActions) {
                Row(
                    modifier = Modifier.padding(top = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "复制",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.clickable { showUserActions = false; onCopy() }
                    )
                    Text(
                        "编辑",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.clickable { showUserActions = false; onEditResend() }
                    )
                    Text(
                        "删除",
                        color = AccentRose,
                        fontSize = 11.sp,
                        modifier = Modifier.clickable { showUserActions = false; onDelete() }
                    )
                }
            }
        }
    } else {
        // 正版 ChatGPT AI 回复样式：无边框全宽干净正文 + 底部极简淡灰小操作栏
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 4.dp)
        ) {
            if (msg.reasoning.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardDark)
                        .clickable { expandReasoning = !expandReasoning }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    val secStr = if (msg.thinkingMs > 0) String.format(" (%.1fs)", msg.thinkingMs / 1000.0) else ""
                    Text(
                        text = (if (expandReasoning) "▾ " else "▸ ") + "已思考$secStr",
                        color = TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (expandReasoning) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            msg.reasoning,
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }

            if (msg.content.isBlank() && msg.reasoning.isBlank()) {
                Text("●", color = TextSecondary, fontSize = 14.sp)
            } else if (msg.content.isNotBlank()) {
                AiMarkdownView(text = msg.content, modifier = Modifier.fillMaxWidth())
            }

            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "复制",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onCopy)
                )
                Text(
                    "重试",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onRegenerate)
                )
                Text(
                    "删除",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onDelete)
                )
            }
        }
    }
}

private fun copyToClipboard(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("ai_reply", text))
}

private fun queryDisplayName(ctx: Context, uri: Uri): String {
    var name = "attachment"
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) name = c.getString(idx) ?: name
            }
        }
    }
    return name
}

private fun loadImageAttachment(ctx: Context, uri: Uri): ChatAttachment? {
    return runCatching {
        val name = queryDisplayName(ctx, uri)
        val rawBytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        val maxSide = 1280
        val scaled = if (bmp.width > maxSide || bmp.height > maxSide) {
            val ratio = minOf(maxSide.toFloat() / bmp.width, maxSide.toFloat() / bmp.height)
            Bitmap.createScaledBitmap(bmp, (bmp.width * ratio).toInt().coerceAtLeast(1), (bmp.height * ratio).toInt().coerceAtLeast(1), true)
        } else bmp
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        ChatAttachment(name = name, mime = "image/jpeg", isImage = true, base64 = b64)
    }.getOrNull()
}

private fun loadTextAttachment(ctx: Context, uri: Uri): ChatAttachment? {
    return runCatching {
        val name = queryDisplayName(ctx, uri)
        val mime = ctx.contentResolver.getType(uri) ?: "text/plain"
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        if (bytes.isEmpty()) return null
        val sampleLen = minOf(bytes.size, 512)
        var nonText = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) nonText++
        }
        if (nonText > 4) return null
        val text = String(bytes, Charsets.UTF_8).take(24000)
        ChatAttachment(name = name, mime = mime, isImage = false, textContent = text)
    }.getOrNull()
}

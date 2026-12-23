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
import android.view.View
import android.view.WindowManager
import android.provider.Settings
import android.provider.OpenableColumns
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.core.content.ContextCompat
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.exp
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    private fun applyImmersiveFullscreen() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveFullscreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        applyImmersiveFullscreen()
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

    override fun onPause() {
        super.onPause()
        FastCameraPool.releaseWarm()
    }
}

@Composable
internal fun AiChatRootScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val deviceId = remember { AiSyncSerializer.getOrCreateDeviceId(ctx) }
    var showSyncDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateUiState by remember {
        val (vn, vc) = AiAutoUpdater.getLocalVersion(ctx)
        mutableStateOf(AiUpdateUiState(localVersionName = vn, localVersionCode = vc))
    }

    var appData by remember { mutableStateOf(AiStore.load(ctx)) }
    SideEffect {
        aiThemePreset = appData.settings.themePreset
        aiAccentPreset = appData.settings.accentPreset
        aiIsDarkTheme = currentAiTheme().isDark
        aiBodyFontWeight = appData.settings.bodyFontWeight
        aiBoldFontWeight = appData.settings.boldFontWeight
    }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showCameraOverlay by remember { mutableStateOf(false) }
    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCameraOverlay = true
        } else {
            Toast.makeText(ctx, "请授予相机权限后使用极速连拍", Toast.LENGTH_SHORT).show()
        }
    }

    var inputText by remember { mutableStateOf("") }
    var pendingAttachments by remember { mutableStateOf<List<ChatAttachment>>(emptyList()) }
    var drawerSearch by remember { mutableStateOf("") }

    var showProvidersDialog by remember { mutableStateOf(false) }
    var showModelDialog by remember { mutableStateOf(false) }
    var showAssistantDialog by remember { mutableStateOf(false) }
    var showParamsDialog by remember { mutableStateOf(false) }
    var showTopMenu by remember { mutableStateOf(false) }
    var showLiveFontPanel by remember { mutableStateOf(false) }

    val voiceHelper = remember { AiVoiceHelper(ctx) }
    var isVoiceListening by remember { mutableStateOf(false) }
    var isVoiceTranscribing by remember { mutableStateOf(false) }
    var voiceRms by remember { mutableFloatStateOf(0.15f) }
    var voiceWaveTick by remember { mutableIntStateOf(0) }
    var voiceElapsedSec by remember { mutableIntStateOf(0) }

    fun resolveVoiceKey(engine: String): String {
        val direct = appData.settings.voiceApiKey.trim()
        if (direct.isNotBlank()) return direct
        if (engine == "SILICON_SENSEVOICE") {
            return appData.providers.firstOrNull {
                it.baseUrl.contains("siliconflow", ignoreCase = true) && it.apiKey.isNotBlank()
            }?.apiKey?.trim().orEmpty()
        }
        return ""
    }

    fun beginVoiceInput() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        if (isVoiceTranscribing) return
        val engine = appData.settings.voiceEngine
        val key = resolveVoiceKey(engine)
        if (engine != "SYSTEM" && key.isBlank()) {
            val site = if (engine == "SILICON_SENSEVOICE") "硅基流动" else "Groq"
            Toast.makeText(ctx, "请先在「···」设置里填入免费的 ${site} 语音 Key", Toast.LENGTH_LONG).show()
            showParamsDialog = true
            return
        }
        isVoiceListening = true
        voiceElapsedSec = 0
        showAttachMenu = false
        voiceHelper.start(
            engine = engine,
            apiKey = key,
            initialText = inputText,
            onPartialText = { full -> inputText = full },
            onRms = { rms -> voiceRms = rms },
            onError = { msg ->
                isVoiceListening = false
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            }
        )
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginVoiceInput()
        } else {
            Toast.makeText(ctx, "请授予麦克风权限后使用语音输入", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isVoiceListening) {
        val startMs = System.currentTimeMillis()
        while (isVoiceListening) {
            voiceWaveTick++
            voiceElapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).toInt()
            delay(85L)
        }
    }

    DisposableEffect(Unit) {
        onDispose { voiceHelper.cancel() }
    }
    LaunchedEffect(appData.settings.cameraPrewarmMs) {
        if (appData.settings.cameraPrewarmMs > 0) {
            FastCameraPool.schedulePrewarm(ctx, appData.settings.cameraPrewarmMs.toLong())
        } else {
            FastCameraPool.releaseWarm()
        }
    }
    var activeSessionId by remember {
        mutableStateOf(appData.sessions.firstOrNull()?.id.orEmpty())
    }

    var compareEnabled by remember { mutableStateOf(false) }
    var compareTargets by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }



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

    var saveJob by remember { mutableStateOf<Job?>(null) }

    var syncEngineRef by remember { mutableStateOf<AiCloudSyncEngine?>(null) }
    var syncPushJob by remember { mutableStateOf<Job?>(null) }

    fun persist(updated: AiAppStateData, fromRemoteSync: Boolean = false) {
        val prev = appData
        val configChanged = !fromRemoteSync && (
            prev.providers != updated.providers ||
                prev.settings.voiceEngine != updated.settings.voiceEngine ||
                prev.settings.voiceApiKey != updated.settings.voiceApiKey ||
                prev.settings.fontScalePct != updated.settings.fontScalePct ||
                prev.settings.bodyFontWeight != updated.settings.bodyFontWeight ||
                prev.settings.boldFontWeight != updated.settings.boldFontWeight ||
                prev.settings.darkMode != updated.settings.darkMode ||
                prev.settings.themePreset != updated.settings.themePreset ||
                prev.settings.accentPreset != updated.settings.accentPreset ||
                prev.settings.reasoningEffort != updated.settings.reasoningEffort ||
                prev.settings.temperature != updated.settings.temperature ||
                prev.settings.topP != updated.settings.topP ||
                prev.settings.contextTurns != updated.settings.contextTurns ||
                prev.settings.maxTokens != updated.settings.maxTokens ||
                prev.settings.syncEnabled != updated.settings.syncEnabled ||
                prev.settings.syncProviders != updated.settings.syncProviders ||
                prev.settings.syncVoice != updated.settings.syncVoice ||
                prev.settings.syncTypography != updated.settings.syncTypography ||
                prev.settings.syncTheme != updated.settings.syncTheme ||
                prev.settings.syncParams != updated.settings.syncParams
            )
        val finalData = if (configChanged && updated.settings.syncEnabled) {
            updated.copy(settings = updated.settings.copy(syncUpdatedAt = System.currentTimeMillis()))
        } else {
            updated
        }
        appData = finalData
        val snap = finalData
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            AiStore.save(ctx, snap)
        }
        if (configChanged && snap.settings.syncEnabled) {
            syncPushJob?.cancel()
            syncPushJob = scope.launch {
                delay(450L)
                if (snap.settings.syncServerUrl.isNotBlank()) syncEngineRef?.pushToCloudAsync(snap)
            }
        }
    }

    fun updateSessionInMemory(sessionId: String, transform: (ChatSession) -> ChatSession) {
        appData = appData.copy(
            sessions = appData.sessions.map { if (it.id == sessionId) transform(it) else it }
        )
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

    val latestLanApply by rememberUpdatedState(newValue = { params: Map<String, String> ->
        val baseUrl = params["base_url"].orEmpty().trim()
        val apiKey = params["api_key"].orEmpty().trim()
        val protoStr = params["api_protocol"].orEmpty().trim().uppercase()
        val model = params["model"].orEmpty().trim()
        val provName = params["name"].orEmpty().trim()
        val voiceKey = params["voice_key"].orEmpty().trim()
        val voiceEngine = params["voice_engine"].orEmpty().trim().uppercase()

        var count = 0
        if (baseUrl.isNotEmpty()) count++
        if (apiKey.isNotEmpty()) count++
        if (protoStr.isNotEmpty()) count++
        if (model.isNotEmpty()) count++
        if (provName.isNotEmpty()) count++
        if (voiceKey.isNotEmpty()) count++
        val mappedVoiceEngine = if (voiceEngine == "GROQ_WHISPER") "GROQ_TURBO" else voiceEngine
        if (mappedVoiceEngine in listOf("SILICON_SENSEVOICE", "GROQ_TURBO", "GROQ_V3", "SYSTEM")) count++

        if (count > 0) {
            val parsedProto = when (protoStr) {
                "OPENAI_RESPONSES", "RESPONSES" -> ApiProtocol.OPENAI_RESPONSES
                "GEMINI" -> ApiProtocol.GEMINI
                "OPENAI", "CHAT" -> ApiProtocol.OPENAI
                else -> null
            }
            val normBase = baseUrl.trimEnd('/')
            val currentList = appData.providers
            val matchIdx = when {
                normBase.isNotEmpty() -> currentList.indexOfFirst { it.baseUrl.trim().trimEnd('/').equals(normBase, ignoreCase = true) }
                provName.isNotEmpty() -> currentList.indexOfFirst { it.name.trim().equals(provName, ignoreCase = true) }
                else -> currentList.indexOfFirst { it.id == activeProvider.id }
            }

            val updatedProviders: List<AiProvider>
            val targetProvider: AiProvider
            if (matchIdx >= 0) {
                val old = currentList[matchIdx]
                val newModels = if (model.isNotEmpty()) (listOf(model) + old.models).distinct() else old.models
                targetProvider = old.copy(
                    name = if (provName.isNotEmpty()) provName else old.name,
                    protocol = parsedProto ?: old.protocol,
                    baseUrl = if (baseUrl.isNotEmpty()) baseUrl else old.baseUrl,
                    apiKey = if (apiKey.isNotEmpty()) apiKey else old.apiKey,
                    defaultModel = if (model.isNotEmpty()) model else old.defaultModel,
                    models = newModels,
                    enabled = true
                )
                updatedProviders = currentList.mapIndexed { idx, p -> if (idx == matchIdx) targetProvider else p }
            } else {
                val autoName = provName.ifBlank {
                    runCatching { Uri.parse(baseUrl).host.orEmpty() }.getOrDefault("").ifBlank { "无线推送服务商" }
                }
                val defModel = model.ifBlank { "gpt-6.3-astra" }
                targetProvider = AiProvider(
                    id = "p_lan_" + UUID.randomUUID().toString().take(6),
                    name = autoName,
                    protocol = parsedProto ?: ApiProtocol.OPENAI_RESPONSES,
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    defaultModel = defModel,
                    models = listOf(defModel),
                    enabled = true
                )
                updatedProviders = listOf(targetProvider) + currentList
            }

            var nextSettings = appData.settings
            if (voiceKey.isNotEmpty()) {
                nextSettings = nextSettings.copy(voiceApiKey = voiceKey)
            }
            if (mappedVoiceEngine in listOf("SILICON_SENSEVOICE", "GROQ_TURBO", "GROQ_V3", "SYSTEM")) {
                nextSettings = nextSettings.copy(voiceEngine = mappedVoiceEngine)
            }
            val nextModel = model.ifBlank { targetProvider.defaultModel }
            val nextSessions = appData.sessions.map { s ->
                if (s.id == currentSession.id) {
                    s.copy(providerId = targetProvider.id, modelName = nextModel)
                } else {
                    s
                }
            }
            persist(
                appData.copy(
                    providers = updatedProviders,
                    sessions = nextSessions,
                    settings = nextSettings
                )
            )
            if (apiKey.isNotEmpty()) {
                runCatching {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("api_key", apiKey))
                }
            }
            Toast.makeText(
                ctx,
                "已收到8766无线配置（${count}项），已切换到 ${targetProvider.name} · ${nextModel}",
                Toast.LENGTH_LONG
            ).show()
        }
        count
    })

    DisposableEffect(Unit) {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val syncEngine = AiCloudSyncEngine(
            deviceId = deviceId,
            getLatestData = { appData },
            onRemoteStateReceived = { rawJson, source ->
                mainHandler.post {
                    val forcePull = source.contains("手动")
                    val merged = AiSyncSerializer.applySyncJson(appData, rawJson, deviceId, force = forcePull)
                    if (merged != null) {
                        persist(merged, fromRemoteSync = true)
                        Toast.makeText(ctx, "☁ 已从云端同步最新配置（$source）", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
        syncEngineRef = syncEngine
        val server = AiLanConfigServer(
            port = 8766,
            onPushConfig = { params ->
                val latch = java.util.concurrent.CountDownLatch(1)
                var savedCount = 0
                mainHandler.post {
                    try {
                        savedCount = latestLanApply(params)
                    } catch (_: Throwable) {
                    } finally {
                        latch.countDown()
                    }
                }
                runCatching { latch.await(4, java.util.concurrent.TimeUnit.SECONDS) }
                savedCount
            },
            onGetSyncState = { AiSyncSerializer.buildSyncJson(appData, deviceId) },
            onReceiveSyncPush = { rawJson ->
                val latch = java.util.concurrent.CountDownLatch(1)
                var applied = false
                mainHandler.post {
                    try {
                        val merged = AiSyncSerializer.applySyncJson(appData, rawJson, deviceId, force = false)
                        if (merged != null) {
                            persist(merged, fromRemoteSync = true)
                            Toast.makeText(ctx, "☁ 收到其他设备自动同步更新", Toast.LENGTH_SHORT).show()
                            applied = true
                        }
                    } catch (_: Throwable) {
                    } finally {
                        latch.countDown()
                    }
                }
                runCatching { latch.await(4, java.util.concurrent.TimeUnit.SECONDS) }
                applied
            }
        )
        server.start()
        syncEngine.start()
        onDispose {
            syncEngine.stop()
            server.stop()
        }
    }

    fun runAutoUpdateCheck(autoDownloadIfFound: Boolean, openDialogImmediately: Boolean) {
        if (openDialogImmediately) showUpdateDialog = true
        scope.launch {
            val (vn, vc) = AiAutoUpdater.getLocalVersion(ctx)
            updateUiState = AiUpdateUiState(
                phase = "CHECKING",
                localVersionName = vn,
                localVersionCode = vc,
                message = "正在优先检测电脑局域网中转，随后检查云端版本..."
            )
            val checked = AiAutoUpdater.checkForUpdate(ctx, appData.settings.pcRelayHost)
            updateUiState = checked
            if (checked.phase == "FOUND" && autoDownloadIfFound) {
                showUpdateDialog = true
                val done = AiAutoUpdater.downloadAndVerifyApk(ctx, checked) { prog ->
                    scope.launch(Dispatchers.Main) { updateUiState = prog }
                }
                updateUiState = done
                if (done.phase == "READY" && done.readyApkPath.isNotBlank()) {
                    AiAutoUpdater.launchSystemInstaller(ctx, done.readyApkPath)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(1200L)
        if (appData.settings.autoCheckUpdate) {
            runAutoUpdateCheck(autoDownloadIfFound = true, openDialogImmediately = false)
        }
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
                        val lastUiFlush = AtomicLong(0L)

                        fun flushMessage(force: Boolean = false) {
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                            val totalChars = contentBuf.length + reasonBuf.length
                            val speed = (totalChars / elapsedSec).toFloat()
                            val curContent = contentBuf.toString()
                            val curReason = reasonBuf.toString()
                            val curReasonMs = reasonMs
                            if (force) {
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
                            } else {
                                updateSessionInMemory(sessionId) { s ->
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
                            val now = System.currentTimeMillis()
                            val prev = lastUiFlush.get()
                            if (now - prev >= 95L && lastUiFlush.compareAndSet(prev, now)) {
                                scope.launch(Dispatchers.Main) { flushMessage(false) }
                            }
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

    fun finishVoiceInput(autoSend: Boolean) {
        if (!isVoiceListening) return
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        val engine = appData.settings.voiceEngine
        val key = resolveVoiceKey(engine)
        val existing = inputText.trim()
        isVoiceListening = false
        isVoiceTranscribing = true
        voiceHelper.stopAndTranscribe(engine = engine, apiKey = key) { res ->
            isVoiceTranscribing = false
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            res.onSuccess { spoken ->
                val clean = spoken.trim()
                val combined = when {
                    clean.isBlank() -> existing
                    existing.isBlank() -> clean
                    engine == "SYSTEM" && clean.startsWith(existing) -> clean
                    else -> "$existing $clean"
                }
                if (combined.isBlank()) {
                    Toast.makeText(ctx, "未识别到清晰语音", Toast.LENGTH_SHORT).show()
                } else if (autoSend && !isGenerating) {
                    inputText = ""
                    sendUserMessage(combined)
                } else {
                    inputText = combined
                    if (autoSend && isGenerating) {
                        Toast.makeText(ctx, "AI 正在回复，语音已保留在输入框", Toast.LENGTH_SHORT).show()
                    }
                }
            }.onFailure { err ->
                if (existing.isNotBlank()) inputText = existing
                Toast.makeText(ctx, err.message ?: "语音识别失败", Toast.LENGTH_LONG).show()
            }
        }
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

    var autoFollowStream by remember { mutableStateOf(true) }
    val streamScrollConn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    if (available.y > 3f) {
                        autoFollowStream = false
                    } else if (available.y < -3f) {
                        autoFollowStream = true
                    }
                }
                return Offset.Zero
            }
        }
    }
    val imeBottomPx = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(currentSession.messages.size) {
        autoFollowStream = true
        if (currentSession.messages.isNotEmpty()) {
            listState.scrollToItem(currentSession.messages.lastIndex, 100_000)
        }
    }
    LaunchedEffect(imeBottomPx) {
        if (imeBottomPx > 0 && autoFollowStream && currentSession.messages.isNotEmpty()) {
            listState.scrollToItem(currentSession.messages.lastIndex, 100_000)
        }
    }
    val lastMsgLen = currentSession.messages.lastOrNull()?.content?.length ?: 0
    LaunchedEffect(lastMsgLen, autoFollowStream) {
        if (isGenerating && autoFollowStream && !listState.isScrollInProgress && currentSession.messages.isNotEmpty() && lastMsgLen > 0) {
            listState.scrollToItem(currentSession.messages.lastIndex, 100_000)
        }
    }

    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, appData.settings.fontScalePct) {
        Density(
            density = baseDensity.density,
            fontScale = baseDensity.fontScale * (appData.settings.fontScalePct.coerceIn(60, 180) / 100f)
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
                                Text("v1.7.9 · 云端同步+全自动更新", color = TextSecondary, fontSize = 10.sp)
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
                            SmallChipButton(if (currentAiTheme().isDark) "☀ 浅色" else "🌙 深色", ChipIdleBg) {
                                val nextPreset = if (currentAiTheme().isDark) "PURE_LIGHT" else "SLATE_DARK"
                                val nextDark = nextPreset == "SLATE_DARK"
                                aiThemePreset = nextPreset
                                aiIsDarkTheme = nextDark
                                persist(appData.copy(settings = appData.settings.copy(darkMode = nextDark, themePreset = nextPreset)))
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
            topBar = {},
            bottomBar = {
                val statusLightColor = when {
                    activeProvider.apiKey.isBlank() -> Color(0xFFEF4444)
                    isGenerating -> Color(0xFFF59E0B)
                    else -> Color(0xFF22C55E)
                }
                val micLightColor = if (isVoiceListening || isVoiceTranscribing) Color(0xFFEF4444) else Color(0xFF22C55E)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Transparent)
                        .imePadding()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp)
                    ) {
                        // 发送键右上方一小点的极简悬浮下拉菜单入口（顶部完全留白）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 5.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(width = 32.dp, height = 22.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(CardDark.copy(alpha = 0.88f))
                                        .border(1.dp, BorderDark, RoundedCornerShape(11.dp))
                                        .clickable {
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                            showTopMenu = true
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("▾", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                DropdownMenu(
                                    expanded = showTopMenu,
                                    onDismissRequest = { showTopMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("📂 历史对话与侧边栏") },
                                        onClick = {
                                            showTopMenu = false
                                            scope.launch { drawerState.open() }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("＋ 新建对话") },
                                        onClick = {
                                            showTopMenu = false
                                            createNewSession()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (compareEnabled && compareTargets.size >= 2)
                                                    "🤖 模型：一问多答 (${compareTargets.size})"
                                                else
                                                    "🤖 切换模型 ($activeModel)"
                                            )
                                        },
                                        onClick = {
                                            showTopMenu = false
                                            showModelDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🎨 外观、背景主题与字号粗细") },
                                        onClick = {
                                            showTopMenu = false
                                            showLiveFontPanel = !showLiveFontPanel
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("☁ 云端中转跨网同步") },
                                        onClick = {
                                            showTopMenu = false
                                            showSyncDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🔄 实时检查与自动更新") },
                                        onClick = {
                                            showTopMenu = false
                                            runAutoUpdateCheck(autoDownloadIfFound = true, openDialogImmediately = true)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🔑 服务商与 API 密钥") },
                                        onClick = {
                                            showTopMenu = false
                                            showProvidersDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🧠 切换助手 (${activeAssistant.name})") },
                                        onClick = {
                                            showTopMenu = false
                                            showAssistantDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("⚙ 语音 API 与完整设置") },
                                        onClick = {
                                            showTopMenu = false
                                            showParamsDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    // 边看聊天边实时调节字体大小、正文字重、加粗字重（不遮挡上方聊天正文）
                    if (showLiveFontPanel) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CardDark)
                                .border(1.dp, BorderDark, RoundedCornerShape(16.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            var tuneTab by remember { mutableIntStateOf(0) }
                            val bodyPct = weightToPct(appData.settings.bodyFontWeight)
                            val boldPct = weightToPct(appData.settings.boldFontWeight)

                            // 顶栏：单行防挤压 + 右侧固定完成按钮
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "外观与字效",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "${appData.settings.fontScalePct}% · ${currentAiTheme().name}",
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                SmallChipButton("完成", AccentBlue) {
                                    showLiveFontPanel = false
                                }
                            }

                            // 3 分段胶囊标签：字号粗细 / 背景主题 / 点缀配色
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceDark)
                                    .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf("字号粗细", "背景主题", "点缀配色").forEachIndexed { idx, title ->
                                    val sel = tuneTab == idx
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(if (sel) AccentBlue else Color.Transparent)
                                            .clickable { tuneTab = idx }
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            title,
                                            color = if (sel) Color.White else TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            when (tuneTab) {
                                0 -> {
                                    // 1) 字号：精确 1% 步进
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("字号大小", color = TextSecondary, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                        Text(
                                            "${appData.settings.fontScalePct}%",
                                            color = AccentCyan,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Slider(
                                        value = appData.settings.fontScalePct.toFloat().coerceIn(60f, 180f),
                                        onValueChange = { v ->
                                            val pct = kotlin.math.round(v).toInt().coerceIn(60, 180)
                                            if (pct != appData.settings.fontScalePct) {
                                                persist(appData.copy(settings = appData.settings.copy(fontScalePct = pct)))
                                            }
                                        },
                                        valueRange = 60f..180f,
                                        colors = SliderDefaults.colors(
                                            thumbColor = AccentBlue,
                                            activeTrackColor = AccentBlue,
                                            inactiveTrackColor = BorderDark
                                        ),
                                        modifier = Modifier.fillMaxWidth().height(24.dp)
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        listOf(-5 to "-5%", -1 to "-1%", 0 to "100%", 1 to "+1%", 5 to "+5%").forEach { (delta, lbl) ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (delta == 0) ActiveCardBg else SurfaceDark)
                                                    .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        val next = if (delta == 0) 100 else (appData.settings.fontScalePct + delta).coerceIn(60, 180)
                                                        persist(appData.copy(settings = appData.settings.copy(fontScalePct = next)))
                                                    }
                                                    .padding(vertical = 5.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    lbl,
                                                    color = if (delta == 0) AccentCyan else TextPrimary,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }

                                    // 2) 正文粗细：每次 5% 递增递减
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("正文 ${bodyPct}%", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.width(68.dp))
                                        SmallChipButton("-5%", ChipIdleBg) {
                                            val w = pctToWeight((bodyPct - 5).coerceIn(0, 150))
                                            aiBodyFontWeight = w
                                            persist(appData.copy(settings = appData.settings.copy(bodyFontWeight = w)))
                                        }
                                        Slider(
                                            value = bodyPct.toFloat(),
                                            onValueChange = { v ->
                                                val p = (kotlin.math.round(v / 5f).toInt() * 5).coerceIn(0, 150)
                                                val w = pctToWeight(p)
                                                if (w != appData.settings.bodyFontWeight) {
                                                    aiBodyFontWeight = w
                                                    persist(appData.copy(settings = appData.settings.copy(bodyFontWeight = w)))
                                                }
                                            },
                                            valueRange = 0f..150f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = AccentBlue,
                                                activeTrackColor = AccentBlue,
                                                inactiveTrackColor = BorderDark
                                            ),
                                            modifier = Modifier.weight(1f).height(24.dp)
                                        )
                                        SmallChipButton("+5%", AccentBlue) {
                                            val w = pctToWeight((bodyPct + 5).coerceIn(0, 150))
                                            aiBodyFontWeight = w
                                            persist(appData.copy(settings = appData.settings.copy(bodyFontWeight = w)))
                                        }
                                    }

                                    // 3) 加粗粗细：每次 5% 递增递减
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("加粗 ${boldPct}%", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.width(68.dp))
                                        SmallChipButton("-5%", ChipIdleBg) {
                                            val w = pctToWeight((boldPct - 5).coerceIn(0, 150))
                                            aiBoldFontWeight = w
                                            persist(appData.copy(settings = appData.settings.copy(boldFontWeight = w)))
                                        }
                                        Slider(
                                            value = boldPct.toFloat(),
                                            onValueChange = { v ->
                                                val p = (kotlin.math.round(v / 5f).toInt() * 5).coerceIn(0, 150)
                                                val w = pctToWeight(p)
                                                if (w != appData.settings.boldFontWeight) {
                                                    aiBoldFontWeight = w
                                                    persist(appData.copy(settings = appData.settings.copy(boldFontWeight = w)))
                                                }
                                            },
                                            valueRange = 0f..150f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = AccentBlue,
                                                activeTrackColor = AccentBlue,
                                                inactiveTrackColor = BorderDark
                                            ),
                                            modifier = Modifier.weight(1f).height(24.dp)
                                        )
                                        SmallChipButton("+5%", AccentBlue) {
                                            val w = pctToWeight((boldPct + 5).coerceIn(0, 150))
                                            aiBoldFontWeight = w
                                            persist(appData.copy(settings = appData.settings.copy(boldFontWeight = w)))
                                        }
                                    }
                                }
                                1 -> {
                                    // 6 套高颜值背景主题（2x3 网格）
                                    AI_THEME_PRESETS.chunked(3).forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            rowItems.forEach { preset ->
                                                val sel = currentAiTheme().id == preset.id
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(if (sel) ActiveCardBg else SurfaceDark)
                                                        .border(
                                                            width = if (sel) 1.5.dp else 1.dp,
                                                            color = if (sel) AccentBlue else BorderDark,
                                                            shape = RoundedCornerShape(10.dp)
                                                        )
                                                        .clickable {
                                                            aiThemePreset = preset.id
                                                            aiIsDarkTheme = preset.isDark
                                                            persist(appData.copy(settings = appData.settings.copy(darkMode = preset.isDark, themePreset = preset.id)))
                                                        }
                                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(16.dp)
                                                            .clip(CircleShape)
                                                            .background(preset.previewSwatch)
                                                            .border(1.dp, BorderDark, CircleShape)
                                                    )
                                                    Text(
                                                        preset.name,
                                                        color = TextPrimary,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    // 6 种高级点缀强调色（2x3 网格）
                                    AI_ACCENT_PRESETS.chunked(3).forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            rowItems.forEach { accent ->
                                                val sel = currentAiAccent().id == accent.id
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(if (sel) ActiveCardBg else SurfaceDark)
                                                        .border(
                                                            width = if (sel) 1.5.dp else 1.dp,
                                                            color = if (sel) accent.primary else BorderDark,
                                                            shape = RoundedCornerShape(10.dp)
                                                        )
                                                        .clickable {
                                                            aiAccentPreset = accent.id
                                                            persist(appData.copy(settings = appData.settings.copy(accentPreset = accent.id)))
                                                        }
                                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(16.dp)
                                                            .clip(CircleShape)
                                                            .background(accent.primary)
                                                    )
                                                    Text(
                                                        accent.name,
                                                        color = TextPrimary,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (pendingAttachments.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pendingAttachments.forEachIndexed { idx, att ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(CardDark)
                                        .border(1.dp, BorderDark, RoundedCornerShape(14.dp))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        (if (att.isImage) "🖼 " else "📎 ") + att.name.take(16),
                                        color = TextPrimary,
                                        fontSize = 11.5.sp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "✕",
                                        color = AccentRose,
                                        fontSize = 11.5.sp,
                                        modifier = Modifier.clickable {
                                            pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != idx }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (isVoiceListening && inputText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CardDark)
                                .border(1.dp, BorderDark, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = inputText,
                                color = TextPrimary,
                                fontSize = 14.5.sp,
                                lineHeight = 21.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(elevation = 6.dp, shape = RoundedCornerShape(28.dp), clip = false)
                            .clip(RoundedCornerShape(28.dp))
                            .background(GeminiPillBg)
                            .border(1.dp, BorderDark, RoundedCornerShape(28.dp))
                            .padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isVoiceListening) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        voiceHelper.cancel()
                                        isVoiceListening = false
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("×", color = TextPrimary, fontSize = 23.sp, fontWeight = FontWeight.Light)
                            }
                        } else {
                            // 左下角：一键相机连拍直达按钮
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(AccentTeal.copy(alpha = 0.16f))
                                    .clickable {
                                        FastCameraPool.schedulePrewarm(ctx, 0L)
                                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                            showCameraOverlay = true
                                        } else {
                                            cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(modifier = Modifier.size(19.dp)) {
                                    val w = size.width
                                    val h = size.height
                                    val sw = 1.8.dp.toPx()
                                    drawRoundRect(
                                        color = AccentTeal,
                                        topLeft = Offset(w * 0.08f, h * 0.24f),
                                        size = Size(w * 0.84f, h * 0.62f),
                                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                        style = Stroke(width = sw)
                                    )
                                    drawRoundRect(
                                        color = AccentTeal,
                                        topLeft = Offset(w * 0.34f, h * 0.10f),
                                        size = Size(w * 0.32f, h * 0.14f),
                                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                                        style = Stroke(width = sw)
                                    )
                                    drawCircle(
                                        color = AccentTeal,
                                        radius = w * 0.18f,
                                        center = Offset(w * 0.50f, h * 0.55f),
                                        style = Stroke(width = sw)
                                    )
                                }
                            }

                            Spacer(Modifier.width(4.dp))

                            // 紧挨相机右边：紧凑小加号（点开弹出悬浮菜单，不再占一整行）
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .clickable { showAttachMenu = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("+", color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Light)
                                }

                                DropdownMenu(
                                    expanded = showAttachMenu,
                                    onDismissRequest = { showAttachMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("🖼 选择图片") },
                                        onClick = {
                                            showAttachMenu = false
                                            imagePicker.launch("image/*")
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("📎 选择文件") },
                                        onClick = {
                                            showAttachMenu = false
                                            filePicker.launch("*/*")
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🎨 实时调字体 / 粗细") },
                                        onClick = {
                                            showAttachMenu = false
                                            showLiveFontPanel = !showLiveFontPanel
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🤖 切换助手") },
                                        onClick = {
                                            showAttachMenu = false
                                            showAssistantDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("⚙ 语音 API 与完整设置") },
                                        onClick = {
                                            showAttachMenu = false
                                            showParamsDialog = true
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(4.dp))

                        if (isVoiceTranscribing) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = AccentBlue
                                )
                                Text(
                                    "正在云端高精度转文字...",
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        } else if (isVoiceListening) {
                            // Gemini 同款 11 格实时动态声波条 + 录制计时
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .padding(horizontal = 6.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (idx in 0 until 11) {
                                    val phase = kotlin.math.sin((voiceWaveTick * 0.65 + idx * 0.85)).toFloat()
                                    val factor = (0.28f + voiceRms * 0.72f) * (0.55f + 0.45f * kotlin.math.abs(phase))
                                    val barH = (5f + factor * 19f).dp
                                    Box(
                                        modifier = Modifier
                                            .width(2.6.dp)
                                            .height(barH)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(TextPrimary)
                                    )
                                }
                                Text(
                                    "${voiceElapsedSec}s",
                                    color = TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            Spacer(Modifier.width(4.dp))

                            // 停止录音按钮（□）：识别后填入输入框可继续修改
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(CardDark)
                                    .clickable { finishVoiceInput(autoSend = false) },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(13.dp)
                                        .border(1.8.dp, TextPrimary, RoundedCornerShape(3.dp))
                                )
                            }

                            Spacer(Modifier.width(6.dp))

                            // 直接发送按钮（↑）：识别完立刻发送给 AI
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(GeminiSendBg)
                                    .clickable { finishVoiceInput(autoSend = true) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "↑",
                                    color = GeminiSendFg,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 36.dp)
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (inputText.isEmpty()) {
                                    Text(
                                        "问问 $activeModel...",
                                        fontSize = 15.sp,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    textStyle = TextStyle(
                                        color = TextPrimary,
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                        fontWeight = toComposeFontWeight(aiBodyFontWeight)
                                    ),
                                    cursorBrush = SolidColor(AccentBlue),
                                    maxLines = 5,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Spacer(Modifier.width(4.dp))

                            // 发送键左侧的 Gemini 同款矢量麦克风按钮
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                            beginVoiceInput()
                                        } else {
                                            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                GeminiMicIcon(color = TextPrimary)
                            }

                            Spacer(Modifier.width(4.dp))

                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isGenerating) {
                                            if (aiIsDarkTheme) Color(0xFF3C2528) else Color(0xFFFDE8E8)
                                        } else {
                                            GeminiSendBg
                                        }
                                    )
                                    .clickable {
                                        if (isGenerating) stopGeneration() else sendUserMessage()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (isGenerating) "■" else "↑",
                                    color = if (isGenerating) AccentRose else GeminiSendFg,
                                    fontSize = if (isGenerating) 14.sp else 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                // 左下角边角：AI 状态红绿灯圆点
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 3.dp, bottom = 3.dp)
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(statusLightColor)
                        .clickable {
                            val msg = when {
                                activeProvider.apiKey.isBlank() -> "当前服务商未配置 API Key（红灯）"
                                isGenerating -> "AI 正在回复中（黄灯）"
                                else -> "就绪：${activeProvider.name} · $activeModel（绿灯）"
                            }
                            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                        }
                )
                // 右下角边角：麦克风红绿灯圆点（绿=已释放，红=录音/转写中）
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 3.dp, bottom = 3.dp)
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(micLightColor)
                        .clickable {
                            val micTip = if (isVoiceListening || isVoiceTranscribing) {
                                "麦克风正在录音/转写中（红灯）"
                            } else {
                                "麦克风已安全释放（绿灯）· 引擎: ${appData.settings.voiceEngine}"
                            }
                            Toast.makeText(ctx, micTip, Toast.LENGTH_SHORT).show()
                        }
                )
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
                        modifier = Modifier.fillMaxSize().nestedScroll(streamScrollConn),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(currentSession.messages, key = { it.id }) { msg ->
                            val isLastMsg = msg.id == currentSession.messages.lastOrNull()?.id
                            ChatMessageCard(
                                msg = msg,
                                showReasoningDetails = appData.settings.showReasoningDetails,
                                isActivelyThinking = isGenerating && isLastMsg && msg.content.isBlank(),
                                reasoningEffort = appData.settings.reasoningEffort,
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
            thinkingEnabled = appData.settings.thinkingEnabled,
            reasoningEffort = appData.settings.reasoningEffort,
            compareEnabled = compareEnabled,
            compareTargets = compareTargets,
            onDismiss = { showModelDialog = false },
            onSelectSingle = { pid, m ->
                updateSession(currentSession.id) { it.copy(providerId = pid, modelName = m) }
            },
            onSelectReasoning = { enabled, eff ->
                persist(
                    appData.copy(
                        settings = appData.settings.copy(
                            thinkingEnabled = enabled,
                            reasoningEffort = eff
                        )
                    )
                )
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

    if (showSyncDialog) {
        SyncSettingsDialog(
            settings = appData.settings,
            onDismiss = { showSyncDialog = false },
            onSaveAndUpload = { nextSettings ->
                val updated = appData.copy(settings = nextSettings)
                persist(updated, fromRemoteSync = true)
                syncEngineRef?.pushToCloudAsync(updated) { msg ->
                    scope.launch(Dispatchers.Main) {
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }
                }
                showSyncDialog = false
            },
            onPullNow = { nextSettings ->
                val updated = appData.copy(settings = nextSettings)
                persist(updated, fromRemoteSync = true)
                syncEngineRef?.pullFromCloudAsync(updated, force = true) { msg ->
                    scope.launch(Dispatchers.Main) {
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    if (showUpdateDialog) {
        AutoUpdateDialog(
            state = updateUiState,
            autoCheckEnabled = appData.settings.autoCheckUpdate,
            pcRelayHost = appData.settings.pcRelayHost,
            onToggleAutoCheck = { enabled ->
                persist(appData.copy(settings = appData.settings.copy(autoCheckUpdate = enabled)), fromRemoteSync = true)
            },
            onSavePcRelayHost = { host ->
                persist(appData.copy(settings = appData.settings.copy(pcRelayHost = host)), fromRemoteSync = true)
            },
            onCheckAndDownloadNow = {
                runAutoUpdateCheck(autoDownloadIfFound = true, openDialogImmediately = true)
            },
            onInstallNow = { apkPath ->
                val ok = AiAutoUpdater.launchSystemInstaller(ctx, apkPath)
                if (!ok) Toast.makeText(ctx, "拉起系统安装界面失败，请检查安装未知应用权限", Toast.LENGTH_LONG).show()
            },
            onDismiss = { showUpdateDialog = false }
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
            onLiveFontWeight = { bw, bdw ->
                persist(appData.copy(settings = appData.settings.copy(bodyFontWeight = bw, boldFontWeight = bdw)))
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

    if (showCameraOverlay) {
        FastMultiCameraOverlay(
            onCancel = { showCameraOverlay = false },
            onConfirm = { newPhotos ->
                pendingAttachments = pendingAttachments + newPhotos
                showCameraOverlay = false
                Toast.makeText(ctx, "已添加 ${newPhotos.size} 张照片", Toast.LENGTH_SHORT).show()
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
    val bottomGlow = if (aiIsDarkTheme) {
        Brush.verticalGradient(
            colors = listOf(Color.Transparent, Color.Transparent, Color(0x181A73E8), Color(0x281A73E8))
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(Color.Transparent, Color.Transparent, Color(0x1AE8F0FE), Color(0x45C2E7FF))
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bottomGlow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "✦",
                style = TextStyle(
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Bold,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF4285F4),
                            Color(0xFF34A853),
                            Color(0xFFFBBC05),
                            Color(0xFFEA4335)
                        )
                    )
                )
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "有什么可以帮你？",
                style = TextStyle(
                    color = TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = toComposeFontWeight(aiBoldFontWeight),
                    shadow = weightBoostShadow(aiBoldFontWeight, TextPrimary)
                )
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (aiIsDarkTheme) CardDark else Color(0xFFF6F8FA))
                    .border(1.dp, BorderDark, RoundedCornerShape(20.dp))
                    .clickable(onClick = onOpenProviders)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    "${provider.name} · $model",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            if (provider.apiKey.isBlank()) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (aiIsDarkTheme) Color(0xFF2B1D0E) else Color(0xFFFEF3C7))
                        .border(1.dp, AccentAmber, RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenProviders)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("尚未配置 ${provider.name} 的 API Key", color = AccentAmber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("点此填入密钥即可开始对话", color = if (aiIsDarkTheme) Color(0xFFFDE68A) else Color(0xFF92400E), fontSize = 11.sp)
                    }
                    Text("去配置 →", color = AccentAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ChatMessageCard(
    msg: ChatMessage,
    showReasoningDetails: Boolean,
    isActivelyThinking: Boolean,
    reasoningEffort: String,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onEditResend: () -> Unit,
    onDelete: () -> Unit
) {
    val isUser = msg.role == "user"
    var expandReasoning by remember(msg.id) { mutableStateOf(false) }
    var showUserActions by remember(msg.id) { mutableStateOf(false) }
    var showAiMore by remember(msg.id) { mutableStateOf(false) }

    if (isUser) {
        // Gemini 风格用户消息：右对齐柔和圆角浅灰气泡，点击展开极简操作
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.End
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardDark)
                    .border(1.dp, AccentBlue.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                    .clickable { showUserActions = !showUserActions }
                    .padding(horizontal = 16.dp, vertical = 11.dp)
            ) {
                if (msg.attachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        msg.attachments.forEach { att ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(BorderDark)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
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
                    style = TextStyle(
                        color = TextPrimary,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        fontWeight = toComposeFontWeight(aiBodyFontWeight),
                        shadow = weightBoostShadow(aiBodyFontWeight, TextPrimary)
                    )
                )
            }
            if (showUserActions) {
                Row(
                    modifier = Modifier.padding(top = 5.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "复制",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { showUserActions = false; onCopy() }
                    )
                    Text(
                        "编辑",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { showUserActions = false; onEditResend() }
                    )
                    Text(
                        "删除",
                        color = AccentRose,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { showUserActions = false; onDelete() }
                    )
                }
            }
        }
    } else {
        // Gemini 风格 AI 回复：无边框纯净排版 + 底部只留「全部复制」与可选「···」
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            if (isActivelyThinking) {
                var thinkPct by remember(msg.id) { mutableIntStateOf(10) }
                val thinkStartMs = remember(msg.id) { System.currentTimeMillis() }
                LaunchedEffect(msg.id, isActivelyThinking) {
                    val expectedSec = when (reasoningEffort) {
                        "none", "minimal" -> 2.5
                        "low" -> 4.5
                        "medium" -> 9.0
                        "high" -> 18.0
                        "xhigh" -> 32.0
                        else -> 8.0
                    }
                    while (isActivelyThinking) {
                        val elapsedSec = (System.currentTimeMillis() - thinkStartMs) / 1000.0
                        val timeCurve = 10.0 + 86.0 * (1.0 - exp(-elapsedSec / expectedSec))
                        val reasonBonus = (msg.reasoning.length / 40.0).coerceAtMost(15.0)
                        val target = (timeCurve + reasonBonus).toInt().coerceIn(10, 99)
                        if (target > thinkPct) thinkPct = target
                        delay(120L)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ReasoningBg)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "思考中 ${thinkPct}%",
                            color = ReasoningTitle,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "完成后自动输出正文",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(BorderDark)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(thinkPct / 100f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(AccentBlue)
                        )
                    }
                }
            }
            // 思考完毕后自动去掉「已思考 100%」，只显示干净正文；需要看详情可在底部「···」按需点开
            if (!isActivelyThinking && expandReasoning && msg.reasoning.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ReasoningBg)
                        .clickable { expandReasoning = false }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "▾ 思考过程（点此收起）",
                        color = ReasoningTitle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        msg.reasoning,
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        lineHeight = 18.5.sp
                    )
                }
            }

            if (msg.content.isNotBlank()) {
                AiMarkdownView(text = msg.content, modifier = Modifier.fillMaxWidth())
            } else if (!isActivelyThinking && msg.reasoning.isBlank()) {
                Text("●", color = TextSecondary, fontSize = 14.sp)
            }

            if (msg.content.isNotBlank()) {
                Row(
                    modifier = Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onCopy),
                        contentAlignment = Alignment.Center
                    ) {
                        GeminiCopyIcon(color = TextPrimary)
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { showAiMore = !showAiMore }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "···",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (showAiMore) {
                        if (showReasoningDetails && msg.reasoning.isNotBlank()) {
                            Text(
                                if (expandReasoning) "隐藏思考" else "查看思考",
                                color = ReasoningTitle,
                                fontSize = 12.sp,
                                modifier = Modifier.clickable {
                                    expandReasoning = !expandReasoning
                                    showAiMore = false
                                }
                            )
                        }
                        Text(
                            "重新生成",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable { showAiMore = false; onRegenerate() }
                        )
                        Text(
                            "删除",
                            color = AccentRose,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable { showAiMore = false; onDelete() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeminiCopyIcon(color: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier = modifier) {
        val strokePx = size.minDimension * 0.105f
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val r = size.minDimension * 0.19f
        // 前方圆角矩形
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.30f, size.height * 0.10f),
            size = Size(size.width * 0.56f, size.height * 0.66f),
            cornerRadius = CornerRadius(r, r),
            style = stroke
        )
        // 后方左/下 L 形圆角轮廓（与截图完全一致的双重叠复制图标）
        val p = Path().apply {
            moveTo(size.width * 0.16f, size.height * 0.32f)
            lineTo(size.width * 0.16f, size.height * 0.78f)
            quadraticTo(
                size.width * 0.16f, size.height * 0.90f,
                size.width * 0.30f, size.height * 0.90f
            )
            lineTo(size.width * 0.62f, size.height * 0.90f)
        }
        drawPath(path = p, color = color, style = stroke)
    }
}

@Composable
private fun GeminiMicIcon(color: Color, modifier: Modifier = Modifier.size(21.dp)) {
    Canvas(modifier = modifier) {
        val sw = size.minDimension * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cx = size.width * 0.5f
        // 麦克风胶囊体
        val capW = size.width * 0.28f
        val capH = size.height * 0.44f
        drawRoundRect(
            color = color,
            topLeft = Offset(cx - capW / 2f, size.height * 0.12f),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(capW / 2f, capW / 2f),
            style = stroke
        )
        // 底部 U 形弧托
        val arcPath = Path().apply {
            moveTo(cx - size.width * 0.28f, size.height * 0.48f)
            quadraticTo(cx - size.width * 0.28f, size.height * 0.72f, cx, size.height * 0.72f)
            quadraticTo(cx + size.width * 0.28f, size.height * 0.72f, cx + size.width * 0.28f, size.height * 0.48f)
        }
        drawPath(path = arcPath, color = color, style = stroke)
        // 支架竖线与底座
        drawLine(
            color = color,
            start = Offset(cx, size.height * 0.72f),
            end = Offset(cx, size.height * 0.87f),
            strokeWidth = sw,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(cx - size.width * 0.16f, size.height * 0.87f),
            end = Offset(cx + size.width * 0.16f, size.height * 0.87f),
            strokeWidth = sw,
            cap = StrokeCap.Round
        )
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

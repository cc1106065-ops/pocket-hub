package com.pockethub.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private val BgDark = Color(0xFF0B1220)
private val CardDark = Color(0xFF151F32)
private val CardBorder = Color(0xFF26354F)
private val AccentCyan = Color(0xFF38BDF8)
private val AccentGreen = Color(0xFF34D399)
private val AccentAmber = Color(0xFFFBBF24)
private val AccentPurple = Color(0xFFA78BFA)
private val AccentRed = Color(0xFFF87171)
private val TextMain = Color(0xFFF1F5F9)
private val TextSub = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HubForegroundService.sync(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentCyan,
                    secondary = AccentGreen,
                    background = BgDark,
                    surface = CardDark,
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    PocketHubRoot()
                }
            }
        }
    }
}

@Composable
private fun PocketHubRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 0 = Home, 1 = AI Chat & Relay, 2 = Glue Server, 3 = LAN File Vault, 4 = 1-Sec LAN Clipboard
    var currentScreen by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    var updateStatus by remember { mutableStateOf("实时监测中（每 15 秒检测新版本）") }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var isUpdating by remember { mutableStateOf(false) }
    var battery by remember { mutableStateOf(NetworkUtils.getBatteryStatus(context)) }

    DisposableEffect(Unit) {
        val listener: () -> Unit = { tick += 1 }
        HubStore.addListener(listener)
        onDispose { HubStore.removeListener(listener) }
    }

    val cfg = remember(tick) { HubStore.loadConfig(context) }
    val channels = remember(tick) { HubStore.loadChannels(context) }
    val apiLogs = remember(tick) { HubStore.loadApiLogs(context) }
    val glueTasks = remember(tick) { HubStore.loadGlueTasks(context) }
    val glueLogs = remember(tick) { HubStore.loadGlueLogs(context) }
    val clips = remember(tick) { HubStore.loadClips(context) }
    val lanIp = remember(tick) { NetworkUtils.getLocalIpAddress() }

    // Keep screen on when in AI Chat mode if enabled
    DisposableEffect(currentScreen, cfg.keepScreenOnAi) {
        val act = context as? Activity
        if (currentScreen == 1 && cfg.keepScreenOnAi) {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Refresh battery status every 15s
    LaunchedEffect(Unit) {
        while (true) {
            battery = NetworkUtils.getBatteryStatus(context)
            delay(15_000L)
        }
    }

    fun triggerUpdateCheck(manual: Boolean) {
        if (isUpdating) return
        scope.launch {
            isUpdating = true
            if (manual) updateStatus = "正在检测最新版本..."
            val res = AppUpdater.checkLatest(cfg.githubRepo, cfg.useChinaMirror)
            res.onSuccess { info ->
                if (info.versionCode > BuildConfig.VERSION_CODE) {
                    if (cfg.autoDownloadPromptInstall || manual) {
                        updateStatus = "发现 v${info.versionName}，高速下载中 0%"
                        val dl = AppUpdater.downloadApk(context, info.apkUrl, cfg.useChinaMirror) { pct ->
                            updateStatus = "高速下载 v${info.versionName}: $pct%"
                        }
                        dl.onSuccess { file ->
                            downloadedApk = file
                            updateStatus = "v${info.versionName} 已就绪，请点继续安装"
                            AppUpdater.installApk(context, file)
                        }.onFailure { err ->
                            updateStatus = "下载重试中: ${err.message?.take(24) ?: "网络波动"}"
                        }
                    } else {
                        updateStatus = "发现新版本 v${info.versionName}，点此下载"
                    }
                } else {
                    updateStatus = "v${BuildConfig.VERSION_NAME} 最新 · 每 ${cfg.updateCheckSeconds}s 实时监测"
                    if (manual) {
                        Toast.makeText(context, "已是最新版本 v${BuildConfig.VERSION_NAME}", Toast.LENGTH_SHORT).show()
                    }
                }
            }.onFailure {
                if (manual) {
                    updateStatus = "暂未检测到新 Release"
                }
            }
            isUpdating = false
        }
    }

    // Ultra-fast continuous polling (default every 15 seconds)
    LaunchedEffect(cfg.autoCheckUpdate, cfg.githubRepo, cfg.updateCheckSeconds) {
        if (!cfg.autoCheckUpdate) return@LaunchedEffect
        delay(1500L)
        while (true) {
            if (downloadedApk == null) {
                triggerUpdateCheck(manual = false)
            }
            delay(cfg.updateCheckSeconds.coerceIn(5, 600) * 1000L)
        }
    }

    when (currentScreen) {
        0 -> HomeSelectorScreen(
            cfg = cfg,
            lanIp = lanIp,
            battery = battery,
            channelsCount = channels.count { it.enabled },
            glueTasksCount = glueTasks.count { it.enabled },
            clipsCount = clips.size,
            updateStatus = updateStatus,
            hasDownloadedApk = downloadedApk != null,
            onCheckOrInstallUpdate = {
                val apk = downloadedApk
                if (apk != null && apk.exists()) {
                    AppUpdater.installApk(context, apk)
                } else {
                    triggerUpdateCheck(manual = true)
                }
            },
            onOpenSettings = { showSettingsDialog = true },
            onToggleApi = { on ->
                HubStore.saveConfig(context, cfg.copy(apiEnabled = on))
                HubForegroundService.sync(context)
            },
            onToggleGlue = { on ->
                HubStore.saveConfig(context, cfg.copy(glueEnabled = on))
                HubForegroundService.sync(context)
            },
            onToggleFile = { on ->
                HubStore.saveConfig(context, cfg.copy(fileEnabled = on))
                HubForegroundService.sync(context)
            },
            onEnterMode = { mode -> currentScreen = mode }
        )
        1 -> ApiRelayModeScreen(
            cfg = cfg,
            lanIp = lanIp,
            channels = channels,
            logs = apiLogs,
            onBack = { currentScreen = 0 },
            onToggleRunning = { on ->
                HubStore.saveConfig(context, cfg.copy(apiEnabled = on))
                HubForegroundService.sync(context)
            },
            onToggleKeepScreen = { on ->
                HubStore.saveConfig(context, cfg.copy(keepScreenOnAi = on))
            }
        )
        2 -> GlueServerModeScreen(
            cfg = cfg,
            tasks = glueTasks,
            logs = glueLogs,
            onBack = { currentScreen = 0 },
            onToggleRunning = { on ->
                HubStore.saveConfig(context, cfg.copy(glueEnabled = on))
                HubForegroundService.sync(context)
            }
        )
        3 -> LanFileVaultScreen(
            cfg = cfg,
            lanIp = lanIp,
            onBack = { currentScreen = 0 },
            onToggleRunning = { on ->
                HubStore.saveConfig(context, cfg.copy(fileEnabled = on))
                HubForegroundService.sync(context)
            }
        )
        4 -> LanClipboardScreen(
            cfg = cfg,
            lanIp = lanIp,
            clips = clips,
            onBack = { currentScreen = 0 }
        )
    }

    if (showSettingsDialog) {
        HubSettingsDialog(
            cfg = cfg,
            onDismiss = { showSettingsDialog = false },
            onSave = { newCfg ->
                HubStore.saveConfig(context, newCfg)
                HubForegroundService.sync(context)
                showSettingsDialog = false
                Toast.makeText(context, "配置已保存", Toast.LENGTH_SHORT).show()
            },
            onCheckUpdateNow = {
                showSettingsDialog = false
                triggerUpdateCheck(manual = true)
            }
        )
    }
}

@Composable
private fun HomeSelectorScreen(
    cfg: HubConfig,
    lanIp: String,
    battery: BatteryStatus,
    channelsCount: Int,
    glueTasksCount: Int,
    clipsCount: Int,
    updateStatus: String,
    hasDownloadedApk: Boolean,
    onCheckOrInstallUpdate: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleApi: (Boolean) -> Unit,
    onToggleGlue: (Boolean) -> Unit,
    onToggleFile: (Boolean) -> Unit,
    onEnterMode: (Int) -> Unit
) {
    val context = LocalContext.current
    val vaultDir = remember { NetworkUtils.getVaultDir(context) }
    val (availBytes, _) = remember(cfg.fileEnabled) { NetworkUtils.getStorageInfo(vaultDir) }
    val fileCount = remember(cfg.fileEnabled) { vaultDir.listFiles()?.size ?: 0 }
    val isHot = battery.tempC >= cfg.batteryAlertTempC

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("极客中枢 PocketHub", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · $lanIp · 电量 ${battery.levelPct}% · ${battery.tempC}°C${if (battery.isCharging) " 充电" else ""}",
                    fontSize = 12.sp,
                    color = if (isHot) AccentRed else AccentCyan
                )
            }
            OutlinedButton(
                onClick = onOpenSettings,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("设置/保活", fontSize = 12.sp, color = TextMain)
            }
        }

        // Fast Real-time OTA Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (hasDownloadedApk) Color(0xFF064E3B) else CardDark)
                .border(1.dp, if (hasDownloadedApk) AccentGreen else CardBorder, RoundedCornerShape(12.dp))
                .clickable { onCheckOrInstallUpdate() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (hasDownloadedApk) "新版本已下好，点此继续安装" else "多线路高速实时自动更新",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasDownloadedApk) AccentGreen else TextMain
                )
                Text(text = updateStatus, fontSize = 12.sp, color = TextSub)
            }
            Text(
                text = if (hasDownloadedApk) "安装 →" else "立刻查",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AccentCyan
            )
        }

        // Mode 1: AI Relay & Always-On Gemini/DeepSeek Chat
        ModeCard(
            badge = "模式一 · AI 科研挂机",
            title = "Gemini + DeepSeek 聚合中转 & 聊天",
            subtitle = "支持 Google Gemini 原生 + DeepSeek / 一折站，内置科研/润色/代码角色，支持屏幕常亮随时提问",
            statusLine = if (cfg.apiEnabled) "运行中 · http://$lanIp:${cfg.apiPort} · $channelsCount 条通道"
            else "未启动 · $channelsCount 条通道 · 点击直接聊天/配置",
            accent = AccentCyan,
            enabled = cfg.apiEnabled,
            onToggle = onToggleApi,
            onClick = { onEnterMode(1) }
        )

        // Bonus Quick Card: 1-Sec Cross-Device LAN Clipboard
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardDark)
                .border(1.dp, AccentPurple.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                .clickable { onEnterMode(4) }
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("跨设备 1 秒剪贴板同步", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AccentPurple)
                Text(
                    text = "手机/电脑/平板秒传文字和链接 · 网页 http://$lanIp:${cfg.apiPort}/clip · $clipsCount 条",
                    fontSize = 12.sp,
                    color = TextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text("打开 →", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentPurple)
        }

        // Mode 2: Glue Automation Server
        ModeCard(
            badge = "模式二 · 自动化胶水",
            title = "24 小时监控与定时任务引擎",
            subtitle = "自动盯 GitHub 编译绿勾、监控网站接口、定时发 Webhook 通知",
            statusLine = if (cfg.glueEnabled) "运行中 · $glueTasksCount 个任务巡检中"
            else "未启动 · $glueTasksCount 个任务就绪",
            accent = AccentAmber,
            enabled = cfg.glueEnabled,
            onToggle = onToggleGlue,
            onClick = { onEnterMode(2) }
        )

        // Mode 3: LAN File Vault
        ModeCard(
            badge = "模式三 · 局域网秒传",
            title = "机身 32GB 零限速文件库",
            subtitle = "免内存卡，电脑/主力机浏览器打开拖拽秒传，传 APK 还能本机一键安装",
            statusLine = if (cfg.fileEnabled) "运行中 · http://$lanIp:${cfg.filePort} · 剩 ${NetworkUtils.formatBytes(availBytes)}"
            else "未启动 · $fileCount 个文件 · 剩 ${NetworkUtils.formatBytes(availBytes)}",
            accent = AccentGreen,
            enabled = cfg.fileEnabled,
            onToggle = onToggleFile,
            onClick = { onEnterMode(3) }
        )
    }
}

@Composable
private fun ModeCard(
    badge: String,
    title: String,
    subtitle: String,
    statusLine: String,
    accent: Color,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardDark)
            .border(1.dp, if (enabled) accent.copy(alpha = 0.7f) else CardBorder, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(badge, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (enabled) AccentGreen else TextSub.copy(alpha = 0.4f))
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedThumbColor = BgDark, checkedTrackColor = accent)
            )
        }
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text(subtitle, fontSize = 12.sp, color = TextSub, lineHeight = 17.sp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(BgDark)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = statusLine,
                fontSize = 12.sp,
                color = if (enabled) accent else TextSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text("进入 →", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = accent)
        }
    }
}

// ============================================================================
// Mode 1: Gemini + DeepSeek AI Chat & Relay Screen
// ============================================================================
@Composable
private fun ApiRelayModeScreen(
    cfg: HubConfig,
    lanIp: String,
    channels: List<ApiChannel>,
    logs: List<ApiLogEntry>,
    onBack: () -> Unit,
    onToggleRunning: (Boolean) -> Unit,
    onToggleKeepScreen: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var subTab by remember { mutableIntStateOf(0) }
    var selectedRole by remember { mutableStateOf("科研助手") }
    var selectedModel by remember { mutableStateOf("auto") }
    var chatMessages by remember {
        mutableStateOf(
            listOf(
                ChatMessage("assistant", "已就绪！点上方「通道」可一键添加 Google Gemini 或 DeepSeek 一折站。本页面支持屏幕常亮挂机，随时随手提问。")
            )
        )
    }
    var inputText by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var editingChannel by remember { mutableStateOf<ApiChannel?>(null) }
    var showAddChannel by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 大厅", color = AccentCyan) }
            Text("AI 科研 & 中转站", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (cfg.keepScreenOnAi) "常亮开" else "常亮关",
                    fontSize = 11.sp,
                    color = if (cfg.keepScreenOnAi) AccentAmber else TextSub,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CardDark)
                        .clickable { onToggleKeepScreen(!cfg.keepScreenOnAi) }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
                Switch(checked = cfg.apiEnabled, onCheckedChange = onToggleRunning)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("直接聊天", "通道 (${channels.size})", "局域网 & 日志").forEachIndexed { idx, label ->
                val selected = subTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) AccentCyan else CardDark)
                        .clickable { subTab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (selected) BgDark else TextMain)
                }
            }
        }

        when (subTab) {
            0 -> {
                // Role & Model selector bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PromptPresets.roles.forEach { (roleName, _) ->
                        val sel = selectedRole == roleName
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) AccentPurple else CardDark)
                                .clickable { selectedRole = roleName }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(roleName, fontSize = 11.sp, color = if (sel) BgDark else TextMain, fontWeight = FontWeight.Medium)
                        }
                    }
                    val modelChoices = listOf("auto") + channels.filter { it.enabled }.map { it.defaultModel }.distinct()
                    modelChoices.forEach { m ->
                        val sel = selectedModel == m
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) AccentGreen else CardDark)
                                .clickable { selectedModel = m }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(if (m == "auto") "自动模型" else m, fontSize = 11.sp, color = if (sel) BgDark else TextSub)
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(chatMessages) { msg ->
                        val isUser = msg.role == "user"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isUser) Color(0xFF0284C7) else CardDark)
                                    .border(1.dp, if (isUser) Color.Transparent else CardBorder, RoundedCornerShape(14.dp))
                                    .clickable {
                                        clipboard.setText(AnnotatedString(msg.content))
                                        Toast.makeText(context, "已复制该条回复", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(12.dp)
                            ) {
                                Text(msg.content, color = TextMain, fontSize = 14.sp, lineHeight = 20.sp)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("问 Gemini / DeepSeek...", fontSize = 13.sp) },
                        modifier = Modifier.weight(1f),
                        maxLines = 3
                    )
                    Button(
                        enabled = !sending && inputText.isNotBlank(),
                        onClick = {
                            val q = inputText.trim()
                            inputText = ""
                            val updated = chatMessages + ChatMessage("user", q)
                            chatMessages = updated
                            sending = true
                            scope.launch {
                                val res = ApiRelayServer.directChat(
                                    context = context,
                                    messages = updated.filter { it.role != "system" },
                                    model = selectedModel,
                                    systemPrompt = PromptPresets.systemPromptFor(selectedRole)
                                )
                                val reply = res.getOrElse { "请求出错：${it.message}" }
                                chatMessages = chatMessages + ChatMessage("assistant", reply)
                                sending = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                    ) {
                        Text(if (sending) "..." else "发送", color = BgDark, fontWeight = FontWeight.Bold)
                    }
                }
            }
            1 -> {
                // Quick 1-tap Presets for Google Gemini & DeepSeek!
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            editingChannel = ApiChannel(
                                name = "Google Gemini 科研",
                                protocol = "GEMINI",
                                baseUrl = "https://generativelanguage.googleapis.com",
                                apiKey = "",
                                defaultModel = "gemini-2.5-flash"
                            )
                            showAddChannel = true
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)
                    ) {
                        Text("+ 加 Gemini", color = BgDark, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            editingChannel = ApiChannel(
                                name = "DeepSeek 一折站",
                                protocol = "OPENAI",
                                baseUrl = "https://api.deepseek.com",
                                apiKey = "",
                                defaultModel = "deepseek-chat"
                            )
                            showAddChannel = true
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                    ) {
                        Text("+ 加 DeepSeek/中转", color = BgDark, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                if (channels.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("点上方按钮一键添加 Google Gemini 或 DeepSeek API Key", color = TextSub, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(channels, key = { it.id }) { ch ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(CardDark)
                                    .border(1.dp, CardBorder, RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${ch.name} [${ch.protocol}]", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextMain)
                                    Switch(
                                        checked = ch.enabled,
                                        onCheckedChange = { on ->
                                            HubStore.saveChannels(context, channels.map { if (it.id == ch.id) it.copy(enabled = on) else it })
                                        }
                                    )
                                }
                                Text("模型: ${ch.defaultModel} · 请求 ${ch.totalRequests} 次", fontSize = 12.sp, color = AccentCyan)
                                Text("地址: ${ch.baseUrl}", fontSize = 11.sp, color = TextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = {
                                        editingChannel = ch
                                        showAddChannel = true
                                    }) { Text("编辑", fontSize = 12.sp) }
                                    OutlinedButton(onClick = {
                                        HubStore.saveChannels(context, channels.filterNot { it.id == ch.id })
                                    }) { Text("删除", fontSize = 12.sp, color = AccentRed) }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                val webUrl = "http://$lanIp:${cfg.apiPort}"
                val apiBase = "http://$lanIp:${cfg.apiPort}/v1"
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardDark)
                        .border(1.dp, AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("网页聊天 + 剪贴板地址", fontSize = 11.sp, color = TextSub)
                            Text(webUrl, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AccentCyan)
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(webUrl))
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        }) { Text("复制", color = AccentGreen) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("OpenAI 兼容聚合网关 (Gemini/DeepSeek 通用)", fontSize = 11.sp, color = TextSub)
                            Text(apiBase, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AccentGreen)
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(apiBase))
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        }) { Text("复制", color = AccentGreen) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(logs) { log ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${log.channelName} · ${log.model}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                                Text("${HubStore.formatTime(log.timestamp)} · ${log.summary}", fontSize = 11.sp, color = if (log.statusCode in 200..299) AccentGreen else AccentRed)
                            }
                            Text("${log.latencyMs}ms", fontSize = 11.sp, color = TextSub)
                        }
                    }
                }
            }
        }
    }

    if (showAddChannel && editingChannel != null) {
        ChannelEditDialog(
            initial = editingChannel!!,
            onDismiss = { showAddChannel = false },
            onSave = { saved ->
                val exists = channels.any { it.id == saved.id }
                val next = if (exists) channels.map { if (it.id == saved.id) saved else it } else channels + saved
                HubStore.saveChannels(context, next)
                showAddChannel = false
            }
        )
    }
}

@Composable
private fun ChannelEditDialog(
    initial: ApiChannel,
    onDismiss: () -> Unit,
    onSave: (ApiChannel) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var protocol by remember { mutableStateOf(initial.protocol) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var model by remember { mutableStateOf(initial.defaultModel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配置 AI 通道") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("GEMINI" to "Google Gemini", "OPENAI" to "DeepSeek / OpenAI").forEach { (p, label) ->
                        val sel = protocol == p
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) AccentCyan else BgDark)
                                .clickable {
                                    protocol = p
                                    if (p == "GEMINI") {
                                        if (baseUrl.contains("deepseek")) baseUrl = "https://generativelanguage.googleapis.com"
                                        if (model.contains("deepseek")) model = "gemini-2.5-flash"
                                    } else {
                                        if (baseUrl.contains("googleapis")) baseUrl = "https://api.deepseek.com"
                                        if (model.contains("gemini")) model = "deepseek-chat"
                                    }
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) BgDark else TextMain)
                        }
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名称") })
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("接口地址 (Base URL)") })
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key") })
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("模型名 (如 gemini-2.5-flash / deepseek-chat)") })
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    initial.copy(
                        name = name.ifBlank { "AI通道" },
                        protocol = protocol,
                        baseUrl = baseUrl.trim(),
                        apiKey = apiKey.trim(),
                        defaultModel = model.trim().ifBlank { if (protocol == "GEMINI") "gemini-2.5-flash" else "deepseek-chat" }
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ============================================================================
// Mode 4: Cross-Device 1-Second LAN Clipboard Screen
// ============================================================================
@Composable
private fun LanClipboardScreen(
    cfg: HubConfig,
    lanIp: String,
    clips: List<ClipItem>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var draft by remember { mutableStateOf("") }
    val clipUrl = "http://$lanIp:${cfg.apiPort}/clip"

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回大厅", color = AccentPurple) }
            Text("跨设备 1 秒剪贴板", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextMain)
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(clipUrl))
                Toast.makeText(context, "已复制剪贴板网址", Toast.LENGTH_SHORT).show()
            }) { Text("复制网址", color = AccentCyan, fontSize = 12.sp) }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardDark)
                .border(1.dp, AccentPurple.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("电脑/主力机/平板浏览器打开：$clipUrl", fontSize = 12.sp, color = AccentPurple)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val txt = clipboard.getText()?.text?.trim() ?: ""
                        if (txt.isNotEmpty()) {
                            HubStore.addClip(context, txt, "华为手机剪贴板")
                            Toast.makeText(context, "已 1 秒同步到所有设备！", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "本机剪贴板为空", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)
                ) {
                    Text("一键把本机剪贴板传给电脑", color = BgDark, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("或直接输入文字/链接发送...", fontSize = 12.sp) },
                    modifier = Modifier.weight(1f),
                    maxLines = 2
                )
                Button(
                    enabled = draft.isNotBlank(),
                    onClick = {
                        HubStore.addClip(context, draft.trim(), "华为手机")
                        draft = ""
                    }
                ) { Text("发送", fontSize = 12.sp) }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(clips, key = { it.id }) { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardDark)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(item.text, fontSize = 14.sp, color = TextMain)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${item.source} · ${HubStore.formatTime(item.timestamp)}", fontSize = 11.sp, color = TextSub)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(item.text))
                                Toast.makeText(context, "已复制到本机剪贴板", Toast.LENGTH_SHORT).show()
                            }) { Text("复制", color = AccentGreen, fontSize = 12.sp) }
                            TextButton(onClick = { HubStore.deleteClip(context, item.id) }) {
                                Text("删除", color = AccentRed, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// Mode 2: Glue Automation Server Screen
// ============================================================================
@Composable
private fun GlueServerModeScreen(
    cfg: HubConfig,
    tasks: List<GlueTask>,
    logs: List<GlueLogEntry>,
    onBack: () -> Unit,
    onToggleRunning: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var showAddTask by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回大厅", color = AccentAmber) }
            Text("自动化胶水服务器", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Switch(checked = cfg.glueEnabled, onCheckedChange = onToggleRunning)
        }

        Button(
            onClick = { showAddTask = true },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentAmber)
        ) {
            Text("+ 新增定时监控 / Webhook 任务", color = BgDark, fontWeight = FontWeight.Bold)
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(tasks, key = { it.id }) { task ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardDark)
                        .border(1.dp, CardBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(task.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextMain)
                            Text("${task.type} · 每 ${task.intervalMinutes} 分钟", fontSize = 11.sp, color = AccentAmber)
                        }
                        Switch(
                            checked = task.enabled,
                            onCheckedChange = { on ->
                                HubStore.saveGlueTasks(context, tasks.map { if (it.id == task.id) it.copy(enabled = on) else it })
                            }
                        )
                    }
                    Text("状态: ${task.lastStatus}", fontSize = 12.sp, color = TextSub)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            if (!cfg.glueEnabled) {
                                HubStore.saveConfig(context, cfg.copy(glueEnabled = true))
                                HubForegroundService.sync(context)
                            }
                            HubForegroundService.instance?.runGlueTaskNow(task.id)
                            Toast.makeText(context, "已触发：${task.name}", Toast.LENGTH_SHORT).show()
                        }) { Text("立即跑一次", fontSize = 12.sp) }
                        OutlinedButton(onClick = {
                            HubStore.saveGlueTasks(context, tasks.filterNot { it.id == task.id })
                        }) { Text("删除", fontSize = 12.sp, color = AccentRed) }
                    }
                }
            }
        }
    }

    if (showAddTask) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("HTTP_CHECK") }
        var url by remember { mutableStateOf("https://") }
        var interval by remember { mutableStateOf("5") }
        var bodyJson by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddTask = false },
            title = { Text("新增自动化任务") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("GITHUB_ACTIONS" to "GitHub编译", "HTTP_CHECK" to "接口监控", "WEBHOOK_POST" to "定时推送").forEach { (k, label) ->
                            val sel = type == k
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) AccentAmber else BgDark)
                                    .clickable { type = k }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(label, fontSize = 11.sp, color = if (sel) BgDark else TextMain)
                            }
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("任务名称") })
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("目标 URL") })
                    OutlinedTextField(value = interval, onValueChange = { interval = it }, label = { Text("间隔 (分钟)") })
                    if (type == "WEBHOOK_POST") {
                        OutlinedTextField(value = bodyJson, onValueChange = { bodyJson = it }, label = { Text("POST JSON") })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val t = GlueTask(
                        name = name.ifBlank { "监控任务" },
                        type = type,
                        url = url.trim(),
                        bodyJson = bodyJson,
                        intervalMinutes = interval.toIntOrNull()?.coerceAtLeast(1) ?: 5
                    )
                    HubStore.saveGlueTasks(context, tasks + t)
                    showAddTask = false
                }) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showAddTask = false }) { Text("取消") } }
        )
    }
}

// ============================================================================
// Mode 3: LAN File Vault Screen (with 1-tap APK install!)
// ============================================================================
@Composable
private fun LanFileVaultScreen(
    cfg: HubConfig,
    lanIp: String,
    onBack: () -> Unit,
    onToggleRunning: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val vaultDir = remember { NetworkUtils.getVaultDir(context) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val files = remember(refreshTick) {
        vaultDir.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }) ?: emptyList()
    }
    val (avail, total) = remember(refreshTick) { NetworkUtils.getStorageInfo(vaultDir) }
    val vaultUrl = "http://$lanIp:${cfg.filePort}"

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回大厅", color = AccentGreen) }
            Text("局域网秒传文件库", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Switch(checked = cfg.fileEnabled, onCheckedChange = onToggleRunning)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardDark)
                .border(1.dp, AccentGreen.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("同一 Wi-Fi 下浏览器打开即可不限速秒传（传 APK 可在下方点安装）：", fontSize = 12.sp, color = TextSub)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(vaultUrl, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AccentGreen)
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(vaultUrl))
                        Toast.makeText(context, "已复制网址", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen)
                ) { Text("复制", color = BgDark, fontWeight = FontWeight.Bold) }
            }
            Text("机身内置存储 · 剩余 ${NetworkUtils.formatBytes(avail)} / 共 ${NetworkUtils.formatBytes(total)}", fontSize = 12.sp, color = TextSub)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("已存文件 (${files.size})", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            TextButton(onClick = { refreshTick++ }) { Text("刷新", color = AccentCyan) }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.absolutePath }) { f ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardDark).padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text((if (f.isDirectory) "📁 " else "📄 ") + f.name, fontSize = 14.sp, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (f.isDirectory) "文件夹" else NetworkUtils.formatBytes(f.length()), fontSize = 11.sp, color = TextSub)
                    }
                    Row {
                        if (!f.isDirectory && f.name.endsWith(".apk", ignoreCase = true)) {
                            TextButton(onClick = { AppUpdater.installApk(context, f) }) {
                                Text("安装", color = AccentGreen, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = {
                            f.deleteRecursively()
                            refreshTick++
                        }) { Text("删除", color = AccentRed, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

// ============================================================================
// Settings & 24h Battery Guard / Real-time Update Dialog
// ============================================================================
@Composable
private fun HubSettingsDialog(
    cfg: HubConfig,
    onDismiss: () -> Unit,
    onSave: (HubConfig) -> Unit,
    onCheckUpdateNow: () -> Unit
) {
    val context = LocalContext.current
    var repo by remember { mutableStateOf(cfg.githubRepo) }
    var checkSec by remember { mutableStateOf(cfg.updateCheckSeconds.toString()) }
    var tempLimit by remember { mutableStateOf(cfg.batteryAlertTempC.toInt().toString()) }
    var mirror by remember { mutableStateOf(cfg.useChinaMirror) }
    var autoCheck by remember { mutableStateOf(cfg.autoCheckUpdate) }
    var autoInstall by remember { mutableStateOf(cfg.autoDownloadPromptInstall) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置 · 实时更新与电池保护") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("GitHub 更新仓库") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = checkSec, onValueChange = { checkSec = it }, label = { Text("检测间隔(秒)") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = tempLimit, onValueChange = { tempLimit = it }, label = { Text("高温报警(°C)") }, modifier = Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("多线路国内镜像加速", fontSize = 13.sp)
                    Switch(checked = mirror, onCheckedChange = { mirror = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("实时监测新版本", fontSize = 13.sp)
                    Switch(checked = autoCheck, onCheckedChange = { autoCheck = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("自动下载并弹继续安装", fontSize = 13.sp)
                    Switch(checked = autoInstall, onCheckedChange = { autoInstall = it })
                }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }.onFailure {
                                runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                            }
                        }
                    }
                ) { Text("华为 EMUI 忽略电池优化（24h 保活）", fontSize = 12.sp) }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = onCheckUpdateNow) {
                    Text("立即检查更新", fontSize = 12.sp, color = AccentCyan)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    cfg.copy(
                        githubRepo = repo.trim().ifEmpty { "cc1106065-ops/pocket-hub" },
                        updateCheckSeconds = checkSec.toIntOrNull()?.coerceIn(5, 600) ?: 15,
                        batteryAlertTempC = tempLimit.toFloatOrNull()?.coerceIn(35f, 55f) ?: 42f,
                        useChinaMirror = mirror,
                        autoCheckUpdate = autoCheck,
                        autoDownloadPromptInstall = autoInstall
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

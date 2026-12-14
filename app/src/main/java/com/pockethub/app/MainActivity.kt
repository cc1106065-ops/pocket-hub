package com.pockethub.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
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

    // 0 = Home Mode Selector, 1 = API Relay & Chat, 2 = Glue Automation, 3 = LAN File Vault
    var currentScreen by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    // OTA Auto-Updater State
    var updateStatus by remember { mutableStateOf("自动检测更新已开启") }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var pendingRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var isUpdating by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = { tick++ }
        HubStore.addListener(listener)
        onDispose { HubStore.removeListener(listener) }
    }

    val cfg = remember(tick) { HubStore.loadConfig(context) }
    val channels = remember(tick) { HubStore.loadChannels(context) }
    val apiLogs = remember(tick) { HubStore.loadApiLogs(context) }
    val glueTasks = remember(tick) { HubStore.loadGlueTasks(context) }
    val glueLogs = remember(tick) { HubStore.loadGlueLogs(context) }
    val lanIp = remember(tick) { NetworkUtils.getLocalIpAddress() }

    fun triggerUpdateCheck(manual: Boolean) {
        if (isUpdating) return
        scope.launch {
            isUpdating = true
            if (manual) updateStatus = "正在检测最新版本..."
            val res = AppUpdater.checkLatest(cfg.githubRepo, cfg.useChinaMirror)
            res.onSuccess { info ->
                if (info.versionCode > BuildConfig.VERSION_CODE) {
                    pendingRelease = info
                    if (cfg.autoDownloadPromptInstall || manual) {
                        updateStatus = "发现 v${info.versionName}，自动下载中 0%"
                        val dl = AppUpdater.downloadApk(context, info.apkUrl, cfg.useChinaMirror) { pct ->
                            updateStatus = "自动下载 v${info.versionName}: $pct%"
                        }
                        dl.onSuccess { file ->
                            downloadedApk = file
                            updateStatus = "v${info.versionName} 已就绪，请点继续安装"
                            AppUpdater.installApk(context, file)
                        }.onFailure { err ->
                            updateStatus = "下载失败: ${err.message?.take(28) ?: "网络错误"}"
                        }
                    } else {
                        updateStatus = "发现新版本 v${info.versionName}，点此下载"
                    }
                } else {
                    updateStatus = "当前 v${BuildConfig.VERSION_NAME} 已是最新"
                    if (manual) {
                        Toast.makeText(context, "已是最新版本 v${BuildConfig.VERSION_NAME}", Toast.LENGTH_SHORT).show()
                    }
                }
            }.onFailure {
                if (manual) {
                    updateStatus = "检测失败，请确认仓库已编译发布"
                    Toast.makeText(context, "暂未检测到 Release，推送代码编译后即可自动更新", Toast.LENGTH_SHORT).show()
                }
            }
            isUpdating = false
        }
    }

    // Continuous background update check every 3 minutes
    LaunchedEffect(cfg.autoCheckUpdate, cfg.githubRepo) {
        if (!cfg.autoCheckUpdate) return@LaunchedEffect
        delay(2500L)
        while (true) {
            triggerUpdateCheck(manual = false)
            delay(180_000L)
        }
    }

    when (currentScreen) {
        0 -> HomeSelectorScreen(
            cfg = cfg,
            lanIp = lanIp,
            channelsCount = channels.count { it.enabled },
            glueTasksCount = glueTasks.count { it.enabled },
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
    channelsCount: Int,
    glueTasksCount: Int,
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
    val (availBytes, totalBytes) = remember(cfg.fileEnabled) { NetworkUtils.getStorageInfo(vaultDir) }
    val fileCount = remember(cfg.fileEnabled) { vaultDir.listFiles()?.size ?: 0 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "极客中枢 PocketHub",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · 局域网 IP: $lanIp",
                    fontSize = 13.sp,
                    color = AccentCyan
                )
            }
            OutlinedButton(
                onClick = onOpenSettings,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("设置/保活", fontSize = 13.sp, color = TextMain)
            }
        }

        // Auto-Update Status Bar (Non-root continuous check + auto download + prompt install)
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
                    text = if (hasDownloadedApk) "新版本已下载，点此继续安装" else "免 Root 自动更新监测",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasDownloadedApk) AccentGreen else TextMain
                )
                Text(text = updateStatus, fontSize = 12.sp, color = TextSub)
            }
            Text(
                text = if (hasDownloadedApk) "安装 →" else "检查",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AccentCyan
            )
        }

        Text(
            text = "选择运行模式（支持同时开启，后台常驻保活）",
            fontSize = 13.sp,
            color = TextSub,
            modifier = Modifier.padding(top = 2.dp)
        )

        // Mode 1 Card: AI API Relay & Chat
        ModeCard(
            badge = "模式一",
            title = "私人 AI API 聚合中转站 & 聊天",
            subtitle = "接入 DeepSeek / 一折站，支持手机直接聊天 + 局域网网页聊天 + 自动故障切换",
            statusLine = if (cfg.apiEnabled) "运行中 · http://$lanIp:${cfg.apiPort} · 已启用 $channelsCount 条通道"
            else "未启动 · 已启用 $channelsCount 条通道 · 点击进入配置/聊天",
            accent = AccentCyan,
            enabled = cfg.apiEnabled,
            onToggle = onToggleApi,
            onClick = { onEnterMode(1) }
        )

        // Mode 2 Card: Glue Automation Server
        ModeCard(
            badge = "模式二",
            title = "自动化胶水服务器",
            subtitle = "24 小时自动盯 GitHub 编译绿勾、监控 API 存活、定时发 Webhook 通知",
            statusLine = if (cfg.glueEnabled) "运行中 · $glueTasksCount 个定时任务巡检中"
            else "未启动 · $glueTasksCount 个预设任务就绪 · 点击进入管理",
            accent = AccentAmber,
            enabled = cfg.glueEnabled,
            onToggle = onToggleGlue,
            onClick = { onEnterMode(2) }
        )

        // Mode 3 Card: LAN File Vault
        ModeCard(
            badge = "模式三",
            title = "局域网秒传文件库（机身存储）",
            subtitle = "无需内存卡，直接用机身 32GB 空间！电脑/主力机浏览器打开即可零限速秒传",
            statusLine = if (cfg.fileEnabled) "运行中 · http://$lanIp:${cfg.filePort} · 剩余 ${NetworkUtils.formatBytes(availBytes)}"
            else "未启动 · 已有 $fileCount 个文件 · 剩余 ${NetworkUtils.formatBytes(availBytes)}",
            accent = AccentGreen,
            enabled = cfg.fileEnabled,
            onToggle = onToggleFile,
            onClick = { onEnterMode(3) }
        )

        Text(
            text = "提示：EMUI 手机请在「设置/保活」里允许后台运行，即可 24 小时挂机当微型服务器。",
            fontSize = 12.sp,
            color = TextSub,
            modifier = Modifier.padding(top = 4.dp)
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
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

        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text(subtitle, fontSize = 13.sp, color = TextSub, lineHeight = 18.sp)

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
// Mode 1: AI API Relay & Chat Screen
// ============================================================================
@Composable
private fun ApiRelayModeScreen(
    cfg: HubConfig,
    lanIp: String,
    channels: List<ApiChannel>,
    logs: List<ApiLogEntry>,
    onBack: () -> Unit,
    onToggleRunning: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var subTab by remember { mutableIntStateOf(0) } // 0=直接聊天, 1=通道管理, 2=接入地址与日志
    var chatMessages by remember {
        mutableStateOf(
            listOf(
                ChatMessage("assistant", "你好！先去「通道管理」填入你的 DeepSeek 或一折中转站 Base URL 和 API Key，然后就能直接在这里聊天，也能让家里电脑浏览器连进来用。")
            )
        )
    }
    var inputText by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var editingChannel by remember { mutableStateOf<ApiChannel?>(null) }
    var showAddChannel by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        // Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回大厅", color = AccentCyan) }
            Text("AI API 中转站", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Switch(
                checked = cfg.apiEnabled,
                onCheckedChange = onToggleRunning,
                colors = SwitchDefaults.colors(checkedThumbColor = BgDark, checkedTrackColor = AccentCyan)
            )
        }

        // Sub-tabs
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("直接聊天", "通道 (${channels.size})", "局域网地址 & 日志").forEachIndexed { idx, label ->
                val selected = subTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) AccentCyan else CardDark)
                        .clickable { subTab = idx }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) BgDark else TextMain
                    )
                }
            }
        }

        when (subTab) {
            0 -> {
                // Native Chat UI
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
                                    .border(
                                        1.dp,
                                        if (isUser) Color.Transparent else CardBorder,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .padding(12.dp)
                            ) {
                                Text(msg.content, color = TextMain, fontSize = 14.sp, lineHeight = 20.sp)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("直接问 DeepSeek 问题...", fontSize = 13.sp) },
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
                                val res = ApiRelayServer.directChat(context, updated.filter { it.role != "system" })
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
                // Channel Management
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            editingChannel = ApiChannel(
                                name = "DeepSeek 一折通道",
                                baseUrl = "https://api.deepseek.com",
                                apiKey = "",
                                defaultModel = "deepseek-chat"
                            )
                            showAddChannel = true
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                    ) {
                        Text("+ 添加 API 通道", color = BgDark, fontWeight = FontWeight.Bold)
                    }
                }

                if (channels.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "还没有 API 通道
点上方按钮填入你的 DeepSeek 或一折中转站 Key 即可",
                            color = TextSub,
                            fontSize = 14.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(channels, key = { it.id }) { ch ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(CardDark)
                                    .border(1.dp, CardBorder, RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(ch.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextMain)
                                    Switch(
                                        checked = ch.enabled,
                                        onCheckedChange = { on ->
                                            HubStore.saveChannels(context, channels.map { if (it.id == ch.id) it.copy(enabled = on) else it })
                                        }
                                    )
                                }
                                Text("地址: ${ch.baseUrl}", fontSize = 12.sp, color = TextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("默认模型: ${ch.defaultModel} · 请求 ${ch.totalRequests} 次 · Tokens ${ch.totalTokens}", fontSize = 12.sp, color = AccentCyan)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                // LAN Endpoints & Request Logs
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
                    Text("同一 Wi-Fi 下其他设备直接连接：", fontSize = 13.sp, color = TextSub)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("网页聊天地址", fontSize = 11.sp, color = TextSub)
                            Text(webUrl, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AccentCyan)
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(webUrl))
                            Toast.makeText(context, "已复制网页聊天地址", Toast.LENGTH_SHORT).show()
                        }) { Text("复制", color = AccentGreen) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("OpenAI 兼容接口地址 (Key 随便填)", fontSize = 11.sp, color = TextSub)
                            Text(apiBase, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AccentGreen)
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(apiBase))
                            Toast.makeText(context, "已复制 API Base URL", Toast.LENGTH_SHORT).show()
                        }) { Text("复制", color = AccentGreen) }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("最近调用日志 (${logs.size})", fontSize = 13.sp, color = TextSub)
                Spacer(Modifier.height(6.dp))

                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(logs) { log ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(CardDark)
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${log.channelName} · ${log.model}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                                Text("${HubStore.formatTime(log.timestamp)} · ${log.summary}", fontSize = 11.sp, color = if (log.statusCode in 200..299) AccentGreen else AccentRed)
                            }
                            Text("${log.latencyMs}ms
${log.tokens} tok", fontSize = 11.sp, color = TextSub)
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
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var model by remember { mutableStateOf(initial.defaultModel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配置 AI API 通道") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("通道名称 (如 DeepSeek 一折站)") })
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("API 地址 (Base URL)") })
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key (sk-开头)") })
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("默认模型名 (如 deepseek-chat)") })
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(initial.copy(name = name.ifBlank { "AI通道" }, baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), defaultModel = model.trim().ifBlank { "deepseek-chat" }))
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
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
            Switch(
                checked = cfg.glueEnabled,
                onCheckedChange = onToggleRunning,
                colors = SwitchDefaults.colors(checkedThumbColor = BgDark, checkedTrackColor = AccentAmber)
            )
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(task.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextMain)
                            Text("类型: ${task.type} · 每 ${task.intervalMinutes} 分钟", fontSize = 11.sp, color = AccentAmber)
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
                            Toast.makeText(context, "已触发执行：${task.name}", Toast.LENGTH_SHORT).show()
                        }) { Text("立即跑一次", fontSize = 12.sp) }
                        OutlinedButton(onClick = {
                            HubStore.saveGlueTasks(context, tasks.filterNot { it.id == task.id })
                        }) { Text("删除", fontSize = 12.sp, color = AccentRed) }
                    }
                }
            }

            if (logs.isNotEmpty()) {
                item {
                    Text("最近执行记录", fontSize = 13.sp, color = TextSub, modifier = Modifier.padding(top = 8.dp))
                }
                items(logs.take(15)) { log ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardDark)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(log.taskName, fontSize = 13.sp, color = TextMain, fontWeight = FontWeight.Medium)
                            Text(log.message, fontSize = 11.sp, color = if (log.success) AccentGreen else AccentRed)
                        }
                        Text(HubStore.formatTime(log.timestamp), fontSize = 11.sp, color = TextSub)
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
                    OutlinedTextField(value = interval, onValueChange = { interval = it }, label = { Text("检查间隔 (分钟)") })
                    if (type == "WEBHOOK_POST") {
                        OutlinedTextField(value = bodyJson, onValueChange = { bodyJson = it }, label = { Text("POST JSON 内容 (可选)") })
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
// Mode 3: LAN File Vault Screen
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
            Switch(
                checked = cfg.fileEnabled,
                onCheckedChange = onToggleRunning,
                colors = SwitchDefaults.colors(checkedThumbColor = BgDark, checkedTrackColor = AccentGreen)
            )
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
            Text("电脑/主力机浏览器打开下面地址即可不限速秒传：", fontSize = 12.sp, color = TextSub)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(vaultUrl, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AccentGreen)
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(vaultUrl))
                        Toast.makeText(context, "已复制文件库地址", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen)
                ) { Text("复制网址", color = BgDark, fontWeight = FontWeight.Bold) }
            }
            Text(
                text = "使用机身内置存储（免内存卡）· 剩余 ${NetworkUtils.formatBytes(avail)} / 共 ${NetworkUtils.formatBytes(total)}",
                fontSize = 12.sp,
                color = TextSub
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("已存文件 (${files.size})", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            TextButton(onClick = { refreshTick++ }) { Text("刷新列表", color = AccentCyan) }
        }

        if (files.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = "文件库还是空的
打开右上角开关后，用电脑或主力机浏览器访问
$vaultUrl
拖进文件即可局域网秒传！",
                    color = TextSub,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(files, key = { it.absolutePath }) { f ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardDark)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = (if (f.isDirectory) "📁 " else "📄 ") + f.name,
                                fontSize = 14.sp,
                                color = TextMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (f.isDirectory) "文件夹" else NetworkUtils.formatBytes(f.length()),
                                fontSize = 11.sp,
                                color = TextSub
                            )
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
// Settings & EMUI Keep-Alive / Auto-Update Dialog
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
    var apiPort by remember { mutableStateOf(cfg.apiPort.toString()) }
    var filePort by remember { mutableStateOf(cfg.filePort.toString()) }
    var mirror by remember { mutableStateOf(cfg.useChinaMirror) }
    var autoCheck by remember { mutableStateOf(cfg.autoCheckUpdate) }
    var autoInstall by remember { mutableStateOf(cfg.autoDownloadPromptInstall) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("中枢设置与免 Root 自动更新") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("GitHub 更新仓库") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = apiPort, onValueChange = { apiPort = it }, label = { Text("API 端口") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = filePort, onValueChange = { filePort = it }, label = { Text("文件库端口") }, modifier = Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("国内镜像加速下载", fontSize = 13.sp)
                    Switch(checked = mirror, onCheckedChange = { mirror = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("定时自动检测新版本", fontSize = 13.sp)
                    Switch(checked = autoCheck, onCheckedChange = { autoCheck = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("自动下载并弹系统安装", fontSize = 13.sp)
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
                ) { Text("华为 EMUI 忽略电池优化（防杀后台）", fontSize = 12.sp) }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onCheckUpdateNow
                ) { Text("立即检查 GitHub 更新", fontSize = 12.sp, color = AccentCyan) }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    cfg.copy(
                        githubRepo = repo.trim().ifEmpty { "cc1106065-ops/pocket-hub" },
                        apiPort = apiPort.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080,
                        filePort = filePort.toIntOrNull()?.coerceIn(1024, 65535) ?: 8090,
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

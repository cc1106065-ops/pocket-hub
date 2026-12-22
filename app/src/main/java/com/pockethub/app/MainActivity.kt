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
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.io.ByteArrayOutputStream
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.core.content.FileProvider
import java.util.UUID
import java.io.File

internal data class HubPalette(
    val bg: Color,
    val card: Color,
    val cardInner: Color,
    val border: Color,
    val cyan: Color,
    val green: Color,
    val amber: Color,
    val purple: Color,
    val red: Color,
    val textMain: Color,
    val textSub: Color,
    val onAccent: Color,
    val updateReadyBg: Color
)

private val LightPalette = HubPalette(
    bg = Color(0xFFF3F6FB),
    card = Color(0xFFFFFFFF),
    cardInner = Color(0xFFF1F5F9),
    border = Color(0xFFDCE3EE),
    cyan = Color(0xFF0284C7),
    green = Color(0xFF059669),
    amber = Color(0xFFD97706),
    purple = Color(0xFF7C3AED),
    red = Color(0xFFDC2626),
    textMain = Color(0xFF0F172A),
    textSub = Color(0xFF475569),
    onAccent = Color(0xFFFFFFFF),
    updateReadyBg = Color(0xFFDCFCE7)
)

private val DarkPalette = HubPalette(
    bg = Color(0xFF0B1220),
    card = Color(0xFF151F32),
    cardInner = Color(0xFF0B1220),
    border = Color(0xFF26354F),
    cyan = Color(0xFF38BDF8),
    green = Color(0xFF34D399),
    amber = Color(0xFFFBBF24),
    purple = Color(0xFFA78BFA),
    red = Color(0xFFF87171),
    textMain = Color(0xFFF1F5F9),
    textSub = Color(0xFF94A3B8),
    onAccent = Color(0xFF0B1220),
    updateReadyBg = Color(0xFF064E3B)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        RetroAiRelayServer.start()
        HubForegroundService.sync(this)
        setContent {
            PocketHubAppShell()
        }
    }
}

@Composable
private fun PocketHubAppShell() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        val listener: () -> Unit = { tick += 1 }
        HubStore.addListener(listener)
        onDispose { HubStore.removeListener(listener) }
    }

    val cfg = remember(tick) { HubStore.loadConfig(context) }
    val p = if (cfg.darkMode) DarkPalette else LightPalette
    val scheme = if (cfg.darkMode) {
        darkColorScheme(
            primary = p.cyan,
            secondary = p.green,
            background = p.bg,
            surface = p.card,
            onBackground = p.textMain,
            onSurface = p.textMain
        )
    } else {
        lightColorScheme(
            primary = p.cyan,
            secondary = p.green,
            background = p.bg,
            surface = p.card,
            onBackground = p.textMain,
            onSurface = p.textMain
        )
    }

    val baseDensity = LocalDensity.current
    val customDensity = remember(baseDensity, cfg.fontScalePercent) {
        Density(
            density = baseDensity.density,
            fontScale = baseDensity.fontScale * (cfg.fontScalePercent.coerceIn(50, 150) / 100f)
        )
    }
    CompositionLocalProvider(LocalDensity provides customDensity) {
        MaterialTheme(colorScheme = scheme) {
            Surface(modifier = Modifier.fillMaxSize(), color = p.bg) {
                PocketHubRoot(cfg = cfg, tick = tick, p = p)
            }
        }
    }
}

@Composable
private fun PocketHubRoot(cfg: HubConfig, tick: Int, p: HubPalette) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentScreen by remember { mutableIntStateOf(0) }

    // 拦截系统返回键/返回手势：在任何子模式里按返回都退回首页大厅，不会直接退回手机桌面
    BackHandler(enabled = currentScreen != 0) {
        currentScreen = 0
    }
    var showSettingsDialog by remember { mutableStateOf(false) }

    var updateStatus by remember { mutableStateOf("实时监测中（每 ${cfg.updateCheckSeconds} 秒检测）") }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var isUpdating by remember { mutableStateOf(false) }
    var battery by remember { mutableStateOf(NetworkUtils.getBatteryStatus(context)) }

    val channels = remember(tick) { HubStore.loadChannels(context) }
    val apiLogs = remember(tick) { HubStore.loadApiLogs(context) }
    val glueTasks = remember(tick) { HubStore.loadGlueTasks(context) }
    val glueLogs = remember(tick) { HubStore.loadGlueLogs(context) }
    val clips = remember(tick) { HubStore.loadClips(context) }
    val lanIp = remember(tick) { NetworkUtils.getLocalIpAddress() }

    DisposableEffect(cfg.keepScreenOnAi) {
        val act = context as? Activity
        if (cfg.keepScreenOnAi) {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { }
    }

    LaunchedEffect(Unit) {
        NetworkUtils.cleanupExpiredVaultFiles(context)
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

    LaunchedEffect(cfg.autoCheckUpdate, cfg.githubRepo, cfg.updateCheckSeconds) {
        if (!cfg.autoCheckUpdate) return@LaunchedEffect
        delay(1500L)
        while (true) {
            if (downloadedApk == null) {
                triggerUpdateCheck(manual = false)
            }
            delay(5_000L)
        }
    }

    when (currentScreen) {
        0 -> HomeSelectorScreen(
            cfg = cfg,
            p = p,
            lanIp = lanIp,
            battery = battery,
            channelsCount = channels.count { it.enabled },
            glueTasksCount = glueTasks.count { it.enabled },
            clipsCount = clips.size,
            updateStatus = updateStatus,
            hasDownloadedApk = downloadedApk != null,
            onToggleTheme = {
                HubStore.saveConfig(context, cfg.copy(darkMode = !cfg.darkMode))
            },
            onCheckOrInstallUpdate = {
                val apk = downloadedApk
                if (apk != null && apk.exists()) {
                    AppUpdater.installApk(context, apk)
                } else {
                    triggerUpdateCheck(manual = true)
                }
            },
            onOpenSettings = { showSettingsDialog = true },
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
            p = p,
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
            p = p,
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
            p = p,
            lanIp = lanIp,
            onBack = { currentScreen = 0 },
            onToggleRunning = { on ->
                HubStore.saveConfig(context, cfg.copy(fileEnabled = on))
                HubForegroundService.sync(context)
            }
        )
        4 -> LanClipboardScreen(
            cfg = cfg,
            p = p,
            lanIp = lanIp,
            clips = clips,
            onBack = { currentScreen = 0 }
        )
        5 -> PcInputSyncScreen(
            p = p,
            lanIp = lanIp,
            onBack = { currentScreen = 0 }
        )

    }

    if (showSettingsDialog) {
        HubSettingsDialog(
            cfg = cfg,
            p = p,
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
    p: HubPalette,
    lanIp: String,
    battery: BatteryStatus,
    channelsCount: Int,
    glueTasksCount: Int,
    clipsCount: Int,
    updateStatus: String,
    hasDownloadedApk: Boolean,
    onToggleTheme: () -> Unit,
    onCheckOrInstallUpdate: () -> Unit,
    onOpenSettings: () -> Unit,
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · 电池 ${battery.tempC}°C",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isHot) p.red else p.cyan
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .clickable { onToggleTheme() }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(if (cfg.darkMode) "☀️ 白天" else "🌙 深色", fontSize = 12.sp, color = p.textMain, fontWeight = FontWeight.Medium)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .clickable { onOpenSettings() }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text("设置", fontSize = 12.sp, color = p.textMain, fontWeight = FontWeight.Medium)
                }
            }
        }

        if (hasDownloadedApk || updateStatus.contains("下载") || updateStatus.contains("发现")) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (hasDownloadedApk) p.updateReadyBg else p.card)
                    .border(1.dp, if (hasDownloadedApk) p.green else p.border, RoundedCornerShape(12.dp))
                    .clickable { onCheckOrInstallUpdate() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasDownloadedApk) "新版本已下好，点此安装" else "正在自动更新",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasDownloadedApk) p.green else p.textMain
                    )
                    Text(text = updateStatus, fontSize = 12.sp, color = p.textSub)
                }
                Text(
                    text = if (hasDownloadedApk) "安装 →" else "...",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.cyan
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.8.dp, p.green.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                .clickable { onEnterMode(5) }
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("⌨ 电脑实时同步输入", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.green)
                Text(
                    text = "手机输入法/语音麦克风直输电脑光标 · 零确认超低延迟自动直连",
                    fontSize = 12.sp,
                    color = p.textSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text("进入 →", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.green)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.5.dp, p.cyan.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                .clickable {
                    context.startActivity(Intent(context, GeminiGeckoActivity::class.java))
                }
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Gemini 官方版 (极速内核)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                Text(
                    text = "去动画防卡顿 · 重点加粗 · 顶部实时调字号 · 常驻免重载",
                    fontSize = 12.sp,
                    color = p.textSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text("进入 →", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.cyan)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.5.dp, p.cyan.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                .clickable { onEnterMode(1) }
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("DeepSeek 对话", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                Text(
                    text = "原生极速对话 · 思考模式 · 拍照传文件 · $channelsCount 条通道",
                    fontSize = 12.sp,
                    color = p.textSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text("进入 →", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.cyan)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.dp, p.purple.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .clickable { onEnterMode(4) }
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("跨设备剪贴板", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.purple)
                Text(
                    text = "已存 $clipsCount 条 · 满 24 小时自动删除",
                    fontSize = 12.sp,
                    color = p.textSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text("打开 →", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.purple)
        }

        ModeCard(
            p = p,
            badge = "模式二",
            title = "定时任务",
            subtitle = "自动巡检与通知",
            statusLine = if (cfg.glueEnabled) "运行中 · $glueTasksCount 个任务" else "未启动 · $glueTasksCount 个任务",
            accent = p.amber,
            enabled = cfg.glueEnabled,
            onToggle = onToggleGlue,
            onClick = { onEnterMode(2) }
        )

        ModeCard(
            p = p,
            badge = "模式三",
            title = "局域网传文件",
            subtitle = "扫码互传 · 满 24 小时自动删除 · APK 可直接安装",
            statusLine = if (cfg.fileEnabled) "运行中 · $fileCount 个文件 · 剩 ${NetworkUtils.formatBytes(availBytes)}"
            else "未启动 · $fileCount 个文件 · 剩 ${NetworkUtils.formatBytes(availBytes)}",
            accent = p.green,
            enabled = cfg.fileEnabled,
            onToggle = onToggleFile,
            onClick = { onEnterMode(3) }
        )

        val camScope = rememberCoroutineScope()
        var camDownloading by remember { mutableStateOf(false) }
        var camStatusMsg by remember { mutableStateOf("") }
        var camRemoteCode by remember { mutableIntStateOf(0) }
        var camRemoteName by remember { mutableStateOf("") }
        var camRemoteUrl by remember { mutableStateOf("") }
        var camAutoPromptedCode by remember { mutableIntStateOf(0) }

        @Suppress("DEPRECATION")
        val installedCamCode = remember(camDownloading, camRemoteCode) {
            runCatching {
                context.packageManager.getPackageInfo("com.pockethub.cam", 0).versionCode
            }.getOrDefault(0)
        }
        val camInstalled = installedCamCode > 0
        val camHasUpdate = camRemoteCode > installedCamCode

        fun startDownloadAndInstallCam(urlOverride: String = "") {
            if (camDownloading) return
            camDownloading = true
            camStatusMsg = "正在自动下载监控软件..."
            camScope.launch {
                val repo = cfg.githubRepo.trim().removePrefix("https://github.com/").trim('/')
                val url = urlOverride.ifBlank {
                    camRemoteUrl.ifBlank { "https://github.com/$repo/releases/latest/download/MonitorApp.apk" }
                }
                val res = AppUpdater.downloadApk(
                    context = context,
                    apkUrl = url,
                    useChinaMirror = cfg.useChinaMirror,
                    fileName = "MonitorApp_latest.apk",
                    onProgress = { pct -> camStatusMsg = "自动下载监控软件... $pct%" }
                )
                camDownloading = false
                res.onSuccess { apk ->
                    camStatusMsg = "下载完成，点击安装监控软件"
                    AppUpdater.installApk(context, apk)
                }.onFailure { err ->
                    camStatusMsg = "下载失败：${err.message ?: "请检查网络"}"
                    Toast.makeText(context, camStatusMsg, Toast.LENGTH_LONG).show()
                }
            }
        }

        // 进入大厅自动检测云端监控软件版本；发现新版或未安装时自动下载并弹出安装
        LaunchedEffect(cfg.githubRepo, cfg.useChinaMirror) {
            val res = AppUpdater.checkLatest(cfg.githubRepo, cfg.useChinaMirror)
            res.onSuccess { info ->
                if (info.camVersionCode > 0) {
                    camRemoteCode = info.camVersionCode
                    camRemoteName = info.camVersionName
                    camRemoteUrl = info.camApkUrl
                    @Suppress("DEPRECATION")
                    val curCode = runCatching {
                        context.packageManager.getPackageInfo("com.pockethub.cam", 0).versionCode
                    }.getOrDefault(0)
                    if (info.camVersionCode > curCode && camAutoPromptedCode < info.camVersionCode) {
                        camAutoPromptedCode = info.camVersionCode
                        startDownloadAndInstallCam(info.camApkUrl)
                    }
                }
            }
        }

        CompactModeRow(
            p = p,
            badge = when {
                camHasUpdate -> "升级 v$camRemoteName"
                camInstalled -> "已安装"
                else -> "自动安装"
            },
            title = "监控软件（行车记录仪 + 24h监控）",
            subtitle = when {
                camStatusMsg.isNotBlank() -> camStatusMsg
                camHasUpdate -> "检测到新版 v$camRemoteName · 点此立刻下载安装更新"
                camInstalled -> "已是最新 · 点击直接打开监控软件"
                else -> "独立小巧版(~5MB) · 点此自动下载并安装到桌面"
            },
            accent = if (camHasUpdate) p.amber else p.green,
            onClick = {
                if (camHasUpdate || !camInstalled) {
                    startDownloadAndInstallCam()
                } else {
                    val launch = context.packageManager.getLaunchIntentForPackage("com.pockethub.cam")
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launch)
                    } else {
                        startDownloadAndInstallCam()
                    }
                }
            }
        )
    }
}

@Composable
private fun CompactModeRow(
    p: HubPalette,
    badge: String,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.card)
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(badge, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
                }
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            }
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = p.textSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text("进入 →", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = accent)
    }
}

@Composable
private fun ModeCard(
    p: HubPalette,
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
            .background(p.card)
            .border(1.dp, if (enabled) accent.copy(alpha = 0.6f) else p.border, RoundedCornerShape(16.dp))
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
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(badge, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (enabled) p.green else p.textSub.copy(alpha = 0.35f))
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = accent)
            )
        }
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
        Text(subtitle, fontSize = 12.sp, color = p.textSub, lineHeight = 17.sp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(p.cardInner)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = statusLine,
                fontSize = 12.sp,
                color = if (enabled) accent else p.textSub,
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
    p: HubPalette,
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
    val listState = rememberLazyListState()

    // 0 = 纯净聊天页 (默认), 1 = 通道配置, 2 = 局域网 & 日志
    var subTab by remember { mutableIntStateOf(0) }

    // 持久化记住模型、思考等级、回答模式（重启/闪退都不丢）
    var selectedMode by remember { mutableStateOf(cfg.chatMode) }
    var thinkingLevel by remember { mutableStateOf(cfg.thinkingLevel) }
    var selectedModel by remember { mutableStateOf(cfg.selectedModel) }
    var showParamsDialog by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showAttachDialog by remember { mutableStateOf(false) }
    var pendingAttachment by remember { mutableStateOf<ChatAttachment?>(null) }
    var cameraTempUri by remember { mutableStateOf<Uri?>(null) }

    // 多会话聊天记录加载
    var sessions by remember { mutableStateOf(HubStore.loadChatSessions(context)) }
    val welcomeMsg = remember {
        ChatMessage("assistant", "已就绪！直接输入即可开始对话，点左下角 **📎** 可选择拍照或上传文件；点顶部模型名可调思考等级与创造模式。")
    }
    var activeSessionId by remember {
        mutableStateOf(
            HubStore.getActiveSessionId(context).ifBlank {
                sessions.firstOrNull()?.id ?: UUID.randomUUID().toString().take(8)
            }
        )
    }
    var chatMessages by remember {
        mutableStateOf(
            sessions.firstOrNull { it.id == activeSessionId }?.messages?.takeIf { it.isNotEmpty() }
                ?: listOf(welcomeMsg)
        )
    }

    var inputText by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var editingChannel by remember { mutableStateOf<ApiChannel?>(null) }
    var showAddChannel by remember { mutableStateOf(false) }
    var testingId by remember { mutableStateOf<String?>(null) }
    var channelStatusMap by remember { mutableStateOf<Map<String, Pair<Boolean, String>>>(emptyMap()) }

    fun persistCurrentChat(msgs: List<ChatMessage>, sid: String = activeSessionId) {
        if (msgs.any { it.role == "user" }) {
            val firstUser = msgs.firstOrNull { it.role == "user" }?.content?.trim()?.take(22)?.ifBlank { "新对话" } ?: "新对话"
            val session = ChatSession(
                id = sid,
                title = firstUser,
                updatedAt = System.currentTimeMillis(),
                messages = msgs
            )
            HubStore.upsertChatSession(context, session)
            sessions = HubStore.loadChatSessions(context)
        }
    }

    // 在通道/局域网子页按返回键先退回聊天页，不直接退回大厅
    BackHandler(enabled = subTab != 0) {
        subTab = 0
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val att = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    loadAttachmentFromUri(context, uri)
                }
                if (att != null) {
                    pendingAttachment = att
                } else {
                    Toast.makeText(context, "读取文件失败，请换一个图片或文本文件", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val uri = cameraTempUri
        if (success && uri != null) {
            scope.launch {
                val att = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    loadAttachmentFromUri(context, uri)
                }
                if (att != null) {
                    pendingAttachment = att.copy(name = "拍照照片.jpg")
                } else {
                    Toast.makeText(context, "读取照片失败，请重试", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val modelChoices = remember(channels) {
        (listOf("auto") + channels.filter { it.enabled }.flatMap { listOf(it.defaultModel) + it.models }.filter { it.isNotBlank() } + listOf("deepseek-chat", "deepseek-reasoner", "gemini-2.5-flash", "gemini-2.5-pro")).distinct()
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        // 超精简顶部单行导航栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(6.dp))
                        .clickable {
                            if (subTab != 0) subTab = 0 else onBack()
                        }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Text(if (subTab != 0) "← 聊天" else "←", fontSize = 12.sp, color = p.cyan, fontWeight = FontWeight.Bold)
                }

                if (subTab == 0) {
                    val activeLabel = if (selectedModel == "auto") {
                        channels.firstOrNull { it.enabled }?.defaultModel ?: "未配通道"
                    } else selectedModel
                    val thinkTag = when (thinkingLevel) {
                        "low" -> "·思低"
                        "medium" -> "·思中"
                        "high" -> "·思高"
                        else -> ""
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.card)
                            .border(1.dp, p.border, RoundedCornerShape(6.dp))
                            .clickable { showParamsDialog = true }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "$activeLabel$thinkTag ▾",
                            fontSize = 11.sp,
                            color = p.textMain,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1 to "通道(${channels.size})", 2 to "局域网").forEach { (tabIdx, label) ->
                            val sel = subTab == tabIdx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) p.cyan else p.card)
                                    .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(6.dp))
                                    .clickable { subTab = tabIdx }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(label, fontSize = 11.sp, color = if (sel) p.onAccent else p.textMain, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            if (subTab == 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.card)
                            .border(1.dp, p.border, RoundedCornerShape(6.dp))
                            .clickable {
                                sessions = HubStore.loadChatSessions(context)
                                showHistoryDialog = true
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text("历史", fontSize = 11.sp, color = p.textMain)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.card)
                            .border(1.dp, p.border, RoundedCornerShape(6.dp))
                            .clickable {
                                persistCurrentChat(chatMessages, activeSessionId)
                                val newId = UUID.randomUUID().toString().take(8)
                                activeSessionId = newId
                                HubStore.setActiveSessionId(context, newId)
                                chatMessages = listOf(welcomeMsg)
                                pendingAttachment = null
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text("新对话", fontSize = 11.sp, color = p.cyan)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.card)
                            .border(1.dp, p.border, RoundedCornerShape(6.dp))
                            .clickable { subTab = 1 }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text("通道", fontSize = 11.sp, color = p.textSub)
                    }
                }
            }
        }

        when (subTab) {
            0 -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(chatMessages) { msg ->
                        val isUser = msg.role == "user"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isUser) p.cyan else p.card)
                                    .border(1.dp, if (isUser) Color.Transparent else p.border, RoundedCornerShape(12.dp))
                                    .clickable {
                                        clipboard.setText(AnnotatedString(msg.content))
                                        Toast.makeText(context, "已复制该条内容", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (msg.attachmentLabel.isNotBlank()) {
                                    Text(
                                        text = msg.attachmentLabel,
                                        fontSize = 11.sp,
                                        color = if (isUser) p.onAccent.copy(alpha = 0.85f) else p.purple,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (!isUser && msg.thinking.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(p.cardInner)
                                            .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                            .padding(8.dp)
                                    ) {
                                        Text(
                                            text = "💭 思考过程：\n${msg.thinking}",
                                            fontSize = 11.sp,
                                            color = p.textSub,
                                            lineHeight = 16.sp
                                        )
                                    }
                                }
                                if (isUser) {
                                    Text(msg.content, color = p.onAccent, fontSize = 14.sp, lineHeight = 20.sp)
                                } else {
                                    MarkdownText(
                                        text = msg.content,
                                        textColor = p.textMain,
                                        codeBg = p.cardInner,
                                        codeBorder = p.border,
                                        accentColor = p.cyan
                                    )
                                }
                            }
                        }
                    }
                    // 底部留白，保证每次发送后“我刚说的话”能顶到屏幕最上方，回复紧跟在下面显示
                    if (chatMessages.any { it.role == "user" }) {
                        item {
                            Spacer(modifier = Modifier.height(340.dp))
                        }
                    }
                }

                // 待发送附件预览条
                val att = pendingAttachment
                if (att != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.card)
                            .border(1.dp, p.purple.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${if (att.isImage) "🖼️" else "📄"} ${att.name} (${NetworkUtils.formatBytes(att.sizeBytes)})",
                            fontSize = 11.sp,
                            color = p.purple,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "✕",
                            fontSize = 12.sp,
                            color = p.red,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { pendingAttachment = null }.padding(horizontal = 4.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.card)
                            .border(1.dp, if (pendingAttachment != null) p.purple else p.border, RoundedCornerShape(10.dp))
                            .clickable(enabled = !sending) {
                                showAttachDialog = true
                            }
                            .padding(horizontal = 9.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("📎", fontSize = 15.sp)
                    }
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("输入问题...", fontSize = 13.sp) },
                        modifier = Modifier.weight(1f),
                        maxLines = 3
                    )
                    Button(
                        enabled = !sending && (inputText.isNotBlank() || pendingAttachment != null),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        onClick = {
                            val q = inputText.trim().ifBlank { if (pendingAttachment?.isImage == true) "请分析这张图片" else "请阅读并总结这个文件" }
                            val currentAtt = pendingAttachment
                            inputText = ""
                            pendingAttachment = null
                            val attLabel = currentAtt?.let { "${if (it.isImage) "🖼️" else "📄"} ${it.name}" } ?: ""
                            val updated = chatMessages + ChatMessage("user", q, attachmentLabel = attLabel)
                            val userMsgIndex = updated.lastIndex
                            chatMessages = updated
                            persistCurrentChat(updated, activeSessionId)
                            sending = true
                            val temp = when (selectedMode) {
                                "精确" -> 0.1
                                "创意" -> 1.2
                                else -> 0.7
                            }
                            scope.launch {
                                // 发送瞬间立刻把刚说的话顶到屏幕最上方
                                runCatching { listState.animateScrollToItem(userMsgIndex) }
                                val res = ApiRelayServer.directChat(
                                    context = context,
                                    messages = updated.filter { it.role != "system" },
                                    model = selectedModel,
                                    systemPrompt = "回答时请使用清晰的 Markdown 排版，将核心关键词、专有名词和重点结论用 **加粗** 突出显示，分点条理清晰。",
                                    temperature = temp,
                                    thinkingLevel = thinkingLevel,
                                    attachment = currentAtt
                                )
                                val nextList = res.fold(
                                    onSuccess = { (reply, thought) ->
                                        chatMessages + ChatMessage("assistant", reply, thinking = thought)
                                    },
                                    onFailure = { err ->
                                        chatMessages + ChatMessage("assistant", "请求出错：${err.message}")
                                    }
                                )
                                chatMessages = nextList
                                persistCurrentChat(nextList, activeSessionId)
                                // 回复出来后依然保持用户刚发的问题在最上方，方便从头往下阅读
                                runCatching { listState.animateScrollToItem(userMsgIndex) }
                                sending = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = p.cyan)
                    ) {
                        Text(if (sending) "..." else "发送", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
            1 -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            editingChannel = ApiChannel(
                                name = "Google Gemini",
                                protocol = "GEMINI",
                                baseUrl = "https://generativelanguage.googleapis.com",
                                apiKey = "",
                                defaultModel = "gemini-2.5-flash"
                            )
                            showAddChannel = true
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = p.purple)
                    ) {
                        Text("+ 加 Gemini", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                        colors = ButtonDefaults.buttonColors(containerColor = p.cyan)
                    ) {
                        Text("+ 加 DeepSeek/中转", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                if (channels.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("点上方按钮一键添加 Google Gemini 或 DeepSeek API Key", color = p.textSub, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(channels, key = { it.id }) { ch ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(p.card)
                                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${ch.name} [${ch.protocol}]", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                                    Switch(
                                        checked = ch.enabled,
                                        onCheckedChange = { on ->
                                            HubStore.saveChannels(context, channels.map { if (it.id == ch.id) it.copy(enabled = on) else it })
                                        }
                                    )
                                }
                                val modelCountLabel = if (ch.models.size > 1) " (共${ch.models.size}个可选)" else ""
                                Text("当前模型: ${ch.defaultModel}$modelCountLabel · 请求 ${ch.totalRequests} 次", fontSize = 12.sp, color = p.cyan)
                                Text("地址: ${ch.baseUrl}", fontSize = 11.sp, color = p.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val st = channelStatusMap[ch.id]
                                if (st != null) {
                                    Text(
                                        text = st.second,
                                        fontSize = 11.sp,
                                        color = if (st.first) p.green else p.red,
                                        lineHeight = 16.sp
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        enabled = testingId == null,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        onClick = {
                                            testingId = ch.id
                                            scope.launch {
                                                val t0 = System.currentTimeMillis()
                                                val res = ApiRelayServer.testSingleChannel(ch)
                                                val ms = System.currentTimeMillis() - t0
                                                val pair = res.fold(
                                                    onSuccess = { true to "✅ 连通成功 (${ms}ms): ${it.take(24)}" },
                                                    onFailure = { false to "❌ ${it.message ?: "连接失败"}" }
                                                )
                                                channelStatusMap = channelStatusMap + (ch.id to pair)
                                                testingId = null
                                            }
                                        }
                                    ) { Text(if (testingId == ch.id) "测试中..." else "测通不通", fontSize = 11.sp, color = p.green) }
                                    OutlinedButton(
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        onClick = {
                                            editingChannel = ch
                                            showAddChannel = true
                                        }
                                    ) { Text("编辑/选模型", fontSize = 11.sp) }
                                    OutlinedButton(
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        onClick = {
                                            HubStore.saveChannels(context, channels.filterNot { it.id == ch.id })
                                        }
                                    ) { Text("删除", fontSize = 11.sp, color = p.red) }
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
                        .background(p.card)
                        .border(1.dp, p.cyan.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("局域网中转服务开关", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                        Switch(checked = cfg.apiEnabled, onCheckedChange = onToggleRunning)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("网页聊天 + 剪贴板地址", fontSize = 11.sp, color = p.textSub)
                            Text(webUrl, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(webUrl))
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        }) { Text("复制", color = p.green) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("OpenAI 兼容聚合网关 (Gemini/DeepSeek 通用)", fontSize = 11.sp, color = p.textSub)
                            Text(apiBase, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.green)
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(apiBase))
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        }) { Text("复制", color = p.green) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(logs) { log ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.card)
                                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${log.channelName} · ${log.model}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                                Text("${HubStore.formatTime(log.timestamp)} · ${log.summary}", fontSize = 11.sp, color = if (log.statusCode in 200..299) p.green else p.red)
                            }
                            Text("${log.latencyMs}ms", fontSize = 11.sp, color = p.textSub)
                        }
                    }
                }
            }
        }
    }

    // 附件选择弹窗：拍照 / 上传文件（相册与文档）
    if (showAttachDialog) {
        AlertDialog(
            onDismissRequest = { showAttachDialog = false },
            title = { Text("添加图片或文件", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = p.cyan),
                        onClick = {
                            showAttachDialog = false
                            runCatching {
                                val photoFile = File(context.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                                cameraTempUri = uri
                                takePictureLauncher.launch(uri)
                            }.onFailure {
                                Toast.makeText(context, "无法调用相机: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Text("📷 直接拍照", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            showAttachDialog = false
                            filePickerLauncher.launch(arrayOf("image/*", "text/*", "application/json", "application/pdf", "*/*"))
                        }
                    ) {
                        Text("📁 从相册 / 文件管理器上传", color = p.textMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAttachDialog = false }) { Text("取消") }
            }
        )
    }

    // 历史聊天记录弹窗（点击任意一条即可加载并接着聊）
    if (showHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            title = { Text("历史聊天记录 (${sessions.size})", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                if (sessions.isEmpty()) {
                    Text("还没有保存的历史对话，发过消息后会自动保存。", fontSize = 13.sp, color = p.textSub)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        sessions.forEach { sess ->
                            val isCurrent = sess.id == activeSessionId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCurrent) p.cyan.copy(alpha = 0.14f) else p.cardInner)
                                    .border(1.dp, if (isCurrent) p.cyan else p.border, RoundedCornerShape(10.dp))
                                    .clickable {
                                        activeSessionId = sess.id
                                        HubStore.setActiveSessionId(context, sess.id)
                                        chatMessages = sess.messages.ifEmpty { listOf(welcomeMsg) }
                                        showHistoryDialog = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = sess.title,
                                        fontSize = 13.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrent) p.cyan else p.textMain,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${HubStore.formatTime(sess.updatedAt)} · ${sess.messages.size} 条消息",
                                        fontSize = 11.sp,
                                        color = p.textSub
                                    )
                                }
                                Text(
                                    text = "删除",
                                    fontSize = 11.sp,
                                    color = p.red,
                                    modifier = Modifier
                                        .clickable {
                                            HubStore.deleteChatSession(context, sess.id)
                                            sessions = HubStore.loadChatSessions(context)
                                            if (sess.id == activeSessionId) {
                                                val nextId = UUID.randomUUID().toString().take(8)
                                                activeSessionId = nextId
                                                HubStore.setActiveSessionId(context, nextId)
                                                chatMessages = listOf(welcomeMsg)
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) { Text("关闭") }
            }
        )
    }

    // 精简对话参数弹窗（全部自动永久记住）
    if (showParamsDialog) {
        AlertDialog(
            onDismissRequest = { showParamsDialog = false },
            title = { Text("模型与对话参数 (自动记住)", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("思考等级", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("off" to "关", "low" to "低", "medium" to "中", "high" to "高").forEach { (lvl, label) ->
                            val sel = thinkingLevel == lvl
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.purple else p.cardInner)
                                    .clickable {
                                        thinkingLevel = lvl
                                        HubStore.saveChatPrefs(context, selectedModel, lvl, selectedMode)
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, fontSize = 12.sp, color = if (sel) p.onAccent else p.textMain, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Text("回答模式", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("精确" to "精确", "平衡" to "平衡", "创意" to "创造模式").forEach { (mk, label) ->
                            val sel = selectedMode == mk
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.amber else p.cardInner)
                                    .clickable {
                                        selectedMode = mk
                                        HubStore.saveChatPrefs(context, selectedModel, thinkingLevel, mk)
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, fontSize = 12.sp, color = if (sel) p.onAccent else p.textMain, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Text("切换模型", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        modelChoices.forEach { mName ->
                            val sel = selectedModel == mName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.cyan.copy(alpha = 0.16f) else p.cardInner)
                                    .clickable {
                                        selectedModel = mName
                                        HubStore.saveChatPrefs(context, mName, thinkingLevel, selectedMode)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (mName == "auto") "自动选择已启用模型" else mName,
                                    fontSize = 12.sp,
                                    color = if (sel) p.cyan else p.textMain,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
                                )
                                if (sel) Text("✓", fontSize = 12.sp, color = p.cyan, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("屏幕常亮防锁屏", fontSize = 12.sp, color = p.textMain)
                        Switch(checked = cfg.keepScreenOnAi, onCheckedChange = onToggleKeepScreen)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showParamsDialog = false }) { Text("完成") }
            }
        )
    }

    if (showAddChannel && editingChannel != null) {
        ChannelEditDialog(
            p = p,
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
    p: HubPalette,
    initial: ApiChannel,
    onDismiss: () -> Unit,
    onSave: (ApiChannel) -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var protocol by remember { mutableStateOf(initial.protocol) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var model by remember { mutableStateOf(initial.defaultModel) }
    var fetchedModels by remember {
        mutableStateOf(
            (listOf(initial.defaultModel) + initial.models).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        )
    }
    var selectedModels by remember {
        mutableStateOf(
            (if (initial.models.isNotEmpty()) initial.models else listOf(initial.defaultModel))
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        )
    }
    var modelFilter by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusOk by remember { mutableStateOf<Boolean?>(null) }
    var statusMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配置 AI 通道 & 检测模型", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("OPENAI" to "DeepSeek / 中转站", "GEMINI" to "Google Gemini").forEach { (proto, label) ->
                        val sel = protocol == proto
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.cyan else p.cardInner)
                                .clickable {
                                    protocol = proto
                                    if (proto == "GEMINI") {
                                        if (baseUrl.contains("deepseek") || baseUrl.isBlank()) baseUrl = "https://generativelanguage.googleapis.com"
                                        if (model.contains("deepseek") || model.isBlank()) model = "gemini-2.5-flash"
                                    } else {
                                        if (baseUrl.contains("googleapis") || baseUrl.isBlank()) baseUrl = "https://api.deepseek.com"
                                        if (model.contains("gemini") || model.isBlank()) model = "deepseek-chat"
                                    }
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("通道名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("接口地址 (如 https://api.deepseek.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key (sk- 或 AIza 开头)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // 小万风格：直接检测并拉取模型列表 + 一键测通不通
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = !busy,
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(containerColor = p.cyan),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        onClick = {
                            busy = true
                            statusOk = null
                            statusMsg = "正在连接接口并拉取可用模型..."
                            val draft = initial.copy(
                                name = name.ifBlank { "AI通道" },
                                protocol = protocol,
                                baseUrl = baseUrl,
                                apiKey = apiKey,
                                defaultModel = model
                            )
                            scope.launch {
                                val t0 = System.currentTimeMillis()
                                val res = ApiRelayServer.fetchModels(draft)
                                val ms = System.currentTimeMillis() - t0
                                res.fold(
                                    onSuccess = { list ->
                                        fetchedModels = list
                                        if (model.isBlank() || !list.contains(model)) {
                                            model = list.first()
                                        }
                                        selectedModels = (selectedModels.intersect(list.toSet()) + model).toSet()
                                        statusOk = true
                                        statusMsg = "✅ 连通成功 (${ms}ms)，检测到 ${list.size} 个模型，点下方可直接勾选"
                                    },
                                    onFailure = { err ->
                                        statusOk = false
                                        statusMsg = "❌ ${err.message ?: "检测失败"}"
                                    }
                                )
                                busy = false
                            }
                        }
                    ) {
                        Text(if (busy) "检测中..." else "🔍 检测模型", fontSize = 12.sp, color = p.onAccent, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        onClick = {
                            busy = true
                            statusOk = null
                            statusMsg = "正在发送测试对话..."
                            val draft = initial.copy(
                                name = name.ifBlank { "AI通道" },
                                protocol = protocol,
                                baseUrl = baseUrl,
                                apiKey = apiKey,
                                defaultModel = model
                            )
                            scope.launch {
                                val t0 = System.currentTimeMillis()
                                val res = ApiRelayServer.testSingleChannel(draft)
                                val ms = System.currentTimeMillis() - t0
                                res.fold(
                                    onSuccess = { reply ->
                                        statusOk = true
                                        statusMsg = "✅ 对话测通 (${ms}ms)：${reply.take(24)}"
                                    },
                                    onFailure = { err ->
                                        statusOk = false
                                        statusMsg = "❌ ${err.message ?: "测试失败"}"
                                    }
                                )
                                busy = false
                            }
                        }
                    ) {
                        Text("⚡ 测通不通", fontSize = 12.sp, color = p.green, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (statusMsg.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when (statusOk) {
                                    true -> p.green.copy(alpha = 0.12f)
                                    false -> p.red.copy(alpha = 0.12f)
                                    null -> p.cardInner
                                }
                            )
                            .border(
                                1.dp,
                                when (statusOk) {
                                    true -> p.green.copy(alpha = 0.5f)
                                    false -> p.red.copy(alpha = 0.5f)
                                    null -> p.border
                                },
                                RoundedCornerShape(8.dp)
                            )
                            .padding(8.dp)
                    ) {
                        Text(
                            text = statusMsg,
                            fontSize = 11.sp,
                            color = when (statusOk) {
                                true -> p.green
                                false -> p.red
                                null -> p.textSub
                            },
                            lineHeight = 16.sp
                        )
                    }
                }

                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("当前默认模型 (可手动填或点下方选)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (fetchedModels.isNotEmpty()) {
                    if (fetchedModels.size > 6) {
                        OutlinedTextField(
                            value = modelFilter,
                            onValueChange = { modelFilter = it },
                            label = { Text("筛选模型关键词 (如 deepseek / flash / pro)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    val visibleModels = remember(fetchedModels, modelFilter) {
                        if (modelFilter.isBlank()) fetchedModels
                        else fetchedModels.filter { it.contains(modelFilter.trim(), ignoreCase = true) }
                    }
                    Text(
                        text = "可用模型 (${visibleModels.size})：点选设为默认，勾选加入聊天快捷栏",
                        fontSize = 11.sp,
                        color = p.textSub
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.cardInner)
                            .border(1.dp, p.border, RoundedCornerShape(8.dp))
                            .verticalScroll(rememberScrollState())
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        visibleModels.take(60).forEach { mName ->
                            val isDefault = model.equals(mName, ignoreCase = true)
                            val isChecked = selectedModels.contains(mName) || isDefault
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isDefault) p.cyan.copy(alpha = 0.16f) else Color.Transparent)
                                    .clickable {
                                        model = mName
                                        selectedModels = selectedModels + mName
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = mName,
                                    fontSize = 12.sp,
                                    fontWeight = if (isDefault) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isDefault) p.cyan else p.textMain,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isDefault) "★ 默认" else if (isChecked) "✓ 已选" else "+ 选入",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isDefault) p.cyan else if (isChecked) p.green else p.textSub,
                                    modifier = Modifier.clickable {
                                        selectedModels = if (isChecked && !isDefault) {
                                            selectedModels - mName
                                        } else {
                                            selectedModels + mName
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val finalDefault = model.trim().ifBlank { if (protocol == "GEMINI") "gemini-2.5-flash" else "deepseek-chat" }
                val finalModels = (listOf(finalDefault) + selectedModels).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                onSave(
                    initial.copy(
                        name = name.ifBlank { "AI通道" },
                        protocol = protocol,
                        baseUrl = ApiRelayServer.cleanBaseUrl(baseUrl),
                        apiKey = ApiRelayServer.cleanApiKey(apiKey),
                        defaultModel = finalDefault,
                        models = finalModels
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun LanClipboardScreen(
    cfg: HubConfig,
    p: HubPalette,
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
            TextButton(onClick = onBack) { Text("← 返回大厅", color = p.purple) }
            Text("跨设备 1 秒剪贴板", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(clipUrl))
                Toast.makeText(context, "已复制剪贴板网址", Toast.LENGTH_SHORT).show()
            }) { Text("复制网址", color = p.cyan, fontSize = 12.sp) }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.dp, p.purple.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("另一台手机扫码直连（1 分钟内上传自动复制）：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.purple)
                    Text(clipUrl, fontSize = 12.sp, color = p.textSub)
                }
                QrCodeCard(url = clipUrl, size = 92.dp, borderColor = p.purple.copy(alpha = 0.45f))
            }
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
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = p.purple)
            ) {
                Text("一键把本机剪贴板传给电脑", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(item.text, fontSize = 14.sp, color = p.textMain)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${item.source} · ${HubStore.formatTime(item.timestamp)}", fontSize = 11.sp, color = p.textSub)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(item.text))
                                Toast.makeText(context, "已复制到本机剪贴板", Toast.LENGTH_SHORT).show()
                            }) { Text("复制", color = p.green, fontSize = 12.sp) }
                            TextButton(onClick = { HubStore.deleteClip(context, item.id) }) {
                                Text("删除", color = p.red, fontSize = 12.sp)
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
    p: HubPalette,
    tasks: List<GlueTask>,
    logs: List<GlueLogEntry>,
    onBack: () -> Unit,
    onToggleRunning: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var showAddTask by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回大厅", color = p.amber) }
            Text("自动化胶水服务器", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Switch(checked = cfg.glueEnabled, onCheckedChange = onToggleRunning)
        }

        Button(
            onClick = { showAddTask = true },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = p.amber)
        ) {
            Text("+ 新增定时监控 / Webhook 任务", color = p.onAccent, fontWeight = FontWeight.Bold)
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(tasks, key = { it.id }) { task ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(task.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                            Text("${task.type} · 每 ${task.intervalMinutes} 分钟", fontSize = 11.sp, color = p.amber)
                        }
                        Switch(
                            checked = task.enabled,
                            onCheckedChange = { on ->
                                HubStore.saveGlueTasks(context, tasks.map { if (it.id == task.id) it.copy(enabled = on) else it })
                            }
                        )
                    }
                    Text("状态: ${task.lastStatus}", fontSize = 12.sp, color = p.textSub)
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
                        }) { Text("删除", fontSize = 12.sp, color = p.red) }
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
                                    .background(if (sel) p.amber else p.cardInner)
                                    .clickable { type = k }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(label, fontSize = 11.sp, color = if (sel) p.onAccent else p.textMain)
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
// Mode 3: LAN File Vault Screen
// ============================================================================
@Composable
private fun LanFileVaultScreen(
    cfg: HubConfig,
    p: HubPalette,
    lanIp: String,
    onBack: () -> Unit,
    onToggleRunning: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("file_hub_prefs", android.content.Context.MODE_PRIVATE) }
    val vaultDir = remember { NetworkUtils.getVaultDir(context) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val files = remember(refreshTick) {
        vaultDir.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }) ?: emptyList()
    }
    val (avail, total) = remember(refreshTick) { NetworkUtils.getStorageInfo(vaultDir) }
    var customPublicUrl by remember { mutableStateOf(prefs.getString("custom_public_url", "") ?: "") }
    var usePublicQr by remember { mutableStateOf(false) }
    var showPublicUrlDialog by remember { mutableStateOf(false) }

    var sharingFileName by remember { mutableStateOf<String?>(null) }
    var shareProgress by remember { mutableIntStateOf(0) }
    var publicQrUrl by remember { mutableStateOf<String?>(null) }
    var publicQrTitle by remember { mutableStateOf("") }

    val lanUrl = "http://$lanIp:${cfg.filePort}"
    val activeVaultUrl = if (usePublicQr && customPublicUrl.startsWith("http")) customPublicUrl else lanUrl

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回大厅", color = p.green) }
            Text("极速传文件（支持跨网扫码）", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Switch(checked = cfg.fileEnabled, onCheckedChange = onToggleRunning)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.card)
                .border(1.dp, p.green.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(
                text = "同 Wi-Fi / 热点扫此码满速互传 · 别人 Wi-Fi 或流量点下方「跨网码」直接扫码下载",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.green
            )
            QrCodeCard(url = activeVaultUrl, size = 172.dp, borderColor = p.green.copy(alpha = 0.5f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(activeVaultUrl, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("机身剩余 ${NetworkUtils.formatBytes(avail)} / 共 ${NetworkUtils.formatBytes(total)}", fontSize = 11.sp, color = p.textSub)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = { showPublicUrlDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text(if (usePublicQr) "切局域网" else "公网穿透", color = p.cyan, fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(activeVaultUrl))
                            Toast.makeText(context, "已复制网址", Toast.LENGTH_SHORT).show()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("复制", color = p.green, fontSize = 11.sp) }
                }
            }
        }

        if (sharingFileName != null) {
            Text(
                text = "🌐 正在生成公网跨网二维码：$sharingFileName ($shareProgress%)...",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = p.cyan
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("已存文件 (${files.size})", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
            TextButton(onClick = { refreshTick++ }) { Text("刷新", color = p.cyan) }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.absolutePath }) { f ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text((if (f.isDirectory) "📁 " else "📄 ") + f.name, fontSize = 13.sp, color = p.textMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (f.isDirectory) "文件夹" else NetworkUtils.formatBytes(f.length()), fontSize = 11.sp, color = p.textSub)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!f.isDirectory) {
                            TextButton(
                                enabled = sharingFileName == null,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                onClick = {
                                    sharingFileName = f.name
                                    shareProgress = 0
                                    scope.launch(Dispatchers.IO) {
                                        val res = PublicFileShare.uploadForPublicQr(f) { pct ->
                                            scope.launch(Dispatchers.Main) { shareProgress = pct }
                                        }
                                        withContext(Dispatchers.Main) {
                                            sharingFileName = null
                                            res.onSuccess { url ->
                                                publicQrTitle = f.name
                                                publicQrUrl = url
                                            }.onFailure { err ->
                                                Toast.makeText(context, "公网生成失败：${err.message ?: "请检查网络"}", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                }
                            ) { Text("🌐跨网码", color = p.cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        }
                        if (!f.isDirectory && f.name.endsWith(".apk", ignoreCase = true)) {
                            TextButton(
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                onClick = { AppUpdater.installApk(context, f) }
                            ) { Text("安装", color = p.green, fontSize = 12.sp) }
                        }
                        TextButton(
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            onClick = {
                                f.deleteRecursively()
                                refreshTick++
                            }
                        ) { Text("删除", color = p.red, fontSize = 12.sp) }
                    }
                }
            }
        }
    }

    val pUrl = publicQrUrl
    if (pUrl != null) {
        AlertDialog(
            onDismissRequest = { publicQrUrl = null },
            title = { Text("🌐 跨网公网下载码（24小时有效）", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(publicQrTitle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("任何手机用 4G/5G 流量或任意 Wi-Fi 扫码即可直接下载，无需同局域网！", fontSize = 11.sp, color = p.green)
                    QrCodeCard(url = pUrl, size = 200.dp, borderColor = p.cyan)
                    Text(pUrl, fontSize = 11.sp, color = p.textSub)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(pUrl))
                    Toast.makeText(context, "已复制公网下载链接", Toast.LENGTH_SHORT).show()
                }) { Text("复制链接", color = p.cyan, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { publicQrUrl = null }) { Text("关闭") }
            }
        )
    }

    if (showPublicUrlDialog) {
        var inputUrl by remember(showPublicUrlDialog) { mutableStateOf(customPublicUrl) }
        AlertDialog(
            onDismissRequest = { showPublicUrlDialog = false },
            title = { Text("公网穿透网页地址（可选）", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("如果你在 Termux/路由器开了 cpolar、frp 或 Cloudflare Tunnel 指向本机 ${cfg.filePort} 端口，填入公网网址后顶部二维码可直接跨网扫进文件库；普通跨网发单个文件直接点文件右侧「🌐跨网码」即可，无需填写。", fontSize = 12.sp, color = p.textSub)
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it },
                        singleLine = true,
                        label = { Text("公网网址 (https://...)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = inputUrl.trim()
                    customPublicUrl = clean
                    prefs.edit().putString("custom_public_url", clean).apply()
                    usePublicQr = clean.startsWith("http")
                    showPublicUrlDialog = false
                }) { Text("保存并切换", color = p.cyan, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    usePublicQr = false
                    showPublicUrlDialog = false
                }) { Text("用回局域网") }
            }
        )
    }
}

// ============================================================================
// Settings Dialog (includes Daytime / Dark Mode switch!)
// ============================================================================
@Composable
private fun HubSettingsDialog(
    cfg: HubConfig,
    p: HubPalette,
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
    var darkMode by remember { mutableStateOf(cfg.darkMode) }
    var keepScreenOn by remember { mutableStateOf(cfg.keepScreenOnAi) }
    var fontScalePct by remember { mutableIntStateOf(cfg.fontScalePercent.coerceIn(50, 150)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置 · 外观与实时更新") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PcInputSettingsCard(p = p)
                // 全局字体缩放（50% ~ 150%，每档 5%）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.cardInner)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("全局字体大小", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                        Text("${fontScalePct}%", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = fontScalePct > 50,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            onClick = { fontScalePct = (fontScalePct - 5).coerceAtLeast(50) }
                        ) { Text("-5%", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            onClick = { fontScalePct = 100 }
                        ) { Text("100%", fontSize = 12.sp) }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = fontScalePct < 150,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            onClick = { fontScalePct = (fontScalePct + 5).coerceAtMost(150) }
                        ) { Text("+5%", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("深色模式（关闭为清新白天模式）", fontSize = 13.sp)
                    Switch(checked = darkMode, onCheckedChange = { darkMode = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("打开软件即关闭自动锁屏（常亮）", fontSize = 13.sp)
                    Switch(checked = keepScreenOn, onCheckedChange = { keepScreenOn = it })
                }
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
                    Text("立即检查更新", fontSize = 12.sp, color = p.cyan)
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
                        autoDownloadPromptInstall = autoInstall,
                        darkMode = darkMode,
                        keepScreenOnAi = keepScreenOn,
                        fontScalePercent = fontScalePct.coerceIn(50, 150)
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}


private fun loadAttachmentFromUri(context: android.content.Context, uri: Uri): ChatAttachment? {
    return runCatching {
        val cr = context.contentResolver
        var fileName = "附件"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) fileName = c.getString(idx) ?: "附件"
            }
        }
        val mime = cr.getType(uri) ?: when {
            fileName.endsWith(".jpg", true) || fileName.endsWith(".jpeg", true) -> "image/jpeg"
            fileName.endsWith(".png", true) -> "image/png"
            fileName.endsWith(".webp", true) -> "image/webp"
            else -> "text/plain"
        }
        if (mime.startsWith("image/")) {
            val rawBytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            var sample = 1
            while (opts.outWidth / sample > 1280 || opts.outHeight / sample > 1280) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return null
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            bmp.recycle()
            val jpgBytes = baos.toByteArray()
            val b64 = Base64.encodeToString(jpgBytes, Base64.NO_WRAP)
            ChatAttachment(
                name = fileName,
                mimeType = "image/jpeg",
                isImage = true,
                base64Data = b64,
                sizeBytes = jpgBytes.size.toLong()
            )
        } else {
            val rawBytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val txt = String(rawBytes, Charsets.UTF_8).take(30_000)
            ChatAttachment(
                name = fileName,
                mimeType = mime,
                isImage = false,
                textContent = txt,
                sizeBytes = rawBytes.size.toLong()
            )
        }
    }.getOrNull()
}

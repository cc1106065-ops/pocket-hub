package com.pockethub.print

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class RecentDocItem(
    val name: String,
    val path: String,
    val uri: Uri,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val ext: String
) {
    val isPdf: Boolean get() = ext == "pdf"
}

private data class AppPalette(
    val isDark: Boolean,
    val bg: Color,
    val card: Color,
    val cardInner: Color,
    val previewBg: Color,
    val border: Color,
    val accent: Color,
    val green: Color,
    val amber: Color,
    val red: Color,
    val textMain: Color,
    val textSub: Color,
    val onAccent: Color
)

private fun paletteFor(isDark: Boolean): AppPalette = if (isDark) {
    AppPalette(
        isDark = true,
        bg = Color(0xFF0A0F1A),
        card = Color(0xFF111B2E),
        cardInner = Color(0xFF18253D),
        previewBg = Color(0xFF1E293B),
        border = Color(0xFF26354F),
        accent = Color(0xFF38BDF8),
        green = Color(0xFF10B981),
        amber = Color(0xFFF59E0B),
        red = Color(0xFFEF4444),
        textMain = Color(0xFFF1F5F9),
        textSub = Color(0xFF94A3B8),
        onAccent = Color.Black
    )
} else {
    AppPalette(
        isDark = false,
        bg = Color(0xFFF1F5F9),
        card = Color(0xFFFFFFFF),
        cardInner = Color(0xFFE2E8F0),
        previewBg = Color(0xFFCBD5E1),
        border = Color(0xFFCBD5E1),
        accent = Color(0xFF0284C7),
        green = Color(0xFF059669),
        amber = Color(0xFFD97706),
        red = Color(0xFFDC2626),
        textMain = Color(0xFF0F172A),
        textSub = Color(0xFF475569),
        onAccent = Color.White
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AutoUpdater.startBackgroundLoop(applicationContext)
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val f = File(filesDir, "last_crash.txt")
                f.writeText("${throwable::class.java.simpleName}: ${throwable.message}\n" +
                    throwable.stackTrace.take(8).joinToString("\n"))
            }
            prevHandler?.uncaughtException(thread, throwable)
        }
        setContent {
            val prefs = remember { getSharedPreferences("direct_print_prefs", Context.MODE_PRIVATE) }
            var isDarkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
            val pal = paletteFor(isDarkMode)

            MaterialTheme(
                colorScheme = if (isDarkMode) {
                    darkColorScheme(primary = pal.accent, background = pal.bg, surface = pal.card)
                } else {
                    lightColorScheme(primary = pal.accent, background = pal.bg, surface = pal.card)
                }
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = pal.bg) {
                    DirectPrintRoot(
                        prefs = prefs,
                        pal = pal,
                        onToggleTheme = {
                            isDarkMode = !isDarkMode
                            prefs.edit().putBoolean("dark_mode", isDarkMode).apply()
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AutoUpdater.startBackgroundLoop(applicationContext)
        AutoUpdater.triggerCheckNow(applicationContext, isManual = false)
    }
}

private fun loadSavedOptions(prefs: SharedPreferences): PrintOptions {
    fun <T : Enum<T>> readEnum(key: String, values: Array<T>, def: T): T {
        val name = prefs.getString(key, null) ?: return def
        return values.firstOrNull { it.name == name } ?: def
    }
    return PrintOptions(
        paperSize = readEnum("opt_paper", PaperSizeOption.entries.toTypedArray(), PaperSizeOption.A4),
        colorMode = readEnum("opt_color", ColorModeOption.entries.toTypedArray(), ColorModeOption.BW),
        quality = readEnum("opt_quality", QualityOption.entries.toTypedArray(), QualityOption.NORMAL),
        tray = readEnum("opt_tray", TrayOption.entries.toTypedArray(), TrayOption.DEFAULT_TRAY),
        mediaType = readEnum("opt_media", MediaTypeOption.entries.toTypedArray(), MediaTypeOption.PLAIN),
        scaleMode = readEnum("opt_scale", ScaleModeOption.entries.toTypedArray(), ScaleModeOption.FIT),
        orientation = readEnum("opt_orient", OrientationOption.entries.toTypedArray(), OrientationOption.AUTO),
        copies = 1
    )
}

private fun saveOptions(prefs: SharedPreferences, opt: PrintOptions) {
    prefs.edit()
        .putString("opt_paper", opt.paperSize.name)
        .putString("opt_color", opt.colorMode.name)
        .putString("opt_quality", opt.quality.name)
        .putString("opt_media", opt.mediaType.name)
        .putString("opt_scale", opt.scaleMode.name)
        .putString("opt_orient", opt.orientation.name)
        .commit()
}

@Composable
private fun DirectPrintRoot(
    prefs: SharedPreferences,
    pal: AppPalette,
    onToggleTheme: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var lastCrashLog by remember {
        mutableStateOf(
            runCatching {
                val f = File(context.filesDir, "last_crash.txt")
                if (f.exists()) f.readText().take(360) else ""
            }.getOrDefault("")
        )
    }

    var hasStoragePerm by remember { mutableStateOf(checkStoragePermission(context)) }
    var recentDocs by remember { mutableStateOf<List<RecentDocItem>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }

    // 选中的文档 & 预览状态（null = 最近文档列表；非null = 直接进打印预览）
    var selectedDoc by remember { mutableStateOf<RecentDocItem?>(null) }
    var totalPages by remember { mutableIntStateOf(1) }
    var previewPageIdx by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selectedPages by remember { mutableStateOf<Set<Int>>(setOf(0)) }

    // 完整打印模式/选项（自动持久化）
    var printOptions by remember { mutableStateOf(loadSavedOptions(prefs)) }
    var showOptionsPanel by remember { mutableStateOf(false) }
    var pagePickMode by remember { mutableStateOf("ALL") }
    var customPickerOpen by remember { mutableStateOf(false) }
    var customPageInput by remember { mutableStateOf("") }

    fun updateOptions(newOpt: PrintOptions) {
        printOptions = newOpt
        saveOptions(prefs, newOpt)
    }

    // 打印队列 & USB 自动检测打印状态
    var queuedWaitPrint by remember { mutableStateOf(false) }
    var printingNow by remember { mutableStateOf(false) }
    var retryTick by remember { mutableIntStateOf(0) }
    var retryCount by remember { mutableIntStateOf(0) }
    var usbDevice by remember { mutableStateOf<UsbDevice?>(UsbPrinterManager.findPrinter(context)) }
    var usbPermGranted by remember { mutableStateOf(usbDevice?.let { UsbPrinterManager.hasPermission(context, it) } ?: false) }
    var requestedUsbForCurrent by remember { mutableStateOf(false) }
    var printStatusMsg by remember { mutableStateOf("") }
    var driverProbeMsg by remember { mutableStateOf("") }
    var updateBannerMsg by remember { mutableStateOf(AutoUpdater.bannerMessage) }
    var updateChecking by remember { mutableStateOf(AutoUpdater.isCheckingOrUpdating) }
    var testPrinting by remember { mutableStateOf(false) }
    var testPrintMsg by remember { mutableStateOf("") }

    // 设置页与高级开关（全部持久化）
    var showSettingsPage by remember { mutableStateOf(false) }
    var autoUpdateEnabled by remember { mutableStateOf(prefs.getBoolean("auto_update_enabled", true)) }
    var autoRetryEnabled by remember { mutableStateOf(prefs.getBoolean("auto_retry_enabled", true)) }
    var keepScreenOnEnabled by remember { mutableStateOf(prefs.getBoolean("keep_screen_on", true)) }
    var protocolMode by remember { mutableIntStateOf(prefs.getInt("protocol_mode", 0)) }
    var suHasRoot by remember { mutableStateOf(false) }
    var suStatusText by remember { mutableStateOf("点击下方按钮检测 / 申请 Root (su) 权限") }
    var suChecking by remember { mutableStateOf(false) }
    var cacheSizeLabel by remember { mutableStateOf("") }

    val legacyPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasStoragePerm = granted || checkStoragePermission(context)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            selectedDoc = buildDocFromUri(context, uri)
            queuedWaitPrint = false
            printStatusMsg = ""
            showOptionsPanel = false
        }
    }

    // 监听 USB 插拔与授权广播
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED,
                    UsbManager.ACTION_USB_DEVICE_DETACHED,
                    UsbPrinterManager.ACTION_USB_PERMISSION -> {
                        val dev = UsbPrinterManager.findPrinter(ctx)
                        usbDevice = dev
                        usbPermGranted = dev?.let { UsbPrinterManager.hasPermission(ctx, it) } ?: false
                        if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                            requestedUsbForCurrent = false
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(UsbPrinterManager.ACTION_USB_PERMISSION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    // 系统返回手势逐级返回：先关设置页 / 收起选项面板 -> 再退回最近文档列表
    BackHandler(enabled = showSettingsPage || showOptionsPanel || customPickerOpen || selectedDoc != null) {
        if (showSettingsPage) {
            showSettingsPage = false
        } else if (showOptionsPanel) {
            showOptionsPanel = false
        } else if (customPickerOpen) {
            customPickerOpen = false
        } else if (selectedDoc != null) {
            queuedWaitPrint = false
            selectedDoc = null
        }
    }

    // 启动即扫描最近文档 & 检测驱动
    LaunchedEffect(hasStoragePerm) {
        driverProbeMsg = withContext(Dispatchers.IO) { GutenBridge.probe(context) }
        if (hasStoragePerm) {
            if (recentDocs.isEmpty()) scanning = true
            val firstList = withContext(Dispatchers.IO) { scanRecentDocumentsOnly() }
            if (firstList != recentDocs) recentDocs = firstList
            scanning = false
        }
    }

    // 每 2 秒静默实时刷新最近文档（不闪烁、不清空列表）
    LaunchedEffect(hasStoragePerm, selectedDoc) {
        if (!hasStoragePerm || selectedDoc != null) return@LaunchedEffect
        while (true) {
            delay(2000L)
            val latest = withContext(Dispatchers.IO) { scanRecentDocumentsOnly() }
            if (latest != recentDocs) {
                recentDocs = latest
            }
        }
    }

    // 定时轮询 USB 状态
    LaunchedEffect(Unit) {
        while (true) {
            val dev = UsbPrinterManager.findPrinter(context)
            usbDevice = dev
            usbPermGranted = dev?.let { UsbPrinterManager.hasPermission(context, it) } ?: false
            if (dev == null) requestedUsbForCurrent = false
            delay(1000L)
        }
    }

    // 同步打印状态到后台更新器，避免正在发打印指令时中断
    LaunchedEffect(printingNow, testPrinting) {
        AutoUpdater.isPrintingActive = printingNow || testPrinting
    }
    LaunchedEffect(autoUpdateEnabled) {
        AutoUpdater.autoCheckEnabled = autoUpdateEnabled
    }
    LaunchedEffect(showSettingsPage) {
        if (showSettingsPage) {
            val totalB = withContext(Dispatchers.IO) {
                context.cacheDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
            }
            cacheSizeLabel = formatSize(totalB)
            suChecking = true
            val (ok, msg) = withContext(Dispatchers.IO) { AutoUpdater.probeSuStatus() }
            suHasRoot = ok
            suStatusText = msg
            suChecking = false
        }
    }

    // 绑定进程级常驻后台更新器（每 5 秒无限后台检测，切页/切后台不停止）
    DisposableEffect(Unit) {
        AutoUpdater.startBackgroundLoop(context.applicationContext)
        val syncState = {
            updateBannerMsg = AutoUpdater.bannerMessage
            updateChecking = AutoUpdater.isCheckingOrUpdating
        }
        AutoUpdater.onStateChanged = syncState
        syncState()
        onDispose {
            if (AutoUpdater.onStateChanged === syncState) {
                AutoUpdater.onStateChanged = null
            }
        }
    }

    // 打开文档后自动加载页数和第1页预览
    LaunchedEffect(selectedDoc) {
        val doc = selectedDoc ?: return@LaunchedEffect
        previewPageIdx = 0
        val count = withContext(Dispatchers.IO) { countDocPages(context, doc) }
        totalPages = count.coerceAtLeast(1)
        pagePickMode = "ALL"
        customPickerOpen = false
        customPageInput = ""
        selectedPages = (0 until totalPages).toSet()
        if (printOptions.copies != 1) {
            printOptions = printOptions.copy(copies = 1)
        }
    }

    LaunchedEffect(selectedDoc, previewPageIdx) {
        val doc = selectedDoc ?: return@LaunchedEffect
        previewBitmap = withContext(Dispatchers.IO) { renderDocBitmap(context, doc, previewPageIdx, forPrint = false) }
    }

    // 打印或断线自动重试期间保持屏幕常亮，防止息屏断 USB
    DisposableEffect(queuedWaitPrint, printingNow, keepScreenOnEnabled) {
        val act = context as? ComponentActivity
        if (keepScreenOnEnabled && (queuedWaitPrint || printingNow)) {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // 核心：排队后插上佳能 iP2780 自动申请权限并开打；断线/驱动异常自动保留全部页码并无限重连重打
    LaunchedEffect(queuedWaitPrint, usbDevice, usbPermGranted, printingNow, retryTick) {
        if (!queuedWaitPrint || printingNow) return@LaunchedEffect
        val dev = usbDevice ?: return@LaunchedEffect
        if (!usbPermGranted) {
            if (!requestedUsbForCurrent) {
                requestedUsbForCurrent = true
                printStatusMsg = "检测到打印机，正在请求 USB 权限..."
                UsbPrinterManager.requestPermission(context, dev)
            }
            return@LaunchedEffect
        }
        val doc = selectedDoc ?: return@LaunchedEffect
        val pagesToPrint = selectedPages.sorted().filter { it in 0 until totalPages }
        if (pagesToPrint.isEmpty()) {
            queuedWaitPrint = false
            printStatusMsg = "请至少选择 1 页"
            return@LaunchedEffect
        }

        printingNow = true
        val activeOpt = printOptions
        val pagesDesc = pagesToPrint.joinToString(",") { "${it + 1}" }
        scope.launch {
            var succeeded = false
            var totalSentBytes = 0L
            var lastDiag = ""
            try {
                for (copyNum in 1..activeOpt.copies) {
                    val copyTag = if (activeOpt.copies > 1) " [第${copyNum}/${activeOpt.copies}份]" else ""
                    for ((idx, pageIdx) in pagesToPrint.withIndex()) {
                        if (!queuedWaitPrint) throw IllegalStateException("用户已手动取消")
                        printStatusMsg = "正在渲染第 ${pageIdx + 1} 面 (${idx + 1}/${pagesToPrint.size})$copyTag..."
                        val bmp = withContext(Dispatchers.IO) {
                            renderDocBitmap(context, doc, pageIdx, forPrint = true)
                        } ?: throw IllegalStateException("无法读取第 ${pageIdx + 1} 页画面")

                        val outPrn = File(context.cacheDir, "print_page_${pageIdx}.prn")
                        val bytesLen = withContext(Dispatchers.IO) {
                            GutenBridge.renderBitmapToCanonFile(context, bmp, activeOpt, outPrn, protocolMode)
                        }
                        bmp.recycle()
                        if (bytesLen <= 0L) {
                            throw IllegalStateException("驱动生成打印指令失败 (ret=$bytesLen, ${GutenBridge.lastError()}, $driverProbeMsg)")
                        }

                        // 发送前再确认一次打印机仍在线
                        val liveDev = UsbPrinterManager.findPrinter(context)
                            ?: throw IllegalStateException("USB 线已松动断开")
                        printStatusMsg = "正在发送到佳能 iP2780（第 ${pageIdx + 1} 面 · ${bytesLen / 1024} KB）$copyTag..."
                        val sendRes = withContext(Dispatchers.IO) {
                            UsbPrinterManager.sendFileToPrinter(context, liveDev, outPrn) { pct ->
                                mainHandler.post {
                                    printStatusMsg = "发送第 ${pageIdx + 1} 面$copyTag... $pct%"
                                }
                            }
                        }
                        val sr = sendRes.getOrThrow()
                        totalSentBytes += sr.bytesSent
                        val stHex = if (sr.portStatus >= 0) "st=0x${sr.portStatus.toString(16)}" else "st=na"
                        val inTag = "in=${sr.backChannelBytes}B"
                        lastDiag = "${GutenBridge.lastError()} $stHex $inTag"
                    }
                }
                succeeded = true
                queuedWaitPrint = false
                retryCount = 0
                printStatusMsg = "✅ 已发送到佳能 iP2780（第 $pagesDesc 面 × ${activeOpt.copies} 份 · ${totalSentBytes / 1024} KB · $lastDiag）"
                Toast.makeText(context, "打印已全部发送到佳能 iP2780", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                if (!queuedWaitPrint) {
                    printStatusMsg = "已取消打印"
                } else if (!autoRetryEnabled) {
                    queuedWaitPrint = false
                    printStatusMsg = "❌ 打印异常：${e.message}（已在设置中关闭自动重打）"
                } else {
                    // 断线或任何异常都不放弃：保留全部页码，2秒后自动重连重打！
                    retryCount += 1
                    requestedUsbForCurrent = false
                    printStatusMsg = "⚠️ 连接中断/异常(${e.message})，已保留第 $pagesDesc 面，正在等线接稳自动重打（第 ${retryCount} 次）..."
                    delay(2000L)
                    if (queuedWaitPrint) {
                        val freshDev = UsbPrinterManager.findPrinter(context)
                        usbDevice = freshDev
                        usbPermGranted = freshDev?.let { UsbPrinterManager.hasPermission(context, it) } ?: false
                        retryTick += 1
                    }
                }
            } finally {
                printingNow = false
                if (!succeeded && !queuedWaitPrint) {
                    retryCount = 0
                }
            }
        }
    }

    // ========================================================================
    // 界面 S：设置中心（Root su 检测、自动更新、驱动协议、断线重打、缓存与外观）
    // ========================================================================
    if (showSettingsPage) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(pal.bg)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    onClick = { showSettingsPage = false }
                ) { Text("← 返回", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.accent) }
                Text("⚙ 设置中心", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.textMain)
                Text("v${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = pal.textSub)
            }

            // 1. Root (su) 权限与自动更新
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(pal.card)
                    .border(1.dp, pal.border, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("🛡 Root (su) 权限与自动更新", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.textMain)
                Text(
                    if (suChecking) "正在检测 su 命令..." else if (suHasRoot) "🟢 $suStatusText" else "⚪ $suStatusText",
                    fontSize = 12.sp,
                    color = if (suHasRoot) pal.green else pal.textSub
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (suChecking) return@Button
                            suChecking = true
                            scope.launch {
                                val (ok, msg) = withContext(Dispatchers.IO) { AutoUpdater.probeSuStatus() }
                                suHasRoot = ok
                                suStatusText = msg
                                suChecking = false
                                Toast.makeText(context, if (ok) "Root (su) 权限正常！" else "未获取到 su 权限", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = pal.accent, contentColor = pal.onAccent)
                    ) { Text(if (suChecking) "检测中..." else "申请 / 检测 su 权限", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = { AutoUpdater.triggerCheckNow(context.applicationContext, isManual = true) },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (updateChecking) "检测中..." else "立即检测更新", fontSize = 12.sp, color = pal.accent) }
                }
                if (updateBannerMsg.isNotBlank()) {
                    Text(updateBannerMsg, fontSize = 12.sp, color = pal.accent, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.cardInner)
                        .clickable {
                            autoUpdateEnabled = !autoUpdateEnabled
                            prefs.edit().putBoolean("auto_update_enabled", autoUpdateEnabled).apply()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("后台每 5 秒自动检测更新", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.textMain)
                        Text("发现新版本自动下载并静默覆盖安装重启", fontSize = 11.sp, color = pal.textSub)
                    }
                    Text(
                        if (autoUpdateEnabled) "已开启" else "已关闭",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (autoUpdateEnabled) pal.green else pal.textSub
                    )
                }
            }

            // 2. 佳能打印机与驱动高级设置
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(pal.card)
                    .border(1.dp, pal.border, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("🖨 佳能驱动协议与打印策略", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.textMain)
                Text("驱动协议模式（默认 iP2700 标准，异常时可切换）：", fontSize = 12.sp, color = pal.textSub)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val pModes = listOf("iP2700 标准", "纯 BJL", "iP2600 兼容")
                    pModes.forEachIndexed { idx, label ->
                        val sel = protocolMode == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) pal.accent else pal.cardInner)
                                .clickable {
                                    protocolMode = idx
                                    prefs.edit().putInt("protocol_mode", idx).apply()
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) pal.onAccent else pal.textMain, maxLines = 1)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.cardInner)
                        .clickable {
                            autoRetryEnabled = !autoRetryEnabled
                            prefs.edit().putBoolean("auto_retry_enabled", autoRetryEnabled).apply()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("断线 / 异常无限自动重打", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.textMain)
                        Text("线松动断开时保留全部所选页码，接稳自动重打", fontSize = 11.sp, color = pal.textSub)
                    }
                    Text(
                        if (autoRetryEnabled) "已开启" else "已关闭",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (autoRetryEnabled) pal.green else pal.textSub
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.cardInner)
                        .clickable {
                            keepScreenOnEnabled = !keepScreenOnEnabled
                            prefs.edit().putBoolean("keep_screen_on", keepScreenOnEnabled).apply()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("打印及排队期间保持屏幕常亮", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.textMain)
                        Text("防止手机息屏导致 OTG USB 供电中断", fontSize = 11.sp, color = pal.textSub)
                    }
                    Text(
                        if (keepScreenOnEnabled) "已开启" else "已关闭",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (keepScreenOnEnabled) pal.green else pal.textSub
                    )
                }

                Text(
                    "USB 状态：${if (usbDevice != null) UsbPrinterManager.describeDevice(usbDevice) else "未连接"}（权限：${if (usbPermGranted) "已授权" else "未授权"}）",
                    fontSize = 11.sp,
                    color = pal.textSub
                )
                Text("驱动探测：$driverProbeMsg", fontSize = 11.sp, color = pal.textSub)
                if (usbDevice != null) {
                    OutlinedButton(
                        onClick = {
                            usbDevice?.let { UsbPrinterManager.requestPermission(context, it) }
                            Toast.makeText(context, "已发起 USB 权限请求", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("重新申请 USB 打印机权限", fontSize = 12.sp, color = pal.accent) }
                }
            }

            // 3. 外观与缓存清理
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(pal.card)
                    .border(1.dp, pal.border, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("🎨 外观与系统工具", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.textMain)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onToggleTheme() },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (pal.isDark) "☀ 切换白天模式" else "🌙 切换夜间模式", fontSize = 12.sp, color = pal.textMain) }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    context.cacheDir.listFiles()?.forEach { f ->
                                        if (f.isFile && (f.name.endsWith(".prn") || f.name.endsWith(".apk") || f.name.endsWith(".tmp"))) {
                                            runCatching { f.delete() }
                                        }
                                    }
                                }
                                cacheSizeLabel = "0 B"
                                Toast.makeText(context, "已清理打印与更新缓存", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("清理缓存 ($cacheSizeLabel)", fontSize = 12.sp, color = pal.accent) }
                }
                if (lastCrashLog.isNotBlank()) {
                    Text("最近异常记录：$lastCrashLog", fontSize = 10.sp, color = pal.red, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    OutlinedButton(
                        onClick = {
                            lastCrashLog = ""
                            runCatching { File(context.filesDir, "last_crash.txt").delete() }
                            Toast.makeText(context, "已清空异常日志", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("清空异常日志", fontSize = 12.sp, color = pal.red) }
                }
            }
        }
        return
    }

    // ========================================================================
    // 界面 A：打开即「最近文档」（仅显示文档，不混入图片/缩略图）
    // ========================================================================
    if (selectedDoc == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(pal.bg)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "极速直打 v${BuildConfig.VERSION_NAME}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = pal.textMain,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (updateChecking) pal.amber.copy(alpha = 0.2f) else pal.accent.copy(alpha = 0.16f))
                                .border(1.dp, if (updateChecking) pal.amber else pal.accent, RoundedCornerShape(12.dp))
                                .clickable {
                                    AutoUpdater.triggerCheckNow(context.applicationContext, isManual = true)
                                }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                if (updateChecking) "检测中..." else "手动更新",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (updateChecking) pal.amber else pal.accent,
                                maxLines = 1
                            )
                        }
                    }
                    Text(
                        if (usbDevice != null) "🟢 ${UsbPrinterManager.describeDevice(usbDevice)}"
                        else "⚪ 未插打印机（可先选文档与模式再插线）",
                        fontSize = 11.sp,
                        color = if (usbDevice != null) pal.green else pal.textSub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(pal.card)
                            .border(1.dp, pal.border, RoundedCornerShape(14.dp))
                            .clickable { onToggleTheme() }
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text(
                            if (pal.isDark) "☀" else "🌙",
                            fontSize = 12.sp,
                            color = pal.textMain
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(pal.card)
                            .border(1.dp, pal.border, RoundedCornerShape(14.dp))
                            .clickable { showSettingsPage = true }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "⚙ 设置",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pal.textMain
                        )
                    }
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        onClick = { filePickerLauncher.launch(arrayOf("application/pdf", "text/plain")) }
                    ) { Text("📂 选文档", fontSize = 11.sp, color = pal.accent) }
                }
            }

            if (lastCrashLog.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.red.copy(alpha = 0.14f))
                        .border(1.dp, pal.red, RoundedCornerShape(10.dp))
                        .clickable {
                            lastCrashLog = ""
                            runCatching { File(context.filesDir, "last_crash.txt").delete() }
                        }
                        .padding(10.dp)
                ) {
                    Text("上次异常记录（点此关闭，可截图发我）：", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pal.red)
                    Text(lastCrashLog, fontSize = 10.sp, color = pal.textMain, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
            }

            if (updateBannerMsg.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.accent.copy(alpha = 0.15f))
                        .border(1.dp, pal.accent, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(updateBannerMsg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.textMain)
                }
            }

            // 首页顶部一键「测试打印页」
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (testPrinting || printingNow) return@Button
                        val dev = UsbPrinterManager.findPrinter(context)
                        if (dev == null) {
                            testPrintMsg = "⚠️ 未检测到佳能 iP2780，请插紧 USB 线"
                            return@Button
                        }
                        if (!UsbPrinterManager.hasPermission(context, dev)) {
                            testPrintMsg = "正在申请 USB 权限，授权后再点一次即可打印"
                            UsbPrinterManager.requestPermission(context, dev)
                            return@Button
                        }
                        testPrinting = true
                        scope.launch {
                            try {
                                testPrintMsg = "正在生成测试页..."
                                val outPrn = File(context.cacheDir, "test_page.prn")
                                val bytesLen = withContext(Dispatchers.IO) {
                                    val bmp = GutenBridge.generateTestPageBitmap()
                                    val n = GutenBridge.renderBitmapToCanonFile(context, bmp, PrintOptions(), outPrn, protocolMode)
                                    bmp.recycle()
                                    n
                                }
                                if (bytesLen <= 0L) {
                                    throw IllegalStateException("渲染失败(${GutenBridge.lastError()})")
                                }
                                testPrintMsg = "正在发送测试页 (${bytesLen / 1024} KB)..."
                                val res = withContext(Dispatchers.IO) {
                                    UsbPrinterManager.sendFileToPrinter(context, dev, outPrn) { pct ->
                                        mainHandler.post { testPrintMsg = "测试页发送中 $pct%..." }
                                    }
                                }
                                val sr = res.getOrThrow()
                                testPrintMsg = "✅ 测试页已发送 (${sr.bytesSent / 1024} KB)"
                                Toast.makeText(context, "测试页已发送到佳能 iP2780", Toast.LENGTH_SHORT).show()
                            } catch (e: Throwable) {
                                testPrintMsg = "❌ 测试打印失败：${e.message}"
                            } finally {
                                testPrinting = false
                            }
                        }
                    },
                    enabled = !testPrinting && !printingNow,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = pal.green, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        if (testPrinting) "正在发送测试页..." else "🖨 测试打印页（一键测进纸出字）",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (testPrintMsg.isNotBlank()) {
                Text(
                    testPrintMsg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (testPrintMsg.startsWith("✅")) pal.green else if (testPrintMsg.startsWith("❌") || testPrintMsg.startsWith("⚠️")) pal.amber else pal.accent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!hasStoragePerm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(pal.card)
                        .border(1.dp, pal.amber, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("需要文件读取权限才能自动列出最近保存的 PDF / TXT 文档", fontSize = 12.sp, color = pal.textMain)
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                                runCatching { context.startActivity(i) }
                            } else {
                                legacyPermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = pal.amber, contentColor = Color.Black)
                    ) { Text("一键授权读取最近文档", fontWeight = FontWeight.Bold) }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("仅文档（共 ${recentDocs.size} 份）· 驱动：$driverProbeMsg", fontSize = 10.sp, color = pal.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    hasStoragePerm = checkStoragePermission(context)
                    if (hasStoragePerm) {
                        scope.launch {
                            val latest = withContext(Dispatchers.IO) { scanRecentDocumentsOnly() }
                            if (latest != recentDocs) recentDocs = latest
                        }
                    }
                }) { Text("刷新", fontSize = 12.sp, color = pal.accent) }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (scanning && recentDocs.isEmpty()) {
                    item { Text("正在扫描最近保存的文档...", fontSize = 15.sp, color = pal.textSub) }
                } else if (recentDocs.isEmpty()) {
                    item { Text("未扫描到最近 PDF/TXT 文档，可点击右上角「选文档」直接打开。", fontSize = 15.sp, color = pal.textSub) }
                } else {
                    items(recentDocs, key = { it.uri.toString() }) { doc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 98.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(pal.card)
                                .border(1.dp, pal.border, RoundedCornerShape(14.dp))
                                .clickable {
                                    selectedDoc = doc
                                    queuedWaitPrint = false
                                    printStatusMsg = ""
                                    showOptionsPanel = false
                                }
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (doc.isPdf) Color(0xFFDC2626) else pal.accent)
                                        .padding(horizontal = 9.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        doc.ext.uppercase(Locale.US),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = doc.name,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = pal.textMain,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val tStr = formatDocTime(doc.modifiedMs)
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            tStr,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = pal.accent
                                        )
                                        Text(
                                            "· ${formatSize(doc.sizeBytes)} · ${doc.path}",
                                            fontSize = 12.sp,
                                            color = pal.textSub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Text("预览 →", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.accent)
                        }
                    }
                }
            }
        }
        return
    }

    // ========================================================================
    // 界面 B：点开文档直接进「打印预览 + 全套打印模式选项 + 先排队插线自动打」
    // ========================================================================
    val doc = selectedDoc ?: return
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pal.bg)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                onClick = {
                    queuedWaitPrint = false
                    selectedDoc = null
                }
            ) { Text("← 文档", color = pal.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }

            Text(
                doc.name,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = pal.textMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${previewPageIdx + 1}/$totalPages", fontSize = 12.sp, color = pal.accent, fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(pal.card)
                        .border(1.dp, pal.border, RoundedCornerShape(14.dp))
                        .clickable { onToggleTheme() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(if (pal.isDark) "☀" else "🌙", fontSize = 12.sp)
                }
            }
        }

        if (updateBannerMsg.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(pal.accent.copy(alpha = 0.15f))
                    .border(1.dp, pal.accent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(updateBannerMsg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = pal.textMain)
            }
        }

        // 预览画面区（黑白模式实时预览灰度效果）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(pal.previewBg)
                .border(1.dp, pal.border, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBitmap
            if (bmp != null) {
                val previewFilter = remember(printOptions.colorMode) {
                    if (printOptions.colorMode.forceGray) {
                        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                    } else null
                }
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "打印预览",
                    modifier = Modifier.fillMaxSize().padding(6.dp),
                    contentScale = ContentScale.Fit,
                    colorFilter = previewFilter
                )
            } else {
                Text("加载预览中...", color = pal.textSub, fontSize = 13.sp)
            }
        }

        // 底部控制卡片：选面 + 完整打印模式选项 + 打印按钮
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(pal.card)
                .border(1.dp, pal.border, RoundedCornerShape(12.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. 打印份数（挪到最上面，按钮高度与选面按钮一致）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "打印份数",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = pal.textMain,
                    modifier = Modifier.padding(end = 2.dp)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(pal.cardInner)
                        .clickable {
                            if (printOptions.copies > 1) updateOptions(printOptions.copy(copies = printOptions.copies - 1))
                        }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("－", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = pal.textMain)
                }
                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(pal.accent)
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${printOptions.copies} 份", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = pal.onAccent)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(pal.cardInner)
                        .clickable {
                            if (printOptions.copies < 20) updateOptions(printOptions.copy(copies = printOptions.copies + 1))
                        }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("＋", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = pal.textMain)
                }
            }

            // 2. 选页模式：单页 / 双页 / 全部 / 自由选择
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val oddPages = (0 until totalPages).filter { it % 2 == 0 }.toSet()
                val evenPages = (0 until totalPages).filter { it % 2 == 1 }.toSet()
                val allPages = (0 until totalPages).toSet()

                val modeButtons = buildList {
                    add(Triple("ODD", "单页", oddPages))
                    if (totalPages >= 2) add(Triple("EVEN", "双页", evenPages))
                    add(Triple("ALL", "全部(${totalPages}页)", allPages))
                    add(Triple("CUSTOM", "自由选择", selectedPages))
                }
                modeButtons.forEach { (modeKey, label, targetSet) ->
                    val active = pagePickMode == modeKey
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) pal.accent else pal.cardInner)
                            .clickable {
                                if (modeKey == "CUSTOM") {
                                    if (pagePickMode == "CUSTOM") {
                                        customPickerOpen = !customPickerOpen
                                    } else {
                                        pagePickMode = "CUSTOM"
                                        customPickerOpen = true
                                        selectedPages = emptySet()
                                        customPageInput = ""
                                    }
                                } else {
                                    pagePickMode = modeKey
                                    customPickerOpen = false
                                    selectedPages = targetSet
                                    previewPageIdx = targetSet.firstOrNull() ?: 0
                                }
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val displayLabel = if (modeKey == "CUSTOM" && active) {
                            if (customPickerOpen) "自由选择 ▲" else "自由选择 ▼"
                        } else label
                        Text(
                            displayLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) pal.onAccent else pal.textMain,
                            maxLines = 1
                        )
                    }
                }
            }

            // 点选「自由选择」展开，再点一次自动收起；超过 10 页支持逗号输入（如 1,20 或 1-3,20）
            if (pagePickMode == "CUSTOM" && customPickerOpen) {
                if (totalPages > 10) {
                    OutlinedTextField(
                        value = customPageInput,
                        onValueChange = { txt ->
                            customPageInput = txt
                            val parsed = parseCommaPages(txt, totalPages)
                            selectedPages = parsed
                            parsed.lastOrNull()?.let { previewPageIdx = it }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = {
                            Text(
                                "逗号输入页码，如 1,20 或 1-3,20（共${totalPages}页）",
                                fontSize = 12.sp,
                                color = pal.textSub
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = pal.textMain,
                            unfocusedTextColor = pal.textMain,
                            focusedBorderColor = pal.accent,
                            unfocusedBorderColor = pal.border
                        )
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items((0 until totalPages).toList()) { idx ->
                            val picked = selectedPages.contains(idx)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (picked) pal.green else pal.cardInner)
                                    .clickable {
                                        previewPageIdx = idx
                                        selectedPages = if (picked) {
                                            selectedPages - idx
                                        } else {
                                            selectedPages + idx
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    "P${idx + 1}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (picked) Color.White else pal.textSub
                                )
                            }
                        }
                    }
                }
            }

            // 3. 当前模式摘要栏 + 一键展开打印选项
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(pal.cardInner)
                    .clickable { showOptionsPanel = !showOptionsPanel }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        printOptions.shortSummary(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = pal.textMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${printOptions.scaleMode.label} · ${printOptions.orientation.label} · " +
                            if (usbDevice != null) "🟢 iP2780 已连" else "⚪ 待插 USB",
                        fontSize = 10.sp,
                        color = pal.textSub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    if (showOptionsPanel) "收起选项 ▲" else "⚙ 全部选项 ▼",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = pal.accent
                )
            }

            // 4. 打印选项面板（已移除进纸盘，保留色彩/质量/纸张/纸型/缩放/方向）
            if (showOptionsPanel) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(8.dp))
                        .background(pal.bg)
                        .border(1.dp, pal.border, RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "以下 6 项更改后自动保存为下次默认（份数与单/双页每次重置）",
                        fontSize = 10.sp,
                        color = pal.green,
                        fontWeight = FontWeight.SemiBold
                    )
                    OptionChipRow(
                        title = "色彩模式",
                        items = ColorModeOption.entries,
                        selected = printOptions.colorMode,
                        labelOf = { it.label },
                        pal = pal,
                        onSelect = { updateOptions(printOptions.copy(colorMode = it)) }
                    )
                    OptionChipRow(
                        title = "打印质量",
                        items = QualityOption.entries,
                        selected = printOptions.quality,
                        labelOf = { it.label },
                        pal = pal,
                        onSelect = { updateOptions(printOptions.copy(quality = it)) }
                    )
                    OptionChipRow(
                        title = "纸张尺寸",
                        items = PaperSizeOption.entries,
                        selected = printOptions.paperSize,
                        labelOf = { it.label },
                        pal = pal,
                        onSelect = { updateOptions(printOptions.copy(paperSize = it)) }
                    )
                    OptionChipRow(
                        title = "纸张类型",
                        items = MediaTypeOption.entries,
                        selected = printOptions.mediaType,
                        labelOf = { it.label },
                        pal = pal,
                        onSelect = { updateOptions(printOptions.copy(mediaType = it)) }
                    )
                    OptionChipRow(
                        title = "缩放模式",
                        items = ScaleModeOption.entries,
                        selected = printOptions.scaleMode,
                        labelOf = { it.label },
                        pal = pal,
                        onSelect = { updateOptions(printOptions.copy(scaleMode = it)) }
                    )
                    OptionChipRow(
                        title = "页面方向",
                        items = OrientationOption.entries,
                        selected = printOptions.orientation,
                        labelOf = { it.label },
                        pal = pal,
                        onSelect = { updateOptions(printOptions.copy(orientation = it)) }
                    )
                }
            }

            if (printStatusMsg.isNotBlank()) {
                Text(
                    printStatusMsg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = if (printStatusMsg.startsWith("❌")) pal.red else if (printStatusMsg.startsWith("✅")) pal.green else pal.amber
                )
            }

            val selectedDesc = selectedPages.sorted().joinToString(",") { "${it + 1}" }
            val copyDesc = if (printOptions.copies > 1) " · ${printOptions.copies}份" else ""
            Button(
                onClick = {
                    if (queuedWaitPrint || printingNow) {
                        queuedWaitPrint = false
                        retryCount = 0
                        printStatusMsg = "已取消打印与自动重试"
                    } else if (selectedPages.isEmpty()) {
                        printStatusMsg = "请先勾选要打印的页码"
                    } else {
                        showOptionsPanel = false
                        customPickerOpen = false
                        retryCount = 0
                        queuedWaitPrint = true
                        printStatusMsg = if (usbDevice == null) {
                            "⏳ 已排队（第 $selectedDesc 面$copyDesc），插上佳能 iP2780 自动开打（断线自动重打）..."
                        } else {
                            "准备打印第 $selectedDesc 面$copyDesc..."
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(46.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (queuedWaitPrint) pal.amber else pal.green,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = when {
                        printingNow -> "正在打印中..."
                        queuedWaitPrint -> "⏳ 等待插线自动打（点此取消）"
                        selectedPages.isEmpty() -> "请先勾选要打印的页码"
                        usbDevice != null -> "🖨 立即打印（第 $selectedDesc 面$copyDesc）"
                        else -> "🖨 打印并等待插线（第 $selectedDesc 面$copyDesc）"
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun <T> OptionChipRow(
    title: String,
    items: List<T>,
    selected: T,
    labelOf: (T) -> String,
    pal: AppPalette,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pal.textSub)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items) { item ->
                val active = item == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) pal.accent else pal.cardInner)
                        .clickable { onSelect(item) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        labelOf(item),
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) pal.onAccent else pal.textMain
                    )
                }
            }
        }
    }
}

private fun checkStoragePermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * 仅扫描最近保存的文档（PDF / TXT / MD），严格排除图片、.thumbnails 和任何隐藏目录。
 */
private fun scanRecentDocumentsOnly(): List<RecentDocItem> {
    val root = Environment.getExternalStorageDirectory()
    val dirs = listOf(
        File(root, "Download"),
        File(root, "Documents"),
        File(root, "Download/WeiXin"),
        File(root, "Tencent/QQfile_recv"),
        File(root, "Android/data/com.tencent.mm/MicroMsg/Download"),
        File(root, "MT2"),
        File(root, "QQBrowser"),
        File(root, "Browser")
    )
    val docExts = setOf("pdf", "txt", "md")
    val seen = HashSet<String>()
    val results = mutableListOf<RecentDocItem>()

    fun addIfDoc(f: File) {
        if (!f.isFile || f.length() <= 0L || f.name.startsWith(".")) return
        val ext = f.extension.lowercase(Locale.US)
        if (ext !in docExts) return
        val canon = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
        if (!seen.add(canon)) return
        results.add(
            RecentDocItem(
                name = f.name,
                path = f.parentFile?.name ?: "",
                uri = Uri.fromFile(f),
                sizeBytes = f.length(),
                modifiedMs = f.lastModified(),
                ext = ext
            )
        )
    }

    // 扫描根目录一层直放的文档
    root.listFiles()?.forEach { f ->
        if (f.isFile) addIfDoc(f)
    }

    // 扫描常见文档目录（自动跳过所有以 . 开头的隐藏文件夹，容错防权限异常）
    for (d in dirs) {
        runCatching {
            if (!d.exists() || !d.isDirectory) return@runCatching
            d.walkTopDown()
                .maxDepth(4)
                .onEnter { dir -> !dir.name.startsWith(".") && dir.canRead() }
                .onFail { _, _ -> }
                .forEach { f -> runCatching { addIfDoc(f) } }
        }
    }

    return results.sortedByDescending { it.modifiedMs }.take(80)
}

private fun buildDocFromUri(context: Context, uri: Uri): RecentDocItem {
    var name = "文档.pdf"
    var size = 0L
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
        if (c.moveToFirst()) {
            if (nameIdx >= 0) name = c.getString(nameIdx) ?: name
            if (sizeIdx >= 0) size = c.getLong(sizeIdx)
        }
    }
    val ext = name.substringAfterLast('.', "").lowercase(Locale.US).ifBlank {
        if (context.contentResolver.getType(uri)?.contains("pdf") == true) "pdf" else "txt"
    }
    return RecentDocItem(
        name = name,
        path = "系统文档",
        uri = uri,
        sizeBytes = size,
        modifiedMs = System.currentTimeMillis(),
        ext = ext
    )
}

private fun openPfd(context: Context, doc: RecentDocItem): ParcelFileDescriptor? {
    return if (doc.uri.scheme == "file") {
        val f = File(doc.uri.path ?: return null)
        if (!f.exists()) null else ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    } else {
        context.contentResolver.openFileDescriptor(doc.uri, "r")
    }
}

private fun readTextLines(context: Context, doc: RecentDocItem): List<String> {
    val raw = runCatching {
        val stream = if (doc.uri.scheme == "file") {
            File(doc.uri.path ?: return emptyList()).inputStream()
        } else {
            context.contentResolver.openInputStream(doc.uri)
        }
        stream?.bufferedReader()?.use { it.readText() } ?: ""
    }.getOrDefault("")
    val out = mutableListOf<String>()
    for (line in raw.split("\n")) {
        if (line.length <= 42) {
            out.add(line)
        } else {
            var i = 0
            while (i < line.length) {
                out.add(line.substring(i, minOf(i + 42, line.length)))
                i += 42
            }
        }
    }
    return if (out.isEmpty()) listOf("(空白文档)") else out
}

private const val TXT_LINES_PER_PAGE = 46

private fun countDocPages(context: Context, doc: RecentDocItem): Int {
    if (doc.isPdf) {
        return runCatching {
            openPfd(context, doc)?.use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            } ?: 1
        }.getOrDefault(1)
    }
    val lines = readTextLines(context, doc)
    return ((lines.size + TXT_LINES_PER_PAGE - 1) / TXT_LINES_PER_PAGE).coerceAtLeast(1)
}

private fun renderDocBitmap(context: Context, doc: RecentDocItem, pageIdx: Int, forPrint: Boolean): Bitmap? {
    return runCatching {
        if (doc.isPdf) {
            openPfd(context, doc)?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val safeIdx = pageIdx.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                    renderer.openPage(safeIdx).use { page ->
                        val targetW = if (forPrint) 1240 else 720
                        val targetH = ((targetW.toFloat() / page.width.coerceAtLeast(1)) * page.height).toInt().coerceIn(1, 4096)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        bmp
                    }
                }
            }
        } else {
            val w = if (forPrint) 1240 else 720
            val h = if (forPrint) 1754 else 1018
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(AndroidColor.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.BLACK
                textSize = if (forPrint) 26f else 15f
            }
            val lines = readTextLines(context, doc)
            val start = pageIdx * TXT_LINES_PER_PAGE
            val end = minOf(start + TXT_LINES_PER_PAGE, lines.size)
            val marginX = if (forPrint) 70f else 40f
            var y = if (forPrint) 90f else 52f
            val lineStep = if (forPrint) 34f else 20f
            for (i in start until end) {
                canvas.drawText(lines[i], marginX, y, paint)
                y += lineStep
            }
            bmp
        }
    }.getOrNull()
}

/**
 * 解析逗号分隔的页码（兼容中英文逗号、空格、连字符范围），如 "1,20" 或 "1，3-5，20"
 */
private fun parseCommaPages(raw: String, totalPages: Int): Set<Int> {
    if (raw.isBlank() || totalPages <= 0) return emptySet()
    val result = LinkedHashSet<Int>()
    val tokens = raw.replace("，", ",").replace("、", ",").replace(" ", ",").split(",")
    for (tok in tokens) {
        val t = tok.trim()
        if (t.isEmpty()) continue
        if (t.contains("-")) {
            val parts = t.split("-")
            val a = parts.getOrNull(0)?.trim()?.toIntOrNull()
            val b = parts.getOrNull(1)?.trim()?.toIntOrNull()
            if (a != null && b != null) {
                val lo = minOf(a, b).coerceIn(1, totalPages)
                val hi = maxOf(a, b).coerceIn(1, totalPages)
                for (p in lo..hi) result.add(p - 1)
            }
        } else {
            val p = t.toIntOrNull()
            if (p != null && p in 1..totalPages) {
                result.add(p - 1)
            }
        }
    }
    return result
}

private fun formatDocTime(modifiedMs: Long): String {
    val nowCal = Calendar.getInstance()
    val docCal = Calendar.getInstance().apply { timeInMillis = modifiedMs }
    val timePart = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(modifiedMs))
    val sameYear = nowCal.get(Calendar.YEAR) == docCal.get(Calendar.YEAR)
    val dayDiff = nowCal.get(Calendar.DAY_OF_YEAR) - docCal.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> "今天 $timePart"
        sameYear && dayDiff == 1 -> "昨天 $timePart"
        else -> SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(modifiedMs))
    }
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

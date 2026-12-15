package com.pockethub.print

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RecentDocItem(
    val name: String,
    val path: String,
    val uri: Uri,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val isPdf: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF38BDF8),
                    background = Color(0xFF0A0F1A),
                    surface = Color(0xFF111B2E)
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0A0F1A)) {
                    DirectPrintRoot()
                }
            }
        }
    }
}

@Composable
private fun DirectPrintRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val bg = Color(0xFF0A0F1A)
    val card = Color(0xFF111B2E)
    val cardInner = Color(0xFF18253D)
    val border = Color(0xFF26354F)
    val cyan = Color(0xFF38BDF8)
    val green = Color(0xFF10B981)
    val amber = Color(0xFFF59E0B)
    val red = Color(0xFFEF4444)
    val textMain = Color(0xFFF1F5F9)
    val textSub = Color(0xFF94A3B8)

    var hasStoragePerm by remember { mutableStateOf(checkStoragePermission(context)) }
    var recentDocs by remember { mutableStateOf<List<RecentDocItem>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }

    // 选中的文档 & 预览状态（null = 在最近文档列表；非null = 直接在打印预览界面）
    var selectedDoc by remember { mutableStateOf<RecentDocItem?>(null) }
    var totalPages by remember { mutableIntStateOf(1) }
    var previewPageIdx by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selectedPages by remember { mutableStateOf<Set<Int>>(setOf(0)) }
    var grayMode by remember { mutableStateOf(true) } // 默认高质量黑白省墨

    // 打印队列 & USB 自动检测打印状态
    var queuedWaitPrint by remember { mutableStateOf(false) }
    var printingNow by remember { mutableStateOf(false) }
    var usbDevice by remember { mutableStateOf<UsbDevice?>(UsbPrinterManager.findPrinter(context)) }
    var usbPermGranted by remember { mutableStateOf(usbDevice?.let { UsbPrinterManager.hasPermission(context, it) } ?: false) }
    var requestedUsbForCurrent by remember { mutableStateOf(false) }
    var printStatusMsg by remember { mutableStateOf("") }
    var driverProbeMsg by remember { mutableStateOf("") }

    val legacyPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasStoragePerm = granted || checkStoragePermission(context)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val doc = buildDocFromUri(context, uri)
            selectedDoc = doc
            queuedWaitPrint = false
            printStatusMsg = ""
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

    // 启动即扫描最近文档 & 检测驱动
    LaunchedEffect(hasStoragePerm) {
        driverProbeMsg = withContext(Dispatchers.IO) { GutenBridge.probe(context) }
        if (hasStoragePerm) {
            scanning = true
            recentDocs = withContext(Dispatchers.IO) { scanRecentDocuments() }
            scanning = false
        }
    }

    // 定时轮询 USB 状态，防止个别系统漏发广播
    LaunchedEffect(Unit) {
        while (true) {
            val dev = UsbPrinterManager.findPrinter(context)
            usbDevice = dev
            usbPermGranted = dev?.let { UsbPrinterManager.hasPermission(context, it) } ?: false
            if (dev == null) requestedUsbForCurrent = false
            delay(1000L)
        }
    }

    // 打开文档后自动加载页数和第1页预览
    LaunchedEffect(selectedDoc) {
        val doc = selectedDoc ?: return@LaunchedEffect
        previewPageIdx = 0
        val count = withContext(Dispatchers.IO) { countDocPages(context, doc) }
        totalPages = count.coerceAtLeast(1)
        selectedPages = setOf(0) // 默认先选中第 1 面
        previewBitmap = withContext(Dispatchers.IO) { renderDocBitmap(context, doc, 0, forPrint = false) }
    }

    LaunchedEffect(selectedDoc, previewPageIdx) {
        val doc = selectedDoc ?: return@LaunchedEffect
        previewBitmap = withContext(Dispatchers.IO) { renderDocBitmap(context, doc, previewPageIdx, forPrint = false) }
    }

    // 核心：只要任务在排队等待，一旦检测到佳能 iP2780 插入，立刻申请权限并自动开打！
    LaunchedEffect(queuedWaitPrint, usbDevice, usbPermGranted, printingNow) {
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
        queuedWaitPrint = false
        scope.launch {
            try {
                for ((idx, pageIdx) in pagesToPrint.withIndex()) {
                    printStatusMsg = "正在渲染第 ${pageIdx + 1} 面 (${idx + 1}/${pagesToPrint.size})..."
                    val bmp = withContext(Dispatchers.IO) {
                        renderDocBitmap(context, doc, pageIdx, forPrint = true)
                    } ?: throw IllegalStateException("无法读取第 ${pageIdx + 1} 页画面")

                    val outPrn = File(context.cacheDir, "print_page_${pageIdx}.prn")
                    val bytesLen = withContext(Dispatchers.IO) {
                        GutenBridge.renderBitmapToCanonFile(context, bmp, grayMode, outPrn)
                    }
                    bmp.recycle()
                    if (bytesLen <= 0L) {
                        throw IllegalStateException("驱动生成打印指令失败 (ret=$bytesLen, $driverProbeMsg)")
                    }

                    printStatusMsg = "正在发送到佳能 iP2780（第 ${pageIdx + 1} 面 · ${bytesLen / 1024} KB）..."
                    val sendRes = withContext(Dispatchers.IO) {
                        UsbPrinterManager.sendFileToPrinter(context, dev, outPrn) { pct ->
                            printStatusMsg = "发送第 ${pageIdx + 1} 面... $pct%"
                        }
                    }
                    sendRes.getOrThrow()
                }
                printStatusMsg = "✅ 打印指令已全部发送完成（共 ${pagesToPrint.size} 面）！"
                Toast.makeText(context, "打印已发送到佳能 iP2780", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                printStatusMsg = "❌ 打印失败：${e.message}"
            } finally {
                printingNow = false
            }
        }
    }

    // ========================================================================
    // 界面 A：打开软件直接进「最近文档」
    // ========================================================================
    if (selectedDoc == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("极速直打 · 最近文档", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = textMain)
                    Text(
                        if (usbDevice != null) "🟢 ${UsbPrinterManager.describeDevice(usbDevice)}"
                        else "⚪ 未插打印机（可先选好页面再插线）",
                        fontSize = 11.sp,
                        color = if (usbDevice != null) green else textSub
                    )
                }
                OutlinedButton(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    onClick = { filePickerLauncher.launch(arrayOf("application/pdf", "image/*")) }
                ) { Text("📂 选文件", fontSize = 12.sp, color = cyan) }
            }

            if (!hasStoragePerm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(card)
                        .border(1.dp, amber, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("需要文件读取权限才能自动列出最近下载/微信的 PDF 和图片", fontSize = 12.sp, color = textMain)
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                                runCatching { context.startActivity(i) }
                            } else {
                                legacyPermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color.Black)
                    ) { Text("一键授权读取最近文档", fontWeight = FontWeight.Bold) }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("驱动：$driverProbeMsg", fontSize = 10.sp, color = textSub)
                TextButton(onClick = {
                    hasStoragePerm = checkStoragePermission(context)
                    if (hasStoragePerm) {
                        scope.launch {
                            scanning = true
                            recentDocs = withContext(Dispatchers.IO) { scanRecentDocuments() }
                            scanning = false
                        }
                    }
                }) { Text("刷新", fontSize = 12.sp, color = cyan) }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (scanning) {
                    item { Text("正在扫描最近文档...", fontSize = 13.sp, color = textSub) }
                } else if (recentDocs.isEmpty()) {
                    item { Text("未找到最近 PDF/图片，可点击右上角「选文件」直接打开。", fontSize = 13.sp, color = textSub) }
                } else {
                    items(recentDocs) { doc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(card)
                                .border(1.dp, border, RoundedCornerShape(12.dp))
                                .clickable {
                                    selectedDoc = doc
                                    queuedWaitPrint = false
                                    printStatusMsg = ""
                                }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = (if (doc.isPdf) "📄 " else "🖼 ") + doc.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = textMain,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val tStr = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(doc.modifiedMs))
                                Text(
                                    "$tStr · ${formatSize(doc.sizeBytes)} · ${doc.path}",
                                    fontSize = 10.sp,
                                    color = textSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text("预览 →", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = cyan)
                        }
                    }
                }
            }
        }
        return
    }

    // ========================================================================
    // 界面 B：点开文档直接进「打印预览 & 选第几面 & 先排队插线自动打」
    // ========================================================================
    val doc = selectedDoc!!
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = {
                queuedWaitPrint = false
                selectedDoc = null
            }) { Text("← 最近文档", color = cyan, fontSize = 13.sp) }
            Text(
                doc.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = textMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
            )
            Text("${previewPageIdx + 1}/$totalPages", fontSize = 12.sp, color = cyan, fontWeight = FontWeight.Bold)
        }

        // 预览画面区
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1E293B))
                .border(1.dp, border, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "打印预览",
                    modifier = Modifier.fillMaxSize().padding(6.dp),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text("加载预览中...", color = textSub, fontSize = 13.sp)
            }
        }

        // 快捷选面栏（第1面 / 第2面 / 全部 + 单页点选）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(card)
                .border(1.dp, border, RoundedCornerShape(12.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val quickPresets = buildList {
                    add("第 1 面" to setOf(0))
                    if (totalPages >= 2) add("第 2 面" to setOf(1))
                    add("全部(${totalPages}页)" to (0 until totalPages).toSet())
                }
                quickPresets.forEach { (label, pagesSet) ->
                    val sel = selectedPages == pagesSet
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) cyan else cardInner)
                            .clickable {
                                selectedPages = pagesSet
                                previewPageIdx = pagesSet.firstOrNull() ?: 0
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) Color.Black else textMain)
                    }
                }
            }

            if (totalPages > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items((0 until totalPages).toList()) { idx ->
                        val picked = selectedPages.contains(idx)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (picked) green else cardInner)
                                .clickable {
                                    previewPageIdx = idx
                                    selectedPages = if (picked && selectedPages.size > 1) {
                                        selectedPages - idx
                                    } else {
                                        selectedPages + idx
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text("P${idx + 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (picked) Color.Black else textSub)
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (grayMode) amber else cardInner)
                            .clickable { grayMode = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text("A4 · 黑白", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (grayMode) Color.Black else textMain) }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (!grayMode) amber else cardInner)
                            .clickable { grayMode = false }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text("A4 · 彩色", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (!grayMode) Color.Black else textMain) }
                }

                Text(
                    if (usbDevice != null) "🟢 iP2780 已连接" else "⚪ 待插 USB",
                    fontSize = 11.sp,
                    color = if (usbDevice != null) green else textSub,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (printStatusMsg.isNotBlank()) {
                Text(
                    printStatusMsg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (printStatusMsg.startsWith("❌")) red else if (printStatusMsg.startsWith("✅")) green else amber
                )
            }

            val selectedDesc = selectedPages.sorted().joinToString(",") { "${it + 1}" }
            Button(
                onClick = {
                    if (printingNow) return@Button
                    if (queuedWaitPrint) {
                        queuedWaitPrint = false
                        printStatusMsg = "已取消等待"
                    } else {
                        queuedWaitPrint = true
                        printStatusMsg = if (usbDevice == null) {
                            "⏳ 已排队（第 $selectedDesc 面），现在插上佳能 iP2780 就自动开始打印..."
                        } else {
                            "准备打印第 $selectedDesc 面..."
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (queuedWaitPrint) amber else green,
                    contentColor = Color.Black
                )
            ) {
                Text(
                    text = when {
                        printingNow -> "正在打印中..."
                        queuedWaitPrint -> "⏳ 等待插线自动打（点此取消）"
                        usbDevice != null -> "🖨 立即打印（第 $selectedDesc 面）"
                        else -> "🖨 打印并等待插线（第 $selectedDesc 面）"
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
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

private fun scanRecentDocuments(): List<RecentDocItem> {
    val root = Environment.getExternalStorageDirectory()
    val dirs = listOf(
        File(root, "Download"),
        File(root, "Documents"),
        File(root, "Tencent/QQfile_recv"),
        File(root, "Android/data/com.tencent.mm/MicroMsg/Download"),
        File(root, "MT2"),
        File(root, "Pictures")
    )
    val exts = setOf("pdf", "jpg", "jpeg", "png", "webp")
    val results = mutableListOf<RecentDocItem>()
    for (d in dirs) {
        if (!d.exists() || !d.isDirectory) continue
        d.walkTopDown().maxDepth(3).forEach { f ->
            if (f.isFile && f.length() > 0L) {
                val ext = f.extension.lowercase(Locale.US)
                if (ext in exts) {
                    results.add(
                        RecentDocItem(
                            name = f.name,
                            path = f.parentFile?.name ?: "",
                            uri = Uri.fromFile(f),
                            sizeBytes = f.length(),
                            modifiedMs = f.lastModified(),
                            isPdf = (ext == "pdf")
                        )
                    )
                }
            }
        }
    }
    return results.sortedByDescending { it.modifiedMs }.take(60)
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
    val isPdf = name.lowercase(Locale.US).endsWith(".pdf") ||
        (context.contentResolver.getType(uri)?.contains("pdf") == true)
    return RecentDocItem(
        name = name,
        path = "系统选择",
        uri = uri,
        sizeBytes = size,
        modifiedMs = System.currentTimeMillis(),
        isPdf = isPdf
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

private fun countDocPages(context: Context, doc: RecentDocItem): Int {
    if (!doc.isPdf) return 1
    return runCatching {
        openPfd(context, doc)?.use { pfd ->
            PdfRenderer(pfd).use { it.pageCount }
        } ?: 1
    }.getOrDefault(1)
}

private fun renderDocBitmap(context: Context, doc: RecentDocItem, pageIdx: Int, forPrint: Boolean): Bitmap? {
    return runCatching {
        if (doc.isPdf) {
            openPfd(context, doc)?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val safeIdx = pageIdx.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                    renderer.openPage(safeIdx).use { page ->
                        val targetW = if (forPrint) 1240 else 720
                        val targetH = ((targetW.toFloat() / page.width.coerceAtLeast(1)) * page.height).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        bmp
                    }
                }
            }
        } else {
            val stream = if (doc.uri.scheme == "file") {
                File(doc.uri.path ?: return null).inputStream()
            } else {
                context.contentResolver.openInputStream(doc.uri)
            }
            stream?.use { BitmapFactory.decodeStream(it) }
        }
    }.getOrNull()
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

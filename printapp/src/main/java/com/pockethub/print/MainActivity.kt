package com.pockethub.print

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AutoUpdater.startBackgroundLoop(applicationContext)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFF1F5F9)) {
                    PrintAppHome()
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

@Composable
private fun PrintAppHome() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var usbDevice by remember { mutableStateOf<UsbDevice?>(UsbPrinterManager.findPrinter(context)) }
    var usbPerm by remember { mutableStateOf(usbDevice?.let { UsbPrinterManager.hasPermission(context, it) } ?: false) }
    var driverInfo by remember { mutableStateOf("正在初始化驱动...") }
    var selectedMode by remember { mutableIntStateOf(0) }
    var printing by remember { mutableStateOf(false) }
    var statusLog by remember { mutableStateOf("准备就绪：插上佳能 iP2780 后直接点「打印测试页」") }

    var updateMsg by remember { mutableStateOf(AutoUpdater.bannerMessage) }
    var updateBusy by remember { mutableStateOf(AutoUpdater.isCheckingOrUpdating) }

    LaunchedEffect(printing) {
        AutoUpdater.isPrintingActive = printing
    }

    DisposableEffect(Unit) {
        val sync = {
            updateMsg = AutoUpdater.bannerMessage
            updateBusy = AutoUpdater.isCheckingOrUpdating
        }
        AutoUpdater.onStateChanged = sync
        sync()
        onDispose {
            if (AutoUpdater.onStateChanged === sync) AutoUpdater.onStateChanged = null
        }
    }

    DisposableEffect(printing) {
        val act = context as? ComponentActivity
        if (printing) act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val dev = UsbPrinterManager.findPrinter(ctx)
                usbDevice = dev
                usbPerm = dev?.let { UsbPrinterManager.hasPermission(ctx, it) } ?: false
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

    LaunchedEffect(Unit) {
        driverInfo = withContext(Dispatchers.IO) { GutenBridge.probe(context) }
        while (true) {
            val dev = UsbPrinterManager.findPrinter(context)
            usbDevice = dev
            usbPerm = dev?.let { UsbPrinterManager.hasPermission(context, it) } ?: false
            delay(1000L)
        }
    }

    fun printBitmapNow(label: String, bmpProvider: suspend () -> Bitmap?) {
        if (printing) return
        val dev = UsbPrinterManager.findPrinter(context)
        if (dev == null) {
            statusLog = "未检测到 USB 打印机，请检查数据线是否插紧"
            return
        }
        if (!UsbPrinterManager.hasPermission(context, dev)) {
            statusLog = "正在申请 USB 权限，请在弹窗点击「确定」后重新点打印"
            UsbPrinterManager.requestPermission(context, dev)
            return
        }
        printing = true
        val modeNow = selectedMode
        scope.launch {
            try {
                statusLog = "1/3 正在生成画面（$label）..."
                val bmp = withContext(Dispatchers.IO) { bmpProvider() }
                    ?: throw IllegalStateException("无法读取画面")

                statusLog = "2/3 正在渲染佳能打印指令（模式 ${modeNow + 1}）..."
                val outFile = File(context.cacheDir, "print_job.prn")
                val bytes = withContext(Dispatchers.IO) {
                    GutenBridge.renderBitmapToCanonFile(context, bmp, modeNow, outFile)
                }
                bmp.recycle()
                if (bytes <= 0L) {
                    throw IllegalStateException("渲染失败(ret=$bytes): ${GutenBridge.lastInfo()}")
                }

                statusLog = "3/3 正在发送 ${bytes / 1024} KB 到佳能 iP2780..."
                val sendRes = withContext(Dispatchers.IO) {
                    UsbPrinterManager.sendFileToPrinter(context, dev, outFile) { pct ->
                        mainHandler.post {
                            statusLog = "3/3 发送中 $pct%（${bytes / 1024} KB）..."
                        }
                    }
                }
                val sr = sendRes.getOrThrow()
                val stHex = if (sr.portStatus >= 0) "0x${sr.portStatus.toString(16)}" else "na"
                statusLog = "✅ 发送完成！\n" +
                    "发送字节：${sr.bytesSent / 1024} KB\n" +
                    "驱动信息：${GutenBridge.lastInfo()}\n" +
                    "USB状态：port=$stHex  回传=${sr.backChannelBytes}B\n" +
                    (if (sr.replySummary.isNotBlank()) "打印机回复：${sr.replySummary}" else "打印机回复：无")
            } catch (e: Throwable) {
                statusLog = "❌ 打印失败：${e.message}"
            } finally {
                printing = false
            }
        }
    }

    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            printBitmapNow("文档第 1 页") {
                renderFirstPageFromUri(context, uri)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部栏：打印APP v1.0.0 + 手动更新按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "打印APP v${BuildConfig.VERSION_NAME}",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF0F172A)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (updateBusy) Color(0xFFFEF3C7) else Color(0xFFE0F2FE))
                        .border(1.dp, if (updateBusy) Color(0xFFD97706) else Color(0xFF0284C7), RoundedCornerShape(12.dp))
                        .clickable { AutoUpdater.triggerCheckNow(context.applicationContext, isManual = true) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        if (updateBusy) "检测中..." else "手动更新",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (updateBusy) Color(0xFFD97706) else Color(0xFF0284C7)
                    )
                }
            }
        }

        if (updateMsg.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFE0F2FE))
                    .border(1.dp, Color(0xFF0284C7), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Text(updateMsg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
            }
        }

        // 打印机连接状态卡
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                if (usbDevice != null) "🟢 已连接：${UsbPrinterManager.describeDevice(usbDevice)}"
                else "⚪ 未检测到 USB 打印机（请插紧 OTG 线）",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (usbDevice != null) Color(0xFF059669) else Color(0xFF64748B)
            )
            Text("USB 权限：${if (usbPerm) "已授权" else "未授权"} · 驱动：$driverInfo", fontSize = 12.sp, color = Color(0xFF475569))
            if (usbDevice != null && !usbPerm) {
                Button(
                    onClick = { usbDevice?.let { UsbPrinterManager.requestPermission(context, it) } },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706))
                ) { Text("点击授权 USB 打印机", fontWeight = FontWeight.Bold) }
            }
        }

        // 3 种佳能协议模式（一键切换测试进纸）
        Text("选择佳能协议模式（先试模式1，不行换模式2或3）：", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF334155))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val modes = listOf("模式1\niP2700标准", "模式2\n纯BJL无XML", "模式3\n兼容300dpi")
            modes.forEachIndexed { idx, title ->
                val active = selectedMode == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) Color(0xFF0284C7) else Color.White)
                        .border(1.dp, if (active) Color(0xFF0284C7) else Color(0xFFCBD5E1), RoundedCornerShape(10.dp))
                        .clickable { selectedMode = idx }
                        .padding(vertical = 10.dp, horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) Color.White else Color(0xFF0F172A)
                    )
                }
            }
        }

        // 核心大按钮 1：一键打印测试页
        Button(
            onClick = { printBitmapNow("A4 测试页") { GutenBridge.generateTestPageBitmap() } },
            enabled = !printing,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
        ) {
            Text(
                if (printing) "正在发送打印中..." else "🖨 立即打印测试页（先测进纸出字）",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }

        // 核心大按钮 2：选择 PDF / TXT 打印
        Button(
            onClick = { docPicker.launch(arrayOf("application/pdf", "text/plain")) },
            enabled = !printing,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
        ) {
            Text("📂 选择 PDF / TXT 文档打印（第 1 页）", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }

        // 实时状态与诊断回执框
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("运行状态", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B))
            Text(statusLog, fontSize = 13.sp, color = Color(0xFF0F172A))
        }
    }
}

private fun renderFirstPageFromUri(context: Context, uri: Uri): Bitmap? {
    val mime = context.contentResolver.getType(uri) ?: ""
    val isPdf = mime.contains("pdf", ignoreCase = true) || uri.toString().lowercase().endsWith(".pdf")
    if (isPdf) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return pfd.use {
            PdfRenderer(it).use { renderer ->
                if (renderer.pageCount <= 0) return null
                renderer.openPage(0).use { page ->
                    val w = 1240
                    val h = (w.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(400, 2400)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val c = Canvas(bmp)
                    c.drawColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    bmp
                }
            }
        }
    }
    // 纯文本渲染
    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return null
    val bmp = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(AndroidColor.WHITE)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.BLACK
        textSize = 32f
    }
    var y = 90f
    for (line in text.lines()) {
        if (y > 1680f) break
        c.drawText(line.take(45), 70f, y, p)
        y += 44f
    }
    return bmp
}

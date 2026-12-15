package com.pockethub.app

import android.Manifest
import androidx.compose.ui.graphics.Color
import android.view.WindowManager
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.YuvImage
import android.hardware.Camera
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.Vibrator
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sin

// ============================================================================
// 模式四：桌面专注大屏时钟 + 番茄钟 + 本地白噪音
// ============================================================================
private class WhiteNoiseEngine {
    @Volatile
    private var playing = false
    @Volatile
    private var mode = 0 // 0=关, 1=雨声, 2=海浪, 3=粉噪
    private var worker: Thread? = null

    fun setMode(newMode: Int) {
        mode = newMode
        if (newMode == 0) {
            stop()
        } else if (!playing) {
            start()
        }
    }

    @Suppress("DEPRECATION")
    private fun start() {
        if (playing) return
        playing = true
        worker = Thread {
            val sr = 16000
            val minBuf = AudioTrack.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)
            val track = runCatching {
                AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sr,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf,
                    AudioTrack.MODE_STREAM
                )
            }.getOrNull() ?: run {
                playing = false
                return@Thread
            }
            val buf = ShortArray(1024)
            val rnd = Random()
            var lastOut = 0.0
            var b0 = 0.0
            var b1 = 0.0
            var b2 = 0.0
            var phase = 0.0
            runCatching { track.play() }
            try {
                while (playing && mode != 0) {
                    val m = mode
                    for (i in buf.indices) {
                        val white = rnd.nextDouble() * 2.0 - 1.0
                        val sample = when (m) {
                            1 -> {
                                lastOut = (lastOut + 0.06 * white) / 1.06
                                lastOut * 2.6
                            }
                            2 -> {
                                phase += 0.00018
                                val env = 0.35 + 0.65 * ((sin(phase) + 1.0) * 0.5)
                                lastOut = (lastOut + 0.08 * white) / 1.08
                                lastOut * 2.8 * env
                            }
                            else -> {
                                b0 = 0.997 * b0 + white * 0.029
                                b1 = 0.985 * b1 + white * 0.032
                                b2 = 0.950 * b2 + white * 0.048
                                (b0 + b1 + b2 + white * 0.06) * 0.9
                            }
                        }
                        val v = (sample * 11000.0).toInt().coerceIn(-32000, 32000)
                        buf[i] = v.toShort()
                    }
                    track.write(buf, 0, buf.size)
                }
            } catch (_: Exception) {
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        playing = false
        mode = 0
        worker = null
    }
}

@Composable
internal fun FocusClockScreen(
    p: HubPalette,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var nowText by remember { mutableStateOf("00:00:00") }
    var dateText by remember { mutableStateOf("") }

    var presetMin by remember { mutableIntStateOf(25) }
    var remainSec by remember { mutableIntStateOf(25 * 60) }
    var timerRunning by remember { mutableStateOf(false) }

    val noiseEngine = remember { WhiteNoiseEngine() }
    var noiseMode by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        onDispose { noiseEngine.stop() }
    }

    LaunchedEffect(Unit) {
        val tf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val df = SimpleDateFormat("yyyy年MM月dd日 EEEE", Locale.CHINA)
        while (true) {
            val d = Date()
            nowText = tf.format(d)
            dateText = df.format(d)
            delay(1000L)
        }
    }

    LaunchedEffect(timerRunning) {
        while (timerRunning && remainSec > 0) {
            delay(1000L)
            remainSec -= 1
            if (remainSec <= 0) {
                timerRunning = false
                runCatching {
                    @Suppress("DEPRECATION")
                    val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    @Suppress("DEPRECATION")
                    vib?.vibrate(600L)
                }
                Toast.makeText(context, "专注计时完成！", Toast.LENGTH_LONG).show()
            }
        }
    }

    val mm = remainSec / 60
    val ss = remainSec % 60
    val timerLabel = String.format(Locale.US, "%02d:%02d", mm, ss)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回大厅", color = p.cyan) }
            Text("模式四 · 专注时钟", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Spacer(Modifier.padding(horizontal = 16.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(p.card)
                .border(1.5.dp, p.cyan.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                .padding(vertical = 24.dp, horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = nowText,
                fontSize = 54.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace,
                color = p.textMain
            )
            Text(text = dateText, fontSize = 13.sp, color = p.textSub)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("番茄倒计时", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textSub)
            Text(
                text = timerLabel,
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (timerRunning) p.green else p.amber
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(25 to "25分", 45 to "45分", 15 to "15分", 5 to "5分休").forEach { (m, label) ->
                    val sel = presetMin == m
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) p.cyan else p.cardInner)
                            .clickable {
                                timerRunning = false
                                presetMin = m
                                remainSec = m * 60
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = if (timerRunning) p.amber else p.green),
                    onClick = {
                        if (remainSec <= 0) remainSec = presetMin * 60
                        timerRunning = !timerRunning
                    }
                ) {
                    Text(if (timerRunning) "暂停" else "开始专注", color = p.onAccent, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    modifier = Modifier.weight(0.7f),
                    onClick = {
                        timerRunning = false
                        remainSec = presetMin * 60
                    }
                ) { Text("重置", color = p.textMain) }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("本地白噪音（离线零流量）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0 to "静音", 1 to "🌧️ 雨声", 2 to "🌊 海浪", 3 to "📻 粉噪").forEach { (m, label) ->
                    val sel = noiseMode == m
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) p.purple else p.cardInner)
                            .clickable {
                                noiseMode = m
                                noiseEngine.setMode(m)
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                    }
                }
            }
        }
    }
}

// ============================================================================
// 模式五：极简阅读器 + TTS 听书
// ============================================================================
@Composable
internal fun SimpleReaderScreen(
    p: HubPalette,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val initialPair = remember { HubStore.loadReaderText(context) }
    var docTitle by remember { mutableStateOf(initialPair.first) }
    var docText by remember { mutableStateOf(initialPair.second) }
    var fontSizeSp by remember { mutableIntStateOf(18) }
    var speechRate by remember { mutableFloatStateOf(1.0f) }
    var speaking by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }
    var showVaultPicker by remember { mutableStateOf(false) }

    var ttsRef by remember { mutableStateOf<TextToSpeech?>(null) }

    DisposableEffect(Unit) {
        val engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
            }
        }
        engine.language = Locale.CHINA
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId == "utt_last") {
                    speaking = false
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                speaking = false
            }
        })
        ttsRef = engine
        onDispose {
            runCatching { engine.stop() }
            runCatching { engine.shutdown() }
        }
    }

    fun startSpeak(text: String) {
        val engine = ttsRef
        if (engine == null || !ttsReady) {
            Toast.makeText(context, "系统语音引擎初始化中或未安装中文 TTS", Toast.LENGTH_SHORT).show()
            return
        }
        if (text.isBlank()) return
        engine.setSpeechRate(speechRate)
        engine.stop()
        val chunks = text.split(Regex("[\\n。！？!?]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .flatMap { it.chunked(350) }
        if (chunks.isEmpty()) return
        speaking = true
        chunks.forEachIndexed { idx, chunk ->
            val qMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val uid = if (idx == chunks.lastIndex) "utt_last" else "utt_$idx"
            engine.speak(chunk, qMode, null, uid)
        }
    }

    fun stopSpeak() {
        runCatching { ttsRef?.stop() }
        speaking = false
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        var name = "导入文档"
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            if (c.moveToFirst()) {
                                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                if (idx >= 0) name = c.getString(idx) ?: name
                            }
                        }
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                        name to String(bytes, StandardCharsets.UTF_8).take(120_000)
                    }.getOrNull()
                }
                if (loaded != null && loaded.second.isNotBlank()) {
                    stopSpeak()
                    docTitle = loaded.first
                    docText = loaded.second
                    HubStore.saveReaderText(context, docTitle, docText)
                } else {
                    Toast.makeText(context, "读取文本失败（支持 TXT / MD 等纯文本）", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { stopSpeak(); onBack() }) { Text("← 返回", color = p.cyan) }
            Text(docTitle, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textMain, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(p.card).border(1.dp, p.border, RoundedCornerShape(6.dp))
                        .clickable { fontSizeSp = (fontSizeSp - 2).coerceAtLeast(13) }.padding(horizontal = 8.dp, vertical = 4.dp)
                ) { Text("A-", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain) }
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(p.card).border(1.dp, p.border, RoundedCornerShape(6.dp))
                        .clickable { fontSizeSp = (fontSizeSp + 2).coerceAtMost(32) }.padding(horizontal = 8.dp, vertical = 4.dp)
                ) { Text("A+", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain) }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                onClick = { filePicker.launch(arrayOf("text/*", "*/*")) }
            ) { Text("导入TXT", fontSize = 11.sp) }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                onClick = {
                    val clip = HubStore.loadClips(context).firstOrNull()?.text
                        ?: clipboard.getText()?.text?.trim()
                        ?: ""
                    if (clip.isNotBlank()) {
                        stopSpeak()
                        docTitle = "剪贴板文章"
                        docText = clip
                        HubStore.saveReaderText(context, docTitle, docText)
                    } else {
                        Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                    }
                }
            ) { Text("读剪贴板", fontSize = 11.sp) }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                onClick = { showVaultPicker = true }
            ) { Text("文件库", fontSize = 11.sp) }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                modifier = Modifier.weight(1.3f),
                colors = ButtonDefaults.buttonColors(containerColor = if (speaking) p.red else p.green),
                onClick = { if (speaking) stopSpeak() else startSpeak(docText) }
            ) {
                Text(if (speaking) "⏹ 停止朗读" else "🔊 TTS 听书朗读", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            OutlinedButton(
                modifier = Modifier.weight(0.7f),
                onClick = {
                    speechRate = when {
                        speechRate < 0.9f -> 1.0f
                        speechRate < 1.15f -> 1.25f
                        speechRate < 1.4f -> 1.5f
                        else -> 0.8f
                    }
                    if (speaking) startSpeak(docText)
                }
            ) {
                Text("${speechRate}x", fontSize = 12.sp, color = p.cyan, fontWeight = FontWeight.Bold)
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(14.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text(
                text = docText.ifBlank { "点上方「导入TXT」「读剪贴板」或「文件库」导入文章，即可大字护眼阅读或一键听书。" },
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.62f).sp,
                color = p.textMain
            )
        }
    }

    if (showVaultPicker) {
        val textFiles = remember {
            NetworkUtils.getVaultDir(context).listFiles()
                ?.filter { it.isFile && (it.name.endsWith(".txt", true) || it.name.endsWith(".md", true) || it.name.endsWith(".log", true)) }
                ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
        }
        AlertDialog(
            onDismissRequest = { showVaultPicker = false },
            title = { Text("从局域网文件库选择文本") },
            text = {
                if (textFiles.isEmpty()) {
                    Text("文件库里还没有 .txt / .md 文件，可先用模式三传进来。", fontSize = 13.sp, color = p.textSub)
                } else {
                    Column(
                        modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        textFiles.forEach { f ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.cardInner)
                                    .clickable {
                                        showVaultPicker = false
                                        stopSpeak()
                                        docTitle = f.name
                                        docText = runCatching { f.readText(StandardCharsets.UTF_8).take(120_000) }.getOrDefault("")
                                        HubStore.saveReaderText(context, docTitle, docText)
                                    }
                                    .padding(10.dp)
                            ) {
                                Text("${f.name} (${NetworkUtils.formatBytes(f.length())})", fontSize = 13.sp, color = p.textMain)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showVaultPicker = false }) { Text("关闭") } }
        )
    }
}

// ============================================================================
// 模式六：快捷短语 & 一键发指令（大白话优化版）
// ============================================================================
@Composable
internal fun MacroPadScreen(
    p: HubPalette,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var macros by remember { mutableStateOf(HubStore.loadMacros(context)) }
    var manageMode by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf("点一下大按钮，自动复制并同步到跨设备剪贴板（另一台手机扫码1分钟内自动复制）") }

    fun triggerMacro(btn: MacroButton) {
        if (btn.actionType == "CLIP") {
            HubStore.addClip(context, btn.payload, "快捷短语:${btn.label}")
            clipboard.setText(AnnotatedString(btn.payload))
            statusBanner = "✅ 已复制并同步「${btn.label}」到剪贴板，其他设备扫码即可秒粘贴！"
            Toast.makeText(context, "已复制并同步：${btn.label}", Toast.LENGTH_SHORT).show()
        } else {
            statusBanner = "⏳ 正在触发网址：${btn.label}..."
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val conn = (URL(btn.payload.trim()).openConnection() as HttpURLConnection).apply {
                            requestMethod = if (btn.actionType == "HTTP_POST") "POST" else "GET"
                            connectTimeout = 6000
                            readTimeout = 8000
                            if (btn.actionType == "HTTP_POST") {
                                doOutput = true
                                setRequestProperty("Content-Type", "application/json")
                                outputStream.use { it.write("""{"macro":"${btn.label}"}""".toByteArray(StandardCharsets.UTF_8)) }
                            }
                        }
                        val code = conn.responseCode
                        conn.disconnect()
                        code
                    }
                }
                statusBanner = res.fold(
                    onSuccess = { "✅ 「${btn.label}」触发成功 (状态码 $it)" },
                    onFailure = { "❌ 「${btn.label}」触发失败：${it.message?.take(40)}" }
                )
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.cyan) }
            Text("模式六 · 快捷短语板", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { manageMode = !manageMode }) {
                    Text(if (manageMode) "完成" else "删除", color = if (manageMode) p.green else p.textSub, fontSize = 12.sp)
                }
                TextButton(onClick = { showAddDialog = true }) {
                    Text("+ 新建", color = p.cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text("把常用话术、收货地址、AI提问模板、常用命令做成大按钮，点一下就发到剪贴板！", fontSize = 11.sp, color = p.cyan)
            Text(statusBanner, fontSize = 12.sp, color = p.textSub, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(macros.chunked(2)) { rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowItems.forEach { btn ->
                        val isClip = btn.actionType == "CLIP"
                        val accent = if (isClip) p.purple else p.amber
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(104.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(p.card)
                                .border(1.5.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                .clickable {
                                    if (manageMode) {
                                        val next = macros.filterNot { it.id == btn.id }
                                        HubStore.saveMacros(context, next)
                                        macros = next
                                    } else {
                                        triggerMacro(btn)
                                    }
                                }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = if (isClip) "📋 快捷短语" else "🌐 一键触发",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = accent
                                )
                                if (manageMode) {
                                    Text("删 ✕", fontSize = 10.sp, color = p.red, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(
                                text = btn.label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.textMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = btn.payload,
                                fontSize = 11.sp,
                                color = p.textSub,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var label by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("CLIP") }
        var payload by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("新建快捷按钮") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CLIP" to "📋 常用文字/短语", "HTTP_GET" to "🌐 触发网址/接口").forEach { (k, t) ->
                            val sel = type == k
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.cyan else p.cardInner)
                                    .clickable { type = k }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(t, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                            }
                        }
                    }
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("按钮名称（如：收货地址）") }, singleLine = true)
                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it },
                        label = { Text(if (type == "CLIP") "点一下要自动复制的内容" else "目标局域网/Webhook 网址") },
                        maxLines = 4
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (label.isNotBlank() && payload.isNotBlank()) {
                        val next = macros + MacroButton(label = label.trim(), actionType = type, payload = payload.trim())
                        HubStore.saveMacros(context, next)
                        macros = next
                        showAddDialog = false
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("取消") } }
        )
    }
}

// ============================================================================
// 模式七：24小时循环录像监控 + 局域网实时画面 + 扫码在线回放
// ============================================================================
@Suppress("DEPRECATION")
@Composable
internal fun LanCamScreen(
    cfg: HubConfig,
    p: HubPalette,
    lanIp: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val act = context as? Activity
    val clipboard = LocalClipboardManager.current
    val camPort = 8091
    val camUrl = "http://$lanIp:$camPort"

    var hasPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var camRunning by remember { mutableStateOf(false) }
    var loopRecordEnabled by remember { mutableStateOf(true) }
    var recordPresetId by remember { mutableIntStateOf(1) } // 0=超省空间(一周), 1=省空间(默认), 2=高清720P
    var segmentMinutes by remember { mutableIntStateOf(60) } // 10 / 30 / 60 分钟
    var retentionDays by remember { mutableIntStateOf(1) } // 1 / 3 / 7 天
    var useFront by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var blackScreenMode by remember { mutableStateOf(false) }
    var liveFps by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("开启后自动实时推流 + 每小时自动切段录像，扫码可看直播与回放") }

    val loopRecorder = remember { LoopVideoRecorder(context) }
    val camServer = remember { LanCameraServer(loopRecorder) }
    val cameraHolder = remember { arrayOfNulls<Camera>(1) }
    val encodeExecutor = remember { Executors.newSingleThreadExecutor() }
    val encodingBusy = remember { AtomicBoolean(false) }
    var fpsWindowStart by remember { mutableStateOf(System.currentTimeMillis()) }
    var fpsCount by remember { mutableIntStateOf(0) }

    var recStatus by remember { mutableStateOf(loopRecorder.getStatus()) }
    var recFiles by remember { mutableStateOf(loopRecorder.listRecordings()) }
    var lastTapBlackMs by remember { mutableStateOf(0L) }
    var clockStr by remember { mutableStateOf("") }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
        if (granted) {
            camRunning = true
        } else {
            Toast.makeText(context, "需要相机权限才能开启监控", Toast.LENGTH_SHORT).show()
        }
    }

    fun releaseCamera() {
        loopRecorder.stop()
        runCatching {
            cameraHolder[0]?.setPreviewCallback(null)
            cameraHolder[0]?.stopPreview()
            cameraHolder[0]?.release()
        }
        cameraHolder[0] = null
        liveFps = 0
    }

    fun startCameraOnTexture(surface: SurfaceTexture) {
        releaseCamera()
        runCatching {
            val camId = if (useFront && Camera.getNumberOfCameras() > 1) {
                Camera.CameraInfo.CAMERA_FACING_FRONT
            } else {
                Camera.CameraInfo.CAMERA_FACING_BACK
            }
            val cam = Camera.open(camId)
            val params = cam.parameters
            val targetW = if (recordPresetId == 2) 1280 else 640
            val targetH = if (recordPresetId == 2) 720 else 480
            val jpegQ = if (recordPresetId == 2) 76 else 70

            val bestSize = params.supportedPreviewSizes
                ?.filter { it.width % 16 == 0 && it.height % 16 == 0 }
                ?.minByOrNull { abs(it.width - targetW) + abs(it.height - targetH) }
                ?: params.supportedPreviewSizes
                    ?.minByOrNull { abs(it.width - targetW) + abs(it.height - targetH) }
            if (bestSize != null) {
                params.setPreviewSize(bestSize.width, bestSize.height)
            }
            params.previewFormat = ImageFormat.NV21
            val bestFps = params.supportedPreviewFpsRange?.maxByOrNull { it[1] }
            if (bestFps != null) {
                runCatching { params.setPreviewFpsRange(bestFps[0], bestFps[1]) }
            }
            if (params.supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO) == true) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO
            }
            if (!useFront && torchOn && params.supportedFlashModes?.contains(Camera.Parameters.FLASH_MODE_TORCH) == true) {
                params.flashMode = Camera.Parameters.FLASH_MODE_TORCH
            }
            cam.parameters = params
            cam.setDisplayOrientation(90)
            cam.setPreviewTexture(surface)

            val actualSize = cam.parameters.previewSize
            val w = actualSize.width
            val h = actualSize.height
            val orientDeg = if (useFront) 270 else 90

            if (loopRecordEnabled) {
                loopRecorder.start(w, h, orientDeg, segmentMinutes, retentionDays, recordPresetId)
            }

            cam.setPreviewCallback { data, _ ->
                if (data == null) return@setPreviewCallback
                val now = System.currentTimeMillis()
                // 1. Feed hardware H.264 loop recorder on its own dedicated thread
                if (loopRecordEnabled) {
                    loopRecorder.feedNv21(data, now)
                }
                // 2. Feed live MJPEG stream asynchronously
                if (!encodingBusy.compareAndSet(false, true)) return@setPreviewCallback
                val copy = data.copyOf()
                encodeExecutor.execute {
                    try {
                        val yuv = YuvImage(copy, ImageFormat.NV21, w, h, null)
                        val baos = ByteArrayOutputStream(48 * 1024)
                        yuv.compressToJpeg(Rect(0, 0, w, h), jpegQ, baos)
                        camServer.updateFrame(baos.toByteArray())

                        val t = System.currentTimeMillis()
                        fpsCount += 1
                        if (t - fpsWindowStart >= 1000L) {
                            liveFps = fpsCount
                            fpsCount = 0
                            fpsWindowStart = t
                        }
                    } catch (_: Exception) {
                    } finally {
                        encodingBusy.set(false)
                    }
                }
            }
            cam.startPreview()
            cameraHolder[0] = cam
            camServer.start(camPort)
            statusText = "监控运行中 ($w×$h)"
        }.onFailure { err ->
            statusText = "启动相机失败：${err.message}"
            camRunning = false
        }
    }

    // Start web server immediately so QR code can view past recordings anytime
    LaunchedEffect(Unit) {
        camServer.start(camPort)
        while (true) {
            recStatus = loopRecorder.getStatus()
            recFiles = loopRecorder.listRecordings()
            clockStr = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
            delay(2000L)
        }
    }

    // Keep screen awake during monitoring; dim brightness in black-screen mode
    DisposableEffect(camRunning, blackScreenMode) {
        if (camRunning) {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val lp = act?.window?.attributes
        if (lp != null) {
            lp.screenBrightness = if (blackScreenMode) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            act.window.attributes = lp
        }
        onDispose {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp2 = act?.window?.attributes
            if (lp2 != null) {
                lp2.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                act.window.attributes = lp2
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            releaseCamera()
            camServer.stop()
            loopRecorder.shutdown()
            encodeExecutor.shutdownNow()
        }
    }

    LaunchedEffect(camRunning) {
        if (!camRunning) {
            releaseCamera()
            blackScreenMode = false
            statusText = "已停止实时监控（扫码仍可回放历史录像）"
        }
    }

    LaunchedEffect(segmentMinutes, retentionDays, recordPresetId) {
        loopRecorder.updateConfig(segmentMinutes, retentionDays, recordPresetId)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    releaseCamera()
                    camServer.stop()
                    onBack()
                }) { Text("← 返回", color = p.green) }
                Text("模式七 · 24h 循环录像监控", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                Switch(
                    checked = camRunning,
                    onCheckedChange = { on ->
                        if (on) {
                            if (hasPerm) camRunning = true else permLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            camRunning = false
                        }
                    }
                )
            }

            // 预览 + 状态 + 二维码卡片
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.card)
                    .border(1.dp, p.green.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val recMins = recStatus.elapsedSec / 60
                val recSecs = recStatus.elapsedSec % 60
                val recBadge = if (recStatus.active) {
                    "🔴 录像中 %02d:%02d（每${segmentMinutes}分切段）".format(recMins, recSecs)
                } else if (camRunning) {
                    "监控运行中 · 约 ${liveFps} FPS"
                } else {
                    statusText
                }
                Text(
                    text = recBadge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (recStatus.active) p.red else if (camRunning) p.green else p.textSub
                )
                if (recStatus.lastError.isNotBlank()) {
                    Text(recStatus.lastError, fontSize = 11.sp, color = p.amber)
                }
                if (camRunning && hasPerm) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(175.dp)
                            .clip(RoundedCornerShape(10.dp)),
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                        startCameraOnTexture(st)
                                    }
                                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}
                                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                        releaseCamera()
                                        return true
                                    }
                                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                                }
                            }
                        }
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { blackScreenMode = true },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = p.cardInner, contentColor = p.textMain)
                        ) { Text("黑屏省电挂机", fontSize = 12.sp) }
                        Button(
                            onClick = {
                                if (loopRecorder.isActive()) {
                                    loopRecorder.stop()
                                    loopRecordEnabled = false
                                    Toast.makeText(context, "已停止并保存当前录像段", Toast.LENGTH_SHORT).show()
                                } else {
                                    loopRecordEnabled = true
                                    val sz = cameraHolder[0]?.parameters?.previewSize
                                    if (sz != null) {
                                        loopRecorder.start(sz.width, sz.height, if (useFront) 270 else 90, segmentMinutes, retentionDays, recordPresetId)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (recStatus.active) p.red else p.green,
                                contentColor = p.onAccent
                            )
                        ) { Text(if (recStatus.active) "停止录像(存盘)" else "开始循环录像", fontSize = 12.sp) }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("另一台手机扫码：看直播 + 回放历史录像", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.green)
                        Text(camUrl, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                        Text(
                            "手机剩余 ${NetworkUtils.formatBytes(recStatus.freeBytes)} · 已存 ${recStatus.totalCount} 段 (${NetworkUtils.formatBytes(recStatus.totalBytes)})",
                            fontSize = 11.sp,
                            color = p.textSub
                        )
                        OutlinedButton(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            onClick = {
                                clipboard.setText(AnnotatedString(camUrl))
                                Toast.makeText(context, "已复制监控与回放网址", Toast.LENGTH_SHORT).show()
                            }
                        ) { Text("复制网址", fontSize = 11.sp, color = p.cyan) }
                    }
                    QrCodeCard(url = camUrl, size = 104.dp, borderColor = p.green.copy(alpha = 0.45f))
                }
            }

            // 循环录像参数配置卡片
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.card)
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("开启监控时自动循环录像", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                    Switch(checked = loopRecordEnabled, onCheckedChange = { loopRecordEnabled = it })
                }

                Text("录像画质与省空间档位（重开监控生效）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CamRecordPreset.ALL.forEach { preset ->
                        val sel = recordPresetId == preset.id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.cyan else p.cardInner)
                                .clickable { recordPresetId = preset.id }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(preset.label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain, maxLines = 1)
                        }
                    }
                }
                Text(
                    "当前档位估算：${CamRecordPreset.byId(recordPresetId).shortDesc}（低于 1.5GB 剩余空间自动删最早录像防爆盘）",
                    fontSize = 11.sp,
                    color = p.textSub
                )

                Text("多久切一个独立视频文件", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(10 to "10分钟(测试)", 30 to "30分钟", 60 to "1小时(默认)").forEach { (m, label) ->
                        val sel = segmentMinutes == m
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.amber else p.cardInner)
                                .clickable { segmentMinutes = m }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                        }
                    }
                }

                Text("录像保留周期（到期自动删旧循环录）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "保留 1 天", 3 to "保留 3 天", 7 to "保留 7 天(一周)").forEach { (d, label) ->
                        val sel = retentionDays == d
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.green else p.cardInner)
                                .clickable { retentionDays = d }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("使用前置摄像头（需重开监控）", fontSize = 12.sp, color = p.textMain)
                    Switch(checked = useFront, onCheckedChange = { useFront = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("后置闪光灯常亮补光（需重开监控）", fontSize = 12.sp, color = p.textMain)
                    Switch(checked = torchOn, onCheckedChange = { torchOn = it })
                }
            }

            // 本机历史录像列表卡片
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.card)
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("已存历史录像（${recFiles.size} 段 · 扫码直接播放）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                    if (recFiles.isNotEmpty()) {
                        TextButton(onClick = {
                            val n = loopRecorder.clearAllRecordings()
                            recFiles = loopRecorder.listRecordings()
                            recStatus = loopRecorder.getStatus()
                            Toast.makeText(context, "已清空 $n 段录像", Toast.LENGTH_SHORT).show()
                        }) { Text("清空录像", fontSize = 11.sp, color = p.red) }
                    }
                }
                if (recFiles.isEmpty()) {
                    Text("暂无已完成的分段录像。开启监控录像后，每到切段或点击“停止录像”都会自动生成可回放视频。", fontSize = 11.sp, color = p.textSub)
                } else {
                    recFiles.take(15).forEach { rf ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.cardInner)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(rf.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                                Text(NetworkUtils.formatBytes(rf.sizeBytes), fontSize = 10.sp, color = p.textSub)
                            }
                            TextButton(onClick = {
                                loopRecorder.deleteRecording(rf.name)
                                recFiles = loopRecorder.listRecordings()
                                recStatus = loopRecorder.getStatus()
                            }) { Text("删除", fontSize = 11.sp, color = p.red) }
                        }
                    }
                }
            }
        }

        // 省电黑屏挂机遮罩（双击退出，防止长时间挂机烧屏发热）
        if (blackScreenMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable {
                        val now = System.currentTimeMillis()
                        if (now - lastTapBlackMs < 500L) {
                            blackScreenMode = false
                        } else {
                            lastTapBlackMs = now
                            Toast.makeText(context, "再点一下退出黑屏挂机", Toast.LENGTH_SHORT).show()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(clockStr, fontSize = 36.sp, fontWeight = FontWeight.Light, color = Color(0xFF334155))
                    Text(
                        if (recStatus.active) "🔴 循环录像中 · 已存 ${recStatus.totalCount} 段" else "监控推流挂机中",
                        fontSize = 13.sp,
                        color = Color(0xFF475569)
                    )
                    Text("双击屏幕恢复操作界面", fontSize = 11.sp, color = Color(0xFF334155))
                }
            }
        }
    }
}

// ============================================================================
// 模式八：极速网页聚合（复用内置 32 位火狐 GeckoView 极速内核）
// ============================================================================
@Composable
internal fun WebPortalScreen(
    p: HubPalette,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var bookmarks by remember { mutableStateOf(HubStore.loadBookmarks(context)) }
    var quickUrl by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }

    fun normalizeUrl(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        return if (s.startsWith("http://", true) || s.startsWith("https://", true)) s else "https://$s"
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.cyan) }
            Text("模式八 · 极速网页聚合", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            TextButton(onClick = { showAddDialog = true }) {
                Text("+ 添加", color = p.cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = quickUrl,
                onValueChange = { quickUrl = it },
                placeholder = { Text("输入任意网址，极速内核秒开...", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = quickUrl.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = p.cyan),
                onClick = {
                    val u = normalizeUrl(quickUrl)
                    if (u.isNotBlank()) {
                        GeminiGeckoActivity.openUrl(context, u, u)
                    }
                }
            ) { Text("打开", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(bookmarks, key = { it.id }) { bm ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(12.dp))
                        .clickable { GeminiGeckoActivity.openUrl(context, bm.url, bm.title) }
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(bm.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                        Text(bm.url, fontSize = 11.sp, color = p.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("打开 →", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                        TextButton(
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            onClick = {
                                val next = bookmarks.filterNot { it.id == bm.id }
                                HubStore.saveBookmarks(context, next)
                                bookmarks = next
                            }
                        ) { Text("删", fontSize = 11.sp, color = p.red) }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var title by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("添加常用站点") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("站点名称") }, singleLine = true)
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("网址 (https://...)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val u = normalizeUrl(url)
                    if (u.isNotBlank()) {
                        val next = bookmarks + WebBookmark(title = title.trim().ifBlank { u }, url = u)
                        HubStore.saveBookmarks(context, next)
                        bookmarks = next
                        showAddDialog = false
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("取消") } }
        )
    }
}

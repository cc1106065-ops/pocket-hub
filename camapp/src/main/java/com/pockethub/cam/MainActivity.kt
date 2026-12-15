package com.pockethub.cam

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.YuvImage
import android.hardware.Camera
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt


class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sp = getSharedPreferences("monitor_app_prefs", Context.MODE_PRIVATE)
        setContent {
            var darkMode by remember { mutableStateOf(sp.getBoolean("dark_mode", true)) }
            val p = if (darkMode) CamPalettes.Dark else CamPalettes.Light
            val scheme = if (darkMode) {
                darkColorScheme(primary = p.cyan, background = p.bg, surface = p.card)
            } else {
                lightColorScheme(primary = p.cyan, background = p.bg, surface = p.card)
            }
            MaterialTheme(colorScheme = scheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = p.bg) {
                    MonitorAppRoot(
                        p = p,
                        darkMode = darkMode,
                        onToggleDark = {
                            darkMode = !darkMode
                            sp.edit().putBoolean("dark_mode", darkMode).apply()
                        }
                    )
                }
            }
        }
    }
}

// ============================================================================
// 模式四：监控与行车记录仪双模式中心
//   - 子模式 0：双模式选择页（家庭监控 / 行车记录仪）
//   - 子模式 1：🏠 24h 家庭监控（循环录像 + 移动侦测报警 + 实时声音监听 & 远程喊话 + 黑屏省电）
//   - 子模式 2：🚗 行车 / 骑行记录仪（短分段循环 + 碰撞/急刹 G值自动锁存 + 实时车速）
// ============================================================================
@Suppress("DEPRECATION")
@Composable
internal fun MonitorAppRoot(
    p: CamPalette,
    darkMode: Boolean,
    onToggleDark: () -> Unit
) {
    val context = LocalContext.current
    val act = context as? Activity
    val clipboard = LocalClipboardManager.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var lanIp by remember { mutableStateOf(CamUtils.getLocalIpAddress()) }
    val camPort = 8091
    val camUrl = "http://$lanIp:$camPort"

    // 0 = 模式选择页, 1 = 家庭监控, 2 = 行车记录仪
    var subMode by remember { mutableIntStateOf(0) }

    var hasCamPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasLocPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    var camRunning by remember { mutableStateOf(false) }
    var loopRecordEnabled by remember { mutableStateOf(true) }
    var audioEnabled by remember { mutableStateOf(true) }
    var recordPresetId by remember { mutableIntStateOf(1) } // 0=超省空间, 1=省空间, 2=高清720P
    var segmentMinutes by remember { mutableIntStateOf(60) }
    var retentionDays by remember { mutableIntStateOf(1) }
    var useFront by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var blackScreenMode by remember { mutableStateOf(false) }

    // 家庭监控：移动侦测 & 异响报警
    var motionDetectOn by remember { mutableStateOf(true) }
    var motionSens by remember { mutableIntStateOf(1) } // 0=低(24), 1=中(16), 2=高(10)
    var soundAlertOn by remember { mutableStateOf(false) }
    var alarmBeepOn by remember { mutableStateOf(false) }
    var liveDb by remember { mutableIntStateOf(0) }
    var lastAlertText by remember { mutableStateOf("") }

    // 行车记录仪：碰撞灵敏度 & 实时 G值 & GPS 车速
    var gSens by remember { mutableIntStateOf(1) } // 0=低(2.3G), 1=中(1.8G), 2=高(1.4G)
    var liveG by remember { mutableFloatStateOf(1.0f) }
    var speedKmh by remember { mutableStateOf<Int?>(null) }

    var liveFps by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("选择模式后即可开启监控或行车记录") }

    // 远程语音喊话 TTS
    val ttsHolder = remember { arrayOfNulls<TextToSpeech>(1) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { st ->
            if (st == TextToSpeech.SUCCESS) {
                runCatching { engine?.language = Locale.CHINA }
            }
        }
        ttsHolder[0] = engine
        onDispose {
            runCatching { engine?.stop(); engine?.shutdown() }
            ttsHolder[0] = null
        }
    }

    val loopRecorder = remember { LoopVideoRecorder(context) }
    val camServer = remember {
        LanCameraServer(
            recorder = loopRecorder,
            onSpeakText = { text ->
                mainHandler.post {
                    runCatching {
                        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.9f).toInt().coerceAtLeast(1), 0)
                    }
                    ttsHolder[0]?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "remote_speak_${System.currentTimeMillis()}")
                    Toast.makeText(context, "📢 远程喊话：$text", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    val cameraHolder = remember { arrayOfNulls<Camera>(1) }
    val encodeExecutor = remember { Executors.newSingleThreadExecutor() }
    val encodingBusy = remember { AtomicBoolean(false) }
    val latestJpegRef = remember { AtomicReference<ByteArray?>(null) }
    val prevLumaGridRef = remember { AtomicReference<IntArray?>(null) }
    var lastMotionCheckMs by remember { mutableStateOf(0L) }
    var lastAlertTriggerMs by remember { mutableStateOf(0L) }
    var fpsWindowStart by remember { mutableStateOf(System.currentTimeMillis()) }
    var fpsCount by remember { mutableIntStateOf(0) }

    // 独立音频采集线程（同时供实时监听 /audio、MP4 录音轨、异响报警使用）
    val audioThreadActive = remember { AtomicBoolean(false) }

    var recStatus by remember { mutableStateOf(loopRecorder.getStatus()) }
    var recFiles by remember { mutableStateOf(loopRecorder.listRecordings()) }
    var alertItems by remember { mutableStateOf(loopRecorder.listAlerts()) }
    var lastTapBlackMs by remember { mutableStateOf(0L) }
    var clockStr by remember { mutableStateOf("") }

    val multiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        hasCamPerm = res[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasAudioPerm = res[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        hasLocPerm = res[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasCamPerm) {
            camRunning = true
        } else {
            Toast.makeText(context, "需要相机权限才能开启监控/记录仪", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerAlert(reason: String, jpeg: ByteArray?) {
        val now = System.currentTimeMillis()
        if (now - lastAlertTriggerMs < 10_000L) return
        lastAlertTriggerMs = now
        val frame = jpeg ?: latestJpegRef.get()
        if (frame != null) {
            loopRecorder.saveAlertPhoto(frame, reason)
        }
        if (alarmBeepOn) {
            runCatching {
                val tg = ToneGenerator(AudioManager.STREAM_ALARM, 100)
                tg.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 900)
                mainHandler.postDelayed({ runCatching { tg.release() } }, 1100L)
            }
        }
        val tStr = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(now))
        mainHandler.post {
            lastAlertText = "🚨 $tStr 触发$reason，已抓拍存档"
        }
    }

    fun stopAudioCapture() {
        audioThreadActive.set(false)
        liveDb = 0
    }

    @SuppressLint("MissingPermission")
    fun startAudioCaptureIfAllowed() {
        stopAudioCapture()
        if (!audioEnabled || !hasAudioPerm) return
        if (!audioThreadActive.compareAndSet(false, true)) return
        Thread {
            var ar: AudioRecord? = null
            try {
                val sampleRate = LoopVideoRecorder.AUDIO_SAMPLE_RATE
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(3200)
                ar = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (ar.state != AudioRecord.STATE_INITIALIZED) {
                    audioThreadActive.set(false)
                    return@Thread
                }
                ar.startRecording()
                val buf = ByteArray(1600) // ~50ms at 16kHz 16-bit mono
                var lastDbUiMs = 0L
                while (audioThreadActive.get()) {
                    val read = ar.read(buf, 0, buf.size)
                    if (read > 0) {
                        camServer.pushAudioPcm16kMono(buf, read)
                        if (loopRecorder.isActive()) {
                            loopRecorder.feedPcm16kMono(buf, read)
                        }
                        // Compute ambient dB for sound alarm
                        var sumSq = 0.0
                        val samples = read / 2
                        var i = 0
                        while (i + 1 < read) {
                            val s = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort().toDouble()
                            sumSq += s * s
                            i += 2
                        }
                        val rms = if (samples > 0) sqrt(sumSq / samples) else 0.0
                        val db = if (rms > 1.0) (20.0 * log10(rms)).toInt().coerceIn(20, 100) else 20
                        val now = System.currentTimeMillis()
                        if (now - lastDbUiMs >= 250L) {
                            lastDbUiMs = now
                            liveDb = db
                        }
                        if (subMode == 1 && soundAlertOn && db >= 76) {
                            triggerAlert("异响报警(${db}dB)", null)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                audioThreadActive.set(false)
                runCatching { ar?.stop(); ar?.release() }
            }
        }.start()
    }

    fun releaseCamera() {
        stopAudioCapture()
        loopRecorder.stop()
        runCatching {
            cameraHolder[0]?.setPreviewCallback(null)
            cameraHolder[0]?.stopPreview()
            cameraHolder[0]?.release()
        }
        cameraHolder[0] = null
        prevLumaGridRef.set(null)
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
            val useAudioNow = audioEnabled && hasAudioPerm

            if (loopRecordEnabled) {
                loopRecorder.start(
                    frameWidth = w,
                    frameHeight = h,
                    orientationDeg = orientDeg,
                    segmentMin = segmentMinutes,
                    retainDays = retentionDays,
                    presetId = recordPresetId,
                    withAudio = useAudioNow,
                    isDashcam = (subMode == 2)
                )
            }
            if (useAudioNow) {
                startAudioCaptureIfAllowed()
            }

            cam.setPreviewCallback { data, _ ->
                if (data == null) return@setPreviewCallback
                val now = System.currentTimeMillis()
                if (loopRecordEnabled) {
                    loopRecorder.feedNv21(data, now)
                }
                if (!encodingBusy.compareAndSet(false, true)) return@setPreviewCallback
                val copy = data.copyOf()
                encodeExecutor.execute {
                    try {
                        val yuv = YuvImage(copy, ImageFormat.NV21, w, h, null)
                        val baos = ByteArrayOutputStream(48 * 1024)
                        yuv.compressToJpeg(Rect(0, 0, w, h), jpegQ, baos)
                        val jpg = baos.toByteArray()
                        latestJpegRef.set(jpg)
                        camServer.updateFrame(jpg)

                        // Lightweight 16x12 luma grid motion detection in Home Monitor mode
                        if (subMode == 1 && motionDetectOn && now - lastMotionCheckMs >= 450L) {
                            lastMotionCheckMs = now
                            val grid = IntArray(192)
                            var idx = 0
                            for (gy in 0 until 12) {
                                val py = (gy * h) / 12
                                val rowOff = py * w
                                for (gx in 0 until 16) {
                                    val px = (gx * w) / 16
                                    val pos = rowOff + px
                                    grid[idx++] = if (pos < copy.size) (copy[pos].toInt() and 0xFF) else 0
                                }
                            }
                            val prev = prevLumaGridRef.getAndSet(grid)
                            if (prev != null) {
                                var diffSum = 0
                                for (k in 0 until 192) {
                                    diffSum += abs(grid[k] - prev[k])
                                }
                                val avgDiff = diffSum / 192
                                val threshold = when (motionSens) {
                                    0 -> 24
                                    2 -> 10
                                    else -> 16
                                }
                                if (avgDiff >= threshold) {
                                    triggerAlert("移动侦测", jpg)
                                }
                            }
                        }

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
            statusText = if (subMode == 2) "行车记录中 ($w×$h)" else "家庭监控运行中 ($w×$h)"
        }.onFailure { err ->
            statusText = "启动相机失败：${err.message}"
            camRunning = false
        }
    }

    // 行车记录仪：G-Sensor 碰撞/急刹自动加锁监听
    DisposableEffect(subMode, camRunning, gSens) {
        if (subMode == 2 && camRunning) {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val thresholdG = when (gSens) {
                0 -> 2.3f
                2 -> 1.4f
                else -> 1.8f
            }
            val listener = object : SensorEventListener {
                override fun onSensorChanged(ev: SensorEvent) {
                    val ax = ev.values[0] / SensorManager.GRAVITY_EARTH
                    val ay = ev.values[1] / SensorManager.GRAVITY_EARTH
                    val az = ev.values[2] / SensorManager.GRAVITY_EARTH
                    val g = sqrt(ax * ax + ay * ay + az * az)
                    liveG = g
                    if (g >= thresholdG && loopRecorder.isActive() && !loopRecorder.isCurrentLocked()) {
                        loopRecorder.lockCurrentSegment()
                        mainHandler.post {
                            Toast.makeText(context, "🔒 检测到急刹/碰撞 (${String.format(Locale.US, "%.1f", g)}G)，已锁定当前录像！", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            if (acc != null) {
                sm.registerListener(listener, acc, SensorManager.SENSOR_DELAY_NORMAL)
            }
            onDispose { sm.unregisterListener(listener) }
        } else {
            onDispose {}
        }
    }

    // 行车记录仪：可选 GPS 车速显示
    @SuppressLint("MissingPermission")
    DisposableEffect(subMode, camRunning, hasLocPerm) {
        if (subMode == 2 && camRunning && hasLocPerm) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val locListener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (location.hasSpeed()) {
                        speedKmh = (location.speed * 3.6f).toInt().coerceAtLeast(0)
                    }
                }
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            runCatching {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 1f, locListener, Looper.getMainLooper())
            }
            onDispose {
                runCatching { lm.removeUpdates(locListener) }
                speedKmh = null
            }
        } else {
            speedKmh = null
            onDispose {}
        }
    }

    // Start web server immediately so QR code works even on mode selector page
    LaunchedEffect(Unit) {
        camServer.start(camPort)
        while (true) {
            recStatus = loopRecorder.getStatus()
            recFiles = loopRecorder.listRecordings()
            alertItems = loopRecorder.listAlerts()
            lanIp = CamUtils.getLocalIpAddress()
            clockStr = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
            delay(2000L)
        }
    }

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
            statusText = "已停止实时监控（扫码仍可查看历史录像与抓拍）"
        }
    }

    LaunchedEffect(segmentMinutes, retentionDays, recordPresetId) {
        loopRecorder.updateConfig(segmentMinutes, retentionDays, recordPresetId)
    }

    fun requestStartRecording() {
        val needed = mutableListOf<String>()
        if (!hasCamPerm) needed.add(Manifest.permission.CAMERA)
        if (audioEnabled && !hasAudioPerm) needed.add(Manifest.permission.RECORD_AUDIO)
        if (subMode == 2 && !hasLocPerm) needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (needed.isEmpty()) {
            camRunning = true
        } else {
            multiPermLauncher.launch(needed.toTypedArray())
        }
    }

    // ========================================================================
    // 子页面 0：双模式选择入口（家庭监控 vs 行车记录仪）
    // ========================================================================
    if (subMode == 0) {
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
                Column {
                    Text("监控软件 v1.0.0", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                    Text("独立轻量化版 · 局域网 IP: $lanIp", fontSize = 11.sp, color = p.textSub)
                }
                OutlinedButton(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    onClick = onToggleDark
                ) {
                    Text(if (darkMode) "☀ 浅色" else "🌙 深色", fontSize = 12.sp, color = p.cyan)
                }
            }

            // 第一个界面：🚗 行车记录仪模式
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.card)
                    .border(1.5.dp, p.cyan.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .clickable {
                        segmentMinutes = 5
                        retentionDays = 1
                        recordPresetId = 2
                        subMode = 2
                    }
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("🚗 行车记录仪模式", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Text("进入 →", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                }
                Text(
                    "• 3 / 5 / 10 分钟短分段循环录像，防断电丢片段\n" +
                        "• 碰撞 / 急刹 G 值传感器自动加锁，永不被覆盖\n" +
                        "• 一键手动紧急锁存 + 实时 GPS 车速与时间显示\n" +
                        "• 手机扫码免拔卡，直接在线回放与导出锁存视频",
                    fontSize = 12.sp,
                    color = p.textSub,
                    lineHeight = 19.sp
                )
            }

            // 第二个界面：🏠 监控模式（24h 家庭监控）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.card)
                    .border(1.5.dp, p.green.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .clickable {
                        segmentMinutes = 60
                        retentionDays = 1
                        recordPresetId = 1
                        subMode = 1
                    }
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("🏠 监控模式（24h 家庭监控）", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = p.green)
                    Text("进入 →", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.green)
                }
                Text(
                    "• 1 小时自动分段循环录像（1天/3天/7天自动删旧）\n" +
                        "• 移动侦测 + 异响自动抓拍留证，可选现场警报音\n" +
                        "• 支持实时听现场声音、录像带声音、远程语音喊话\n" +
                        "• 一键黑屏省电挂机，插电 24 小时放家里稳稳录",
                    fontSize = 12.sp,
                    color = p.textSub,
                    lineHeight = 19.sp
                )
            }

            // 底部快捷二维码回放卡
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.card)
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("另一台手机扫码直接看历史录像 / 抓拍：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                        Text(camUrl, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                        Text(
                            "已存 ${recStatus.totalCount} 段录像（含 ${recStatus.lockedCount} 段锁存）· 抓拍 ${alertItems.size} 张 · 剩余 ${CamUtils.formatBytes(recStatus.freeBytes)}",
                            fontSize = 11.sp,
                            color = p.textSub
                        )
                    }
                    QrCodeCard(url = camUrl, size = 96.dp, borderColor = p.cyan.copy(alpha = 0.45f))
                }
            }
        }
        return
    }

    // ========================================================================
    // 子页面 1（家庭监控） & 子页面 2（行车记录仪）
    // ========================================================================
    val isDash = (subMode == 2)
    val accent = if (isDash) p.cyan else p.green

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
                    camRunning = false
                    releaseCamera()
                    subMode = 0
                }) { Text("← 切模式", color = accent) }
                Text(
                    if (isDash) "🚗 行车 / 骑行记录仪" else "🏠 24h 家庭监控",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textMain
                )
                Switch(
                    checked = camRunning,
                    onCheckedChange = { on ->
                        if (on) requestStartRecording() else camRunning = false
                    }
                )
            }

            // 预览 + 实时数据 + 二维码卡片
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.card)
                    .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val recMins = recStatus.elapsedSec / 60
                val recSecs = recStatus.elapsedSec % 60
                val audioTag = if (recStatus.audioEnabled) "含声音" else "静音"
                val lockTag = if (recStatus.currentLocked) " · 🔒已锁存" else ""
                val recBadge = if (recStatus.active) {
                    "🔴 录像中 %02d:%02d（%s · 每%d分切段%s）".format(recMins, recSecs, audioTag, segmentMinutes, lockTag)
                } else if (camRunning) {
                    "运行中 · 约 ${liveFps} FPS" + if (audioEnabled && hasAudioPerm) " · 声音 ${liveDb}dB" else ""
                } else {
                    statusText
                }
                Text(
                    text = recBadge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (recStatus.currentLocked) p.amber else if (recStatus.active) p.red else if (camRunning) accent else p.textSub
                )
                if (lastAlertText.isNotBlank() && !isDash) {
                    Text(lastAlertText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.red)
                }
                if (recStatus.lastError.isNotBlank()) {
                    Text(recStatus.lastError, fontSize = 11.sp, color = p.amber)
                }

                // 行车记录仪专属：实时车速 + 时间 + G值仪表条
                if (isDash) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.cardInner)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("实时车速", fontSize = 10.sp, color = p.textSub)
                            Text(
                                text = if (speedKmh != null) "${speedKmh} km/h" else "-- km/h",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.cyan
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("当前时间", fontSize = 10.sp, color = p.textSub)
                            Text(clockStr, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("碰撞 G 值", fontSize = 10.sp, color = p.textSub)
                            Text(
                                String.format(Locale.US, "%.2f G", liveG),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (liveG >= 1.6f) p.red else p.green
                            )
                        }
                    }
                }

                if (camRunning && hasCamPerm) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isDash) 210.dp else 175.dp)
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
                        if (isDash) {
                            Button(
                                onClick = {
                                    loopRecorder.lockCurrentSegment()
                                    Toast.makeText(context, "🔒 已紧急锁定当前录像，永不被自动覆盖！", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = p.amber, contentColor = p.onAccent)
                            ) { Text(if (recStatus.currentLocked) "🔒 本段已锁定" else "🔒 紧急锁定当前录像", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        } else {
                            Button(
                                onClick = { blackScreenMode = true },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = p.cardInner, contentColor = p.textMain)
                            ) { Text("黑屏省电挂机", fontSize = 12.sp) }
                        }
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
                                        loopRecorder.start(
                                            frameWidth = sz.width,
                                            frameHeight = sz.height,
                                            orientationDeg = if (useFront) 270 else 90,
                                            segmentMin = segmentMinutes,
                                            retainDays = retentionDays,
                                            presetId = recordPresetId,
                                            withAudio = (audioEnabled && hasAudioPerm),
                                            isDashcam = isDash
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (recStatus.active) p.red else accent,
                                contentColor = p.onAccent
                            )
                        ) { Text(if (recStatus.active) "停止录像(存盘)" else "开始循环录像", fontSize = 12.sp) }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (isDash) "扫码查看/导出行车与锁存视频：" else "扫码看直播 · 听声音 · 喊话 · 回放：",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = accent
                        )
                        Text(camUrl, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                        Text(
                            "剩余 ${CamUtils.formatBytes(recStatus.freeBytes)} · 已存 ${recStatus.totalCount} 段 (${CamUtils.formatBytes(recStatus.totalBytes)})",
                            fontSize = 11.sp,
                            color = p.textSub
                        )
                        OutlinedButton(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            onClick = {
                                clipboard.setText(AnnotatedString(camUrl))
                                Toast.makeText(context, "已复制监控地址", Toast.LENGTH_SHORT).show()
                            }
                        ) { Text("复制网址", fontSize = 11.sp, color = p.cyan) }
                    }
                    QrCodeCard(url = camUrl, size = 102.dp, borderColor = accent.copy(alpha = 0.45f))
                }
            }

            // 模式专属设置卡片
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
                    Text("开启声音（实时监听 + 录像带声音）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                    Switch(checked = audioEnabled, onCheckedChange = { audioEnabled = it })
                }

                if (!isDash) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("移动侦测自动抓拍留证", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                        Switch(checked = motionDetectOn, onCheckedChange = { motionDetectOn = it })
                    }
                    if (motionDetectOn) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0 to "灵敏度：低", 1 to "灵敏度：中(默认)", 2 to "灵敏度：高").forEach { (lv, label) ->
                                val sel = motionSens == lv
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (sel) p.red else p.cardInner)
                                        .clickable { motionSens = lv }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("异常大声响自动抓拍报警（>76dB）", fontSize = 12.sp, color = p.textMain)
                        Switch(checked = soundAlertOn, onCheckedChange = { soundAlertOn = it })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("触发异动时本机响起警报音震慑", fontSize = 12.sp, color = p.textMain)
                        Switch(checked = alarmBeepOn, onCheckedChange = { alarmBeepOn = it })
                    }
                } else {
                    Text("碰撞 / 急刹自动锁定灵敏度", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "低 (2.3G)", 1 to "中 (1.8G)", 2 to "高 (1.4G)").forEach { (lv, label) ->
                            val sel = gSens == lv
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.amber else p.cardInner)
                                    .clickable { gSens = lv }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                            }
                        }
                    }
                }

                Text("录像画质与省空间档位（重开生效）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CamRecordPreset.ALL.forEach { preset ->
                        val sel = recordPresetId == preset.id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.cyan else p.cardInner)
                                .clickable { recordPresetId = preset.id }
                                .padding(vertical = 7.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(preset.label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain, maxLines = 1)
                        }
                    }
                }
                Text(
                    "估算：${CamRecordPreset.byId(recordPresetId).shortDesc}（剩余低于 1.5GB 自动删最早普通录像）",
                    fontSize = 11.sp,
                    color = p.textSub
                )

                Text("多久切一个独立视频文件", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                val segOptions = if (isDash) {
                    listOf(3 to "3分钟", 5 to "5分钟(默认)", 10 to "10分钟")
                } else {
                    listOf(10 to "10分钟(测试)", 30 to "30分钟", 60 to "1小时(默认)")
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    segOptions.forEach { (m, label) ->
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

                Text("普通录像保留周期（锁定视频永不自动删）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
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
                    Text("使用前置摄像头（需重开）", fontSize = 12.sp, color = p.textMain)
                    Switch(checked = useFront, onCheckedChange = { useFront = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("后置闪光灯常亮补光（需重开）", fontSize = 12.sp, color = p.textMain)
                    Switch(checked = torchOn, onCheckedChange = { torchOn = it })
                }
            }

            // 家庭监控：异动抓拍记录卡片
            if (!isDash && alertItems.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.card)
                        .border(1.dp, p.red.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🚨 异动 / 异响抓拍记录（${alertItems.size} 张 · 扫码可看原图）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.red)
                        TextButton(onClick = {
                            loopRecorder.clearAllAlerts()
                            alertItems = loopRecorder.listAlerts()
                        }) { Text("清空", fontSize = 11.sp, color = p.textSub) }
                    }
                    alertItems.take(8).forEach { al ->
                        Text("• [${al.reason}] ${al.label}", fontSize = 11.sp, color = p.textMain)
                    }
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
                    Text("📼 已存历史录像（${recFiles.size} 段 · 扫码直接播）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                    if (recFiles.isNotEmpty()) {
                        TextButton(onClick = {
                            val n = loopRecorder.clearAllRecordings(includeLocked = false)
                            recFiles = loopRecorder.listRecordings()
                            recStatus = loopRecorder.getStatus()
                            Toast.makeText(context, "已清空 $n 段普通录像（已保留锁存视频）", Toast.LENGTH_SHORT).show()
                        }) { Text("清普通录像", fontSize = 11.sp, color = p.red) }
                    }
                }
                if (recFiles.isEmpty()) {
                    Text("暂无已完成的分段录像。切段或停止录像后自动出现在这里并同步到二维码网页。", fontSize = 11.sp, color = p.textSub)
                } else {
                    recFiles.take(15).forEach { rf ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (rf.locked) p.amber.copy(alpha = 0.14f) else p.cardInner)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(rf.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (rf.locked) p.amber else p.textMain)
                                Text(CamUtils.formatBytes(rf.sizeBytes), fontSize = 10.sp, color = p.textSub)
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

        // 省电黑屏挂机遮罩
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
                        if (recStatus.active) "🔴 循环录像中 · 已存 ${recStatus.totalCount} 段 · 抓拍 ${alertItems.size} 张" else "监控挂机中",
                        fontSize = 13.sp,
                        color = Color(0xFF475569)
                    )
                    Text("双击屏幕恢复操作界面", fontSize = 11.sp, color = Color(0xFF334155))
                }
            }
        }
    }
}

package com.pockethub.cam

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Matrix
import android.view.View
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import kotlinx.coroutines.launch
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
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var lanIp by remember { mutableStateOf(CamUtils.getLocalIpAddress()) }
    val camPort = 8091
    val camUrl = "http://$lanIp:$camPort"

    // 0 = 模式选择页, 1 = 监控模式(24h家庭监控), 2 = 全屏行车记录仪模式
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

    // 相机运行与参数
    var camRunning by remember { mutableStateOf(false) }
    var loopRecordEnabled by remember { mutableStateOf(true) }
    var audioEnabled by remember { mutableStateOf(true) }
    var selectedRes by remember { mutableStateOf(CamResolution.P480) }
    var selectedFps by remember { mutableIntStateOf(30) } // 15 / 30 / 45 / 60
    var segmentMinutes by remember { mutableIntStateOf(5) }
    var retentionDays by remember { mutableIntStateOf(1) }
    var useFront by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var blackScreenMode by remember { mutableStateOf(false) }
    var actualResText by remember { mutableStateOf("") }
    var cameraRestartNonce by remember { mutableIntStateOf(0) }
    var fullScreenFill by remember { mutableStateOf(false) } // false=最大广角全视角不裁切, true=9:16铺满全屏
    val textureViewRef = remember { arrayOfNulls<TextureView>(1) }
    var camW by remember { mutableIntStateOf(640) }
    var camH by remember { mutableIntStateOf(480) }

    fun applyPreviewTransform(tv: TextureView?, previewW: Int, previewH: Int, fill: Boolean) {
        if (tv == null || tv.width <= 0 || tv.height <= 0 || previewW <= 0 || previewH <= 0) return
        // Portrait display orientation 90deg -> rotated camera frame is (previewH x previewW)
        val viewW = tv.width.toFloat()
        val viewH = tv.height.toFloat()
        val camPortraitW = previewH.toFloat()
        val camPortraitH = previewW.toFloat()
        val viewRatio = viewW / viewH
        val camRatio = camPortraitW / camPortraitH
        val scaleX: Float
        val scaleY: Float
        if (fill) {
            // Center-crop fill 9:16 edge-to-edge without distortion
            if (camRatio > viewRatio) {
                scaleX = camRatio / viewRatio
                scaleY = 1f
            } else {
                scaleX = 1f
                scaleY = viewRatio / camRatio
            }
        } else {
            // Aspect-fit: show 100% of widest full-sensor FOV without cropping or stretching
            if (camRatio > viewRatio) {
                scaleX = 1f
                scaleY = viewRatio / camRatio
            } else {
                scaleX = camRatio / viewRatio
                scaleY = 1f
            }
        }
        val m = Matrix()
        m.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        tv.setTransform(m)
    }

    // 弹窗状态（全屏行车记录仪用）
    var showDashSettings by remember { mutableStateOf(false) }
    var showDashQr by remember { mutableStateOf(false) }
    var showLocalList by remember { mutableStateOf(false) }

    // 自更新状态
    var updateText by remember { mutableStateOf("检查更新") }
    var checkingUpdate by remember { mutableStateOf(false) }

    // 家庭监控：移动侦测 & 异响报警
    var motionDetectOn by remember { mutableStateOf(true) }
    var motionSens by remember { mutableIntStateOf(1) }
    var soundAlertOn by remember { mutableStateOf(false) }
    var alarmBeepOn by remember { mutableStateOf(false) }
    var liveDb by remember { mutableIntStateOf(0) }
    var lastAlertText by remember { mutableStateOf("") }

    // 行车记录仪：碰撞灵敏度 & 实时 G值 & GPS 车速
    var gSens by remember { mutableIntStateOf(1) }
    var liveG by remember { mutableFloatStateOf(1.0f) }
    var speedKmh by remember { mutableStateOf<Int?>(null) }

    var liveFps by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("广角拍照视角 · 无网自动离线存本机") }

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
    val surfaceHolderRef = remember { arrayOfNulls<SurfaceTexture>(1) }
    val encodeExecutor = remember { Executors.newSingleThreadExecutor() }
    val encodingBusy = remember { AtomicBoolean(false) }
    val latestJpegRef = remember { AtomicReference<ByteArray?>(null) }
    val prevLumaGridRef = remember { AtomicReference<IntArray?>(null) }
    var lastMotionCheckMs by remember { mutableStateOf(0L) }
    var lastAlertTriggerMs by remember { mutableStateOf(0L) }
    var fpsWindowStart by remember { mutableStateOf(System.currentTimeMillis()) }
    var fpsCount by remember { mutableIntStateOf(0) }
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
            cameraRestartNonce++
        } else {
            Toast.makeText(context, "需要相机权限才能开启", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerAlert(reason: String, jpeg: ByteArray?) {
        val now = System.currentTimeMillis()
        if (now - lastAlertTriggerMs < 10_000L) return
        lastAlertTriggerMs = now
        val frame = jpeg ?: latestJpegRef.get()
        if (frame != null) loopRecorder.saveAlertPhoto(frame, reason)
        if (alarmBeepOn) {
            runCatching {
                val tg = ToneGenerator(AudioManager.STREAM_ALARM, 100)
                tg.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 900)
                mainHandler.postDelayed({ runCatching { tg.release() } }, 1100L)
            }
        }
        val tStr = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(now))
        mainHandler.post { lastAlertText = "🚨 $tStr 触发$reason，已抓拍存档" }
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
                val buf = ByteArray(1600)
                var lastDbUiMs = 0L
                while (audioThreadActive.get()) {
                    val read = ar.read(buf, 0, buf.size)
                    if (read > 0) {
                        camServer.pushAudioPcm16kMono(buf, read)
                        if (loopRecorder.isActive()) {
                            loopRecorder.feedPcm16kMono(buf, read)
                        }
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

    // 关键：强制使用原摄像头「拍照广角模式」（4:3 全传感器不裁切 + setRecordingHint(false) + 关视频防抖裁切）
    fun startCameraOnTexture(surface: SurfaceTexture, autoStartRec: Boolean) {
        releaseCamera()
        runCatching {
            val camId = if (useFront && Camera.getNumberOfCameras() > 1) {
                Camera.CameraInfo.CAMERA_FACING_FRONT
            } else {
                Camera.CameraInfo.CAMERA_FACING_BACK
            }
            val cam = Camera.open(camId)
            val params = cam.parameters

            // 1. 强制拍照模式，彻底禁止硬件进入视频裁切视角！
            runCatching { params.setRecordingHint(false) }
            runCatching { if (params.isVideoStabilizationSupported) params.videoStabilization = false }
            runCatching { if (params.isZoomSupported) params.zoom = 0 }

            // 2. 优先匹配 4:3 全传感器广角预览尺寸（且宽/高 16 字节对齐，确保硬件编码器完美兼容）
            val allSizes = params.supportedPreviewSizes ?: emptyList()
            val aligned = allSizes.filter { it.width % 16 == 0 && it.height % 16 == 0 }
            val candidates = if (aligned.isNotEmpty()) aligned else allSizes
            val fourByThree = candidates.filter {
                val ratio = it.width.toFloat() / it.height.toFloat()
                abs(ratio - 4f / 3f) < 0.08f
            }
            val pool = if (fourByThree.isNotEmpty()) fourByThree else candidates
            val bestSize = pool.minByOrNull {
                abs(it.width - selectedRes.targetW) + abs(it.height - selectedRes.targetH)
            }
            if (bestSize != null) {
                params.setPreviewSize(bestSize.width, bestSize.height)
            }
            params.previewFormat = ImageFormat.NV21

            // 3. 按目标帧率（15/30/45/60）优先选择硬件最接近或最高可用帧率区间
            val targetFpsK = selectedFps * 1000
            val fpsRanges = params.supportedPreviewFpsRange ?: emptyList()
            val bestFps = fpsRanges.minByOrNull { range ->
                val maxDiff = abs(range[1] - targetFpsK)
                val preferHighMin = if (range[1] >= targetFpsK) 0 else 5000
                maxDiff + preferHighMin
            } ?: fpsRanges.maxByOrNull { it[1] }
            if (bestFps != null) {
                runCatching { params.setPreviewFpsRange(bestFps[0], bestFps[1]) }
            }

            // 4. 强制拍照连续对焦，避免视频对焦模式导致视角微缩
            val focusModes = params.supportedFocusModes ?: emptyList()
            when {
                focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) -> {
                    params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                }
                focusModes.contains(Camera.Parameters.FOCUS_MODE_AUTO) -> {
                    params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
                }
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
            camW = w
            camH = h
            actualResText = "${w}×${h} 广角"
            mainHandler.post { applyPreviewTransform(textureViewRef[0], w, h, fullScreenFill) }
            val orientDeg = if (useFront) 270 else 90
            val jpegQ = if (selectedRes.targetH >= 720) 76 else 70
            val useAudioNow = audioEnabled && hasAudioPerm

            if (autoStartRec) {
                loopRecorder.start(
                    frameWidth = w,
                    frameHeight = h,
                    orientationDeg = orientDeg,
                    segmentMin = segmentMinutes,
                    retainDays = retentionDays,
                    res = selectedRes,
                    fps = selectedFps,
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
                if (loopRecorder.isActive()) {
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
                                for (k in 0 until 192) diffSum += abs(grid[k] - prev[k])
                                val avgDiff = diffSum / 192
                                val threshold = when (motionSens) {
                                    0 -> 24
                                    2 -> 10
                                    else -> 16
                                }
                                if (avgDiff >= threshold) triggerAlert("移动侦测", jpg)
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
            statusText = "拍照广角模式 ($w×$h)"
        }.onFailure { err ->
            statusText = "启动相机失败：${err.message}"
            camRunning = false
        }
    }

    // 行车记录仪 G-Sensor 碰撞/急刹自动锁定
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
                            Toast.makeText(context, "🔒 急刹/碰撞 (${String.format(Locale.US, "%.1f", g)}G)，已锁定当前录像！", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            if (acc != null) sm.registerListener(listener, acc, SensorManager.SENSOR_DELAY_NORMAL)
            onDispose { sm.unregisterListener(listener) }
        } else {
            onDispose {}
        }
    }

    // 行车记录仪 GPS 车速
    @SuppressLint("MissingPermission")
    DisposableEffect(subMode, camRunning, hasLocPerm) {
        if (subMode == 2 && camRunning && hasLocPerm) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val locListener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (location.hasSpeed()) speedKmh = (location.speed * 3.6f).toInt().coerceAtLeast(0)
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

    // 打开监控软件时自动后台检查更新，发现新版自动下载并弹出安装
    LaunchedEffect(Unit) {
        val res = CamUpdater.checkLatest()
        res.onSuccess { info ->
            if (info.versionCode > BuildConfig.VERSION_CODE) {
                updateText = "发现v${info.versionName}"
                val dl = CamUpdater.downloadApk(context, info.apkUrl) { pct -> updateText = "$pct%" }
                dl.onSuccess { apk ->
                    updateText = "安装"
                    CamUpdater.installApk(context, apk)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        camServer.start(camPort)
        while (true) {
            recStatus = loopRecorder.getStatus()
            recFiles = loopRecorder.listRecordings()
            alertItems = loopRecorder.listAlerts()
            lanIp = CamUtils.getLocalIpAddress()
            clockStr = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
            delay(1500L)
        }
    }

    // 参数变更时若相机已在运行则平滑重启生效
    LaunchedEffect(cameraRestartNonce) {
        if (cameraRestartNonce > 0 && camRunning && hasCamPerm) {
            val st = surfaceHolderRef[0]
            if (st != null) {
                startCameraOnTexture(st, autoStartRec = loopRecordEnabled)
            }
        }
    }

    DisposableEffect(camRunning, blackScreenMode, subMode) {
        if (camRunning || subMode == 2) {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (subMode == 2) {
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            act?.window?.decorView?.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        } else {
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            act?.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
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
            act?.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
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
        }
    }

    LaunchedEffect(fullScreenFill, camW, camH) {
        applyPreviewTransform(textureViewRef[0], camW, camH, fullScreenFill)
    }

    LaunchedEffect(segmentMinutes, retentionDays, selectedRes, selectedFps) {
        loopRecorder.updateConfig(segmentMinutes, retentionDays, selectedRes, selectedFps)
    }

    fun requestPermissionsAndStart() {
        val needed = mutableListOf<String>()
        if (!hasCamPerm) needed.add(Manifest.permission.CAMERA)
        if (audioEnabled && !hasAudioPerm) needed.add(Manifest.permission.RECORD_AUDIO)
        if (subMode == 2 && !hasLocPerm) needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (needed.isEmpty()) {
            camRunning = true
            cameraRestartNonce++
        } else {
            multiPermLauncher.launch(needed.toTypedArray())
        }
    }

    // 计算当前分辨率 × 帧率的空间估算
    val estMbPerHour = selectedRes.estimatedMbPerHour(selectedFps, audioEnabled)
    val estGbPerDay = (estMbPerHour * 24.0) / 1024.0
    val usableForRecMb = ((recStatus.freeBytes - 1536L * 1024L * 1024L).coerceAtLeast(0L) / (1024L * 1024L)).toDouble()
    val estHoursLeft = if (estMbPerHour > 0) (usableForRecMb / estMbPerHour).toInt() else 0

    // ========================================================================
    // 共享组件：分辨率(360P/480P/720P/1080P) + 帧率(15/30/45/60) + 空间估算器
    // ========================================================================
    @Composable
    fun QualityAndFpsSelector(onChangedRestart: () -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("快捷预设（点击自动选好分辨率与帧率）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CamRecordPreset.ALL.forEach { preset ->
                    val sel = selectedRes == preset.res && selectedFps == preset.fps
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) p.cyan else p.cardInner)
                            .clickable {
                                selectedRes = preset.res
                                selectedFps = preset.fps
                                onChangedRestart()
                            }
                            .padding(vertical = 7.dp, horizontal = 3.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(preset.label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain, maxLines = 1)
                    }
                }
            }

            Text("分辨率（拍照广角全视角，不裁切）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CamResolution.values().forEach { res ->
                    val sel = selectedRes == res
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) p.green else p.cardInner)
                            .clickable {
                                selectedRes = res
                                onChangedRestart()
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(res.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                    }
                }
            }

            Text("帧率选择（硬件最高按本机上限跑，实测帧率见左上角）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(15, 30, 45, 60).forEach { fps ->
                    val sel = selectedFps == fps
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) p.amber else p.cardInner)
                            .clickable {
                                selectedFps = fps
                                onChangedRestart()
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${fps}帧", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.cardInner)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    "📊 空间实时估算：${selectedRes.label} · ${selectedFps}帧 ≈ ${estMbPerHour} MB/小时",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.cyan
                )
                Text(
                    "连录 1 天约 ${String.format(Locale.US, "%.1f", estGbPerDay)} GB · 你手机剩余 ${CamUtils.formatBytes(recStatus.freeBytes)}，预计可存约 $estHoursLeft 小时（离线存本机，低于 1.5GB 自动删最早普通录像）",
                    fontSize = 11.sp,
                    color = p.textSub,
                    lineHeight = 16.sp
                )
            }
        }
    }

    // ========================================================================
    // 共享弹窗：离线本机录像列表（没网也能直接播放/删除）
    // ========================================================================
    if (showLocalList) {
        AlertDialog(
            onDismissRequest = { showLocalList = false },
            containerColor = p.card,
            title = {
                Text("📂 本机已存录像（${recFiles.size} 段 · 无网可播）", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (recFiles.isEmpty()) {
                        Text("暂无已保存的录像。点击红圈开始录制，切段或停止后会自动保存在手机本地。", fontSize = 12.sp, color = p.textSub)
                    } else {
                        recFiles.forEach { rf ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (rf.locked) p.amber.copy(alpha = 0.16f) else p.cardInner)
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(rf.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (rf.locked) p.amber else p.textMain)
                                    Text(CamUtils.formatBytes(rf.sizeBytes), fontSize = 10.sp, color = p.textSub)
                                }
                                TextButton(onClick = { CamUpdater.playLocalVideo(context, rf.file) }) {
                                    Text("播放", fontSize = 11.sp, color = p.green)
                                }
                                TextButton(onClick = {
                                    loopRecorder.deleteRecording(rf.name)
                                    recFiles = loopRecorder.listRecordings()
                                    recStatus = loopRecorder.getStatus()
                                }) {
                                    Text("删", fontSize = 11.sp, color = p.red)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLocalList = false }) { Text("关闭", color = p.cyan) }
            }
        )
    }

    // ========================================================================
    // 子页面 0：极简零废话首页（一屏装下）
    // ========================================================================
    if (subMode == 0) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("监控软件 v${BuildConfig.VERSION_NAME}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        onClick = {
                            if (checkingUpdate) return@OutlinedButton
                            checkingUpdate = true
                            updateText = "检查中"
                            scope.launch {
                                val res = CamUpdater.checkLatest()
                                res.onSuccess { info ->
                                    if (info.versionCode > BuildConfig.VERSION_CODE) {
                                        updateText = "下载中"
                                        val dl = CamUpdater.downloadApk(context, info.apkUrl) { pct -> updateText = "$pct%" }
                                        dl.onSuccess { apk ->
                                            updateText = "安装"
                                            CamUpdater.installApk(context, apk)
                                        }.onFailure {
                                            updateText = "更新"
                                            Toast.makeText(context, "下载失败", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        updateText = "最新"
                                        Toast.makeText(context, "已是最新 v${BuildConfig.VERSION_NAME}", Toast.LENGTH_SHORT).show()
                                    }
                                }.onFailure {
                                    updateText = "更新"
                                    Toast.makeText(context, "检查失败", Toast.LENGTH_SHORT).show()
                                }
                                checkingUpdate = false
                            }
                        }
                    ) { Text(updateText, fontSize = 11.sp, color = p.green) }

                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        onClick = onToggleDark
                    ) { Text(if (darkMode) "☀" else "🌙", fontSize = 12.sp, color = p.cyan) }
                }
            }

            // 按钮 1：🚗 行车记录仪
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(p.card)
                    .border(2.dp, p.cyan.copy(alpha = 0.8f), RoundedCornerShape(18.dp))
                    .clickable {
                        segmentMinutes = 5
                        retentionDays = 1
                        selectedRes = CamResolution.P480
                        selectedFps = 30
                        loopRecordEnabled = true
                        subMode = 2
                        requestPermissionsAndStart()
                    }
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("🚗 行车记录仪", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                Spacer(Modifier.height(6.dp))
                Text("竖屏全屏广角 · 离线循环 · 碰撞锁存", fontSize = 13.sp, color = p.textSub)
            }

            // 按钮 2：🏠 监控模式
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(p.card)
                    .border(2.dp, p.green.copy(alpha = 0.8f), RoundedCornerShape(18.dp))
                    .clickable {
                        segmentMinutes = 60
                        retentionDays = 1
                        selectedRes = CamResolution.P480
                        selectedFps = 15
                        loopRecordEnabled = true
                        subMode = 1
                    }
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("🏠 监控模式", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.green)
                Spacer(Modifier.height(6.dp))
                Text("24h循环 · 移动侦测 · 听声音/喊话", fontSize = 13.sp, color = p.textSub)
            }

            // 底部极简快捷栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.card)
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("IP: $lanIp", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                    Text("余 ${CamUtils.formatBytes(recStatus.freeBytes)} · ${recStatus.totalCount}段", fontSize = 11.sp, color = p.textSub)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        onClick = { showLocalList = true }
                    ) { Text("📂 录像", fontSize = 12.sp, color = p.green) }
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        onClick = { showDashQr = true }
                    ) { Text("📡 扫码", fontSize = 12.sp, color = p.cyan) }
                }
            }
        }

        if (showDashQr) {
            AlertDialog(
                onDismissRequest = { showDashQr = false },
                containerColor = p.card,
                title = { Text("📡 扫码看实时画面与录像", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.green) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QrCodeCard(url = camUrl, size = 168.dp, borderColor = p.green.copy(alpha = 0.6f))
                        Text(camUrl, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(camUrl))
                        Toast.makeText(context, "已复制网址", Toast.LENGTH_SHORT).show()
                    }) { Text("复制", color = p.cyan) }
                },
                dismissButton = {
                    TextButton(onClick = { showDashQr = false }) { Text("关闭", color = p.textSub) }
                }
            )
        }
        return
    }

    // ========================================================================
    // 子页面 2：🚗 全屏原生相机式「行车记录仪模式」
    // ========================================================================
    if (subMode == 2) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            if (hasCamPerm) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            textureViewRef[0] = this
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                    surfaceHolderRef[0] = st
                                    applyPreviewTransform(this@apply, camW, camH, fullScreenFill)
                                    if (camRunning) {
                                        startCameraOnTexture(st, autoStartRec = loopRecordEnabled)
                                    }
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                    applyPreviewTransform(this@apply, camW, camH, fullScreenFill)
                                }
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    surfaceHolderRef[0] = null
                                    textureViewRef[0] = null
                                    releaseCamera()
                                    return true
                                }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                            }
                        }
                    }
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = { requestPermissionsAndStart() }) {
                        Text("点击授予相机权限并全屏录制")
                    }
                }
            }

            // 顶部悬浮栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color(0x99000000))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xAA1E293B))
                            .clickable {
                                camRunning = false
                                releaseCamera()
                                subMode = 0
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text("← 返回", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold) }

                    Column {
                        val recMins = recStatus.elapsedSec / 60
                        val recSecs = recStatus.elapsedSec % 60
                        val recLabel = if (recStatus.active) {
                            "🔴 %02d:%02d".format(recMins, recSecs) + if (recStatus.currentLocked) " 🔒已锁" else ""
                        } else "⚪ 待机"
                        Text(
                            "$recLabel · ${selectedRes.label}·${selectedFps}帧",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (recStatus.currentLocked) Color(0xFFF59E0B) else if (recStatus.active) Color(0xFFEF4444) else Color.White
                        )
                        Text(
                            "$actualResText · 实测 ${liveFps}FPS · ~${estMbPerHour}MB/时",
                            fontSize = 10.sp,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xBB334155))
                            .clickable { fullScreenFill = !fullScreenFill }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text(if (fullScreenFill) "铺满屏" else "最大广角", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold) }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC059669))
                            .clickable { showDashQr = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("📡 监控", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold) }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC0284C7))
                            .clickable { showDashSettings = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("⚙ 参数", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold) }
                }
            }

            // 底部悬浮数据条 + 相机式快门操作栏
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color(0xAA000000))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (speedKmh != null) "${speedKmh} km/h" else "-- km/h",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF38BDF8)
                    )
                    Text(clockStr, fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(
                        String.format(Locale.US, "%.2fG", liveG),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (liveG >= 1.6f) Color(0xFFEF4444) else Color(0xFF10B981)
                    )
                    Text(
                        "余 ${CamUtils.formatBytes(recStatus.freeBytes)} (约${estHoursLeft}h)",
                        fontSize = 11.sp,
                        color = Color(0xFFCBD5E1)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左：紧急锁定
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (recStatus.currentLocked) Color(0xFFF59E0B) else Color(0xBB1E293B))
                            .clickable {
                                if (loopRecorder.isActive()) {
                                    loopRecorder.lockCurrentSegment()
                                    Toast.makeText(context, "🔒 已锁定当前段，永不被覆盖", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "请先开始录像", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            if (recStatus.currentLocked) "🔒 已锁存" else "🔒 锁存",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    // 中：相机大圆圈录制/停止键
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .border(4.dp, Color.White, CircleShape)
                            .background(Color(0x66000000))
                            .clickable {
                                if (!camRunning) {
                                    loopRecordEnabled = true
                                    requestPermissionsAndStart()
                                } else if (loopRecorder.isActive()) {
                                    loopRecorder.stop()
                                    loopRecordEnabled = false
                                    Toast.makeText(context, "已停止并保存到手机本地", Toast.LENGTH_SHORT).show()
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
                                            res = selectedRes,
                                            fps = selectedFps,
                                            withAudio = (audioEnabled && hasAudioPerm),
                                            isDashcam = true
                                        )
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (recStatus.active) 26.dp else 46.dp)
                                .clip(if (recStatus.active) RoundedCornerShape(6.dp) else CircleShape)
                                .background(Color(0xFFEF4444))
                        )
                    }

                    // 右：离线录像列表
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xBB1E293B))
                            .clickable { showLocalList = true }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text("📂 录像(${recFiles.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            // 行车记录仪参数设置弹窗（分辨率/帧率/空间估算/分段/碰撞灵敏度）
            if (showDashSettings) {
                AlertDialog(
                    onDismissRequest = { showDashSettings = false },
                    containerColor = p.card,
                    title = { Text("⚙ 行车记录仪参数设置", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain) },
                    text = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(420.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            QualityAndFpsSelector(onChangedRestart = {
                                if (camRunning) cameraRestartNonce++
                            })

                            Text("每段录像时长（离线自动循环存本机）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(3 to "3分", 5 to "5分", 10 to "10分", 60 to "1小时").forEach { (m, label) ->
                                    val sel = segmentMinutes == m
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (sel) p.amber else p.cardInner)
                                            .clickable { segmentMinutes = m }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain) }
                                }
                            }

                            Text("保留周期（到期删旧，锁存视频永不删）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(1 to "留1天", 3 to "留3天", 7 to "留7天").forEach { (d, label) ->
                                    val sel = retentionDays == d
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (sel) p.green else p.cardInner)
                                            .clickable { retentionDays = d }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain) }
                                }
                            }

                            Text("碰撞/急刹自动锁定灵敏度", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(0 to "低(2.3G)", 1 to "中(1.8G)", 2 to "高(1.4G)").forEach { (lv, label) ->
                                    val sel = gSens == lv
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (sel) p.red else p.cardInner)
                                            .clickable { gSens = lv }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain) }
                                }
                            }

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("同步录制车内声音", fontSize = 12.sp, color = p.textMain)
                                Switch(checked = audioEnabled, onCheckedChange = {
                                    audioEnabled = it
                                    if (camRunning) cameraRestartNonce++
                                })
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("切换前置摄像头", fontSize = 12.sp, color = p.textMain)
                                Switch(checked = useFront, onCheckedChange = {
                                    useFront = it
                                    if (camRunning) cameraRestartNonce++
                                })
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("后置闪光灯常亮补光", fontSize = 12.sp, color = p.textMain)
                                Switch(checked = torchOn, onCheckedChange = {
                                    torchOn = it
                                    if (camRunning) cameraRestartNonce++
                                })
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showDashSettings = false }) { Text("完成", color = p.cyan) }
                    }
                )
            }

            // 实时监控二维码弹窗（连上热点/Wi-Fi 后另一台手机扫码看直播与导录像）
            if (showDashQr) {
                AlertDialog(
                    onDismissRequest = { showDashQr = false },
                    containerColor = p.card,
                    title = { Text("📡 实时监控 & 扫码导录像", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.green) },
                    text = {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            QrCodeCard(url = camUrl, size = 160.dp, borderColor = p.green.copy(alpha = 0.6f))
                            Text(camUrl, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                            Text(
                                "车上没网时视频会自动安全存在本机；回家连上 Wi-Fi 或开手机热点后，用主力机扫此码即可看实时画面并回放/下载所有录像。",
                                fontSize = 11.sp,
                                color = p.textSub
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(camUrl))
                            Toast.makeText(context, "已复制网址", Toast.LENGTH_SHORT).show()
                        }) { Text("复制网址", color = p.cyan) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDashQr = false }) { Text("关闭", color = p.textSub) }
                    }
                )
            }
        }
        return
    }

    // ========================================================================
    // 子页面 1：🏠 监控模式（24h 家庭监控）
    // ========================================================================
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
                }) { Text("← 切模式", color = p.green) }
                Text("🏠 24h 家庭监控", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                Switch(
                    checked = camRunning,
                    onCheckedChange = { on ->
                        if (on) requestPermissionsAndStart() else camRunning = false
                    }
                )
            }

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
                val audioTag = if (recStatus.audioEnabled) "含声音" else "静音"
                val recBadge = if (recStatus.active) {
                    "🔴 录像中 %02d:%02d（%s · %s · 实测%dFPS）".format(recMins, recSecs, audioTag, actualResText, liveFps)
                } else if (camRunning) {
                    "监控中 · $actualResText · 实测 ${liveFps}FPS" + if (audioEnabled && hasAudioPerm) " · ${liveDb}dB" else ""
                } else {
                    statusText
                }
                Text(recBadge, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (recStatus.active) p.red else if (camRunning) p.green else p.textSub)
                if (lastAlertText.isNotBlank()) {
                    Text(lastAlertText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.red)
                }

                if (camRunning && hasCamPerm) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(185.dp)
                            .clip(RoundedCornerShape(10.dp)),
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                        surfaceHolderRef[0] = st
                                        startCameraOnTexture(st, autoStartRec = loopRecordEnabled)
                                    }
                                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}
                                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                        surfaceHolderRef[0] = null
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
                                        loopRecorder.start(
                                            frameWidth = sz.width,
                                            frameHeight = sz.height,
                                            orientationDeg = if (useFront) 270 else 90,
                                            segmentMin = segmentMinutes,
                                            retainDays = retentionDays,
                                            res = selectedRes,
                                            fps = selectedFps,
                                            withAudio = (audioEnabled && hasAudioPerm),
                                            isDashcam = false
                                        )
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
                        Text("扫码看直播 · 听声音 · 喊话 · 回放：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.green)
                        Text(camUrl, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                        Text("余 ${CamUtils.formatBytes(recStatus.freeBytes)} · 已存 ${recStatus.totalCount} 段", fontSize = 11.sp, color = p.textSub)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                onClick = {
                                    clipboard.setText(AnnotatedString(camUrl))
                                    Toast.makeText(context, "已复制监控地址", Toast.LENGTH_SHORT).show()
                                }
                            ) { Text("复制网址", fontSize = 11.sp, color = p.cyan) }
                            OutlinedButton(
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                onClick = { showLocalList = true }
                            ) { Text("📂 本机回放", fontSize = 11.sp, color = p.green) }
                        }
                    }
                    QrCodeCard(url = camUrl, size = 100.dp, borderColor = p.green.copy(alpha = 0.45f))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.card)
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QualityAndFpsSelector(onChangedRestart = {
                    if (camRunning) cameraRestartNonce++
                })

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("开启声音（实时监听 + 录像带声音）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                    Switch(checked = audioEnabled, onCheckedChange = {
                        audioEnabled = it
                        if (camRunning) cameraRestartNonce++
                    })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("移动侦测自动抓拍留证", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                    Switch(checked = motionDetectOn, onCheckedChange = { motionDetectOn = it })
                }
                if (motionDetectOn) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "灵敏度：低", 1 to "灵敏度：中", 2 to "灵敏度：高").forEach { (lv, label) ->
                            val sel = motionSens == lv
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.red else p.cardInner)
                                    .clickable { motionSens = lv }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("异常大声响自动抓拍（>76dB）", fontSize = 12.sp, color = p.textMain)
                    Switch(checked = soundAlertOn, onCheckedChange = { soundAlertOn = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("触发异动时本机响起警报音", fontSize = 12.sp, color = p.textMain)
                    Switch(checked = alarmBeepOn, onCheckedChange = { alarmBeepOn = it })
                }

                Text("每段录像时长", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(10 to "10分(测试)", 30 to "30分钟", 60 to "1小时(默认)").forEach { (m, label) ->
                        val sel = segmentMinutes == m
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.amber else p.cardInner)
                                .clickable { segmentMinutes = m }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain) }
                    }
                }

                Text("自动删除周期（到期循环覆盖）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "保留 1 天", 3 to "保留 3 天", 7 to "保留 7 天").forEach { (d, label) ->
                        val sel = retentionDays == d
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.green else p.cardInner)
                                .clickable { retentionDays = d }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain) }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("切换前置摄像头", fontSize = 12.sp, color = p.textMain)
                    Switch(checked = useFront, onCheckedChange = {
                        useFront = it
                        if (camRunning) cameraRestartNonce++
                    })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("后置闪光灯常亮补光", fontSize = 12.sp, color = p.textMain)
                    Switch(checked = torchOn, onCheckedChange = {
                        torchOn = it
                        if (camRunning) cameraRestartNonce++
                    })
                }
            }

            if (alertItems.isNotEmpty()) {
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
                        Text("🚨 异动 / 异响抓拍（${alertItems.size} 张 · 扫码看图）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.red)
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
        }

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

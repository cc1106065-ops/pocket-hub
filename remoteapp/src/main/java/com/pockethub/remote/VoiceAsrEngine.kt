package com.pockethub.remote

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

internal data class VoiceApiConfig(
    val engine: String = "SYSTEM", // "SYSTEM" (系统免Key) or "CLOUD" (免费云端 SenseVoice / TeleSpeech / Whisper)
    val apiUrl: String = "https://api.siliconflow.cn/v1/audio/transcriptions",
    val apiKey: String = "",
    val model: String = "FunAudioLLM/SenseVoiceSmall"
)

internal object VoiceAsrEngine {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val uploadExecutor = Executors.newSingleThreadExecutor()
    private val chunkCounter = AtomicInteger(0)

    // 连续听写总开关
    private val active = AtomicBoolean(false)
    private var continuousMode = true

    // 系统语音识别状态
    private var speechRecognizer: SpeechRecognizer? = null
    private var restartRunnable: Runnable? = null

    // 云端免费 API 连续录音 + 智能静音断句 (VAD) 状态
    private var recordThread: Thread? = null
    private var holdPcmOut: ByteArrayOutputStream? = null
    private var holdStartMs: Long = 0L

    fun hasAudioPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    fun isListening(): Boolean = active.get()

    /**
     * 点一下开始持续实时听写：
     * - CLOUD 模式：持续录音 + 智能静音断句（停顿约 0.75s 或满 6.5s 自动切片上传，按顺序实时上屏电脑，无需松手/重按）
     * - SYSTEM 模式：开启系统语音并实时回传 onPartial（边说边上屏电脑），每句结束自动续听直到点击停止
     */
    fun startContinuous(
        context: Context,
        config: VoiceApiConfig,
        onPartial: (String) -> Unit,
        onAmplitude: (Float) -> Unit,
        onStatus: (String) -> Unit,
        onCommitText: (String) -> Unit,
        onError: (String, Boolean) -> Unit // (message, fatalStop)
    ) {
        if (!hasAudioPermission(context)) {
            onError("请先允许麦克风权限", true)
            return
        }
        stopAll(flushCloud = false)
        continuousMode = true
        active.set(true)

        if (config.engine == "CLOUD") {
            if (config.apiKey.isBlank()) {
                active.set(false)
                onError("尚未填写免费语音 API Key：点「⚙ 语音」填入硅基流动免费 Key（带标点+方言），或点「⌨ 输入法」用百度语音", true)
                return
            }
            startCloudContinuousVad(context.applicationContext, config, onAmplitude, onStatus, onCommitText, onError)
        } else {
            startSystemLoop(context.applicationContext, onPartial, onAmplitude, onStatus, onCommitText, onError)
        }
    }

    fun stopContinuous(
        context: Context,
        config: VoiceApiConfig,
        onStatus: (String) -> Unit,
        onCommitText: (String) -> Unit,
        onError: (String, Boolean) -> Unit
    ) {
        active.set(false)
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null

        if (config.engine == "CLOUD") {
            // 录音线程在退出循环时会自动把最后一段未发送的尾音提交上传
            runCatching { recordThread?.join(600L) }
            recordThread = null
            onStatus("已停止听写")
        } else {
            mainHandler.post {
                runCatching {
                    speechRecognizer?.stopListening()
                    speechRecognizer?.destroy()
                    speechRecognizer = null
                }
            }
            onStatus("已停止听写")
        }
    }

    /** 按住说话模式（兼容保留） */
    fun startHold(
        context: Context,
        config: VoiceApiConfig,
        onPartial: (String) -> Unit,
        onAmplitude: (Float) -> Unit,
        onCommitText: (String) -> Unit,
        onError: (String, Boolean) -> Unit
    ) {
        if (!hasAudioPermission(context)) {
            onError("请先允许麦克风权限", true)
            return
        }
        stopAll(flushCloud = false)
        continuousMode = false
        active.set(true)

        if (config.engine == "CLOUD") {
            if (config.apiKey.isBlank()) {
                active.set(false)
                onError("尚未填写免费语音 API Key：点「⚙ 语音」填入免费 Key，或点「⌨ 输入法」用百度语音", true)
                return
            }
            startHoldWavRecording(onAmplitude, onError)
        } else {
            startSystemLoop(context.applicationContext, onPartial, onAmplitude, {}, onCommitText, onError)
        }
    }

    fun stopHold(
        context: Context,
        config: VoiceApiConfig,
        cancel: Boolean,
        onStatus: (String) -> Unit,
        onCommitText: (String) -> Unit,
        onError: (String, Boolean) -> Unit
    ) {
        active.set(false)
        if (config.engine == "CLOUD") {
            runCatching { recordThread?.join(500L) }
            recordThread = null
            val pcmBytes = holdPcmOut?.toByteArray()
            holdPcmOut = null
            if (cancel) return
            val durMs = System.currentTimeMillis() - holdStartMs
            if (pcmBytes == null || pcmBytes.size < 3200 || durMs < 250L) {
                onError("说话时间太短", false)
                return
            }
            onStatus("正在极速识别...")
            submitPcmChunk(context.applicationContext, pcmBytes, config, onCommitText) { err ->
                onError(err, false)
            }
        } else {
            mainHandler.post {
                runCatching {
                    if (cancel) speechRecognizer?.cancel()
                    else speechRecognizer?.stopListening()
                }
            }
        }
    }

    fun release() {
        stopAll(flushCloud = false)
    }

    private fun stopAll(flushCloud: Boolean) {
        active.set(false)
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
        if (!flushCloud) {
            holdPcmOut = null
        }
        runCatching { recordThread?.join(350L) }
        recordThread = null
        mainHandler.post {
            runCatching {
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        }
    }

    private fun startSystemLoop(
        appContext: Context,
        onPartial: (String) -> Unit,
        onAmplitude: (Float) -> Unit,
        onStatus: (String) -> Unit,
        onCommitText: (String) -> Unit,
        onError: (String, Boolean) -> Unit
    ) {
        mainHandler.post {
            if (!active.get()) return@post
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                active.set(false)
                onError("本机未内置系统语音服务！点「⚙ 语音」填免费硅基流动 Key（最准带标点），或点「⌨ 输入法」用百度语音", true)
                return@post
            }
            runCatching {
                speechRecognizer?.destroy()
                val sr = SpeechRecognizer.createSpeechRecognizer(appContext)
                speechRecognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        onStatus("🔴 正在实时听写 · 直接说话即可上屏电脑")
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        onAmplitude(norm)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        if (!active.get()) return
                        val recoverable = (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        if (continuousMode && recoverable) {
                            scheduleSystemRestart(appContext, onPartial, onAmplitude, onStatus, onCommitText, onError)
                            return
                        }
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "未听清，请重试"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "未检测到说话"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "系统语音网络超时，建议切免费云端API"
                            SpeechRecognizer.ERROR_AUDIO -> "麦克风被其他应用占用"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风权限"
                            else -> "本机系统语音不可用(码$error)，点「⚙ 语音」填免费硅基流动Key，或点「⌨ 输入法」"
                        }
                        active.set(false)
                        onError(msg, true)
                    }
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            onCommitText(text)
                        }
                        if (continuousMode && active.get()) {
                            scheduleSystemRestart(appContext, onPartial, onAmplitude, onStatus, onCommitText, onError)
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) onPartial(text)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                sr.startListening(intent)
            }.onFailure {
                active.set(false)
                onError("系统语音启动失败，请切「免费云端语音 API」或点「⌨ 输入法」", true)
            }
        }
    }

    private fun scheduleSystemRestart(
        appContext: Context,
        onPartial: (String) -> Unit,
        onAmplitude: (Float) -> Unit,
        onStatus: (String) -> Unit,
        onCommitText: (String) -> Unit,
        onError: (String, Boolean) -> Unit
    ) {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (active.get() && continuousMode) {
                startSystemLoop(appContext, onPartial, onAmplitude, onStatus, onCommitText, onError)
            }
        }
        restartRunnable = r
        mainHandler.postDelayed(r, 180L)
    }

    private fun startCloudContinuousVad(
        appContext: Context,
        config: VoiceApiConfig,
        onAmplitude: (Float) -> Unit,
        onStatus: (String) -> Unit,
        onCommitText: (String) -> Unit,
        onError: (String, Boolean) -> Unit
    ) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)
        val ar = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (e: Throwable) {
            active.set(false)
            onError("打开麦克风失败：${e.message}", true)
            return
        }
        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { ar.release() }
            active.set(false)
            onError("麦克风初始化失败，请检查录音权限", true)
            return
        }

        mainHandler.post { onStatus("🔴 持续听写中 · 停顿自动断句并直发电脑") }

        recordThread = Thread({
            val buf = ByteArray(minBuf)
            var segBuf = ByteArrayOutputStream(64 * 1024)
            var hasSpeech = false
            var speechStartMs = 0L
            var lastSpeechMs = 0L
            val speechRmsThreshold = 620.0
            val silenceSplitMs = 750L
            val maxSegmentMs = 6500L

            try {
                ar.startRecording()
                while (active.get()) {
                    val n = ar.read(buf, 0, buf.size)
                    if (n <= 0) continue

                    val rms = calcPcm16Rms(buf, n)
                    val level = (rms / 5500.0).toFloat().coerceIn(0f, 1f)
                    mainHandler.post { onAmplitude(level) }

                    val now = System.currentTimeMillis()
                    if (rms >= speechRmsThreshold) {
                        if (!hasSpeech) {
                            hasSpeech = true
                            speechStartMs = now
                        }
                        lastSpeechMs = now
                    }

                    if (hasSpeech) {
                        segBuf.write(buf, 0, n)
                        val speechDur = now - speechStartMs
                        val silenceDur = now - lastSpeechMs
                        val shouldFlush = (silenceDur >= silenceSplitMs && speechDur >= 420L) || (speechDur >= maxSegmentMs)
                        if (shouldFlush) {
                            val pcm = segBuf.toByteArray()
                            segBuf = ByteArrayOutputStream(64 * 1024)
                            hasSpeech = false
                            speechStartMs = 0L
                            lastSpeechMs = 0L
                            if (pcm.size >= 4800) {
                                mainHandler.post { onStatus("⚡ 识别中（麦克风继续收音）...") }
                                submitPcmChunk(appContext, pcm, config, onCommitText) { err ->
                                    onError(err, false)
                                }
                            }
                        }
                    } else {
                        // 静默期间保留极短前导缓冲（约 0.25 秒 = 8000 字节），防止吞掉句首第一个字
                        if (segBuf.size() > 8000) {
                            val raw = segBuf.toByteArray()
                            segBuf = ByteArrayOutputStream(64 * 1024)
                            segBuf.write(raw, raw.size - 8000, 8000)
                        }
                        segBuf.write(buf, 0, n)
                    }
                }
                // 停止时若还有最后一句尾音，自动补发
                if (hasSpeech && segBuf.size() >= 4800) {
                    val tail = segBuf.toByteArray()
                    submitPcmChunk(appContext, tail, config, onCommitText) { err ->
                        onError(err, false)
                    }
                }
            } catch (e: Throwable) {
                if (active.get()) {
                    active.set(false)
                    mainHandler.post { onError("录音异常：${e.message}", true) }
                }
            } finally {
                runCatching { ar.stop() }
                runCatching { ar.release() }
                mainHandler.post { onAmplitude(0f) }
            }
        }, "VoiceAsr-CloudVAD").apply { start() }
    }

    private fun startHoldWavRecording(
        onAmplitude: (Float) -> Unit,
        onError: (String, Boolean) -> Unit
    ) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)
        val ar = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (e: Throwable) {
            active.set(false)
            onError("打开麦克风失败：${e.message}", true)
            return
        }
        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { ar.release() }
            active.set(false)
            onError("麦克风初始化失败", true)
            return
        }
        val out = ByteArrayOutputStream(64 * 1024)
        holdPcmOut = out
        holdStartMs = System.currentTimeMillis()

        recordThread = Thread({
            val buf = ByteArray(minBuf)
            try {
                ar.startRecording()
                while (active.get()) {
                    val n = ar.read(buf, 0, buf.size)
                    if (n > 0) {
                        out.write(buf, 0, n)
                        val rms = calcPcm16Rms(buf, n)
                        val level = (rms / 5500.0).toFloat().coerceIn(0f, 1f)
                        mainHandler.post { onAmplitude(level) }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { ar.stop() }
                runCatching { ar.release() }
                mainHandler.post { onAmplitude(0f) }
            }
        }, "VoiceAsr-HoldRec").apply { start() }
    }

    private fun submitPcmChunk(
        appContext: Context,
        pcmBytes: ByteArray,
        config: VoiceApiConfig,
        onCommitText: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val seq = chunkCounter.incrementAndGet()
        uploadExecutor.execute {
            val wavFile = File(appContext.cacheDir, "voice_asr_$seq.wav")
            runCatching {
                writeWavFile(wavFile, pcmBytes, 16000, 1, 16)
                val text = uploadToOpenAiCompatibleAsr(wavFile, config)
                if (text.isNotBlank()) {
                    mainHandler.post { onCommitText(text.trim()) }
                }
            }.onFailure { e ->
                mainHandler.post { onError("云端识别失败：${e.message ?: "请检查网络或Key"}") }
            }
            runCatching { wavFile.delete() }
        }
    }

    private fun calcPcm16Rms(buf: ByteArray, len: Int): Double {
        var sumSq = 0.0
        var samples = 0
        var idx = 0
        while (idx + 1 < len) {
            val s = ((buf[idx + 1].toInt() shl 8) or (buf[idx].toInt() and 0xFF)).toShort().toDouble()
            sumSq += s * s
            samples++
            idx += 2
        }
        return if (samples > 0) sqrt(sumSq / samples) else 0.0
    }

    private fun writeWavFile(file: File, pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val totalDataLen = pcm.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()
        FileOutputStream(file).use { fos ->
            fos.write(header)
            fos.write(pcm)
        }
    }

    private fun uploadToOpenAiCompatibleAsr(wavFile: File, config: VoiceApiConfig): String {
        val boundary = "----PocketHubAsr${System.currentTimeMillis()}"
        val conn = (URL(config.apiUrl.trim()).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            connectTimeout = 8000
            readTimeout = 20000
            setRequestProperty("Authorization", "Bearer ${config.apiKey.trim()}")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("User-Agent", "RemoteControl-ASR/1.5")
        }
        DataOutputStream(conn.outputStream).use { dos ->
            fun writeField(name: String, value: String) {
                dos.writeBytes("--$boundary\r\n")
                dos.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                dos.write(value.toByteArray(Charsets.UTF_8))
                dos.writeBytes("\r\n")
            }
            val mdl = config.model.trim()
            writeField("model", mdl)
            if (mdl.contains("whisper", ignoreCase = true)) {
                writeField("language", "zh")
                writeField("prompt", "以下是普通话与中文方言口语转写，请使用简体中文，并准确加上逗号、句号、问号等中文标点符号。")
            }

            dos.writeBytes("--$boundary\r\n")
            dos.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\n")
            dos.writeBytes("Content-Type: audio/wav\r\n\r\n")
            FileInputStream(wavFile).use { fis ->
                val buf = ByteArray(8192)
                while (true) {
                    val r = fis.read(buf)
                    if (r <= 0) break
                    dos.write(buf, 0, r)
                }
            }
            dos.writeBytes("\r\n--$boundary--\r\n")
            dos.flush()
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) {
            throw RuntimeException("HTTP $code: ${body.take(120)}")
        }
        val obj = JSONObject(body)
        val raw = obj.optString("text", "")
        // 清理 SenseVoice 自带的 <|zh|><|NEUTRAL|> 等标签，只保留纯净带标点中文
        return raw.replace(Regex("<\\|[^|]+\\|>"), "").trim()
    }
}

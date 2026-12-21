package com.pockethub.aichat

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
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager
import kotlin.math.sqrt

internal val VOICE_ENGINE_OPTIONS: List<Pair<String, String>> = listOf(
    "SILICON_SENSEVOICE" to "硅基 SenseVoice(免梯免费)",
    "GROQ_TURBO" to "Groq Whisper-Turbo(极速)",
    "GROQ_V3" to "Groq Whisper-V3(最准)",
    "SYSTEM" to "系统自带语音(免Key)"
)

/**
 * 高精度云端语音转文字引擎：
 * - 整句 16kHz 单声道无损 WAV 录音，不因语速慢/停顿提前截断，也不因语速快丢字
 * - 支持硅基流动 SenseVoiceSmall（国内直连免费、自动标点）、Groq Whisper Large V3 / Turbo（temperature=0 + 简体提示词）
 * - 自动兼容老安卓 TLS 证书，并保留系统语音兜底
 */
internal class AiVoiceHelper(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val uploadExecutor = Executors.newSingleThreadExecutor()

    private val recording = AtomicBoolean(false)
    private var recordThread: Thread? = null
    private var pcmOut: ByteArrayOutputStream? = null

    private var sysRecognizer: SpeechRecognizer? = null
    private var sysActive = false
    private var sysCommitted = StringBuilder()
    private var sysPartial = ""
    private var activeEngine = "SILICON_SENSEVOICE"

    private val compatSsl: SSLSocketFactory? = runCatching {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(tm), SecureRandom())
        }.socketFactory
    }.getOrNull()

    fun start(
        engine: String,
        apiKey: String,
        initialText: String,
        onPartialText: (String) -> Unit,
        onRms: (Float) -> Unit,
        onError: (String) -> Unit
    ) {
        cancel()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            onError("请先授予麦克风录音权限")
            return
        }
        activeEngine = engine
        if (engine == "SYSTEM") {
            startSystemSpeech(initialText, onPartialText, onRms, onError)
            return
        }
        if (apiKey.isBlank()) {
            val siteHint = if (engine == "SILICON_SENSEVOICE") "硅基流动 (cloud.siliconflow.cn)" else "Groq (console.groq.com)"
            onError("请先点右上角「···」填入免费的 $siteHint 语音 Key")
            return
        }
        startCloudRecording(onRms, onError)
    }

    fun stopAndTranscribe(
        engine: String,
        apiKey: String,
        onResult: (Result<String>) -> Unit
    ) {
        if (activeEngine == "SYSTEM" || engine == "SYSTEM") {
            val txt = buildSysText()
            stopSystemInternal()
            mainHandler.post { onResult(Result.success(txt)) }
            return
        }

        recording.set(false)
        val t = recordThread
        recordThread = null
        val capturedOut = pcmOut
        pcmOut = null

        uploadExecutor.execute {
            runCatching { t?.join(800L) }
            val pcmBytes = capturedOut?.toByteArray() ?: ByteArray(0)
            if (pcmBytes.size < 3200) {
                mainHandler.post { onResult(Result.failure(IllegalStateException("录音太短，请按住说完再点停止/发送"))) }
                return@execute
            }
            val wavBytes = pcmToWav(pcmBytes, 16000)
            val res = uploadToCloudAsr(engine, apiKey.trim(), wavBytes)
            mainHandler.post { onResult(res) }
        }
    }

    fun cancel() {
        recording.set(false)
        recordThread = null
        pcmOut = null
        stopSystemInternal()
    }

    private fun startCloudRecording(
        onRms: (Float) -> Unit,
        onError: (String) -> Unit
    ) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val audioRecord = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull() ?: runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()

        if (audioRecord == null) {
            onError("无法初始化手机麦克风，请检查是否被其他软件占用")
            return
        }

        val out = ByteArrayOutputStream(64 * 1024)
        pcmOut = out
        recording.set(true)

        val thread = Thread({
            val buf = ByteArray(minBuf)
            val maxBytes = 16000 * 2 * 120 // 最长 120 秒
            var lastRmsPost = 0L
            try {
                audioRecord.startRecording()
                while (recording.get() && out.size() < maxBytes) {
                    val read = audioRecord.read(buf, 0, buf.size)
                    if (read > 0) {
                        out.write(buf, 0, read)
                        val now = System.currentTimeMillis()
                        if (now - lastRmsPost >= 55L) {
                            lastRmsPost = now
                            var sumSq = 0.0
                            var i = 0
                            while (i + 1 < read) {
                                val lo = buf[i].toInt() and 0xFF
                                val hi = buf[i + 1].toInt()
                                val sample = ((hi shl 8) or lo).toShort().toDouble()
                                sumSq += sample * sample
                                i += 2
                            }
                            val count = (read / 2).coerceAtLeast(1)
                            val rms = sqrt(sumSq / count)
                            val norm = (rms / 4500.0).toFloat().coerceIn(0.08f, 1.0f)
                            mainHandler.post { onRms(norm) }
                        }
                    }
                }
            } catch (e: Throwable) {
                recording.set(false)
                mainHandler.post { onError("录音中断：${e.message}") }
            } finally {
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
            }
        }, "AiVoice-Rec")
        recordThread = thread
        thread.start()
    }

    private fun uploadToCloudAsr(engine: String, apiKey: String, wavBytes: ByteArray): Result<String> {
        return runCatching {
            val (endpoint, modelId, isGroq) = when (engine) {
                "GROQ_TURBO" -> Triple("https://api.groq.com/openai/v1/audio/transcriptions", "whisper-large-v3-turbo", true)
                "GROQ_V3" -> Triple("https://api.groq.com/openai/v1/audio/transcriptions", "whisper-large-v3", true)
                else -> Triple("https://api.siliconflow.cn/v1/audio/transcriptions", "FunAudioLLM/SenseVoiceSmall", false)
            }

            val boundary = "----WebKitFormBoundary${System.currentTimeMillis()}"

            fun doPost(useCompatSsl: Boolean): Pair<Int, String> {
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    if (useCompatSsl && this is HttpsURLConnection && compatSsl != null) {
                        sslSocketFactory = compatSsl
                    }
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $apiKey")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                    )
                }

                DataOutputStream(conn.outputStream).use { dos ->
                    fun writeField(name: String, value: String) {
                        dos.writeBytes("--$boundary\r\n")
                        dos.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                        dos.write(value.toByteArray(Charsets.UTF_8))
                        dos.writeBytes("\r\n")
                    }

                    writeField("model", modelId)
                    if (isGroq) {
                        writeField("language", "zh")
                        writeField("temperature", "0")
                        writeField("response_format", "json")
                        writeField("prompt", "以下是清晰的普通话简体中文语音，请准确输出带标点符号的简体中文，保留中英文专有名词。")
                    }

                    dos.writeBytes("--$boundary\r\n")
                    dos.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\n")
                    dos.writeBytes("Content-Type: audio/wav\r\n\r\n")
                    dos.write(wavBytes)
                    dos.writeBytes("\r\n--$boundary--\r\n")
                    dos.flush()
                }

                val c = conn.responseCode
                val st = if (c in 200..299) conn.inputStream else conn.errorStream
                val b = st?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                return c to b
            }

            val (code, body) = try {
                doPost(useCompatSsl = false)
            } catch (_: javax.net.ssl.SSLException) {
                doPost(useCompatSsl = true)
            }

            if (code !in 200..299) {
                val msg = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                        ?: JSONObject(body).optString("message")
                }.getOrNull().orEmpty().ifBlank { body.take(120) }
                error("语音识别失败 (HTTP $code)：$msg")
            }

            val rawText = runCatching { JSONObject(body).optString("text", "") }.getOrDefault(body).trim()
            // 清理 SenseVoice 可能携带的情感/语种标签 <|zh|><|NEUTRAL|> 等
            val clean = rawText.replace(Regex("<\\|[^|]+\\|>"), "").trim()
            if (clean.isBlank()) error("未识别到有效语音，请靠近麦克风重试")
            clean
        }
    }

    private fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // BlockAlign
            putShort(16) // BitsPerSample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()
        val out = ByteArray(44 + pcm.size)
        System.arraycopy(header, 0, out, 0, 44)
        System.arraycopy(pcm, 0, out, 44, pcm.size)
        return out
    }

    // ---- 系统语音识别兜底 ----
    private fun buildSysText(): String {
        val base = sysCommitted.toString().trim()
        val part = sysPartial.trim()
        return when {
            base.isEmpty() -> part
            part.isEmpty() -> base
            else -> "$base $part"
        }
    }

    private fun startSystemSpeech(
        initialText: String,
        onPartialText: (String) -> Unit,
        onRms: (Float) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("手机未开启系统语音服务，建议在右上角「···」切到硅基流动或 Groq 云端语音大模型")
            return
        }
        sysActive = true
        sysCommitted.clear()
        if (initialText.isNotBlank()) sysCommitted.append(initialText.trim())
        sysPartial = ""
        mainHandler.post { launchSysRound(onPartialText, onRms, onError) }
    }

    private fun launchSysRound(
        onPartialText: (String) -> Unit,
        onRms: (Float) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!sysActive) return
        runCatching {
            sysRecognizer?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            sysRecognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    if (sysActive) onRms(((rmsdB + 2f) / 12f).coerceIn(0.08f, 1f))
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { onRms(0.12f) }
                override fun onError(error: Int) {
                    if (!sysActive) return
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        mainHandler.postDelayed({ launchSysRound(onPartialText, onRms, onError) }, 220L)
                    } else {
                        stopSystemInternal()
                        onError("系统语音报错($error)，建议切到云端语音模型")
                    }
                }
                override fun onResults(results: Bundle?) {
                    if (!sysActive) return
                    val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (best.isNotEmpty()) {
                        if (sysCommitted.isNotEmpty()) sysCommitted.append(" ")
                        sysCommitted.append(best)
                    }
                    sysPartial = ""
                    onPartialText(buildSysText())
                    mainHandler.postDelayed({ launchSysRound(onPartialText, onRms, onError) }, 180L)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (!sysActive) return
                    val part = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (part.isNotEmpty()) {
                        sysPartial = part
                        onPartialText(buildSysText())
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.CHINA.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
            sr.startListening(intent)
        }.onFailure { err ->
            stopSystemInternal()
            onError("系统语音启动失败：${err.message}")
        }
    }

    private fun stopSystemInternal() {
        sysActive = false
        sysPartial = ""
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            runCatching {
                sysRecognizer?.stopListening()
                sysRecognizer?.destroy()
            }
            sysRecognizer = null
        }
    }
}

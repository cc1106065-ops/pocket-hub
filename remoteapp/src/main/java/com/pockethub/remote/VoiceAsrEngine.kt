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
import java.util.concurrent.atomic.AtomicBoolean

internal data class VoiceApiConfig(
    val engine: String = "SYSTEM", // "SYSTEM" (系统免Key) or "CLOUD" (免费云端 Whisper/SenseVoice)
    val apiUrl: String = "https://api.siliconflow.cn/v1/audio/transcriptions",
    val apiKey: String = "",
    val model: String = "FunAudioLLM/SenseVoiceSmall"
)

internal object VoiceAsrEngine {
    private val mainHandler = Handler(Looper.getMainLooper())

    // 系统语音识别状态
    private var speechRecognizer: SpeechRecognizer? = null

    // 云端免费 API 录音状态（纯原生 AudioRecord 16kHz 单声道 WAV，零外部依赖）
    private val recording = AtomicBoolean(false)
    private var recordThread: Thread? = null
    private var pcmOut: ByteArrayOutputStream? = null
    private var recordStartMs: Long = 0L

    fun hasAudioPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    fun startListening(
        context: Context,
        config: VoiceApiConfig,
        onPartial: (String) -> Unit,
        onAmplitude: (Float) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!hasAudioPermission(context)) {
            onError("请先允许麦克风权限")
            return
        }
        if (config.engine == "CLOUD") {
            if (config.apiKey.isBlank()) {
                onError("请先在语音设置中填入免费 API Key，或切回「系统免Key语音」")
                return
            }
            startWavRecording(onAmplitude, onError)
        } else {
            startSystemSpeech(context, onPartial, onAmplitude, onResult, onError)
        }
    }

    fun stopAndTranscribe(
        context: Context,
        config: VoiceApiConfig,
        cancel: Boolean,
        onStatus: (String) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (config.engine == "CLOUD") {
            val pcmBytes = stopWavRecording()
            if (cancel) return
            val durMs = System.currentTimeMillis() - recordStartMs
            if (pcmBytes == null || pcmBytes.size < 3200 || durMs < 250L) {
                onError("说话时间太短")
                return
            }
            onStatus("正在极速识别...")
            Thread({
                runCatching {
                    val wavFile = File(context.cacheDir, "voice_asr_tmp.wav")
                    writeWavFile(wavFile, pcmBytes, 16000, 1, 16)
                    val text = uploadToOpenAiCompatibleAsr(wavFile, config)
                    runCatching { wavFile.delete() }
                    mainHandler.post {
                        if (text.isNotBlank()) onResult(text.trim())
                        else onError("未识别到有效语音")
                    }
                }.onFailure { e ->
                    mainHandler.post { onError("识别失败：${e.message ?: "网络异常"}") }
                }
            }, "VoiceAsr-Upload").start()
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
        recording.set(false)
        mainHandler.post {
            runCatching {
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        }
    }

    private fun startSystemSpeech(
        context: Context,
        onPartial: (String) -> Unit,
        onAmplitude: (Float) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("当前手机未内置系统语音服务，点右上角⚙可切「免费云端语音 API」")
                return@post
            }
            runCatching {
                speechRecognizer?.destroy()
                val sr = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                speechRecognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        onAmplitude(norm)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "未听清，请重试"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "未检测到说话"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "网络超时"
                            SpeechRecognizer.ERROR_AUDIO -> "麦克风被占用"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风权限"
                            else -> "系统语音暂不可用(码$error)，可切免费云端API"
                        }
                        onError(msg)
                    }
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) onResult(text) else onError("未识别到内容")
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
                onError("启动系统语音失败：${it.message ?: "请切免费云端API"}")
            }
        }
    }

    private fun startWavRecording(
        onAmplitude: (Float) -> Unit,
        onError: (String) -> Unit
    ) {
        if (recording.get()) return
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
            onError("打开麦克风失败：${e.message}")
            return
        }
        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { ar.release() }
            onError("麦克风初始化失败")
            return
        }
        val out = ByteArrayOutputStream(64 * 1024)
        pcmOut = out
        recordStartMs = System.currentTimeMillis()
        recording.set(true)

        recordThread = Thread({
            val buf = ByteArray(minBuf)
            try {
                ar.startRecording()
                while (recording.get()) {
                    val n = ar.read(buf, 0, buf.size)
                    if (n > 0) {
                        out.write(buf, 0, n)
                        // 计算实时音量用于大圆圈声波动画
                        var sumSq = 0.0
                        var samples = 0
                        var idx = 0
                        while (idx + 1 < n) {
                            val s = ((buf[idx + 1].toInt() shl 8) or (buf[idx].toInt() and 0xFF)).toShort().toDouble()
                            sumSq += s * s
                            samples++
                            idx += 2
                        }
                        if (samples > 0) {
                            val rms = kotlin.math.sqrt(sumSq / samples)
                            val level = (rms / 6000.0).toFloat().coerceIn(0f, 1f)
                            mainHandler.post { onAmplitude(level) }
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { ar.stop() }
                runCatching { ar.release() }
            }
        }, "VoiceAsr-Rec").apply { start() }
    }

    private fun stopWavRecording(): ByteArray? {
        recording.set(false)
        runCatching { recordThread?.join(500L) }
        recordThread = null
        val data = pcmOut?.toByteArray()
        pcmOut = null
        return data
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
            setRequestProperty("User-Agent", "RemoteControl-ASR/1.4")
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
        // 清理 SenseVoice 可能自带的 <|zh|><|NEUTRAL|> 等情感/语种标签，只留纯净带标点中文
        return raw.replace(Regex("<\\|[^|]+\\|>"), "").trim()
    }
}

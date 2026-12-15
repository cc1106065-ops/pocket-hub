package com.pockethub.cam

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class CamResolution(val label: String, val targetW: Int, val targetH: Int, val base30FpsBitrateBps: Int) {
    P360("360P", 480, 360, 260_000),
    P480("480P", 640, 480, 500_000),
    P720("720P", 960, 720, 1_100_000),
    P1080("1080P", 1440, 1080, 2_000_000);

    fun bitrateForFps(fps: Int): Int {
        val mult = when (fps) {
            15 -> 0.58
            30 -> 1.00
            45 -> 1.35
            60 -> 1.65
            else -> (fps.coerceIn(8, 60) / 30.0)
        }
        return (base30FpsBitrateBps * mult).toInt().coerceAtLeast(140_000)
    }

    fun estimatedMbPerHour(fps: Int, withAudio: Boolean): Int {
        val totalBps = bitrateForFps(fps) + if (withAudio) 32_000 else 0
        return ((totalBps / 8.0) * 3600.0 / (1024.0 * 1024.0)).toInt().coerceAtLeast(10)
    }
}

data class CamRecordPreset(
    val id: Int,
    val label: String,
    val res: CamResolution,
    val fps: Int
) {
    val bitrateBps: Int get() = res.bitrateForFps(fps)
    val targetFps: Int get() = fps
    val shortDesc: String get() = "${res.label}·${fps}帧 · 约${res.estimatedMbPerHour(fps, true)}MB/时"

    companion object {
        val ALL = listOf(
            CamRecordPreset(0, "超省空间(360P·15帧)", CamResolution.P360, 15),
            CamRecordPreset(1, "省空间(480P·30帧)", CamResolution.P480, 30),
            CamRecordPreset(2, "高清(720P·30帧)", CamResolution.P720, 30)
        )
        fun byId(id: Int): CamRecordPreset = ALL.firstOrNull { it.id == id } ?: ALL[1]
    }
}

data class CamRecordingFile(
    val name: String,
    val label: String,
    val sizeBytes: Long,
    val mtimeMs: Long,
    val locked: Boolean,
    val file: File
)

data class CamAlertItem(
    val name: String,
    val label: String,
    val reason: String,
    val mtimeMs: Long,
    val file: File
)

data class CamRecorderStatus(
    val active: Boolean,
    val modeName: String,
    val currentFileLabel: String,
    val currentLocked: Boolean,
    val audioEnabled: Boolean,
    val elapsedSec: Long,
    val segmentMinutes: Int,
    val retentionDays: Int,
    val presetLabel: String,
    val totalCount: Int,
    val lockedCount: Int,
    val totalBytes: Long,
    val freeBytes: Long,
    val lastError: String
)

class LoopVideoRecorder(private val context: Context) {
    private val videoExecutor = Executors.newSingleThreadExecutor()
    private val audioExecutor = Executors.newSingleThreadExecutor()
    private val active = AtomicBoolean(false)
    private val frameBusy = AtomicBoolean(false)
    private val lastFrameAcceptedMs = AtomicLong(0L)
    private val muxerLock = Object()

    @Volatile private var width = 640
    @Volatile private var height = 480
    @Volatile private var orientationHint = 90
    @Volatile private var segmentMinutes = 60
    @Volatile private var retentionDays = 1
    @Volatile private var preset = CamRecordPreset.ALL[1]
    @Volatile private var customBitrateBps = 500_000
    @Volatile private var customTargetFps = 30
    @Volatile private var customQualityLabel = "480P · 30帧"
    @Volatile private var recordAudio = false
    @Volatile private var dashcamMode = false
    @Volatile private var currentSegmentLocked = false
    @Volatile private var lastError = ""
    @Volatile private var segmentStartMs = 0L
    @Volatile private var currentTempFile: File? = null

    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private var actualAudioActive = false
    private var colorFormat = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
    private var usePlanarI420 = false
    private var lastCleanupMs = 0L
    private var yuvScratch: ByteArray? = null
    private var audioStartPtsUs = 0L
    private var totalAudioSamples = 0L

    fun getRecordDir(): File {
        val dir = File(CamUtils.getBaseDir(context), "cam_records")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getAlertDir(): File {
        val dir = File(CamUtils.getBaseDir(context), "cam_alerts")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun isActive(): Boolean = active.get()

    fun isCurrentLocked(): Boolean = currentSegmentLocked

    fun lockCurrentSegment() {
        if (active.get()) {
            currentSegmentLocked = true
        }
    }

    fun updateConfig(segmentMin: Int, retainDays: Int, res: CamResolution, fps: Int) {
        segmentMinutes = segmentMin.coerceIn(1, 180)
        retentionDays = retainDays.coerceIn(1, 30)
        customTargetFps = fps.coerceIn(8, 60)
        customBitrateBps = res.bitrateForFps(customTargetFps)
        customQualityLabel = "${res.label} · ${customTargetFps}帧"
    }

    fun start(
        frameWidth: Int,
        frameHeight: Int,
        orientationDeg: Int,
        segmentMin: Int,
        retainDays: Int,
        res: CamResolution,
        fps: Int,
        withAudio: Boolean,
        isDashcam: Boolean
    ) {
        updateConfig(segmentMin, retainDays, res, fps)
        width = frameWidth
        height = frameHeight
        orientationHint = orientationDeg
        recordAudio = withAudio
        dashcamMode = isDashcam
        currentSegmentLocked = false
        lastError = ""
        if (active.getAndSet(true)) {
            videoExecutor.execute {
                closeSegmentLocked(renameFinal = true)
                openSegmentLocked()
            }
            return
        }
        videoExecutor.execute {
            cleanupOldRecordings()
            openSegmentLocked()
        }
    }

    fun stop() {
        if (!active.getAndSet(false)) return
        videoExecutor.execute {
            closeSegmentLocked(renameFinal = true)
            cleanupOldRecordings()
        }
    }

    fun shutdown() {
        active.set(false)
        videoExecutor.execute {
            closeSegmentLocked(renameFinal = true)
        }
        videoExecutor.shutdown()
        audioExecutor.shutdown()
    }

    fun feedNv21(nv21: ByteArray, nowMs: Long) {
        if (!active.get()) return
        val minIntervalMs = (1000L / customTargetFps.coerceAtLeast(1)).coerceAtLeast(33L)
        val prev = lastFrameAcceptedMs.get()
        if (nowMs - prev < minIntervalMs) return
        if (!frameBusy.compareAndSet(false, true)) return
        lastFrameAcceptedMs.set(nowMs)
        val copy = nv21.copyOf()
        videoExecutor.execute {
            try {
                if (!active.get()) return@execute
                val segDurationMs = segmentMinutes * 60_000L
                if (videoCodec == null || (segmentStartMs > 0L && nowMs - segmentStartMs >= segDurationMs)) {
                    closeSegmentLocked(renameFinal = true)
                    cleanupOldRecordings()
                    openSegmentLocked()
                }
                if (nowMs - lastCleanupMs >= 5 * 60_000L) {
                    cleanupOldRecordings()
                }
                encodeVideoFrameLocked(copy, nowMs)
            } catch (e: Exception) {
                lastError = "视频编码异常: ${e.message}"
                closeSegmentLocked(renameFinal = false)
            } finally {
                frameBusy.set(false)
            }
        }
    }

    fun feedPcm16kMono(pcmBytes: ByteArray, length: Int) {
        if (!active.get() || !actualAudioActive || length <= 0) return
        val copy = pcmBytes.copyOf(length)
        audioExecutor.execute {
            if (!active.get() || !actualAudioActive) return@execute
            synchronized(muxerLock) {
                val enc = audioCodec ?: return@synchronized
                try {
                    var offset = 0
                    while (offset < copy.size) {
                        val inIdx = enc.dequeueInputBuffer(5_000L)
                        if (inIdx < 0) break
                        val inBuf = enc.getInputBuffer(inIdx) ?: break
                        inBuf.clear()
                        val chunk = minOf(inBuf.remaining(), copy.size - offset)
                        inBuf.put(copy, offset, chunk)
                        val ptsUs = audioStartPtsUs + (totalAudioSamples * 1_000_000L / AUDIO_SAMPLE_RATE)
                        totalAudioSamples += (chunk / 2)
                        enc.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                        offset += chunk
                    }
                    drainAudioLocked(enc, endOfStream = false)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun saveAlertPhoto(jpegBytes: ByteArray, reasonTag: String): CamAlertItem? {
        return runCatching {
            val dir = getAlertDir()
            val now = System.currentTimeMillis()
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
            val safeTag = if (reasonTag.contains("声") || reasonTag.contains("音")) "sound" else "motion"
            val outFile = File(dir, "alert_${ts}_${safeTag}.jpg")
            FileOutputStream(outFile).use { it.write(jpegBytes) }
            // Keep latest 100 alert photos
            val all = (dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") } ?: emptyArray())
                .sortedByDescending { it.lastModified() }
            if (all.size > 100) {
                all.drop(100).forEach { runCatching { it.delete() } }
            }
            CamAlertItem(
                name = outFile.name,
                label = formatAlertLabel(outFile.name, now),
                reason = if (safeTag == "sound") "异响报警" else "移动侦测",
                mtimeMs = now,
                file = outFile
            )
        }.getOrNull()
    }

    fun listAlerts(): List<CamAlertItem> {
        val dir = getAlertDir()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.map { f ->
            val reason = if (f.name.contains("_sound")) "异响报警" else "移动侦测"
            CamAlertItem(
                name = f.name,
                label = formatAlertLabel(f.name, f.lastModified()),
                reason = reason,
                mtimeMs = f.lastModified(),
                file = f
            )
        }
    }

    fun clearAllAlerts(): Int {
        var c = 0
        listAlerts().forEach { if (it.file.delete()) c++ }
        return c
    }

    fun listRecordings(): List<CamRecordingFile> {
        val dir = getRecordDir()
        val files = dir.listFiles { f ->
            f.isFile && f.name.endsWith(".mp4") && !f.name.endsWith(".tmp") && f.length() > 1024L
        } ?: return emptyList()
        return files.sortedWith(
            compareByDescending<File> { it.name.startsWith("LOCKED_") }
                .thenByDescending { it.lastModified() }
        ).map { f ->
            val locked = f.name.startsWith("LOCKED_")
            CamRecordingFile(
                name = f.name,
                label = formatRecordingLabel(f.name, f.lastModified()),
                sizeBytes = f.length(),
                mtimeMs = f.lastModified(),
                locked = locked,
                file = f
            )
        }
    }

    fun deleteRecording(name: String): Boolean {
        if (name.contains("/") || name.contains("\\") || name.contains("..") || !name.endsWith(".mp4")) {
            return false
        }
        val f = File(getRecordDir(), name)
        return f.exists() && f.delete()
    }

    fun clearAllRecordings(includeLocked: Boolean = false): Int {
        var count = 0
        listRecordings().forEach {
            if ((includeLocked || !it.locked) && it.file.delete()) count++
        }
        return count
    }

    fun getStatus(): CamRecorderStatus {
        val dir = getRecordDir()
        val recs = listRecordings()
        val totalBytes = recs.sumOf { it.sizeBytes }
        val lockedCount = recs.count { it.locked }
        val freeBytes = runCatching { dir.usableSpace }.getOrDefault(0L)
        val isRec = active.get() && videoCodec != null
        val elapsed = if (isRec && segmentStartMs > 0L) {
            ((System.currentTimeMillis() - segmentStartMs) / 1000L).coerceAtLeast(0L)
        } else 0L
        val curLabel = if (isRec && segmentStartMs > 0L) {
            val fmt = SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA)
            "${fmt.format(Date(segmentStartMs))} 起录制中"
        } else {
            "未录制"
        }
        return CamRecorderStatus(
            active = isRec,
            modeName = if (dashcamMode) "行车记录仪" else "家庭监控",
            currentFileLabel = curLabel,
            currentLocked = currentSegmentLocked,
            audioEnabled = actualAudioActive,
            elapsedSec = elapsed,
            segmentMinutes = segmentMinutes,
            retentionDays = retentionDays,
            presetLabel = customQualityLabel,
            totalCount = recs.size,
            lockedCount = lockedCount,
            totalBytes = totalBytes,
            freeBytes = freeBytes,
            lastError = lastError
        )
    }

    fun cleanupOldRecordings() {
        lastCleanupMs = System.currentTimeMillis()
        val dir = getRecordDir()
        dir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { tmp ->
            if (tmp != currentTempFile && System.currentTimeMillis() - tmp.lastModified() > 3 * 3600_000L) {
                runCatching { tmp.delete() }
            }
        }
        val maxAgeMs = retentionDays * 24L * 3600_000L
        val now = System.currentTimeMillis()
        // Never auto-delete LOCKED_ emergency recordings!
        val unlocked = (dir.listFiles { f ->
            f.isFile && f.name.endsWith(".mp4") && !f.name.endsWith(".tmp") && !f.name.startsWith("LOCKED_")
        } ?: emptyArray()).sortedBy { it.lastModified() }.toMutableList()

        val iter = unlocked.iterator()
        while (iter.hasNext()) {
            val f = iter.next()
            if (now - f.lastModified() > maxAgeMs) {
                runCatching { f.delete() }
                iter.remove()
            }
        }

        // Keep at least 1.5 GB free storage
        val minFreeBytes = 1536L * 1024L * 1024L
        while (unlocked.isNotEmpty() && runCatching { dir.usableSpace }.getOrDefault(Long.MAX_VALUE) < minFreeBytes) {
            val oldest = unlocked.removeAt(0)
            runCatching { oldest.delete() }
        }
    }

    private fun openSegmentLocked() {
        synchronized(muxerLock) {
            try {
                val (codecName, pickedColor, isPlanar) = selectAvcEncoder()
                colorFormat = pickedColor
                usePlanarI420 = isPlanar

                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
                fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
                fmt.setInteger(MediaFormat.KEY_BIT_RATE, customBitrateBps)
                fmt.setInteger(MediaFormat.KEY_FRAME_RATE, customTargetFps)
                fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)

                val vEnc = if (codecName != null) {
                    MediaCodec.createByCodecName(codecName)
                } else {
                    MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                }
                vEnc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                vEnc.start()

                // Try optional AAC audio encoder
                var aEnc: MediaCodec? = null
                if (recordAudio) {
                    runCatching {
                        val aFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AUDIO_SAMPLE_RATE, 1)
                        aFmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                        aFmt.setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
                        aFmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                        enc.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        enc.start()
                        aEnc = enc
                    }
                }

                val now = System.currentTimeMillis()
                val startTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(now))
                val prefix = if (dashcamMode) "dash" else "cam"
                val tmpFile = File(getRecordDir(), "${prefix}_${startTag}_recording.mp4.tmp")
                val m = MediaMuxer(tmpFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                m.setOrientationHint(orientationHint)

                videoCodec = vEnc
                audioCodec = aEnc
                actualAudioActive = (aEnc != null)
                muxer = m
                videoTrackIndex = -1
                audioTrackIndex = -1
                muxerStarted = false
                segmentStartMs = now
                currentSegmentLocked = false
                currentTempFile = tmpFile
                audioStartPtsUs = 0L
                totalAudioSamples = 0L
                lastError = ""
            } catch (e: Exception) {
                lastError = "录像初始化失败: ${e.message}"
                closeSegmentLocked(renameFinal = false)
            }
        }
    }

    private fun tryStartMuxerLocked() {
        if (muxerStarted) return
        val m = muxer ?: return
        val videoReady = videoTrackIndex >= 0
        val audioReady = !actualAudioActive || audioTrackIndex >= 0
        if (videoReady && audioReady) {
            m.start()
            muxerStarted = true
        }
    }

    private fun encodeVideoFrameLocked(nv21: ByteArray, nowMs: Long) {
        synchronized(muxerLock) {
            val enc = videoCodec ?: return
            val expectedSize = width * height * 3 / 2
            if (nv21.size < expectedSize) return

            var scratch = yuvScratch
            if (scratch == null || scratch.size != expectedSize) {
                scratch = ByteArray(expectedSize)
                yuvScratch = scratch
            }
            if (usePlanarI420) {
                nv21ToI420(nv21, scratch, width, height)
            } else {
                nv21ToNv12(nv21, scratch, width, height)
            }

            val inIdx = enc.dequeueInputBuffer(10_000L)
            if (inIdx >= 0) {
                val inBuf = enc.getInputBuffer(inIdx)
                if (inBuf != null) {
                    inBuf.clear()
                    val toPut = minOf(inBuf.remaining(), scratch.size)
                    inBuf.put(scratch, 0, toPut)
                    val ptsUs = ((nowMs - segmentStartMs).coerceAtLeast(0L)) * 1000L
                    enc.queueInputBuffer(inIdx, 0, toPut, ptsUs, 0)
                }
            }
            drainVideoLocked(enc, endOfStream = false)
        }
    }

    private fun drainVideoLocked(enc: MediaCodec, endOfStream: Boolean) {
        val info = MediaCodec.BufferInfo()
        val m = muxer ?: return
        var loops = 0
        while (loops < 32) {
            loops++
            val outIdx = enc.dequeueOutputBuffer(info, if (endOfStream) 20_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (videoTrackIndex < 0) {
                        videoTrackIndex = m.addTrack(enc.outputFormat)
                        tryStartMuxerLocked()
                    }
                }
                outIdx >= 0 -> {
                    val outBuf = enc.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (muxerStarted && videoTrackIndex >= 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            m.writeSampleData(videoTrackIndex, outBuf, info)
                        }
                    }
                    enc.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun drainAudioLocked(enc: MediaCodec, endOfStream: Boolean) {
        val info = MediaCodec.BufferInfo()
        val m = muxer ?: return
        var loops = 0
        while (loops < 32) {
            loops++
            val outIdx = enc.dequeueOutputBuffer(info, if (endOfStream) 15_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (audioTrackIndex < 0) {
                        audioTrackIndex = m.addTrack(enc.outputFormat)
                        tryStartMuxerLocked()
                    }
                }
                outIdx >= 0 -> {
                    val outBuf = enc.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (muxerStarted && audioTrackIndex >= 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            m.writeSampleData(audioTrackIndex, outBuf, info)
                        }
                    }
                    enc.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun closeSegmentLocked(renameFinal: Boolean) {
        synchronized(muxerLock) {
            val vEnc = videoCodec
            val aEnc = audioCodec
            val m = muxer
            val tmp = currentTempFile
            val started = muxerStarted
            val startMs = segmentStartMs
            val locked = currentSegmentLocked
            val isDash = dashcamMode

            videoCodec = null
            audioCodec = null
            actualAudioActive = false
            muxer = null
            currentTempFile = null
            muxerStarted = false
            videoTrackIndex = -1
            audioTrackIndex = -1
            segmentStartMs = 0L
            currentSegmentLocked = false

            if (vEnc != null) {
                runCatching {
                    val inIdx = vEnc.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        vEnc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                    drainVideoLocked(vEnc, endOfStream = true)
                }
                runCatching { vEnc.stop() }
                runCatching { vEnc.release() }
            }
            if (aEnc != null) {
                runCatching {
                    val inIdx = aEnc.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        aEnc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                    drainAudioLocked(aEnc, endOfStream = true)
                }
                runCatching { aEnc.stop() }
                runCatching { aEnc.release() }
            }
            if (m != null) {
                if (started) runCatching { m.stop() }
                runCatching { m.release() }
            }

            if (tmp != null && tmp.exists()) {
                if (renameFinal && started && tmp.length() > 4096L) {
                    val endMs = System.currentTimeMillis()
                    val sTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(startMs))
                    val eTag = SimpleDateFormat("HHmm", Locale.US).format(Date(endMs))
                    val lockPre = if (locked) "LOCKED_" else ""
                    val typePre = if (isDash) "dash" else "cam"
                    var finalFile = File(getRecordDir(), "${lockPre}${typePre}_${sTag}_to_${eTag}.mp4")
                    if (finalFile.exists()) {
                        val sec = SimpleDateFormat("ss", Locale.US).format(Date(endMs))
                        finalFile = File(getRecordDir(), "${lockPre}${typePre}_${sTag}_to_${eTag}_${sec}.mp4")
                    }
                    if (!tmp.renameTo(finalFile)) {
                        runCatching { tmp.delete() }
                    }
                } else {
                    runCatching { tmp.delete() }
                }
            }
        }
    }

    private fun selectAvcEncoder(): Triple<String?, Int, Boolean> {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            if (!info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }) continue
            val caps = runCatching { info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrNull() ?: continue
            val fmts = caps.colorFormats
            if (fmts.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)) {
                return Triple(info.name, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar, false)
            }
            if (fmts.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar)) {
                return Triple(info.name, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar, true)
            }
            if (fmts.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)) {
                return Triple(info.name, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible, false)
            }
        }
        return Triple(null, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar, false)
    }

    private fun nv21ToNv12(nv21: ByteArray, out: ByteArray, w: Int, h: Int) {
        val frameSize = w * h
        System.arraycopy(nv21, 0, out, 0, frameSize)
        var i = frameSize
        val end = frameSize + frameSize / 2 - 1
        while (i < end) {
            out[i] = nv21[i + 1]
            out[i + 1] = nv21[i]
            i += 2
        }
    }

    private fun nv21ToI420(nv21: ByteArray, out: ByteArray, w: Int, h: Int) {
        val frameSize = w * h
        val qSize = frameSize / 4
        System.arraycopy(nv21, 0, out, 0, frameSize)
        var uIdx = frameSize
        var vIdx = frameSize + qSize
        var i = frameSize
        val end = frameSize + frameSize / 2 - 1
        while (i < end && uIdx < frameSize + qSize && vIdx < out.size) {
            out[vIdx++] = nv21[i]
            out[uIdx++] = nv21[i + 1]
            i += 2
        }
    }

    companion object {
        const val AUDIO_SAMPLE_RATE = 16000

        fun formatRecordingLabel(fileName: String, fallbackMs: Long): String {
            val locked = fileName.startsWith("LOCKED_")
            val clean = fileName.removePrefix("LOCKED_")
            val isDash = clean.startsWith("dash_")
            val regex = Regex("""(?:cam|dash)_(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})_to_(\d{2})(\d{2}).*\.mp4""")
            val m = regex.matchEntire(clean)
            val prefix = when {
                locked -> "🔒 [紧急锁定] "
                isDash -> "🚗 [行车] "
                else -> ""
            }
            if (m != null) {
                val month = m.groupValues[2].toIntOrNull() ?: 0
                val day = m.groupValues[3].toIntOrNull() ?: 0
                val sh = m.groupValues[4]
                val sm = m.groupValues[5]
                val eh = m.groupValues[6]
                val em = m.groupValues[7]
                return "${prefix}${month}月${day}日 ${sh}:${sm} ~ ${eh}:${em}"
            }
            return prefix + SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(Date(fallbackMs))
        }

        fun formatAlertLabel(fileName: String, fallbackMs: Long): String {
            val regex = Regex("""alert_(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})(\d{2})_.*\.jpg""")
            val m = regex.matchEntire(fileName)
            if (m != null) {
                val month = m.groupValues[2].toIntOrNull() ?: 0
                val day = m.groupValues[3].toIntOrNull() ?: 0
                return "${month}月${day}日 ${m.groupValues[4]}:${m.groupValues[5]}:${m.groupValues[6]}"
            }
            return SimpleDateFormat("MM月dd日 HH:mm:ss", Locale.CHINA).format(Date(fallbackMs))
        }
    }
}

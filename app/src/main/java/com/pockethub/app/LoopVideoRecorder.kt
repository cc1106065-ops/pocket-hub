package com.pockethub.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class CamRecordPreset(
    val id: Int,
    val label: String,
    val shortDesc: String,
    val bitrateBps: Int,
    val targetFps: Int
) {
    companion object {
        val ALL = listOf(
            CamRecordPreset(0, "超省空间(一周)", "约75MB/时 · 7天约12GB", 160_000, 8),
            CamRecordPreset(1, "省空间(默认)", "约150MB/时 · 1天约3.6GB", 350_000, 12),
            CamRecordPreset(2, "高清录像", "约350MB/时 · 1天约8.4GB", 800_000, 15)
        )
        fun byId(id: Int): CamRecordPreset = ALL.firstOrNull { it.id == id } ?: ALL[1]
    }
}

data class CamRecordingFile(
    val name: String,
    val label: String,
    val sizeBytes: Long,
    val mtimeMs: Long,
    val file: File
)

data class CamRecorderStatus(
    val active: Boolean,
    val currentFileLabel: String,
    val elapsedSec: Long,
    val segmentMinutes: Int,
    val retentionDays: Int,
    val presetLabel: String,
    val totalCount: Int,
    val totalBytes: Long,
    val freeBytes: Long,
    val lastError: String
)

class LoopVideoRecorder(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    private val active = AtomicBoolean(false)
    private val frameBusy = AtomicBoolean(false)
    private val lastFrameAcceptedMs = AtomicLong(0L)

    @Volatile private var width = 640
    @Volatile private var height = 480
    @Volatile private var orientationHint = 90
    @Volatile private var segmentMinutes = 60
    @Volatile private var retentionDays = 1
    @Volatile private var preset = CamRecordPreset.ALL[1]
    @Volatile private var lastError = ""
    @Volatile private var segmentStartMs = 0L
    @Volatile private var currentTempFile: File? = null

    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var videoTrackIndex = -1
    private var muxerStarted = false
    private var colorFormat = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
    private var usePlanarI420 = false
    private var frameIndex = 0L
    private var lastCleanupMs = 0L
    private var yuvScratch: ByteArray? = null

    fun getRecordDir(): File {
        val dir = File(NetworkUtils.getVaultDir(context), "cam_records")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun isActive(): Boolean = active.get()

    fun updateConfig(segmentMin: Int, retainDays: Int, presetId: Int) {
        segmentMinutes = segmentMin.coerceIn(1, 180)
        retentionDays = retainDays.coerceIn(1, 30)
        preset = CamRecordPreset.byId(presetId)
    }

    fun start(
        frameWidth: Int,
        frameHeight: Int,
        orientationDeg: Int,
        segmentMin: Int,
        retainDays: Int,
        presetId: Int
    ) {
        updateConfig(segmentMin, retainDays, presetId)
        width = frameWidth
        height = frameHeight
        orientationHint = orientationDeg
        lastError = ""
        if (active.getAndSet(true)) {
            executor.execute {
                closeSegmentLocked(renameFinal = true)
                openSegmentLocked()
            }
            return
        }
        executor.execute {
            cleanupOldRecordings()
            openSegmentLocked()
        }
    }

    fun stop() {
        if (!active.getAndSet(false)) return
        executor.execute {
            closeSegmentLocked(renameFinal = true)
            cleanupOldRecordings()
        }
    }

    fun shutdown() {
        active.set(false)
        executor.execute {
            closeSegmentLocked(renameFinal = true)
        }
        executor.shutdown()
    }

    fun feedNv21(nv21: ByteArray, nowMs: Long) {
        if (!active.get()) return
        val minIntervalMs = (1000L / preset.targetFps.coerceAtLeast(1)).coerceAtLeast(33L)
        val prev = lastFrameAcceptedMs.get()
        if (nowMs - prev < minIntervalMs) return
        if (!frameBusy.compareAndSet(false, true)) return
        lastFrameAcceptedMs.set(nowMs)
        val copy = nv21.copyOf()
        executor.execute {
            try {
                if (!active.get()) return@execute
                // Rotate segment when duration reached
                val segDurationMs = segmentMinutes * 60_000L
                if (codec == null || (segmentStartMs > 0L && nowMs - segmentStartMs >= segDurationMs)) {
                    closeSegmentLocked(renameFinal = true)
                    cleanupOldRecordings()
                    openSegmentLocked()
                }
                if (nowMs - lastCleanupMs >= 5 * 60_000L) {
                    cleanupOldRecordings()
                }
                encodeFrameLocked(copy, nowMs)
            } catch (e: Exception) {
                lastError = "编码异常: ${e.message}"
                closeSegmentLocked(renameFinal = false)
            } finally {
                frameBusy.set(false)
            }
        }
    }

    fun listRecordings(): List<CamRecordingFile> {
        val dir = getRecordDir()
        val files = dir.listFiles { f ->
            f.isFile && f.name.endsWith(".mp4") && !f.name.endsWith(".tmp") && f.length() > 1024L
        } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.map { f ->
            CamRecordingFile(
                name = f.name,
                label = formatRecordingLabel(f.name, f.lastModified()),
                sizeBytes = f.length(),
                mtimeMs = f.lastModified(),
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

    fun clearAllRecordings(): Int {
        var count = 0
        listRecordings().forEach {
            if (it.file.delete()) count++
        }
        return count
    }

    fun getStatus(): CamRecorderStatus {
        val dir = getRecordDir()
        val recs = listRecordings()
        val totalBytes = recs.sumOf { it.sizeBytes }
        val freeBytes = runCatching { dir.usableSpace }.getOrDefault(0L)
        val isRec = active.get() && codec != null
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
            currentFileLabel = curLabel,
            elapsedSec = elapsed,
            segmentMinutes = segmentMinutes,
            retentionDays = retentionDays,
            presetLabel = preset.label,
            totalCount = recs.size,
            totalBytes = totalBytes,
            freeBytes = freeBytes,
            lastError = lastError
        )
    }

    fun cleanupOldRecordings() {
        lastCleanupMs = System.currentTimeMillis()
        val dir = getRecordDir()
        // Remove orphaned .tmp files older than 3 hours
        dir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { tmp ->
            if (tmp != currentTempFile && System.currentTimeMillis() - tmp.lastModified() > 3 * 3600_000L) {
                runCatching { tmp.delete() }
            }
        }
        val maxAgeMs = retentionDays * 24L * 3600_000L
        val now = System.currentTimeMillis()
        val completed = (dir.listFiles { f ->
            f.isFile && f.name.endsWith(".mp4") && !f.name.endsWith(".tmp")
        } ?: emptyArray()).sortedBy { it.lastModified() }.toMutableList()

        // 1. Delete recordings older than retentionDays
        val iter = completed.iterator()
        while (iter.hasNext()) {
            val f = iter.next()
            if (now - f.lastModified() > maxAgeMs) {
                runCatching { f.delete() }
                iter.remove()
            }
        }

        // 2. Keep at least 1.5 GB free storage on the phone
        val minFreeBytes = 1536L * 1024L * 1024L
        while (completed.isNotEmpty() && runCatching { dir.usableSpace }.getOrDefault(Long.MAX_VALUE) < minFreeBytes) {
            val oldest = completed.removeAt(0)
            runCatching { oldest.delete() }
        }
    }

    private fun openSegmentLocked() {
        try {
            val (codecName, pickedColor, isPlanar) = selectAvcEncoder()
            colorFormat = pickedColor
            usePlanarI420 = isPlanar

            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, preset.bitrateBps)
            fmt.setInteger(MediaFormat.KEY_FRAME_RATE, preset.targetFps)
            fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)

            val enc = if (codecName != null) {
                MediaCodec.createByCodecName(codecName)
            } else {
                MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            }
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()

            val now = System.currentTimeMillis()
            val startTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(now))
            val tmpFile = File(getRecordDir(), "cam_${startTag}_recording.mp4.tmp")
            val m = MediaMuxer(tmpFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            m.setOrientationHint(orientationHint)

            codec = enc
            muxer = m
            videoTrackIndex = -1
            muxerStarted = false
            segmentStartMs = now
            currentTempFile = tmpFile
            frameIndex = 0L
            lastError = ""
        } catch (e: Exception) {
            lastError = "录像初始化失败: ${e.message}"
            closeSegmentLocked(renameFinal = false)
        }
    }

    private fun encodeFrameLocked(nv21: ByteArray, nowMs: Long) {
        val enc = codec ?: return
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
                frameIndex++
            }
        }
        drainEncoderLocked(enc, endOfStream = false)
    }

    private fun drainEncoderLocked(enc: MediaCodec, endOfStream: Boolean) {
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
                    if (!muxerStarted) {
                        videoTrackIndex = m.addTrack(enc.outputFormat)
                        m.start()
                        muxerStarted = true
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
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun closeSegmentLocked(renameFinal: Boolean) {
        val enc = codec
        val m = muxer
        val tmp = currentTempFile
        val started = muxerStarted
        val startMs = segmentStartMs

        codec = null
        muxer = null
        currentTempFile = null
        muxerStarted = false
        videoTrackIndex = -1
        segmentStartMs = 0L

        if (enc != null) {
            runCatching {
                val inIdx = enc.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    enc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                drainEncoderLocked(enc, endOfStream = true)
            }
            runCatching { enc.stop() }
            runCatching { enc.release() }
        }
        if (m != null) {
            if (started) {
                runCatching { m.stop() }
            }
            runCatching { m.release() }
        }

        if (tmp != null && tmp.exists()) {
            if (renameFinal && started && tmp.length() > 4096L) {
                val endMs = System.currentTimeMillis()
                val sTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(startMs))
                val eTag = SimpleDateFormat("HHmm", Locale.US).format(Date(endMs))
                var finalFile = File(getRecordDir(), "cam_${sTag}_to_${eTag}.mp4")
                if (finalFile.exists()) {
                    val sec = SimpleDateFormat("ss", Locale.US).format(Date(endMs))
                    finalFile = File(getRecordDir(), "cam_${sTag}_to_${eTag}_${sec}.mp4")
                }
                if (!tmp.renameTo(finalFile)) {
                    runCatching { tmp.delete() }
                }
            } else {
                runCatching { tmp.delete() }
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
        fun formatRecordingLabel(fileName: String, fallbackMs: Long): String {
            // cam_20261215_1100_to_1200.mp4 -> 12月15日 11:00 ~ 12:00
            val regex = Regex("""cam_(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})_to_(\d{2})(\d{2}).*\.mp4""")
            val m = regex.matchEntire(fileName)
            if (m != null) {
                val month = m.groupValues[2].toIntOrNull() ?: 0
                val day = m.groupValues[3].toIntOrNull() ?: 0
                val sh = m.groupValues[4]
                val sm = m.groupValues[5]
                val eh = m.groupValues[6]
                val em = m.groupValues[7]
                return "${month}月${day}日 ${sh}:${sm} ~ ${eh}:${em}"
            }
            return SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(Date(fallbackMs))
        }
    }
}

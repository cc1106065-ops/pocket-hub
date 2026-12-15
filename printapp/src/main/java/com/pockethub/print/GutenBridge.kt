package com.pockethub.print

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.File
import java.io.FileOutputStream

object GutenBridge {
    init {
        System.loadLibrary("gutenbridge")
    }

    @JvmStatic
    external fun nativeProbe(soPath: String, dataPath: String): String

    @JvmStatic
    external fun nativeGetLastInfo(): String

    @JvmStatic
    external fun nativeRenderPage(
        soPath: String,
        dataPath: String,
        rgbData: ByteArray,
        width: Int,
        height: Int,
        mode: Int,
        outFilePath: String
    ): Long

    fun getGutenSoPath(context: Context): String {
        val f = File(context.applicationInfo.nativeLibraryDir, "libgutenprint.so")
        return if (f.exists()) f.absolutePath else "libgutenprint.so"
    }

    private fun copyAssetDir(context: Context, assetPath: String, outDir: File) {
        val list = runCatching { context.assets.list(assetPath) }.getOrNull() ?: return
        if (list.isEmpty()) {
            outDir.parentFile?.mkdirs()
            runCatching {
                context.assets.open(assetPath).use { input ->
                    FileOutputStream(outDir).use { output -> input.copyTo(output) }
                }
            }
        } else {
            outDir.mkdirs()
            for (child in list) {
                copyAssetDir(context, "$assetPath/$child", File(outDir, child))
            }
        }
    }

    fun ensureGutenDataPath(context: Context): String {
        val target = File(context.filesDir, "gutenprint_data")
        val marker = File(target, ".extracted_v1")
        if (!marker.exists()) {
            val bundled = runCatching { context.assets.list("gutenprint_data") }.getOrNull()
            if (bundled != null && bundled.isNotEmpty()) {
                copyAssetDir(context, "gutenprint_data", target)
                runCatching { marker.writeText("ok") }
            }
        }
        if (target.exists() && (target.list()?.isNotEmpty() == true)) {
            return target.absolutePath
        }
        val externalPs = File("/storage/emulated/0/Android/data/com.dynamixsoftware.printershare/files/drv_gutenprint")
        if (externalPs.exists() && externalPs.isDirectory) return externalPs.absolutePath
        return target.absolutePath
    }

    fun probe(context: Context): String = runCatching {
        nativeProbe(getGutenSoPath(context), ensureGutenDataPath(context))
    }.getOrElse { "ERR: ${it.message}" }

    fun lastInfo(): String = runCatching { nativeGetLastInfo() }.getOrDefault("")

    /**
     * 生成一张标准 A4 清晰测试页（大黑字 + 边框 + 测试条），用于第一时间验证佳能 iP2780 进纸与出字。
     */
    fun generateTestPageBitmap(): Bitmap {
        val w = 1240
        val h = 1754
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        val borderPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 8f
        }
        c.drawRect(80f, 80f, w - 80f, h - 80f, borderPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 72f
            typeface = Typeface.DEFAULT_BOLD
        }
        c.drawText("打印APP - 佳能 iP2780 测试页", 130f, 220f, titlePaint)

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 44f
        }
        c.drawText("如果你看到这张纸，说明 USB 直连驱动已经彻底打通！", 130f, 340f, bodyPaint)
        c.drawText("1234567890  ABCDEFGHIJKLMNOPQRSTUVWXYZ", 130f, 440f, bodyPaint)

        val barPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        c.drawRect(130f, 520f, w - 130f, 560f, barPaint)
        return bmp
    }

    fun renderBitmapToCanonFile(
        context: Context,
        src: Bitmap,
        mode: Int,
        outFile: File
    ): Long {
        val targetW = 1240
        val targetH = 1754
        val canvasBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        canvas.drawColor(Color.WHITE)

        val scale = minOf(targetW.toFloat() / src.width, targetH.toFloat() / src.height)
        val drawW = (src.width * scale).toInt().coerceAtLeast(1)
        val drawH = (src.height * scale).toInt().coerceAtLeast(1)
        val left = (targetW - drawW) / 2f
        val top = (targetH - drawH) / 2f
        val scaled = if (src.width == drawW && src.height == drawH) src
        else Bitmap.createScaledBitmap(src, drawW, drawH, true)

        canvas.drawBitmap(scaled, left, top, Paint(Paint.FILTER_BITMAP_FLAG))
        if (scaled !== src) scaled.recycle()

        val pixels = IntArray(targetW * targetH)
        canvasBmp.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        canvasBmp.recycle()

        val rgb = ByteArray(targetW * targetH * 3)
        var j = 0
        for (px in pixels) {
            rgb[j++] = ((px ushr 16) and 0xFF).toByte()
            rgb[j++] = ((px ushr 8) and 0xFF).toByte()
            rgb[j++] = (px and 0xFF).toByte()
        }

        return nativeRenderPage(
            soPath = getGutenSoPath(context),
            dataPath = ensureGutenDataPath(context),
            rgbData = rgb,
            width = targetW,
            height = targetH,
            mode = mode,
            outFilePath = outFile.absolutePath
        )
    }
}

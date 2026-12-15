package com.pockethub.print

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.io.File

object GutenBridge {
    init {
        System.loadLibrary("gutenbridge")
    }

    @JvmStatic
    external fun nativeProbe(soPath: String): String

    @JvmStatic
    external fun nativeRenderRgbToFile(
        soPath: String,
        driverName: String,
        rgbData: ByteArray,
        width: Int,
        height: Int,
        grayMode: Boolean,
        outFilePath: String
    ): Long

    fun getGutenSoPath(context: Context): String {
        val f = File(context.applicationInfo.nativeLibraryDir, "libgutenprint.so")
        return if (f.exists()) f.absolutePath else "libgutenprint.so"
    }

    fun probe(context: Context): String {
        return runCatching {
            nativeProbe(getGutenSoPath(context))
        }.getOrElse { "ERR: ${it.message}" }
    }

    /**
     * Converts any ARGB Bitmap onto a clean white A4 raster (1240 x 1754 @ 150 DPI)
     * and generates Canon iP2780 (bjc-PIXUS-iP2700) raw printer commands.
     */
    fun renderBitmapToCanonFile(
        context: Context,
        src: Bitmap,
        grayMode: Boolean,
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
        val scaled = if (src.width == drawW && src.height == drawH) {
            src
        } else {
            Bitmap.createScaledBitmap(src, drawW, drawH, true)
        }
        canvas.drawBitmap(scaled, left, top, null)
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

        return nativeRenderRgbToFile(
            soPath = getGutenSoPath(context),
            driverName = "bjc-PIXUS-iP2700",
            rgbData = rgb,
            width = targetW,
            height = targetH,
            grayMode = grayMode,
            outFilePath = outFile.absolutePath
        )
    }
}

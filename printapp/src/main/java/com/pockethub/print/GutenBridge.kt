package com.pockethub.print

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import java.io.File
import java.io.FileOutputStream

enum class PaperSizeOption(val label: String, val stpName: String, val pxW: Int, val pxH: Int, val ptW: Double, val ptH: Double) {
    A4("A4", "A4", 1240, 1754, 595.0, 842.0),
    A5("A5", "A5", 874, 1240, 420.0, 595.0),
    B5("B5", "B5", 1039, 1476, 499.0, 709.0),
    LETTER("Letter", "Letter", 1275, 1650, 612.0, 792.0),
    PHOTO_4X6("4×6 照片", "w288h432", 600, 900, 288.0, 432.0)
}

enum class ColorModeOption(val label: String, val stpMode: String, val forceGray: Boolean, val highContrast: Boolean) {
    BW("黑白", "BW", true, false),
    HIGH_GRAY("高对比黑白", "BW", true, true),
    COLOR("彩色", "Color", false, false)
}

enum class QualityOption(val label: String, val stpQuality: String) {
    DRAFT("草稿 (Draft)", "Draft"),
    NORMAL("标准 (Normal)", "Standard"),
    HIGH("高清 (High)", "High"),
    PHOTO("照片 (Photo)", "Photo")
}

enum class TrayOption(val label: String, val stpSlot: String) {
    DEFAULT_TRAY("Default Tray", "Standard"),
    AUTO_FEEDER("自动进纸", "AutoSheetFeeder"),
    REAR_TRAY("后部进纸", "Rear"),
    MANUAL("手动进纸", "Manual")
}

enum class MediaTypeOption(val label: String, val stpType: String) {
    PLAIN("普通纸", "Plain"),
    HIGH_RES("高分辨率纸", "HighRes"),
    GLOSSY("光面照片纸", "GlossyPhoto"),
    MATTE("哑光纸", "Matte")
}

enum class ScaleModeOption(val label: String) {
    FIT("适应页面"),
    FILL("满页填充"),
    ACTUAL("原始比例")
}

enum class OrientationOption(val label: String) {
    AUTO("自动"),
    PORTRAIT("纵向"),
    LANDSCAPE("横向")
}

data class PrintOptions(
    val paperSize: PaperSizeOption = PaperSizeOption.A4,
    val colorMode: ColorModeOption = ColorModeOption.BW,
    val quality: QualityOption = QualityOption.NORMAL,
    val tray: TrayOption = TrayOption.DEFAULT_TRAY,
    val mediaType: MediaTypeOption = MediaTypeOption.PLAIN,
    val scaleMode: ScaleModeOption = ScaleModeOption.FIT,
    val orientation: OrientationOption = OrientationOption.AUTO,
    val copies: Int = 1
) {
    fun shortSummary(): String =
        "${paperSize.label} · ${colorMode.label} · ${quality.label.substringBefore(" ")} · ${mediaType.label}"
}

object GutenBridge {
    init {
        System.loadLibrary("gutenbridge")
    }

    @JvmStatic
    external fun nativeProbe(soPath: String, dataPath: String): String

    @JvmStatic
    external fun nativeGetLastError(): String

    @JvmStatic
    external fun nativeRenderRgbToFile(
        soPath: String,
        dataPath: String,
        driverName: String,
        rgbData: ByteArray,
        width: Int,
        height: Int,
        pageSize: String,
        pagePtW: Double,
        pagePtH: Double,
        printingMode: String,
        quality: String,
        inputSlot: String,
        mediaType: String,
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
                    FileOutputStream(outDir).use { output ->
                        input.copyTo(output)
                    }
                }
            }
        } else {
            outDir.mkdirs()
            for (child in list) {
                copyAssetDir(context, "$assetPath/$child", File(outDir, child))
            }
        }
    }

    /**
     * 解压 APK 内置的 assets/gutenprint_data 到内部私有目录作为 STP_DATA_PATH；
     * 若未内置则自动回退尝试外部 PrinterShare 驱动目录。
     */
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
        if (externalPs.exists() && externalPs.isDirectory) {
            return externalPs.absolutePath
        }
        return target.absolutePath
    }

    fun lastError(): String = runCatching { nativeGetLastError() }.getOrDefault("")

    fun probe(context: Context): String {
        return runCatching {
            val dataPath = ensureGutenDataPath(context)
            nativeProbe(getGutenSoPath(context), dataPath)
        }.getOrElse { "ERR: ${it.message}" }
    }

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
        c.drawText("极速直打 - 佳能 iP2780 测试页", 130f, 220f, titlePaint)

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 44f
        }
        c.drawText("USB 直连打印正常，进纸与出字测试通过！", 130f, 340f, bodyPaint)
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
        options: PrintOptions,
        outFile: File,
        protocolMode: Int = 0
    ): Long {
        val dataPath = ensureGutenDataPath(context)
        val wantLandscape = when (options.orientation) {
            OrientationOption.LANDSCAPE -> true
            OrientationOption.PORTRAIT -> false
            OrientationOption.AUTO -> src.width > src.height
        }
        val preparedSrc = if (wantLandscape && src.width < src.height) {
            val m = Matrix().apply { postRotate(90f) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        } else if (!wantLandscape && src.width > src.height && options.orientation == OrientationOption.PORTRAIT) {
            val m = Matrix().apply { postRotate(90f) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        } else {
            src
        }

        val targetW = options.paperSize.pxW
        val targetH = options.paperSize.pxH
        val canvasBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        canvas.drawColor(Color.WHITE)

        val scale = when (options.scaleMode) {
            ScaleModeOption.FIT -> minOf(targetW.toFloat() / preparedSrc.width, targetH.toFloat() / preparedSrc.height)
            ScaleModeOption.FILL -> maxOf(targetW.toFloat() / preparedSrc.width, targetH.toFloat() / preparedSrc.height)
            ScaleModeOption.ACTUAL -> 1f
        }
        val drawW = (preparedSrc.width * scale).toInt().coerceAtLeast(1)
        val drawH = (preparedSrc.height * scale).toInt().coerceAtLeast(1)
        val left = (targetW - drawW) / 2f
        val top = (targetH - drawH) / 2f

        val scaled = if (preparedSrc.width == drawW && preparedSrc.height == drawH) {
            preparedSrc
        } else {
            Bitmap.createScaledBitmap(preparedSrc, drawW, drawH, true)
        }

        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (options.colorMode.forceGray) {
            val cm = ColorMatrix().apply { setSaturation(0f) }
            if (options.colorMode.highContrast) {
                val c = 1.35f
                val t = (-0.5f * c + 0.5f) * 255f
                val contrast = ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.postConcat(contrast)
            }
            paint.colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(scaled, left, top, paint)
        if (scaled !== preparedSrc) scaled.recycle()
        if (preparedSrc !== src) preparedSrc.recycle()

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

        val drvName = if (protocolMode == 2) "bjc-PIXMA-iP2600" else "bjc-PIXUS-iP2700"
        val slotArg = if (protocolMode == 1) "BJL_ONLY" else options.tray.stpSlot
        return nativeRenderRgbToFile(
            soPath = getGutenSoPath(context),
            dataPath = dataPath,
            driverName = drvName,
            rgbData = rgb,
            width = targetW,
            height = targetH,
            pageSize = options.paperSize.stpName,
            pagePtW = options.paperSize.ptW,
            pagePtH = options.paperSize.ptH,
            printingMode = options.colorMode.stpMode,
            quality = options.quality.stpQuality,
            inputSlot = slotArg,
            mediaType = options.mediaType.stpType,
            outFilePath = outFile.absolutePath
        )
    }
}

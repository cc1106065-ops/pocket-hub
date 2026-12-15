package com.pockethub.cam

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

data class CamPalette(
    val bg: Color,
    val card: Color,
    val cardInner: Color,
    val border: Color,
    val cyan: Color,
    val green: Color,
    val amber: Color,
    val red: Color,
    val textMain: Color,
    val textSub: Color,
    val onAccent: Color
)

object CamPalettes {
    val Dark = CamPalette(
        bg = Color(0xFF0A0F1A),
        card = Color(0xFF111B2E),
        cardInner = Color(0xFF18253D),
        border = Color(0xFF26354F),
        cyan = Color(0xFF38BDF8),
        green = Color(0xFF10B981),
        amber = Color(0xFFF59E0B),
        red = Color(0xFFEF4444),
        textMain = Color(0xFFF1F5F9),
        textSub = Color(0xFF94A3B8),
        onAccent = Color(0xFF08101C)
    )

    val Light = CamPalette(
        bg = Color(0xFFF1F5F9),
        card = Color(0xFFFFFFFF),
        cardInner = Color(0xFFE2E8F0),
        border = Color(0xFFCBD5E1),
        cyan = Color(0xFF0284C7),
        green = Color(0xFF059669),
        amber = Color(0xFFD97706),
        red = Color(0xFFDC2626),
        textMain = Color(0xFF0F172A),
        textSub = Color(0xFF475569),
        onAccent = Color(0xFFFFFFFF)
    )
}

object CamUtils {
    fun getLocalIpAddress(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var wlanIp: String? = null
            var lan192: String? = null
            var fallback = "127.0.0.1"
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase(Locale.US)
                if (name.startsWith("tun") || name.startsWith("tap") || name.startsWith("ppp") || name.contains("vpn")) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (name.startsWith("wlan") || name.startsWith("ap")) {
                            wlanIp = ip
                        } else if (ip.startsWith("192.168.")) {
                            lan192 = ip
                        } else if (fallback == "127.0.0.1") {
                            fallback = ip
                        }
                    }
                }
            }
            wlanIp ?: lan192 ?: fallback
        }.getOrDefault("127.0.0.1")
    }

    fun getBaseDir(context: Context): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "MonitorVault")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
            b >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0))
            b >= 1024L -> String.format(Locale.US, "%.1f KB", b / 1024.0)
            else -> "$b B"
        }
    }
}

@Composable
fun QrCodeCard(url: String, size: Dp = 110.dp, borderColor: Color = Color(0xFF38BDF8)) {
    val bmp = remember(url) {
        runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
            val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 256, 256, hints)
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val off = y * w
                for (x in 0 until w) {
                    pixels[off + x] = if (matrix[x, y]) 0xFF0F172A.toInt() else 0xFFFFFFFF.toInt()
                }
            }
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(4.dp),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "QR",
                modifier = Modifier.size(size - 8.dp)
            )
        }
    }
}

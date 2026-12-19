package com.pockethub.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.StatFs
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

data class BatteryStatus(
    val levelPct: Int,
    val tempC: Float,
    val isCharging: Boolean
)

object NetworkUtils {
    fun getLocalIpAddress(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var fallback: String? = null
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                val lname = intf.name.lowercase()
                if (!intf.isUp || intf.isLoopback || lname.startsWith("tun") || lname.startsWith("ppp") || lname.startsWith("wg")) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("172.19.")) continue
                        if (intf.name.startsWith("wlan") || ip.startsWith("192.168.")) {
                            return ip
                        }
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback ?: "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }

    fun getBatteryStatus(context: Context): BatteryStatus {
        return runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
            val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            BatteryStatus(pct, tempTenths / 10f, charging)
        }.getOrDefault(BatteryStatus(0, 0f, false))
    }

    fun getVaultDir(context: Context): File {
        val base = context.getExternalFilesDir("LanVault") ?: File(context.filesDir, "LanVault")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun getStorageInfo(dir: File): Pair<Long, Long> {
        return runCatching {
            val stat = StatFs(dir.absolutePath)
            val avail = stat.availableBlocksLong * stat.blockSizeLong
            val total = stat.blockCountLong * stat.blockSizeLong
            avail to total
        }.getOrDefault(0L to 0L)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "${bytes} B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun cleanupExpiredVaultFiles(context: Context, maxAgeMs: Long = 24L * 60L * 60L * 1000L): Int {
        var deleted = 0
        runCatching {
            val dir = getVaultDir(context)
            val now = System.currentTimeMillis()
            dir.listFiles()?.forEach { f ->
                if (f.isFile && now - f.lastModified() >= maxAgeMs) {
                    if (f.delete()) deleted++
                }
            }
        }
        return deleted
    }
}

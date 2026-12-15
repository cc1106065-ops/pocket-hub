package com.pockethub.print

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class RemotePrintUpdate(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String
)

object AutoUpdater {
    private const val VERSION_URL =
        "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/version.json"

    fun checkLatest(): RemotePrintUpdate? {
        return runCatching {
            val url = URL("$VERSION_URL?t=${System.currentTimeMillis()}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 4000
                instanceFollowRedirects = true
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val code = json.optInt("printVersionCode", 0)
                val name = json.optString("printVersionName", "")
                val apkUrl = json.optString("printApkUrl", "")
                if (code > 0 && apkUrl.isNotBlank()) {
                    RemotePrintUpdate(code, name.ifBlank { code.toString() }, apkUrl)
                } else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun downloadApk(context: Context, apkUrl: String, onProgress: (Int) -> Unit): File? {
        return runCatching {
            val outFile = File(context.cacheDir, "DirectPrint_update.apk")
            val tmpFile = File(context.cacheDir, "DirectPrint_update.apk.tmp")
            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 20000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val total = conn.contentLengthLong.coerceAtLeast(1L)
                var readTotal = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(64 * 1024)
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            readTotal += n
                            val pct = ((readTotal * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
                if (tmpFile.length() < 50_000L) {
                    tmpFile.delete()
                    return null
                }
                if (outFile.exists()) outFile.delete()
                tmpFile.renameTo(outFile)
                outFile
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun hasSuPermission(): Boolean {
        return runCatching {
            val proc = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().use { it.readText() }
            val code = proc.waitFor()
            code == 0 && out.contains("uid=0")
        }.getOrDefault(false)
    }

    /**
     * 通过 su 在独立后台会话中静默覆盖安装并自动重新拉起应用（防止 pm install 杀进程时中断 am start）。
     */
    fun tryRootSilentInstall(apkFile: File): Boolean {
        if (!hasSuPermission()) return false
        return runCatching {
            val src = apkFile.absolutePath.replace("'", "'\\''")
            val inner = "pm install -r /data/local/tmp/dp_upd.apk >/dev/null 2>&1 && " +
                "rm -f /data/local/tmp/dp_upd.apk && " +
                "am start -n com.pockethub.print/.MainActivity >/dev/null 2>&1"
            val cmd = "cp '$src' /data/local/tmp/dp_upd.apk && chmod 644 /data/local/tmp/dp_upd.apk && " +
                "(setsid sh -c \"$inner\" </dev/null >/dev/null 2>&1 & || " +
                "sh -c \"trap '' HUP; $inner\" </dev/null >/dev/null 2>&1 &)"
            val proc = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            proc.waitFor() == 0
        }.getOrDefault(false)
    }

    /**
     * 无 su 权限时直接调起系统安装界面。
     */
    fun launchNormalInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

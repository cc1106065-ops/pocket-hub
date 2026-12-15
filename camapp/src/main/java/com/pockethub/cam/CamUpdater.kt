package com.pockethub.cam

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class CamReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String
)

object CamUpdater {
    private const val REPO = "cc1106065-ops/pocket-hub"
    private val MIRRORS = listOf(
        "",
        "https://gh-proxy.com/",
        "https://ghfast.top/",
        "https://ghproxy.net/"
    )

    suspend fun checkLatest(): Result<CamReleaseInfo> = withContext(Dispatchers.IO) {
        val rawUrl = "https://github.com/$REPO/releases/latest/download/version.json"
        var lastErr: Exception? = null
        for (m in MIRRORS) {
            try {
                val conn = (URL(m + rawUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 8000
                    instanceFollowRedirects = true
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache")
                }
                if (conn.responseCode in 200..299) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val obj = JSONObject(text)
                    val vc = obj.optInt("camVersionCode", 0)
                    val vn = obj.optString("camVersionName", "1.0.0")
                    val url = obj.optString("camApkUrl", "https://github.com/$REPO/releases/latest/download/MonitorApp.apk")
                    if (vc > 0 && url.isNotBlank()) {
                        return@withContext Result.success(CamReleaseInfo(vc, vn, url))
                    }
                } else {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                lastErr = e
            }
        }
        Result.failure(lastErr ?: Exception("检查更新失败"))
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = File(context.externalCacheDir ?: context.cacheDir, "updates").apply { mkdirs() }
        val outFile = File(dir, "MonitorApp_update.apk")
        var lastErr: Exception? = null
        for (m in MIRRORS) {
            try {
                val conn = (URL(m + apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 25000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode in 200..299) {
                    val total = conn.contentLengthLong
                    var done = 0L
                    conn.inputStream.use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                output.write(buf, 0, r)
                                done += r
                                if (total > 0L) onProgress(((done * 100L) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                    conn.disconnect()
                    if (outFile.exists() && outFile.length() > 100_000L) {
                        onProgress(100)
                        return@withContext Result.success(outFile)
                    }
                } else {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                lastErr = e
            }
        }
        Result.failure(lastErr ?: Exception("下载失败"))
    }

    fun installApk(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(i) }
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setDataAndType(uri, "application/vnd.android.package-archive")
        }
        context.startActivity(intent)
    }

    fun playLocalVideo(context: Context, videoFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", videoFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setDataAndType(uri, "video/mp4")
        }
        runCatching { context.startActivity(intent) }
    }
}

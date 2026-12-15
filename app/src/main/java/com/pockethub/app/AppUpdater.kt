package com.pockethub.app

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

data class ReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val notes: String,
    val camVersionCode: Int = 0,
    val camVersionName: String = "",
    val camApkUrl: String = ""
)

object AppUpdater {
    private val CHINA_MIRRORS = listOf(
        "https://gh-proxy.com/",
        "https://ghfast.top/",
        "https://ghproxy.net/",
        "https://mirror.ghproxy.com/"
    )

    private fun buildCandidateUrls(directUrl: String, useChinaMirror: Boolean): List<String> {
        val cleanDirect = directUrl.trim()
        val mirrored = CHINA_MIRRORS.map { it + cleanDirect }
        return if (useChinaMirror) {
            listOf(cleanDirect) + mirrored
        } else {
            listOf(cleanDirect) + mirrored.take(2)
        }
    }

    suspend fun checkLatest(repo: String, useChinaMirror: Boolean): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        val cleanRepo = repo.trim().removePrefix("https://github.com/").trim('/')
        val directUrl = "https://github.com/$cleanRepo/releases/latest/download/version.json"
        val urlsToTry = buildCandidateUrls(directUrl, useChinaMirror)

        var lastErr: Exception? = null
        for (urlStr in urlsToTry) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 8000
                    instanceFollowRedirects = true
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache")
                    setRequestProperty("User-Agent", "PocketHub-Updater/1.1")
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val obj = JSONObject(body)
                    val info = ReleaseInfo(
                        versionCode = obj.optInt("versionCode", 0),
                        versionName = obj.optString("versionName", ""),
                        apkUrl = obj.optString("apkUrl", ""),
                        notes = obj.optString("notes", ""),
                        camVersionCode = obj.optInt("camVersionCode", 0),
                        camVersionName = obj.optString("camVersionName", ""),
                        camApkUrl = obj.optString("camApkUrl", "https://github.com/$cleanRepo/releases/latest/download/MonitorApp.apk")
                    )
                    if (info.versionCode > 0 && info.apkUrl.isNotBlank()) {
                        return@withContext Result.success(info)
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
        useChinaMirror: Boolean,
        fileName: String = "PocketHub_latest.apk",
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val urlsToTry = buildCandidateUrls(apkUrl, useChinaMirror)
        val dir = File(context.externalCacheDir ?: context.cacheDir, "updates").apply { mkdirs() }
        val outFile = File(dir, fileName)

        var lastErr: Exception? = null
        for (urlStr in urlsToTry) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 25000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "PocketHub-Updater/1.1")
                }
                if (conn.responseCode in 200..299) {
                    val total = conn.contentLengthLong
                    var downloaded = 0L
                    conn.inputStream.use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                if (total > 0L) {
                                    val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                    onProgress(pct)
                                }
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
        Result.failure(lastErr ?: Exception("下载安装包失败"))
    }

    fun installApk(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(permIntent) }
                return
            }
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive")
            }
        }
        context.startActivity(intent)
    }
}

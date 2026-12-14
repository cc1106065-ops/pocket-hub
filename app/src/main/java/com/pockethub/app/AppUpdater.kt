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
    val notes: String
)

object AppUpdater {
    private const val CHINA_MIRROR_PREFIX = "https://gh-proxy.com/"

    suspend fun checkLatest(repo: String, useChinaMirror: Boolean): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        val cleanRepo = repo.trim().removePrefix("https://github.com/").trim('/')
        val directUrl = "https://github.com/$cleanRepo/releases/latest/download/version.json"
        val urlsToTry = if (useChinaMirror) {
            listOf(CHINA_MIRROR_PREFIX + directUrl, directUrl)
        } else {
            listOf(directUrl, CHINA_MIRROR_PREFIX + directUrl)
        }

        var lastErr: Exception? = null
        for (urlStr in urlsToTry) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "PocketHub-Updater")
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val obj = JSONObject(body)
                    val info = ReleaseInfo(
                        versionCode = obj.optInt("versionCode", 0),
                        versionName = obj.optString("versionName", ""),
                        apkUrl = obj.optString("apkUrl", ""),
                        notes = obj.optString("notes", "")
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
        Result.failure(lastErr ?: Exception("检查更新失败，请确认仓库已发布 Release"))
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        useChinaMirror: Boolean,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val urlsToTry = if (useChinaMirror && !apkUrl.startsWith(CHINA_MIRROR_PREFIX)) {
            listOf(CHINA_MIRROR_PREFIX + apkUrl, apkUrl)
        } else {
            listOf(apkUrl, CHINA_MIRROR_PREFIX + apkUrl)
        }

        val dir = File(context.externalCacheDir ?: context.cacheDir, "updates").apply { mkdirs() }
        val outFile = File(dir, "PocketHub_latest.apk")

        var lastErr: Exception? = null
        for (urlStr in urlsToTry) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "PocketHub-Updater")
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
        Result.failure(lastErr ?: Exception("下载安装包失败，请稍后重试"))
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

package com.pockethub.print

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class RemotePrintUpdate(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String
)

object AutoUpdater {
    private const val VERSION_URL =
        "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download/version.json"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val loopStarted = AtomicBoolean(false)
    private val checkBusy = AtomicBoolean(false)
    @Volatile
    private var pendingManualFeedback: Boolean = false
    private val manualExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "DirectPrint-ManualUpdate").apply { isDaemon = true }
    }

    @Volatile
    var isPrintingActive: Boolean = false

    @Volatile
    var isCheckingOrUpdating: Boolean = false
        private set

    @Volatile
    var bannerMessage: String = ""
        private set

    @Volatile
    var onStateChanged: (() -> Unit)? = null

    private var clearBannerRunnable: Runnable? = null

    private fun updateUi(msg: String, busy: Boolean, autoClearMs: Long = 0L) {
        bannerMessage = msg
        isCheckingOrUpdating = busy
        mainHandler.post {
            clearBannerRunnable?.let { mainHandler.removeCallbacks(it) }
            clearBannerRunnable = null
            onStateChanged?.invoke()
            if (autoClearMs > 0L && msg.isNotEmpty()) {
                val r = Runnable {
                    if (bannerMessage == msg && !isCheckingOrUpdating) {
                        bannerMessage = ""
                        onStateChanged?.invoke()
                    }
                }
                clearBannerRunnable = r
                mainHandler.postDelayed(r, autoClearMs)
            }
        }
    }

    /**
     * 启动进程级常驻后台更新线程：不依赖界面生命周期，切页面或切后台也持续每 5 秒检测一次。
     */
    fun startBackgroundLoop(context: Context) {
        val appCtx = context.applicationContext
        if (!loopStarted.compareAndSet(false, true)) return
        Thread({
            while (true) {
                try {
                    if (!isPrintingActive) {
                        runCheckAndInstall(appCtx, isManual = false)
                    }
                } catch (_: Throwable) {
                }
                try {
                    Thread.sleep(5000L)
                } catch (_: InterruptedException) {
                }
            }
        }, "DirectPrint-AutoUpdater").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * 手动点击「手动更新」或回到前台时立刻触发一次检测。
     */
    fun triggerCheckNow(context: Context, isManual: Boolean) {
        val appCtx = context.applicationContext
        if (isManual) {
            pendingManualFeedback = true
            if (checkBusy.get()) {
                if (bannerMessage.isBlank()) {
                    updateUi("🔄 正在检测更新中...", busy = true)
                }
                return
            }
            updateUi("🔄 正在手动检测更新...", busy = true)
        }
        manualExecutor.execute {
            runCheckAndInstall(appCtx, isManual = isManual)
        }
    }

    private fun runCheckAndInstall(appCtx: Context, isManual: Boolean) {
        if (!checkBusy.compareAndSet(false, true)) return
        try {
            if (isManual) {
                updateUi("🔄 正在手动检测更新...", busy = true)
            }
            val remote = checkLatest()
            val showManual = isManual || pendingManualFeedback
            if (remote == null) {
                if (showManual) {
                    updateUi("⚠️ 检测更新失败（请检查网络），后台将继续每5秒自动重试", busy = false, autoClearMs = 4000L)
                }
                return
            }

            if (remote.versionCode <= BuildConfig.VERSION_CODE) {
                if (showManual) {
                    updateUi("✅ 当前已是最新版本 v${BuildConfig.VERSION_NAME}", busy = false, autoClearMs = 3000L)
                }
                return
            }

            // 发现新版本，开始下载并安装
            updateUi("⬇ 发现新版本 v${remote.versionName}，极速下载中...", busy = true)
            val apkFile = downloadApk(appCtx, remote.apkUrl) { pct ->
                updateUi("⬇ 发现新版本 v${remote.versionName}，下载中 $pct%...", busy = true)
            }

            if (apkFile == null) {
                if (isManual) {
                    updateUi("⚠️ 新版本 v${remote.versionName} 下载失败，5秒后自动重试", busy = false, autoClearMs = 4000L)
                } else {
                    updateUi("", busy = false)
                }
                return
            }

            updateUi("⚡ 正在获取 su 权限静默安装 v${remote.versionName}...", busy = true)
            val rooted = tryRootSilentInstall(apkFile)
            if (rooted) {
                updateUi("✅ 正在静默更新 v${remote.versionName} 并自动重启...", busy = true)
                // 正常情况下 pm install -r 会在几秒内覆盖安装并重启本进程；
                // 若 25 秒后本进程仍未重启，释放锁以便下次 5 秒轮询或手动点击自动重试
                try {
                    Thread.sleep(25_000L)
                } catch (_: InterruptedException) {
                }
                updateUi("⚠️ 静默安装超时，即将自动重试（可点手动更新）", busy = false, autoClearMs = 4000L)
            } else {
                updateUi("📦 未获取到 su 权限，正在打开系统安装界面...", busy = false, autoClearMs = 5000L)
                runCatching { launchNormalInstaller(appCtx, apkFile) }
                    .onFailure { updateUi("❌ 无法打开安装界面：${it.message}", busy = false, autoClearMs = 5000L) }
                try {
                    Thread.sleep(15_000L)
                } catch (_: InterruptedException) {
                }
            }
        } catch (t: Throwable) {
            if (isManual) {
                updateUi("⚠️ 更新检测异常：${t.message ?: "未知错误"}", busy = false, autoClearMs = 4000L)
            } else {
                updateUi("", busy = false)
            }
        } finally {
            pendingManualFeedback = false
            checkBusy.set(false)
            if (isCheckingOrUpdating) {
                isCheckingOrUpdating = false
                mainHandler.post { onStateChanged?.invoke() }
            }
        }
    }

    fun checkLatest(): RemotePrintUpdate? {
        return runCatching {
            val url = URL("$VERSION_URL?t=${System.currentTimeMillis()}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", "DirectPrint-Updater/${BuildConfig.VERSION_NAME}")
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
                connectTimeout = 10000
                readTimeout = 25000
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", "DirectPrint-Updater/${BuildConfig.VERSION_NAME}")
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

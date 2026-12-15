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

    private val SU_CANDIDATES = listOf(
        "su",
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/vendor/bin/su",
        "/su/bin/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su"
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val loopStarted = AtomicBoolean(false)
    private val checkBusy = AtomicBoolean(false)
    private val manualExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "DirectPrint-ManualUpdate").apply { isDaemon = true }
    }

    @Volatile
    private var pendingManualFeedback: Boolean = false

    @Volatile
    var isPrintingActive: Boolean = false

    @Volatile
    var autoCheckEnabled: Boolean = true

    @Volatile
    var isCheckingOrUpdating: Boolean = false
        private set

    @Volatile
    var bannerMessage: String = ""
        private set

    @Volatile
    var lastSuDiag: String = ""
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

    fun startBackgroundLoop(context: Context) {
        val appCtx = context.applicationContext
        if (!loopStarted.compareAndSet(false, true)) return
        Thread({
            while (true) {
                try {
                    if (autoCheckEnabled && !isPrintingActive) {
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

            updateUi("⬇ 发现新版本 v${remote.versionName}，极速下载中...", busy = true)
            val apkFile = downloadApk(appCtx, remote.apkUrl) { pct ->
                updateUi("⬇ 发现新版本 v${remote.versionName}，下载中 $pct%...", busy = true)
            }

            if (apkFile == null) {
                if (showManual) {
                    updateUi("⚠️ 新版本 v${remote.versionName} 下载失败，5秒后自动重试", busy = false, autoClearMs = 4000L)
                } else {
                    updateUi("", busy = false)
                }
                return
            }

            updateUi("⚡ 正在使用 Root 权限静默安装 v${remote.versionName}...", busy = true)
            val rooted = tryRootSilentInstall(apkFile)
            if (rooted) {
                updateUi("✅ 正在静默更新 v${remote.versionName} 并自动重启...", busy = true)
                try {
                    Thread.sleep(25_000L)
                } catch (_: InterruptedException) {
                }
                updateUi("⚠️ 静默安装超时，即将自动重试（可点手动更新）", busy = false, autoClearMs = 4000L)
            } else {
                updateUi("📦 Root 静默安装未触发（$lastSuDiag），打开系统安装界面...", busy = false, autoClearMs = 5000L)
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

    private fun findSuBinary(): String? {
        for (cand in SU_CANDIDATES) {
            if (cand.startsWith("/") && !File(cand).exists()) continue
            val ok = runCatching {
                val proc = ProcessBuilder(cand, "-c", "id").redirectErrorStream(true).start()
                runCatching { proc.outputStream.close() }
                val out = proc.inputStream.bufferedReader().use { it.readText() }
                val code = proc.waitFor()
                code == 0 && out.contains("uid=0")
            }.getOrDefault(false)
            if (ok) return cand
        }
        return null
    }

    fun hasSuPermission(): Boolean = findSuBinary() != null

    /**
     * 在设置页主动检测或触发 Root (su) 权限弹窗，并返回详细结果。
     */
    fun probeSuStatus(): Pair<Boolean, String> {
        for (cand in SU_CANDIDATES) {
            if (cand.startsWith("/") && !File(cand).exists()) continue
            val res = runCatching {
                val proc = ProcessBuilder(cand, "-c", "id").redirectErrorStream(true).start()
                runCatching { proc.outputStream.close() }
                val out = proc.inputStream.bufferedReader().use { it.readText() }.trim()
                val code = proc.waitFor()
                Triple(code == 0 && out.contains("uid=0"), cand, out)
            }.getOrNull()
            if (res != null && res.first) {
                return true to "已授权（$cand · ${res.third.take(48)}）"
            }
        }
        return false to "未获取到 su 权限（请在 Magisk / KernelSU / APatch 中授予本应用 Root）"
    }

    /**
     * 通过 Root 在独立后台会话中静默覆盖安装并自动重新拉起应用。
     * 注意：不使用 `& ||` 这种 mksh 不支持的语法，改用 `if command -v setsid` + `trap '' HUP`。
     */
    fun tryRootSilentInstall(apkFile: File): Boolean {
        val suBin = findSuBinary()
        if (suBin == null) {
            lastSuDiag = "未找到可用的 su"
            return false
        }
        return runCatching {
            val src = apkFile.absolutePath.replace("'", "'\\''")
            val inner = "sleep 0.3 && pm install -r /data/local/tmp/dp_upd.apk >/dev/null 2>&1 && " +
                "rm -f /data/local/tmp/dp_upd.apk && " +
                "am start --user 0 -n com.pockethub.print/.MainActivity >/dev/null 2>&1"
            val cmd = "cp '$src' /data/local/tmp/dp_upd.apk && chmod 644 /data/local/tmp/dp_upd.apk && " +
                "if command -v setsid >/dev/null 2>&1; then " +
                "setsid sh -c '$inner' </dev/null >/dev/null 2>&1 & " +
                "else " +
                "sh -c 'trap \"\" HUP; $inner' </dev/null >/dev/null 2>&1 & " +
                "fi"
            val proc = ProcessBuilder(suBin, "-c", cmd).redirectErrorStream(true).start()
            runCatching { proc.outputStream.close() }
            val out = proc.inputStream.bufferedReader().use { it.readText() }.trim()
            val code = proc.waitFor()
            if (code != 0) {
                lastSuDiag = "su($suBin) code=$code ${out.take(60)}"
                false
            } else {
                lastSuDiag = "ok($suBin)"
                true
            }
        }.getOrElse {
            lastSuDiag = "ex:${it.message}"
            false
        }
    }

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

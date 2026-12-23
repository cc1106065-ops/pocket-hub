package com.pockethub.aichat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

internal data class AiUpdateUiState(
    val phase: String = "IDLE", // IDLE, CHECKING, UP_TO_DATE, FOUND, DOWNLOADING, READY, ERROR
    val localVersionName: String = "1.7.8",
    val localVersionCode: Int = 19,
    val remoteVersionName: String = "",
    val remoteVersionCode: Int = 0,
    val channelLabel: String = "",
    val downloadUrl: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val message: String = "点击下方按钮检查更新",
    val readyApkPath: String = ""
)

internal object AiAutoUpdater {

    private const val REPO_LATEST_BASE = "https://github.com/cc1106065-ops/pocket-hub/releases/download/latest"

    fun getLocalVersion(ctx: Context): Pair<String, Int> {
        return runCatching {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            val vName = pi.versionName ?: "1.7.8"
            val vCode = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
            vName to vCode
        }.getOrDefault("1.7.8" to 19)
    }

    private fun fetchJson(url: String, timeoutMs: Int): JSONObject? {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs + 2000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AiChat-Updater/1.7.8")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val txt = conn.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
                    if (txt.startsWith("{")) JSONObject(txt) else null
                } else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    suspend fun checkForUpdate(
        ctx: Context,
        pcRelayHost: String
    ): AiUpdateUiState = withContext(Dispatchers.IO) {
        val (localName, localCode) = getLocalVersion(ctx)
        val pcHost = pcRelayHost.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')

        // 1. 优先尝试电脑局域网中转（和联想小手机一致，有电脑直接秒推）
        if (pcHost.isNotEmpty()) {
            val pcJson = fetchJson("http://$pcHost/version.json", timeoutMs = 1500)
            if (pcJson != null) {
                val rCode = parseAiChatCode(pcJson)
                val rName = parseAiChatName(pcJson, rCode)
                val apkUrl = "http://$pcHost/ota_apk?target=aichat"
                if (rCode > localCode) {
                    return@withContext AiUpdateUiState(
                        phase = "FOUND",
                        localVersionName = localName,
                        localVersionCode = localCode,
                        remoteVersionName = rName,
                        remoteVersionCode = rCode,
                        channelLabel = "⚡ 电脑局域网直连 ($pcHost)",
                        downloadUrl = apkUrl,
                        message = "检测到电脑端新版 v$rName ($rCode)，准备极速拉取"
                    )
                }
            }
        }

        // 2. 没电脑或电脑无更新 -> 自动回退在线 GitHub Releases（直连 + 双镜像兜底）
        val candidates = listOf(
            "🌐 GitHub 直连" to "$REPO_LATEST_BASE/version.json" to "$REPO_LATEST_BASE/AiChat.apk",
            "🌐 gh-proxy 镜像" to "https://gh-proxy.com/$REPO_LATEST_BASE/version.json" to "https://gh-proxy.com/$REPO_LATEST_BASE/AiChat.apk",
            "🌐 ghfast 镜像" to "https://ghfast.top/$REPO_LATEST_BASE/version.json" to "https://ghfast.top/$REPO_LATEST_BASE/AiChat.apk"
        )

        for ((meta, apkUrl) in candidates) {
            val (label, verUrl) = meta
            val obj = fetchJson(verUrl, timeoutMs = 4500) ?: continue
            val rCode = parseAiChatCode(obj)
            val rName = parseAiChatName(obj, rCode)
            if (rCode > localCode) {
                return@withContext AiUpdateUiState(
                    phase = "FOUND",
                    localVersionName = localName,
                    localVersionCode = localCode,
                    remoteVersionName = rName,
                    remoteVersionCode = rCode,
                    channelLabel = label,
                    downloadUrl = apkUrl,
                    message = "发现云端新版 v$rName ($rCode)"
                )
            } else {
                return@withContext AiUpdateUiState(
                    phase = "UP_TO_DATE",
                    localVersionName = localName,
                    localVersionCode = localCode,
                    remoteVersionName = rName.ifBlank { localName },
                    remoteVersionCode = rCode.coerceAtLeast(localCode),
                    channelLabel = label,
                    message = "当前已是最新版本 v$localName ($localCode)"
                )
            }
        }

        AiUpdateUiState(
            phase = "ERROR",
            localVersionName = localName,
            localVersionCode = localCode,
            message = "未连上电脑中转或云端版本库，请检查网络或 VPN"
        )
    }

    private fun parseAiChatCode(obj: JSONObject): Int {
        val keys = listOf("aichatVersionCode", "aiChatVersionCode", "aichat_version_code", "versionCode")
        for (k in keys) {
            val v = obj.optInt(k, 0)
            if (v > 0) return v
        }
        val sub = obj.optJSONObject("aichat")
        if (sub != null) {
            val v = sub.optInt("versionCode", 0)
            if (v > 0) return v
        }
        return 0
    }

    private fun parseAiChatName(obj: JSONObject, code: Int): String {
        val keys = listOf("aichatVersionName", "aiChatVersionName", "aichat_version_name", "versionName")
        for (k in keys) {
            val v = obj.optString(k, "").trim()
            if (v.isNotEmpty()) return v
        }
        val sub = obj.optJSONObject("aichat")
        val sv = sub?.optString("versionName", "").orEmpty().trim()
        if (sv.isNotEmpty()) return sv
        return if (code > 0) "build-$code" else ""
    }

    suspend fun downloadAndVerifyApk(
        ctx: Context,
        state: AiUpdateUiState,
        onProgress: (AiUpdateUiState) -> Unit
    ): AiUpdateUiState = withContext(Dispatchers.IO) {
        val cacheRoot = ctx.externalCacheDir ?: ctx.cacheDir
        val tmpFile = File(cacheRoot, "AiChat_update.apk.tmp")
        val finalFile = File(cacheRoot, "AiChat_update.apk")
        if (tmpFile.exists()) tmpFile.delete()

        val urlsToTry = mutableListOf<Pair<String, String>>()
        if (state.downloadUrl.isNotBlank()) {
            urlsToTry.add(state.channelLabel to state.downloadUrl)
        }
        if (!state.downloadUrl.contains("gh-proxy.com")) {
            urlsToTry.add("🌐 gh-proxy 镜像" to "https://gh-proxy.com/$REPO_LATEST_BASE/AiChat.apk")
        }
        if (!state.downloadUrl.contains("github.com/cc1106065-ops")) {
            urlsToTry.add("🌐 GitHub 直连" to "$REPO_LATEST_BASE/AiChat.apk")
        }

        var lastErr = "下载失败"
        for ((label, url) in urlsToTry) {
            val res = runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "AiChat-Updater/1.7.8")
                }
                try {
                    if (conn.responseCode !in 200..299) {
                        error("HTTP ${conn.responseCode}")
                    }
                    val total = conn.contentLengthLong.coerceAtLeast(0L)
                    var got = 0L
                    var lastReportMs = System.currentTimeMillis()
                    var lastReportBytes = 0L
                    val buf = ByteArray(16384)
                    conn.inputStream.use { ins ->
                        FileOutputStream(tmpFile).use { fos ->
                            while (true) {
                                val r = ins.read(buf)
                                if (r <= 0) break
                                fos.write(buf, 0, r)
                                got += r
                                val now = System.currentTimeMillis()
                                val dt = now - lastReportMs
                                if (dt >= 250L) {
                                    val speed = ((got - lastReportBytes) * 1000L / dt.coerceAtLeast(1L)).coerceAtLeast(0L)
                                    lastReportMs = now
                                    lastReportBytes = got
                                    onProgress(
                                        state.copy(
                                            phase = "DOWNLOADING",
                                            channelLabel = label,
                                            downloadedBytes = got,
                                            totalBytes = total,
                                            speedBytesPerSec = speed,
                                            message = "正在自动下载新版 APK..."
                                        )
                                    )
                                }
                            }
                        }
                    }
                    if (total > 0L && got < total) {
                        error("文件未下完整 ($got / $total)")
                    }
                    if (!verifyApkSignatureZip(tmpFile)) {
                        error("APK 完整性校验失败，切换备用线路")
                    }
                    if (finalFile.exists()) finalFile.delete()
                    tmpFile.renameTo(finalFile)
                    state.copy(
                        phase = "READY",
                        channelLabel = label,
                        downloadedBytes = finalFile.length(),
                        totalBytes = finalFile.length(),
                        speedBytesPerSec = 0L,
                        message = "校验通过，正在拉起系统安装界面...",
                        readyApkPath = finalFile.absolutePath
                    )
                } finally {
                    conn.disconnect()
                }
            }
            if (res.isSuccess) {
                val done = res.getOrThrow()
                onProgress(done)
                return@withContext done
            } else {
                lastErr = res.exceptionOrNull()?.message ?: "下载中断"
                if (tmpFile.exists()) tmpFile.delete()
            }
        }

        val errState = state.copy(phase = "ERROR", message = "自动下载失败：$lastErr")
        onProgress(errState)
        errState
    }

    private fun verifyApkSignatureZip(file: File): Boolean {
        if (!file.exists() || file.length() < 100_000L) return false
        return runCatching {
            ZipFile(file).use { zf ->
                var hasManifest = false
                var hasMetaInf = false
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name == "AndroidManifest.xml") hasManifest = true
                    if (name.startsWith("META-INF/")) hasMetaInf = true
                    if (hasManifest && hasMetaInf) break
                }
                hasManifest && hasMetaInf
            }
        }.getOrDefault(false)
    }

    fun launchSystemInstaller(ctx: Context, apkPath: String): Boolean {
        return runCatching {
            val file = File(apkPath)
            if (!file.exists()) return false
            val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            } else {
                Uri.fromFile(file)
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

private fun formatMb(bytes: Long): String = String.format("%.2f MB", bytes / (1024.0 * 1024.0))

private fun formatSpeed(bps: Long): String = when {
    bps >= 1024 * 1024 -> String.format("%.2f MB/s", bps / (1024.0 * 1024.0))
    bps >= 1024 -> String.format("%.0f KB/s", bps / 1024.0)
    else -> "${bps} B/s"
}

@Composable
internal fun AutoUpdateDialog(
    state: AiUpdateUiState,
    autoCheckEnabled: Boolean,
    pcRelayHost: String,
    onToggleAutoCheck: (Boolean) -> Unit,
    onSavePcRelayHost: (String) -> Unit,
    onCheckAndDownloadNow: () -> Unit,
    onInstallNow: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var pcHostEdit by remember(pcRelayHost) { mutableStateOf(pcRelayHost) }
    val progress = if (state.totalBytes > 0L) {
        (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.90f),
            shape = RoundedCornerShape(18.dp),
            color = SurfaceDark
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "🔄 实时检查与自动更新",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    SmallChipButton("关闭", ChipIdleBg, onDismiss)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardDark)
                        .border(1.dp, BorderDark, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "当前版本：v${state.localVersionName} (${state.localVersionCode})",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (state.remoteVersionCode > 0) {
                        Text(
                            "最新版本：v${state.remoteVersionName} (${state.remoteVersionCode})",
                            color = AccentCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (state.channelLabel.isNotBlank()) {
                        Text("下载通道：${state.channelLabel}", color = TextSecondary, fontSize = 11.sp)
                    }
                    Text(state.message, color = TextSecondary, fontSize = 11.sp)

                    if (state.phase == "CHECKING") {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = AccentBlue,
                            trackColor = BorderDark
                        )
                    } else if (state.phase == "DOWNLOADING" || state.phase == "READY") {
                        LinearProgressIndicator(
                            progress = { if (state.phase == "READY") 1f else progress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = if (state.phase == "READY") AccentTeal else AccentBlue,
                            trackColor = BorderDark
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${formatMb(state.downloadedBytes)} / ${if (state.totalBytes > 0) formatMb(state.totalBytes) else "计算中"}",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                            Text(
                                if (state.phase == "READY") "100% · 校验通过" else "${(progress * 100).toInt()}% · ${formatSpeed(state.speedBytesPerSec)}",
                                color = AccentCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardDark)
                        .border(1.dp, BorderDark, RoundedCornerShape(12.dp))
                        .clickable { onToggleAutoCheck(!autoCheckEnabled) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("启动自动检查并自动下载", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("优先电脑局域网秒推，无电脑自动回退云端下载并拉起安装", color = TextSecondary, fontSize = 10.sp)
                    }
                    Switch(checked = autoCheckEnabled, onCheckedChange = onToggleAutoCheck)
                }

                OutlinedTextField(
                    value = pcHostEdit,
                    onValueChange = {
                        pcHostEdit = it
                        onSavePcRelayHost(it.trim())
                    },
                    label = { Text("电脑局域网推送地址（有电脑优先用，无电脑自动在线下）", fontSize = 11.sp) },
                    singleLine = true,
                    colors = darkFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AccentBlue)
                            .clickable(enabled = state.phase != "CHECKING" && state.phase != "DOWNLOADING") {
                                onCheckAndDownloadNow()
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            when (state.phase) {
                                "CHECKING" -> "检查中..."
                                "DOWNLOADING" -> "自动下载中..."
                                else -> "立即检查并自动下载"
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (state.phase == "READY" && state.readyApkPath.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .weight(0.7f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentTeal)
                                .clickable { onInstallNow(state.readyApkPath) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "立即安装",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

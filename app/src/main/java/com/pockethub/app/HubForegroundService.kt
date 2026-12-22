package com.pockethub.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class HubForegroundService : Service() {
    private var apiServer: ApiRelayServer? = null
    private var fileServer: FileHubServer? = null
    private var glueEngine: GlueAutomationEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var batteryJob: Job? = null
    private var lastTempAlertMs = 0L

    override fun onCreate() {
        super.onCreate()
        instance = this
        apiServer = ApiRelayServer(applicationContext)
        fileServer = FileHubServer(applicationContext)
        glueEngine = GlueAutomationEngine(applicationContext)
        PcInputSyncServer.start()
        RetroAiRelayServer.start()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketHub::KeepAlive").apply {
            setReferenceCounted(false)
            acquire()
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PocketHub::Wifi")?.apply {
            setReferenceCounted(false)
            acquire()
        }

        batteryJob = scope.launch {
            while (isActive) {
                val cfg = HubStore.loadConfig(applicationContext)
                val bat = NetworkUtils.getBatteryStatus(applicationContext)
                val now = System.currentTimeMillis()
                if (bat.tempC >= cfg.batteryAlertTempC && now - lastTempAlertMs > 15 * 60_000L) {
                    lastTempAlertMs = now
                    sendBatteryAlert("⚠️ 电池高温预警 ${bat.tempC}°C", "当前电量 ${bat.levelPct}%，建议暂时拔掉充电线防鼓包")
                }
                NetworkUtils.cleanupExpiredVaultFiles(applicationContext)
                HubStore.loadClips(applicationContext)
                delay(60_000L)
            }
        }
    }

    private fun sendBatteryAlert(title: String, msg: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chId = "pockethub_battery"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(chId, "24小时电池安全保护", NotificationManager.IMPORTANCE_HIGH))
        }
        val n = NotificationCompat.Builder(this, chId)
            .setSmallIcon(R.drawable.ic_stat_hub)
            .setContentTitle(title)
            .setContentText(msg)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(7099, n)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        applyStateFromConfig()
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        return START_STICKY
    }

    fun applyStateFromConfig() {
        val cfg = HubStore.loadConfig(this)
        if (cfg.apiEnabled) apiServer?.start(cfg.apiPort) else apiServer?.stop()
        if (cfg.fileEnabled) fileServer?.start(cfg.filePort) else fileServer?.stop()
        if (cfg.glueEnabled) glueEngine?.start() else glueEngine?.stop()
        PcInputSyncServer.stop()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    fun runGlueTaskNow(taskId: String) {
        glueEngine?.runTaskNow(taskId)
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "极客中枢后台保活", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val cfg = HubStore.loadConfig(this)
        val ip = NetworkUtils.getLocalIpAddress()
        val bat = NetworkUtils.getBatteryStatus(this)
        val active = mutableListOf<String>()
        if (cfg.apiEnabled) active.add("AI+剪贴板:${cfg.apiPort}")
        if (RetroAiRelayServer.isRunning()) active.add("极简AI中转:8787")
        if (cfg.glueEnabled) active.add("胶水")
        if (cfg.fileEnabled) active.add("文件库:${cfg.filePort}")
        val summary = "${active.joinToString(" | ").ifEmpty { "待命" }} · $ip · ${bat.tempC}°C"

        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else PendingIntent.FLAG_UPDATE_CURRENT
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), piFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hub)
            .setContentTitle("极客中枢 24h 运行中")
            .setContentText(summary)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    override fun onDestroy() {
        batteryJob?.cancel()
        apiServer?.stop()
        fileServer?.stop()
        glueEngine?.stop()
        RetroAiRelayServer.stop()
        runCatching { wakeLock?.release() }
        runCatching { wifiLock?.release() }
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "pockethub_service"
        private const val NOTIF_ID = 7001
        @Volatile
        var instance: HubForegroundService? = null

        fun sync(context: Context) {
            val cfg = HubStore.loadConfig(context)
            val anyOn = cfg.apiEnabled || cfg.glueEnabled || cfg.fileEnabled
            val intent = Intent(context, HubForegroundService::class.java)
            if (anyOn) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                instance?.applyStateFromConfig()
            } else {
                instance?.applyStateFromConfig()
                context.stopService(intent)
            }
        }
    }
}

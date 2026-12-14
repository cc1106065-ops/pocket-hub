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

class HubForegroundService : Service() {
    private var apiServer: ApiRelayServer? = null
    private var fileServer: FileHubServer? = null
    private var glueEngine: GlueAutomationEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        apiServer = ApiRelayServer(applicationContext)
        fileServer = FileHubServer(applicationContext)
        glueEngine = GlueAutomationEngine(applicationContext)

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
        val active = mutableListOf<String>()
        if (cfg.apiEnabled) active.add("AI中转:${cfg.apiPort}")
        if (cfg.glueEnabled) active.add("胶水引擎")
        if (cfg.fileEnabled) active.add("文件库:${cfg.filePort}")
        val summary = if (active.isEmpty()) "待命 · 局域网 $ip" else "${active.joinToString(" | ")} · $ip"

        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else PendingIntent.FLAG_UPDATE_CURRENT
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), piFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hub)
            .setContentTitle("极客中枢运行中")
            .setContentText(summary)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    override fun onDestroy() {
        apiServer?.stop()
        fileServer?.stop()
        glueEngine?.stop()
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

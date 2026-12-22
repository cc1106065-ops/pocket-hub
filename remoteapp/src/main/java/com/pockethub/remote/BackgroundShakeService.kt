package com.pockethub.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.math.sqrt

/**
 * 后台重甩唤醒服务：
 * - 当「极速远控」退到后台、用户正在使用其他软件时，持续低功耗监听加速度传感器
 * - 检测到一次「重甩」后，立刻将「极速远控」拉回前台，且完全保持离开前的原界面不变
 */
class BackgroundShakeService : Service(), SensorEventListener {

    companion object {
        private const val CHANNEL_ID = "pockethub_bg_shake"
        private const val NOTIF_ID = 2026

        @Volatile
        var isMainForeground: Boolean = false

        @Volatile
        var lastBgRecallAtMs: Long = 0L

        fun ensureStarted(context: Context) {
            runCatching {
                val appCtx = context.applicationContext
                val intent = Intent(appCtx, BackgroundShakeService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            }
        }
    }

    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var lastSampleMs: Long = 0L
    private var lastTriggerMs: Long = 0L
    private var foregroundStarted: Boolean = false

    override fun onCreate() {
        super.onCreate()
        ensureForeground()
        RetroAiRelayServer.start()
        runCatching {
            sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            accelSensor?.let { s ->
                sensorManager?.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        RetroAiRelayServer.start()
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { sensorManager?.unregisterListener(this) }
        RetroAiRelayServer.stop()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching { stopSelf() }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    private fun ensureForeground() {
        if (foregroundStarted) return
        val ok = runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "极速远控后台重甩唤醒",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(ch)
            }

            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getActivity(this, 0, openIntent, piFlags)

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                Notification.Builder(this)
            }
            // 使用系统内置单色小图标，避免老安卓(EMUI 5/8)因 adaptive-icon 触发 RemoteServiceException 闪退
            val notif = builder
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("极速远控 · AI中转(:8787)运行中")
                .setContentText("后台重甩唤醒 + 极简AI免Termux中转已就绪")
                .setContentIntent(pi)
                .setOngoing(true)
                .build()

            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            foregroundStarted = true
        }.isSuccess
        if (!ok && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { stopSelf() }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateRecall() {
        runCatching {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (v == null || !v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(70L, 255))
            } else {
                v.vibrate(70L)
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (isMainForeground) return
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val now = System.currentTimeMillis()
        if (now - lastSampleMs < 70L) return
        lastSampleMs = now

        val gx = event.values[0] / SensorManager.GRAVITY_EARTH
        val gy = event.values[1] / SensorManager.GRAVITY_EARTH
        val gz = event.values[2] / SensorManager.GRAVITY_EARTH
        val gForce = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()

        val prefs = getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("shake_switch_enabled", true)) return
        val baseThr = prefs.getFloat("shake_switch_g", 2.10f).coerceIn(1.35f, 3.8f)
        // 后台重甩阈值略高于前台，防止日常拿手机看别的软件时误触
        val bgThr = maxOf(baseThr + 0.35f, 2.35f)

        if (gForce >= bgThr && (now - lastTriggerMs) >= 1600L) {
            lastTriggerMs = now
            lastBgRecallAtMs = now
            vibrateRecall()
            runCatching {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                    putExtra("from_bg_shake", true)
                }
                startActivity(intent)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

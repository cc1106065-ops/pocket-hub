package com.pockethub.remote

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sqrt

class MainActivity : ComponentActivity(), SensorEventListener {
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var lastShakeAtMs: Long = 0L
    private var lastShakePeakMs: Long = 0L
    private var shakePeakCount: Int = 0
    private var lastSensorCheckMs: Long = 0L
    private var onShakeTriggered: (() -> Unit)? = null

    @Volatile
    private var shakeThresholdG: Float = 2.75f

    @Volatile
    private var isTabletModeActive: Boolean = false

    internal fun reloadShakeConfig() {
        val prefs = getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE)
        shakeThresholdG = prefs.getFloat("shake_switch_g", 2.10f).coerceIn(1.35f, 3.8f)
    }

    @Suppress("DEPRECATION")
    private fun vibrateMaxSwitch(toSunflower: Boolean) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (toSunflower) {
                    VibrationEffect.createWaveform(longArrayOf(0, 150, 55, 150), intArrayOf(0, 255, 0, 255), -1)
                } else {
                    VibrationEffect.createOneShot(240L, 255)
                }
                vibrator.vibrate(effect)
            } else {
                if (toSunflower) {
                    vibrator.vibrate(longArrayOf(0, 160, 60, 160), -1)
                } else {
                    vibrator.vibrate(250L)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        reloadShakeConfig()
        RemoteControlServer.initContext(this)
        RemoteControlServer.start()
        RemoteStreamServer.start()
        CloudSyncManager.init(this)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        setContent {
            val prefs = remember { getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
            val palette = remember { RemotePalette() }
            val scope = rememberCoroutineScope()

            // 0 = 极速滑板直输系统, 1 = 向日葵控屏, 2 = 平板光标, 3 = 全屏触摸板, 4 = 影音遥控
            var activeSystem by remember { mutableIntStateOf(prefs.getInt("active_system", 0).coerceIn(0, 1)) }
            var lastShakeBackSystem by remember { mutableIntStateOf(0) }
            var lanIp by remember { mutableStateOf(RemoteNetUtils.getLocalIpAddress()) }
            var updateTip by remember { mutableStateOf("") }

            fun switchSystem(target: Int) {
                if (activeSystem != 3 && target == 3) {
                    lastShakeBackSystem = if (activeSystem == 1) 1 else 0
                }
                activeSystem = target
                isTabletModeActive = (target == 2)
                if (target == 0 || target == 1) {
                    prefs.edit().putInt("active_system", target).apply()
                }
            }

            // 实体摇晃切换：影音/远控/向日葵 -> 全屏触摸板；全屏触摸板 -> 回到远控（或向日葵）
            onShakeTriggered = {
                if (activeSystem == 2) {
                    vibrateMaxSwitch(false)
                    switchSystem(0)
                    Toast.makeText(this@MainActivity, "📳 已甩动退出：平板光标模式", Toast.LENGTH_SHORT).show()
                } else if (prefs.getBoolean("shake_switch_enabled", true)) {
                    if (activeSystem == 3) {
                        val back = if (lastShakeBackSystem == 1) 1 else 0
                        vibrateMaxSwitch(back == 1)
                        switchSystem(back)
                        val tip = if (back == 1) "📳 已甩动回到：向日葵控屏" else "📳 已甩动回到：主远控"
                        Toast.makeText(this@MainActivity, tip, Toast.LENGTH_SHORT).show()
                    } else {
                        vibrateMaxSwitch(false)
                        switchSystem(3)
                        Toast.makeText(this@MainActivity, "📳 已甩动切至：全屏触摸板", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            LaunchedEffect(Unit) {
                while (true) {
                    lanIp = RemoteNetUtils.getLocalIpAddress()
                    delay(4_000L)
                }
            }

            fun checkUpdateNow() {
                updateTip = "正在检查更新..."
                Toast.makeText(this@MainActivity, "正在检查新版本（仅约 5MB）...", Toast.LENGTH_SHORT).show()
                scope.launch {
                    val res = RemoteSelfUpdater.checkLatest()
                    res.onSuccess { info ->
                        if (info.versionCode > BuildConfig.VERSION_CODE) {
                            Toast.makeText(this@MainActivity, "发现新版 v${info.versionName}，秒速下载中...", Toast.LENGTH_SHORT).show()
                            val dl = RemoteSelfUpdater.downloadAndInstall(this@MainActivity, info.apkUrl) { pct ->
                                updateTip = "下载中 $pct%"
                            }
                            dl.onFailure {
                                updateTip = ""
                                Toast.makeText(this@MainActivity, "下载失败，请稍后重试", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            updateTip = ""
                            Toast.makeText(this@MainActivity, "当前已是最新版 v${BuildConfig.VERSION_NAME}", Toast.LENGTH_SHORT).show()
                        }
                    }.onFailure {
                        updateTip = ""
                        Toast.makeText(this@MainActivity, "检查更新失败，请检查网络", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            when (activeSystem) {
                4 -> {
                    MediaRemoteView(
                        onBack = { switchSystem(0) }
                    )
                }
                3 -> {
                    FullScreenPcTouchpadView(
                        onExitToMain = { switchSystem(0) },
                        onSwitchToSunflower = { switchSystem(1) },
                        onSwitchToMedia = { switchSystem(4) }
                    )
                }
                2 -> {
                    TabletCursorModeView(
                        onExit = { switchSystem(0) }
                    )
                }
                1 -> {
                    SunflowerRemoteView(
                        p = palette,
                        lanIp = lanIp,
                        onSwitchToTouchpad = { switchSystem(0) },
                        onCheckUpdate = { checkUpdateNow() }
                    )
                }
                else -> {
                    TouchpadSyncView(
                        p = palette,
                        lanIp = lanIp,
                        onSwitchToSunflower = { switchSystem(1) },
                        onSwitchToTabletMode = { switchSystem(2) },
                        onSwitchToMedia = { switchSystem(4) },
                        onCheckUpdate = { checkUpdateNow() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reloadShakeConfig()
        accelSensor?.let { sensor ->
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val now = System.currentTimeMillis()
        if (now - lastSensorCheckMs < 60L) return
        lastSensorCheckMs = now
        val gx = event.values[0] / SensorManager.GRAVITY_EARTH
        val gy = event.values[1] / SensorManager.GRAVITY_EARTH
        val gz = event.values[2] / SensorManager.GRAVITY_EARTH
        val gForce = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
        // 5档灵敏度：1-3档(<=2.2G)单次甩动即触发，4-5档(>2.2G)需600ms内连续2次峰值防误触
        val effThr = shakeThresholdG.coerceIn(1.35f, 3.8f)
        val needPeaks = if (effThr > 2.25f) 2 else 1
        if (gForce >= effThr) {
            if (now - lastShakeAtMs < 1400L) return
            if (needPeaks <= 1) {
                shakePeakCount = 0
                lastShakeAtMs = now
                runOnUiThread { onShakeTriggered?.invoke() }
            } else if (now - lastShakePeakMs > 600L) {
                shakePeakCount = 1
                lastShakePeakMs = now
            } else if (now - lastShakePeakMs >= 100L) {
                shakePeakCount += 1
                lastShakePeakMs = now
                if (shakePeakCount >= 2) {
                    shakePeakCount = 0
                    lastShakeAtMs = now
                    runOnUiThread { onShakeTriggered?.invoke() }
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (isTabletModeActive) {
            Toast.makeText(this, "平板模式已锁死返回键 · 请甩一下手机退出", Toast.LENGTH_SHORT).show()
            return
        }
        super.onBackPressed()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

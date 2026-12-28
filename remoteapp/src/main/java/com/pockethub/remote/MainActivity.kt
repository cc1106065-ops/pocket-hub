package com.pockethub.remote

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
    private var awaitingShakeRelease: Boolean = false
    private var quietSinceMs: Long = 0L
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
        RetroAiRelayServer.start()
        CloudSyncManager.init(this)
        BackgroundShakeService.ensureStarted(this)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        setContent {
            val prefs = remember { getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
            val palette = remember { RemotePalette() }
            val scope = rememberCoroutineScope()

            // 0 = 极速滑板直输系统, 1 = 向日葵控屏, 2 = 平板光标, 3 = 全屏触摸板, 4 = 影音遥控
            var activeSystem by remember { mutableIntStateOf(prefs.getInt("active_system", 0).coerceIn(0, 1)) }
            var lastShakeBackSystem by remember { mutableIntStateOf(0) }
            var mediaEnteredAtMs by remember { mutableLongStateOf(0L) }
            var lanIp by remember { mutableStateOf(RemoteNetUtils.getLocalIpAddress()) }
            var updateTip by remember { mutableStateOf("") }
            var dlActive by remember { mutableStateOf(false) }
            var dlVersion by remember { mutableStateOf("") }
            var dlPct by remember { mutableIntStateOf(0) }
            var dlDoneBytes by remember { mutableStateOf(0L) }
            var dlTotalBytes by remember { mutableStateOf(0L) }

            fun switchSystem(target: Int) {
                if (activeSystem != 3 && target == 3) {
                    lastShakeBackSystem = if (activeSystem == 1) 1 else 0
                }
                if (target == 4) {
                    mediaEnteredAtMs = SystemClock.uptimeMillis()
                }
                activeSystem = target
                isTabletModeActive = (target == 2)
                if (target == 0 || target == 1) {
                    prefs.edit().putInt("active_system", target).apply()
                }
            }

            // 实体摇晃三界面循环：远控(0) -> 影音(4) -> 全屏板(3) -> 远控(0)
            onShakeTriggered = {
                if (activeSystem == 2) {
                    vibrateMaxSwitch(false)
                    switchSystem(0)
                    Toast.makeText(this@MainActivity, "📳 已甩动退出：平板光标模式", Toast.LENGTH_SHORT).show()
                } else if (prefs.getBoolean("shake_switch_enabled", true)) {
                    val chainSec = prefs.getInt("media_shake_chain_sec_v2", 2).coerceIn(1, 5)
                    val (next, tip) = when (activeSystem) {
                        0 -> 4 to "📳 影音遥控（${chainSec}秒内连摇进全屏触摸板）"
                        4 -> {
                            if (SystemClock.uptimeMillis() - mediaEnteredAtMs <= chainSec * 1000L) {
                                3 to "📳 连摇切至：全屏触摸板"
                            } else {
                                0 to "📳 已返回：主界面"
                            }
                        }
                        else -> 0 to "📳 已返回：主界面"
                    }
                    vibrateMaxSwitch(next == 3)
                    switchSystem(next)
                    Toast.makeText(this@MainActivity, tip, Toast.LENGTH_SHORT).show()
                }
            }

            LaunchedEffect(Unit) {
                while (true) {
                    lanIp = RemoteNetUtils.getLocalIpAddress()
                    delay(4_000L)
                }
            }

            fun checkUpdateNow() {
                if (dlActive) return
                updateTip = "正在检查更新..."
                Toast.makeText(this@MainActivity, "正在检查新版本（仅约 5MB）...", Toast.LENGTH_SHORT).show()
                scope.launch {
                    val res = RemoteSelfUpdater.checkLatest(this@MainActivity)
                    res.onSuccess { info ->
                        if (info.versionCode > BuildConfig.VERSION_CODE) {
                            dlVersion = info.versionName
                            dlPct = 0
                            dlDoneBytes = 0L
                            dlTotalBytes = 0L
                            dlActive = true
                            Toast.makeText(this@MainActivity, "发现新版 v${info.versionName}，后台下载中...", Toast.LENGTH_SHORT).show()
                            val dl = RemoteSelfUpdater.downloadAndInstall(this@MainActivity, info.apkUrl) { pct, done, total ->
                                dlPct = pct
                                dlDoneBytes = done
                                dlTotalBytes = total
                                updateTip = "下载中 $pct%"
                            }
                            dl.onSuccess {
                                dlActive = false
                                updateTip = ""
                            }.onFailure { err ->
                                dlActive = false
                                updateTip = ""
                                Toast.makeText(this@MainActivity, "下载失败：${err.message ?: "请稍后重试"}", Toast.LENGTH_LONG).show()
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

            Box(modifier = Modifier.fillMaxSize()) {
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

                // 悬浮在屏幕底部的纯展示下载进度条（完全不拦截触摸，底层界面可正常操作）
                if (dlActive) {
                    val doneMb = String.format(Locale.US, "%.2f", dlDoneBytes / (1024.0 * 1024.0))
                    val rightLabel = if (dlTotalBytes > 0L) {
                        val totalMb = String.format(Locale.US, "%.2f", dlTotalBytes / (1024.0 * 1024.0))
                        "$doneMb / $totalMb MB ($dlPct%)"
                    } else {
                        "$doneMb MB"
                    }
                    val frac = if (dlTotalBytes > 0L) (dlPct / 100f).coerceIn(0f, 1f) else 0.15f
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 22.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xCC0F172A))
                            .border(1.dp, Color(0x6638BDF8), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "正在下载新版 v$dlVersion",
                                color = Color(0xFFE0F2FE),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = rightLabel,
                                color = Color(0xFF38BDF8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(0x33FFFFFF))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(frac)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color(0xFF38BDF8))
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        BackgroundShakeService.isMainForeground = true
        // 每次返回前台确保远控与视频流服务存活（避免切后台/切网后服务线程退出导致必须清后台）
        RemoteControlServer.ensureStarted()
        RemoteStreamServer.ensureStarted()
        // 每次返回前台立即唤醒精确 3 秒功率/剩余时间刷新，绝不卡死
        LiveBatteryPower.notifyResume()
        // 若刚由后台重甩拉回前台，仅抑制 850ms 残余余震，保证原界面不被误切
        if (System.currentTimeMillis() - BackgroundShakeService.lastBgRecallAtMs < 1200L) {
            lastShakeAtMs = System.currentTimeMillis() + 450L
            awaitingShakeRelease = true
            quietSinceMs = 0L
        } else {
            awaitingShakeRelease = false
            quietSinceMs = 0L
        }
        reloadShakeConfig()
        accelSensor?.let { sensor ->
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        BackgroundShakeService.isMainForeground = false
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val now = System.currentTimeMillis()
        if (now - lastSensorCheckMs < 25L) return
        lastSensorCheckMs = now
        val gx = event.values[0] / SensorManager.GRAVITY_EARTH
        val gy = event.values[1] / SensorManager.GRAVITY_EARTH
        val gz = event.values[2] / SensorManager.GRAVITY_EARTH
        val gForce = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()

        // 迟滞回落防抖：上次重摇结束后需短暂回落到 1.45G 以下（或超过 650ms）才解锁下一次，
        // 既杜绝单次重摇余震误连击，又让 0.35s~2s 内的连续两次重摇 100% 灵敏响应！
        if (awaitingShakeRelease) {
            if (gForce < 1.45f) {
                if (quietSinceMs == 0L) {
                    quietSinceMs = now
                } else if (now - quietSinceMs >= 90L) {
                    awaitingShakeRelease = false
                    quietSinceMs = 0L
                }
            } else if (now - lastShakeAtMs >= 650L) {
                awaitingShakeRelease = false
                quietSinceMs = 0L
            } else {
                quietSinceMs = 0L
            }
        }

        val effThr = shakeThresholdG.coerceIn(1.35f, 3.8f)
        if (!awaitingShakeRelease && gForce >= effThr && (now - lastShakeAtMs) >= 340L) {
            lastShakeAtMs = now
            awaitingShakeRelease = true
            quietSinceMs = 0L
            runOnUiThread { onShakeTriggered?.invoke() }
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

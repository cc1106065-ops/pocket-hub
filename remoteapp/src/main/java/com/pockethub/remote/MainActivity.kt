package com.pockethub.remote

import android.content.Context
import android.os.Bundle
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        RemoteControlServer.start()
        RemoteStreamServer.start()
        CloudSyncManager.init(this)

        setContent {
            val prefs = remember { getSharedPreferences("remote_hub_prefs", Context.MODE_PRIVATE) }
            val palette = remember { RemotePalette() }
            val scope = rememberCoroutineScope()

            // 0 = 极速滑板直输系统, 1 = 向日葵同款远程控屏系统
            var activeSystem by remember { mutableIntStateOf(prefs.getInt("active_system", 0)) }
            var lanIp by remember { mutableStateOf(RemoteNetUtils.getLocalIpAddress()) }
            var updateTip by remember { mutableStateOf("") }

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

            fun switchSystem(target: Int) {
                activeSystem = target
                prefs.edit().putInt("active_system", target).apply()
            }

            if (activeSystem == 0) {
                TouchpadSyncView(
                    p = palette,
                    lanIp = lanIp,
                    onSwitchToSunflower = { switchSystem(1) },
                    onCheckUpdate = { checkUpdateNow() }
                )
            } else {
                SunflowerRemoteView(
                    p = palette,
                    lanIp = lanIp,
                    onSwitchToTouchpad = { switchSystem(0) },
                    onCheckUpdate = { checkUpdateNow() }
                )
            }
        }
    }
}

package com.pockethub.remote

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.mutableIntStateOf
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal data class LivePowerSnapshot(
    val pct: Int,
    val charging: Boolean,
    val full: Boolean,
    val watts: Float,
    val hasHardwareCurrent: Boolean,
    val etaMins: Int,
    val shortEtaText: String,
    val mediaBarText: String
)

internal object LiveBatteryPower {
    private const val DESIGN_CAPACITY_MAH = 4000f

    // 每次从后台返回前台时递增，强制重启精确 3 秒刷新循环并立刻采样一次
    val resumeTick = mutableIntStateOf(0)

    fun notifyResume() {
        resumeTick.intValue += 1
    }

    @Volatile
    private var lastValidMa: Float = -1f

    private val SYSFS_CURRENT_PATHS = arrayOf(
        "/sys/class/power_supply/battery/current_now",
        "/sys/class/power_supply/Battery/current_now",
        "/sys/class/power_supply/bms/current_now",
        "/sys/class/power_supply/battery/batt_current_now",
        "/sys/class/power_supply/battery/current_avg"
    )

    private val SYSFS_VOLTAGE_PATHS = arrayOf(
        "/sys/class/power_supply/battery/voltage_now",
        "/sys/class/power_supply/Battery/voltage_now",
        "/sys/class/power_supply/bms/voltage_now"
    )

    private fun readSysfsLong(paths: Array<String>): Long {
        for (p in paths) {
            try {
                val f = File(p)
                if (f.exists() && f.canRead()) {
                    val v = f.readText().trim().toLongOrNull()
                    if (v != null && v != 0L) return v
                }
            } catch (_: Throwable) {}
        }
        return 0L
    }

    private fun normalizeToMa(raw: Long): Float {
        val a = abs(raw)
        if (a == 0L || a == Int.MIN_VALUE.toLong()) return 0f
        return when {
            a in 15L..9_999L -> a.toFloat()
            a in 10_000L..15_000_000L -> a / 1000f
            else -> 0f
        }
    }

    private fun formatDur(totalMins: Int): String {
        val mClamped = totalMins.coerceAtLeast(1)
        if (mClamped < 60) return "${mClamped}分"
        val h = mClamped / 60
        val m = mClamped % 60
        return if (m == 0) "${h}小时" else "${h}小时${m}分"
    }

    fun sample(context: Context): LivePowerSnapshot {
        val appCtx = context.applicationContext
        val sticky = runCatching {
            appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = (sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1

        // 优先直接读 sysfs 实时电压（避开系统广播缓存延迟），读不到再回退广播电压
        val sysVoltRaw = readSysfsLong(SYSFS_VOLTAGE_PATHS)
        val voltMv = when {
            sysVoltRaw in 2500L..6000L -> sysVoltRaw.toInt()
            sysVoltRaw > 100_000L -> (sysVoltRaw / 1000L).toInt()
            else -> {
                val vRaw = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 3850) ?: 3850
                if (vRaw in 2500..6000) vRaw else if (vRaw > 100_000) vRaw / 1000 else 3850
            }
        }

        val pct = if (level >= 0) ((level * 100f) / scale.toFloat()).roundToInt().coerceIn(0, 100) else 50
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING
        val full = status == BatteryManager.BATTERY_STATUS_FULL || (charging && pct >= 100)

        // 优先直接读 sysfs 实时电流（华为 EMUI 上 BatteryManager 容易缓存十几秒不动），读不到再回退 BatteryManager
        var ma = normalizeToMa(readSysfsLong(SYSFS_CURRENT_PATHS))
        val bm = appCtx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        if (ma < 15f && bm != null) {
            val rawCur = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }.getOrDefault(0)
            if (rawCur != Int.MIN_VALUE) {
                ma = normalizeToMa(rawCur.toLong())
            }
        }

        val hasHw = ma >= 15f
        if (hasHw) {
            // 直接采用本次实时硬件电流，不做迟钝平滑，保证每 3 秒精准反映当前瞬时功耗
            lastValidMa = ma
        }
        val effMa = when {
            hasHw -> ma
            lastValidMa >= 15f -> lastValidMa
            else -> if (charging) 1100f else 380f
        }
        val watts = (effMa / 1000f) * (voltMv / 1000f)

        var remMah = DESIGN_CAPACITY_MAH * (pct / 100f)
        if (bm != null) {
            val chargeUah = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) }.getOrDefault(0)
            if (chargeUah in 50_000..15_000_000) {
                remMah = chargeUah / 1000f
            }
        }

        val wPrefix = if (hasHw || lastValidMa >= 15f) "" else "~"
        val wStr = String.format(Locale.US, "%s%.2fW", wPrefix, watts)

        return when {
            full -> LivePowerSnapshot(
                pct = 100, charging = true, full = true, watts = watts, hasHardwareCurrent = hasHw,
                etaMins = 0,
                shortEtaText = "已充满",
                mediaBarText = "100% · 已充满"
            )
            charging -> {
                val needMah = max(15f, DESIGN_CAPACITY_MAH - remMah)
                val mins = ((needMah / effMa) * 60f).roundToInt().coerceIn(2, 24 * 60)
                val dur = formatDur(mins)
                LivePowerSnapshot(
                    pct = pct, charging = true, full = false, watts = watts, hasHardwareCurrent = hasHw,
                    etaMins = mins,
                    shortEtaText = "$wStr · 约${dur}满",
                    mediaBarText = "充电 ${pct}% · $wStr · 约${dur}满"
                )
            }
            else -> {
                val mins = ((remMah / effMa) * 60f).roundToInt().coerceIn(1, 72 * 60)
                val dur = formatDur(mins)
                LivePowerSnapshot(
                    pct = pct, charging = false, full = false, watts = watts, hasHardwareCurrent = hasHw,
                    etaMins = mins,
                    shortEtaText = "$wStr · 剩$dur",
                    mediaBarText = "${pct}% · $wStr · 剩$dur"
                )
            }
        }
    }
}

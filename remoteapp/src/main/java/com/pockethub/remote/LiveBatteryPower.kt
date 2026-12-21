package com.pockethub.remote

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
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
    private var smoothMa: Float = -1f
    private val SYSFS_CURRENT_PATHS = arrayOf(
        "/sys/class/power_supply/battery/current_now",
        "/sys/class/power_supply/Battery/current_now",
        "/sys/class/power_supply/bms/current_now",
        "/sys/class/power_supply/battery/batt_current_now"
    )

    private fun readSysfsCurrentRaw(): Int {
        for (p in SYSFS_CURRENT_PATHS) {
            try {
                val f = File(p)
                if (f.exists() && f.canRead()) {
                    val txt = f.readText().trim()
                    val v = txt.toLongOrNull()
                    if (v != null && v != 0L) return v.toInt()
                }
            } catch (_: Throwable) {}
        }
        return 0
    }

    private fun normalizeToMa(raw: Int): Float {
        val a = abs(raw)
        if (a == 0 || a == Int.MIN_VALUE) return 0f
        return when {
            a in 15..9_999 -> a.toFloat()
            a in 10_000..15_000_000 -> a / 1000f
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
        val sticky = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = (sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val voltMvRaw = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 3850) ?: 3850
        val voltMv = if (voltMvRaw in 2500..6000) voltMvRaw else if (voltMvRaw > 100_000) voltMvRaw / 1000 else 3850

        val pct = if (level >= 0) ((level * 100f) / scale.toFloat()).roundToInt().coerceIn(0, 100) else 50
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING
        val full = status == BatteryManager.BATTERY_STATUS_FULL || (charging && pct >= 100)

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        var rawCur = 0
        if (bm != null) {
            rawCur = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }.getOrDefault(0)
            if (rawCur == Int.MIN_VALUE) rawCur = 0
        }
        var ma = normalizeToMa(rawCur)
        if (ma < 15f) {
            ma = normalizeToMa(readSysfsCurrentRaw())
        }

        val hasHw = ma >= 15f
        if (hasHw) {
            smoothMa = if (smoothMa <= 0f) ma else (smoothMa * 0.65f + ma * 0.35f)
        }
        val effMa = if (smoothMa >= 15f) smoothMa else (if (charging) 1100f else 380f)
        val watts = (effMa / 1000f) * (voltMv / 1000f)

        var remMah = DESIGN_CAPACITY_MAH * (pct / 100f)
        if (bm != null) {
            val chargeUah = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) }.getOrDefault(0)
            if (chargeUah in 50_000..15_000_000) {
                remMah = chargeUah / 1000f
            }
        }

        val wPrefix = if (hasHw) "" else "~"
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

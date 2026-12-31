package local.powerexempt.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.edit
import local.powerexempt.data.Ammeter
import local.powerexempt.data.Battery

/** 电池此刻的读数。系统对所有应用公开，不用权限，也不经过无线调试、Shizuku 或 root。 */
class BatteryReader(private val context: Context) {
    private val manager = context.getSystemService(BatteryManager::class.java)
    private val settings = context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
    private val ammeter = Ammeter(settings.getString(UNIT, null), settings.getInt(OUTFLOW, 0))

    @Synchronized
    fun read(): Battery? {
        // 不传接收器，系统会直接交出最近一次的电池广播。
        val now = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        fun value(name: String) = now.getIntExtra(name, Int.MIN_VALUE)
        val tenths = value(BatteryManager.EXTRA_TEMPERATURE)
        if (tenths == Int.MIN_VALUE || !now.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return null
        val status = when (value(BatteryManager.EXTRA_STATUS)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not-charging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            else -> ""
        }
        val health = when (value(BatteryManager.EXTRA_HEALTH)) {
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over-voltage"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "failure"
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            else -> ""
        }
        val plugged = value(BatteryManager.EXTRA_PLUGGED)
        val currentMa = current(status, unplugged = plugged == 0)
        return Battery(
            tenths / 10f,
            volts = (value(BatteryManager.EXTRA_VOLTAGE) / 1000f).takeIf { it in 2f..20f },
            chargeMah = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).takeIf { it > 0 }?.div(1000.0),
            currentMa = currentMa,
            // 安卓 14 起才有。
            cycles = value(BatteryManager.EXTRA_CYCLE_COUNT).takeIf { it > 0 },
            status = status,
            plug = if (plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS) "wireless" else "",
            health = health,
            draining = ammeter.draining,
        )
    }

    /** 没在充也没在放时电流接近零，没什么可看。 */
    private fun current(status: String, unplugged: Boolean): Int? {
        if (status != "charging" && status != "discharging") return null
        val unit = ammeter.unit
        val outflow = ammeter.outflow
        val size = ammeter.read(manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW), unplugged)
        if (ammeter.unit != unit) settings.edit { putString(UNIT, ammeter.unit) }
        if (ammeter.outflow != outflow) settings.edit { putInt(OUTFLOW, ammeter.outflow) }
        return size
    }

    private companion object {
        const val UNIT = "currentUnit"
        const val OUTFLOW = "currentOutflow"
    }
}

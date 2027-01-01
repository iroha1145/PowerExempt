package local.powerexempt.data

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** 电池此刻的读数，手机没给的留空。[status]、[plug]、[health] 用安卓历史记录里的写法。[currentMa] 只有大小，方向看 [state]。[draining] 是系统说在充电，电池其实还在掉电。 */
data class Battery(
    val celsius: Float, val volts: Float? = null, val chargeMah: Double? = null, val currentMa: Int? = null, val cycles: Int? = null,
    val status: String = "", val plug: String = "none", val health: String = "", val draining: Boolean = false,
) {
    val state: String
        get() = when (status) {
            "charging" -> (if (plug == "wireless") tr("无线充电中", "Charging wirelessly") else tr("充电中", "Charging")) + if (draining) tr("，仍在掉电", ", still draining") else ""
            "full" -> tr("已充满", "Fully charged")
            "not-charging" -> tr("未在充电", "Not charging")
            "discharging" -> tr("放电中", "Discharging")
            else -> ""
        }

    /** 系统认为电池不正常时才有。 */
    val trouble: String?
        get() = when (health) {
            "overheat" -> tr("系统提示电池过热", "System reports the battery is overheating")
            "cold" -> tr("系统提示电池过冷", "System reports the battery is too cold")
            "over-voltage" -> tr("系统提示电压过高", "System reports over-voltage")
            "dead", "failure" -> tr("系统提示电池故障", "System reports a battery fault")
            else -> null
        }
}

/**
 * 把系统给的瞬时电流换成毫安。安卓规定单位是微安，有的手机给的却是毫安，差一千倍，只能从大小看：
 * 这个数只在亮着屏时读，没接电源时整机都靠电池，不会只用不到 20 毫安，也不会用到 20 安。
 * 接着电源时进出电池的电流可以很小，小的数分不出单位，没认出来之前宁可不给。
 *
 * 正负号也各家不一：Pixel 充电为正，小米充电为负。没接电源时一定在放电，记下那时的正负号 [outflow]，
 * 接着电源还是同号，就是充进来的不够用，电池仍在掉电。
 */
class Ammeter(unit: String? = null, outflow: Int = 0) {
    var unit = unit
        private set

    /** 放电时读数的正负号，没认出来时是 0。 */
    var outflow = outflow
        private set

    /** 接着电源却在掉电。连着两次才算，免得一闪而过。 */
    val draining get() = drains >= 2
    private var small = 0
    private var drains = 0

    /** 没接电源时，连着几次是同一个正负号，本身也带正负号。 */
    private var streak = 0

    fun read(raw: Int, unplugged: Boolean): Int? {
        if (raw == Int.MIN_VALUE || raw == 0) {
            drains = 0
            return null
        }
        val size = abs(raw)
        when {
            size >= if (unplugged) UNSURE else SURELY_MICRO -> {
                unit = MICRO
                small = 0
            }
            // 刚拔线的一瞬间读数可能还没跟上，连着几次都小才算数。
            unplugged && size >= 20 -> if (++small >= 3) unit = MILLI
            else -> small = 0
        }
        val milliamps = when (unit) {
            MICRO -> (size / 1000.0).roundToInt()
            MILLI -> size
            else -> null
        }
        // 刚插拔的一瞬间，正负号也可能没跟上。
        streak = if (!unplugged) 0 else if (streak.sign == raw.sign) streak + raw.sign else raw.sign
        if (abs(streak) >= 3) outflow = raw.sign
        drains = if (!unplugged && raw.sign == outflow && milliamps != null && milliamps >= 20) drains + 1 else 0
        return milliamps
    }

    private companion object {
        const val MICRO = "uA"
        const val MILLI = "mA"
        const val UNSURE = 20_000

        /** 手机电池不会用 100 安去充。 */
        const val SURELY_MICRO = 100_000
    }
}

/** 一段连续的温度读数，时间递增。 */
class Warmth(val span: Span, val points: List<Pair<Long, Float>>)

/** 温度图上的一格：[low]、[high] 是这段时间里的最低和最高，[mean] 是按时间算的平均。 */
class Heat(val span: Span, val low: Float, val high: Float, val mean: Float) {
    val center get() = span.from + span.ms / 2
}

/** 短于这么久的一段画不出走势。 */
private const val MIN_WARMTH_MS = 60_000L

/** 能画出走势的几段。总共不到 3 个读数或不满 5 分钟就不画。 */
fun Timeline.warmths(): List<Warmth> = temps.filter { it.span.ms >= MIN_WARMTH_MS }
    .takeIf { runs -> runs.sumOf { it.points.size } >= 3 && runs.last().span.to - runs.first().span.from >= 5 * MIN_WARMTH_MS }.orEmpty()

/** 某一刻的温度：两次读数之间按直线估，最后一次读数之后保持不变。 */
private fun Warmth.celsiusAt(time: Long): Float {
    val after = points.indexOfFirst { it.first >= time }
    if (after < 0) return points.last().second
    if (after == 0) return points[0].second
    val (t0, v0) = points[after - 1]
    val (t1, v1) = points[after]
    return v0 + (v1 - v0) * ((time - t0).toFloat() / (t1 - t0))
}

/** 把这一段平分成 [parts] 格。 */
fun Warmth.heats(parts: Int): List<Heat> = (0 until parts).map { i ->
    val from = span.from + span.ms * i / parts
    val to = span.from + span.ms * (i + 1) / parts
    val inside = listOf(from to celsiusAt(from)) + points.filter { it.first > from && it.first < to } + (to to celsiusAt(to))
    val area = inside.zipWithNext { (t0, a), (t1, b) -> (a + b) / 2.0 * (t1 - t0) }.sum()
    Heat(Span(from, to), inside.minOf { it.second }, inside.maxOf { it.second }, (area / (to - from).coerceAtLeast(1)).toFloat())
}

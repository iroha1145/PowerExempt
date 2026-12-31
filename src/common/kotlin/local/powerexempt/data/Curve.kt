package local.powerexempt.data

import java.time.Instant
import java.time.ZoneId
import kotlin.math.hypot

private const val HOUR_MS = 3_600_000L

/** 头尾不满一格的，短于这个比例就并进旁边一格，免得两个点挤在一起。 */
private const val MIN_PART = 0.4

/** 电量图上的一格：[from]、[to] 是起止时状态栏的百分比，[low]、[high] 是这段时间里的最低和最高，[mid] 是正中间的电量。 */
class Stretch(val span: Span, val from: Int, val to: Int, val low: Float, val high: Float, val mid: Float) {
    val drop get() = from - to
    val center get() = span.from + span.ms / 2
}

/** 某一刻的电量：两次读数之间按直线算，最后一次读数之后保持不变。 */
fun Timeline.levelAt(time: Long): Float {
    val after = levels.indexOfFirst { it.first >= time }
    if (after < 0) return levels.last().second.toFloat()
    if (after == 0) return levels[0].second.toFloat()
    val (t0, v0) = levels[after - 1]
    val (t1, v1) = levels[after]
    return v0 + (v1 - v0) * ((time - t0).toFloat() / (t1 - t0).coerceAtLeast(1))
}

/** 某一刻状态栏上显示的百分比。 */
fun Timeline.shownAt(time: Long): Int? = (levels.lastOrNull { it.first <= time } ?: levels.firstOrNull())?.second

/** 按整点把全程分成每 [hours] 小时一格。 */
fun Timeline.windows(hours: Int, zone: ZoneId = ZoneId.systemDefault()): List<Stretch> {
    if (levels.isEmpty() || range.ms <= 0) return emptyList()
    val step = hours * HOUR_MS
    val midnight = Instant.ofEpochMilli(range.from).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
    val edges = generateSequence(midnight + ((range.from - midnight) / step + 1) * step) { it + step }.takeWhile { it < range.to }.toMutableList()
    if (edges.isNotEmpty() && edges.first() - range.from < step * MIN_PART) edges.removeAt(0)
    if (edges.isNotEmpty() && range.to - edges.last() < step * MIN_PART) edges.removeAt(edges.lastIndex)
    return (listOf(range.from) + edges + range.to).zipWithNext { from, to ->
        val start = shownAt(from)!!
        val end = shownAt(to)!!
        val mid = levelAt(from + (to - from) / 2)
        val inside = levels.filter { it.first in from..to }.map { it.second.toFloat() } + start.toFloat() + end.toFloat() + mid
        Stretch(Span(from, to), start, end, inside.min(), inside.max(), mid)
    }
}

/** 穿过每个点的圆滑曲线（Fritsch–Carlson 单调三次）：两点之间不会冒出数据里没有的起伏。 */
class Curve(val times: LongArray, val values: FloatArray) {
    /** 每个点处的斜率，单位是每毫秒多少个百分点。 */
    val slopes = FloatArray(times.size)

    init {
        val n = times.size
        if (n >= 2) {
            val secants = FloatArray(n - 1) { (values[it + 1] - values[it]) / (times[it + 1] - times[it]) }
            slopes[0] = secants[0]
            slopes[n - 1] = secants[n - 2]
            // 方向改变的地方是平的，其余地方不超过相邻两段的三倍。
            for (i in 1 until n - 1) slopes[i] = if (secants[i - 1] * secants[i] <= 0) 0f else (secants[i - 1] + secants[i]) / 2
            for (i in 0 until n - 1) limit(i, secants[i])
        }
    }

    private fun limit(i: Int, secant: Float) {
        if (secant == 0f) {
            slopes[i] = 0f
            slopes[i + 1] = 0f
            return
        }
        val size = hypot(slopes[i] / secant, slopes[i + 1] / secant)
        if (size > 3) {
            slopes[i] *= 3 / size
            slopes[i + 1] *= 3 / size
        }
    }

    fun valueAt(time: Long): Float {
        if (time <= times.first()) return values.first()
        if (time >= times.last()) return values.last()
        val i = times.indexOfLast { it <= time }
        val h = (times[i + 1] - times[i]).toFloat()
        val t = (time - times[i]) / h
        val u = 1 - t
        return values[i] * (1 + 2 * t) * u * u + slopes[i] * h * t * u * u + values[i + 1] * t * t * (3 - 2 * t) - slopes[i + 1] * h * t * t * u
    }
}

package local.powerexempt.data

import java.time.LocalDateTime
import java.time.ZoneId

/** 一段时间，毫秒时间戳。 */
data class Span(val from: Long, val to: Long) {
    val ms get() = to - from
    operator fun contains(time: Long) = time in from until to
    fun overlap(other: Span) = (minOf(to, other.to) - maxOf(from, other.from)).coerceAtLeast(0)
}

/** 历史里的一个事件：发生时刻、应用、名称。[uid] 为 -1 表示系统没有写。 */
class Event(val time: Long, val uid: Int, val name: String)

/** 持有得久、被系统单独记下的唤醒锁。[span] 从拿到锁算起。 */
class LongWakelock(val span: Span, val uid: Int, val name: String)

/** 系统等一个锁拿满这么久才写下开始的记录，所以实际开始要往前推。 */
private const val LONG_WAKELOCK_MS = 60_000L

/** 把处理器叫醒的硬件，按中断名归类。认不出的归到其他。 */
enum class WakeSource(private val zh: String, private val en: String, private vararg val marks: String) {
    Aborted("准备休眠时被打断", "Suspend aborted", "abort"),
    Wifi("Wi-Fi", "Wi-Fi", "wf_wake", "wlan", "wifi", "hif tx", "rx worker"),
    Bluetooth("蓝牙", "Bluetooth", "bt_", "bluetooth", "btif"),
    Timer("定时器", "Timer", "rtc", "alarmtimer", "timerfd"),
    Sensor("传感器和指纹", "Sensors & fingerprint", "sh_data", "sensor", "ssc", "fp_irq", "fp_wakesrc"),
    Modem("移动网络（基带）", "Mobile network (modem)", "approuter", "cldma", "dpmaif", "ccci", "modem", "rmnet", "qmi", "ipcrtr"),
    Display("屏幕", "Screen", "dpu", "dsi", "disp"),
    Other("其他硬件", "Other hardware");

    val label get() = tr(zh, en)

    companion object {
        fun of(name: String): WakeSource {
            val text = name.lowercase()
            return entries.firstOrNull { source -> source.marks.any { it in text } } ?: Other
        }
    }
}

/** 从电池历史还原的时间线。 */
class Timeline(
    val range: Span,
    /** 电量变化的时刻和状态栏百分比。 */
    val levels: List<Pair<Long, Int>>,
    /** 电量计读数，单位 mAh。 */
    private val charges: List<Pair<Long, Double>>,
    /** 处理器醒着的时段，含亮屏。 */
    val awake: List<Span>,
    val screen: List<Span>,
    val plugged: List<Span>,
    val wakes: List<Event>,
    /** 记在应用头上的唤醒。名称为空的是收到网络数据，安卓只在这种情况下留空。 */
    val appWakes: List<Event>,
    val screenOns: List<Event>,
    val wakelocks: List<LongWakelock>,
    /** 电池温度，关机时断开，各段按时间排好。 */
    val temps: List<Warmth> = emptyList(),
) {
    /** 连续熄屏满 10 分钟的时段，长的在前。 */
    val offSpans: List<Span> = buildList {
        var from = range.from
        for (on in screen) {
            if (on.from - from >= MIN_OFF_MS) add(Span(from, on.from))
            from = maxOf(from, on.to)
        }
        if (range.to - from >= MIN_OFF_MS) add(Span(from, range.to))
    }.sortedByDescending { it.ms }

    /** 熄屏但处理器醒着的时段。 */
    val awakeOff: List<Span> = awake.flatMap { span ->
        buildList {
            var from = span.from
            for (on in screen) {
                if (on.to <= from || on.from >= span.to) continue
                if (on.from > from) add(Span(from, on.from))
                from = on.to
            }
            if (from < span.to) add(Span(from, span.to))
        }
    }

    fun offMs(span: Span) = span.ms - screen.sumOf { it.overlap(span) }
    fun awakeOffMs(span: Span) = awakeOff.sumOf { it.overlap(span) }

    /** 熄屏时处理器从休眠里醒来的次数。本来就醒着、只是屏幕刚熄的不算；历史开头那一段不知道是不是刚醒，也不算。 */
    fun wakeCount(span: Span) = awake.count { run -> run.from in span && run.from > range.from && screen.none { run.from in it } }
    fun charged(span: Span) = plugged.any { it.overlap(span) > 0 }

    /** 一段时间掉了多少 mAh，两头按前后读数插值，中途充进去的不抵扣。没有读数时为空。 */
    fun discharge(span: Span): Double? {
        val from = chargeAt(span.from) ?: return null
        val to = chargeAt(span.to) ?: return null
        val between = charges.filter { it.first > span.from && it.first < span.to }.map { it.second }
        return (listOf(from) + between + to).zipWithNext { before, after -> (before - after).coerceAtLeast(0.0) }.sum()
    }

    private fun chargeAt(time: Long): Double? {
        val after = charges.indexOfFirst { it.first >= time }
        if (after == 0) return charges[0].second
        if (after < 0) return charges.lastOrNull()?.second
        val (t0, c0) = charges[after - 1]
        val (t1, c1) = charges[after]
        return c0 + (c1 - c0) * (time - t0) / (t1 - t0).coerceAtLeast(1)
    }

    private companion object {
        const val MIN_OFF_MS = 600_000L
    }
}

private val Line = Regex("""^\s*(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d)\.(\d+) (?:\(\s*\d+\) )?(.*)$""")

/** 安卓 13 到 15 只写离第一条过了多久，如 “+1h02m03s004ms (2) 098 …”，要靠 TIME 那行的钟点换算。 */
private val Elapsed = Regex("""^\s*(?:0|\+(?:(\d+)d)?(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?(?:(\d+)ms)?) \(\d+\) (.*)$""")
private val ClockTime = Regex("""TIME: (\d{4})-(\d\d)-(\d\d)-(\d\d)-(\d\d)-(\d\d)""")

/** 系统校准时钟时，记录常会倒退几毫秒到几秒。倒退得更多，就是有人把时间往回调了。 */
private const val CLOCK_SET_BACK_MS = 60_000L
private val Level = Regex("""^(\d{3}) """)
private val Token = Regex("""([+-]?)([\w]+)(?:=(?:([\w]+):)?(?:"([^"]*)"|(\S+)))?""")

/** 解析 dumpsys batterystats --history。安卓 16 起时间写到月日，年份取自 TIME 那行；更早的是相对时间，见 [Elapsed]。 */
internal fun parseHistory(lines: List<String>, zone: ZoneId = ZoneId.systemDefault()): Timeline? {
    var year = LocalDateTime.now(zone).year
    var month = 0
    val levels = mutableListOf<Pair<Long, Int>>()
    val charges = mutableListOf<Pair<Long, Double>>()
    val temps = mutableListOf<Warmth>()
    var warm = mutableListOf<Pair<Long, Float>>()
    var anchor: Pair<Long, Long>? = null
    val spans = mapOf("running" to mutableListOf<Span>(), "screen" to mutableListOf(), "plugged" to mutableListOf())
    val open = hashMapOf<String, Long>()
    val wakes = mutableListOf<Event>()
    val appWakes = mutableListOf<Event>()
    val screenOns = mutableListOf<Event>()
    val wakelocks = mutableListOf<LongWakelock>()
    val held = hashMapOf<Pair<Int, String>, Long>()
    var first = -1L
    var last = -1L
    fun release(key: Pair<Int, String>, time: Long) {
        held.remove(key)?.let { wakelocks += LongWakelock(Span(it - LONG_WAKELOCK_MS, time), key.first, key.second) }
    }
    fun close(name: String, time: Long) {
        open.remove(name)?.let { if (time > it) spans.getValue(name) += Span(it, time) }
    }
    fun cool(time: Long) {
        if (warm.isNotEmpty()) temps += Warmth(Span(warm.first().first, maxOf(time, warm.last().first)), warm)
        warm = mutableListOf()
    }
    fun millis(date: List<Int>) = LocalDateTime.of(date[0], date[1], date[2], date[3], date[4], date[5]).atZone(zone).toInstant().toEpochMilli()
    for (line in lines) {
        val m = Line.find(line)
        val old = if (m == null) Elapsed.find(line) ?: continue else null
        val body = m?.groupValues?.get(7) ?: old!!.groupValues[6]
        val clock = ClockTime.find(body)?.groupValues?.drop(1)?.map { it.toInt() }
        val time = if (m != null) {
            val now = m.groupValues.subList(1, 6).map { it.toInt() }
            if (clock != null) year = clock[0] else if (month == 12 && now[0] == 1) year++
            month = now[0]
            millis(listOf(year) + now) + m.groupValues[6].take(3).toLong()
        } else {
            val parts = old!!.groupValues.subList(1, 6).map { it.toLongOrNull() ?: 0 }
            val passed = (((parts[0] * 24 + parts[1]) * 60 + parts[2]) * 60 + parts[3]) * 1000 + parts[4]
            if (clock != null) anchor = millis(clock) to passed
            anchor?.let { (at, since) -> at + passed - since } ?: continue
        }
        if (time < last - CLOCK_SET_BACK_MS) {
            // 往回调过时间，前面的和后面的排不到一根时间轴上，只留后面的。
            listOf(levels, charges, wakes, appWakes, screenOns, wakelocks, temps, warm).forEach { it.clear() }
            spans.values.forEach { it.clear() }
            open.replaceAll { _, _ -> time }
            held.replaceAll { _, _ -> time + LONG_WAKELOCK_MS }
            first = time
        }
        if (first < 0) first = time
        val before = last
        last = time
        if (body.trim() == "START") {
            // 重启过，之前开着的都到此为止。
            open.keys.toList().forEach { close(it, time) }
            held.keys.toList().forEach { release(it, time) }
            // 关着机的那段不知道有多热，不能连过去。
            cool(before)
            continue
        }
        val level = Level.find(body) ?: continue
        val percent = level.groupValues[1].toInt()
        if (levels.lastOrNull()?.second != percent) levels += time to percent
        for (token in Token.findAll(body, level.range.last + 1)) {
            val (sign, name, owner, quoted, plain) = token.destructured
            val uid = if (owner.isEmpty()) -1 else parseUid(owner)
            when (name) {
                in spans -> if (sign == "-") close(name, time) else open.putIfAbsent(name, time)
                "charge" -> plain.toDoubleOrNull()?.let { charges += time to it }
                "temp" -> plain.toIntOrNull()?.let { warm += maxOf(time, (warm.lastOrNull()?.first ?: 0) + 1) to it / 10f }
                "wake_reason" -> wakes += Event(time, -1, quoted)
                "wakeupap" -> appWakes += Event(time, uid, quoted.substringAfter("alarm*:"))
                "screenwake" -> screenOns += Event(time, uid, quoted)
                "longwake" -> if (sign == "-") release(uid to quoted, time) else held[uid to quoted] = time
            }
        }
    }
    if (last <= first) return null
    open.keys.toList().forEach { close(it, last) }
    held.keys.toList().forEach { release(it, last) }
    cool(last)
    return Timeline(
        Span(first, last), levels, charges, spans.getValue("running"), spans.getValue("screen"), spans.getValue("plugged"), wakes, appWakes, screenOns,
        wakelocks.sortedByDescending { it.span.ms }, temps,
    )
}

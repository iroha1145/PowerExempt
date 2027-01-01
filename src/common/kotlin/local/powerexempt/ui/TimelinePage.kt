package local.powerexempt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt
import local.powerexempt.data.Event
import local.powerexempt.data.Report
import local.powerexempt.data.Span
import local.powerexempt.data.Timeline
import local.powerexempt.data.WakeSource
import local.powerexempt.data.clock
import local.powerexempt.data.count
import local.powerexempt.data.duration
import local.powerexempt.data.fineDuration
import local.powerexempt.data.mah
import local.powerexempt.data.percent
import local.powerexempt.data.plural
import local.powerexempt.data.shownAt
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val TOP = 6
private val Ceilings = listOf(0.1f, 0.25f, 0.5f, 1f)

/** 从电池历史还原的过程：电量怎么掉、熄屏时处理器什么时候醒着、谁把它叫醒。双栏时左边看过程，右边看原因。 */
@Composable
fun TimelinePage(report: Report, source: Source, ui: UiState, part: Part) {
    Needs(Extra.Timeline, report, source, ui)
    val timeline = source.timeline
    // 刷新后时间轴变了，之前选中的那段可能已经不在。
    LaunchedEffect(timeline) {
        if (timeline == null) return@LaunchedEffect
        if (ui.range !in timeline.offSpans) ui.range = null
        if (ui.moment?.let { it in timeline.range } == false) ui.moment = null
    }
    SubPage(
        ui, "timeline-$part", title = if (part.main) tr("时间线", "Timeline") else "", subtitle = if (part.main) sinceText(report) else "", largeTitle = part.main, bar = part.bar,
        actions = { if (part.actions) TopActions(source, ui) },
    ) {
        if (timeline == null) {
            if (part.main) item { Pending(source.awaits(Extra.Timeline), tr("未读到电池历史", "Couldn't read the battery history")) }
            return@SubPage
        }
        val span = ui.range ?: timeline.range
        if (part.main) {
            item("chart") { Course(timeline, span, ui) }
            if (timeline.offSpans.isNotEmpty()) item("off") { OffSpans(timeline, ui) }
        }
        if (part.rest) {
            item("wakes") { Wakes(timeline, span) }
            item("apps") { AppWakes(timeline, span, report, source, ui) }
            item("screens") { ScreenOns(timeline, span) }
            item("locks") { LongWakelocks(timeline, span, report) }
        }
    }
}

/** 统计从什么时候算起，知道那时的电量就写上。 */
fun sinceText(report: Report): String {
    val level = report.startLevel
    return tr("${clock(report.startedAt)} ${if (report.sinceUnplugged) "拔电起" else "起"}", "${if (report.sinceUnplugged) "Unplugged" else "Since"} ${clock(report.startedAt)}") + if (level == null) "" else tr(" · 起始 $level%", " · started at $level%")
}

/** 按需读取的数据还没到，或读不到。 */
@Composable
fun Pending(loading: Boolean, missing: String) = Section(null) {
    if (loading) {
        Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InfiniteProgressIndicator(size = 26.dp)
            Note(tr("读取中…", "Reading…"))
        }
    } else {
        Note(missing)
    }
}

private fun Span.label() = "${clock(from)} – ${clock(to)}"

/** 电量怎么掉的，下面几条和它共用一根时间轴。 */
@Composable
private fun Course(timeline: Timeline, span: Span, ui: UiState) = Section(null) {
    CourseTitle(timeline, span, ui)
    Gap(16.dp)
    LevelChart(timeline, ui) { HourAxis(timeline.range) }
    Gap(14.dp)
    Strips(timeline, span, ui)
    Gap(12.dp)
    CourseMetrics(timeline, span)
}

@Composable
private fun CourseTitle(timeline: Timeline, span: Span, ui: UiState) = Row(verticalAlignment = Alignment.CenterVertically) {
    val from = timeline.shownAt(span.from)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            if (from == null) tr("电量走势", "Battery level") else tr("电量 $from% → ${timeline.shownAt(span.to)}%", "Battery $from% → ${timeline.shownAt(span.to)}%"),
            style = tabularStyle(), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
        )
        Text("${span.label()} · ${duration(span.ms)}", style = tabularStyle(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp, lineHeight = 18.sp)
    }
    if (ui.range != null) Text(tr("查看全程", "Show all"), Modifier.link { ui.selectRange(null) }, color = LocalAppColors.current.foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun Strips(timeline: Timeline, span: Span, ui: UiState) {
    StripTitle(tr("亮屏", "Screen on"), duration(span.ms - timeline.offMs(span)))
    Strip(timeline.range, ui.range, timeline.screen, LocalAppColors.current.foreground, 10.dp)
    Gap(10.dp)
    StripTitle(tr("熄屏时处理器醒着", "Processor awake with the screen off"), duration(timeline.awakeOffMs(span)))
    Density(timeline.range, ui.range, timeline.awakeOff, LocalAppColors.current.background, 40.dp)
    if (timeline.plugged.isNotEmpty()) {
        Gap(10.dp)
        StripTitle(tr("充电时段", "Charging"), duration(timeline.plugged.sumOf { it.overlap(span) }))
        Strip(timeline.range, ui.range, timeline.plugged, LocalAppColors.current.components[1], 10.dp)
    }
    HourAxis(timeline.range)
}

@Composable
private fun CourseMetrics(timeline: Timeline, span: Span) = Metrics {
    val drained = timeline.discharge(span)
    Metric(if (drained == null) "—" else mah(drained), "mAh", if (timeline.charged(span)) tr("放电（充过电）", "Discharged (charged in between)") else tr("放电", "Discharged"))
    Metric(percent(timeline.awakeOffMs(span).toDouble(), timeline.offMs(span).toDouble()).removeSuffix("%"), "%", tr("熄屏时醒着", "Awake with screen off"))
    Metric(count(timeline.wakeCount(span)), tr("次", "times"), tr("醒来", "Woke up"))
}

@Composable
private fun StripTitle(name: String, value: String) = Row(Modifier.padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(name, Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
    Text(value, style = tabularStyle(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
}

/** 时段条：每个时段按真实长度画，不放大短的。 */
@Composable
private fun Strip(range: Span, selected: Span?, spans: List<Span>, color: Color, height: Dp) {
    val track = LocalAppColors.current.track
    val card = MiuixTheme.colorScheme.surfaceContainer
    Canvas(Modifier.padding(start = plotStart(), end = PlotEnd).fillMaxWidth().height(height).squircleClip(3.dp).background(track)) {
        for (span in spans) {
            val from = x(span.from, range)
            drawRect(color, Offset(from, 0f), Size(x(span.to, range) - from, size.height))
        }
        dim(range, selected, card)
    }
}

/** 醒着的片段只有几秒，逐个画看不见，所以每一小格画这段时间里醒着的比例。顶格是多少按最高的一格取整，标在左边。 */
@Composable
private fun Density(range: Span, selected: Span?, spans: List<Span>, color: Color, height: Dp) {
    val track = LocalAppColors.current.track
    val card = MiuixTheme.colorScheme.surfaceContainer
    val measurer = rememberTextMeasurer()
    val style = MiuixTheme.textStyles.footnote2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.sp, fontFeatureSettings = TabularFeature)
    Canvas(Modifier.padding(start = plotStart(), end = PlotEnd).fillMaxWidth().height(height)) {
        val step = 4.dp.toPx()
        val bins = (size.width / step).toInt().coerceAtLeast(1)
        val shares = binShares(range, spans, bins)
        val width = size.width / bins
        val top = Ceilings.firstOrNull { ceiling -> shares.all { it <= ceiling } } ?: 1f
        for (at in listOf(0f, size.height - 1.dp.toPx())) drawRect(track, Offset(0f, at), Size(size.width, 1.dp.toPx()))
        shares.forEachIndexed { i, share ->
            val tall = size.height * share / top
            if (tall > 0) drawRect(color, Offset(i * width, size.height - tall), Size(width - 1.dp.toPx(), tall))
        }
        dim(range, selected, card)
        val text = measurer.measure("${(top * 100).roundToInt()}%", style)
        drawText(text, topLeft = Offset(-9.dp.toPx() - text.size.width, -text.size.height / 2f + 2.dp.toPx()))
    }
}

/** 把 [range] 等分成 [bins] 格，算每格里 [spans] 占的比例。 */
fun binShares(range: Span, spans: List<Span>, bins: Int): FloatArray {
    val result = FloatArray(bins)
    val width = range.ms.toDouble() / bins
    for (span in spans) {
        val first = ((span.from - range.from) / width).toInt().coerceIn(0, bins - 1)
        val last = ((span.to - range.from) / width).toInt().coerceIn(0, bins - 1)
        for (i in first..last) {
            val from = range.from + i * width
            result[i] += ((minOf(span.to.toDouble(), from + width) - maxOf(span.from.toDouble(), from)).coerceAtLeast(0.0) / width).toFloat()
        }
    }
    return result
}

@Composable
internal fun HourAxis(range: Span) {
    val measurer = rememberTextMeasurer()
    val style = MiuixTheme.textStyles.footnote2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.sp, fontFeatureSettings = TabularFeature)
    val start = plotStart()
    val tick = measurer.measure("00:00", style).size
    val height = with(LocalDensity.current) { maxOf(14.dp, tick.height.toDp()) }
    Canvas(Modifier.padding(start = start, end = PlotEnd, top = 4.dp).fillMaxWidth().height(height)) {
        val zone = ZoneId.systemDefault()
        val hours = range.ms / 3_600_000.0
        val room = (size.width / maxOf(48.dp.toPx(), tick.width + 8.dp.toPx())).toInt().coerceAtLeast(2)
        // 不到两小时时整点可能一个也没有，改按分钟分。超过一天半时零点写日期，否则分不清是哪天。
        val step = (if (hours < 2) listOf(5, 10, 15, 30) else emptyList()).plus(listOf(1, 2, 3, 4, 6, 12, 24).map { it * 60 }).firstOrNull { hours * 60 / it <= room } ?: 0
        val day = Instant.ofEpochMilli(range.from).atZone(zone).toLocalDate()
        val days = (hours / 24 / room).toLong() + 1
        fun marked(at: ZonedDateTime) = if (step > 0) (at.hour * 60 + at.minute) % step == 0 else at.hour == 0 && at.minute == 0 && (at.toLocalDate().toEpochDay() - day.toEpochDay()) % days == 0L
        var at = Instant.ofEpochMilli(range.from).atZone(zone).withMinute(0).withSecond(0).withNano(0)
        var nextLeft = -start.toPx() / 2
        while (at.toInstant().toEpochMilli() < range.to) {
            val time = at.toInstant().toEpochMilli()
            if (time >= range.from && marked(at)) {
                val text = measurer.measure(if (hours > 36 && at.hour == 0 && at.minute == 0) tr("${at.dayOfMonth} 日", "${at.monthValue}/${at.dayOfMonth}") else clock(time), style)
                val left = x(time, range) - text.size.width / 2f
                if (left >= nextLeft && left + text.size.width <= size.width + PlotEnd.toPx()) {
                    drawText(text, topLeft = Offset(left, 0f))
                    nextLeft = left + text.size.width + 6.dp.toPx()
                }
            }
            at = if (step in 1..59) at.plusMinutes(step.toLong()) else at.plusHours(1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OffSpans(timeline: Timeline, ui: UiState) = Section(tr("连续熄屏 10 分钟以上（${timeline.offSpans.size} 段）", "Screen off for 10+ minutes (${timeline.offSpans.size})"), padding = PaddingValues(top = CardPadding, bottom = 8.dp)) {
    Note(tr("点一段，只看这段时间", "Tap a stretch to look at just that time"), Modifier.padding(horizontal = CardPadding).padding(bottom = 4.dp))
    val soft = MiuixTheme.colorScheme.onSurfaceVariantSummary
    for (span in timeline.offSpans.take(TOP)) {
        val selected = ui.range == span
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).squircleClip(14.dp)
                .background(if (selected) MiuixTheme.colorScheme.tertiaryContainer else Color.Transparent)
                .clickable { ui.selectRange(if (selected) null else span) }.semantics { this.selected = selected }
                .padding(horizontal = CardPadding - 8.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(span.label(), style = tabularStyle(), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                val awake = percent(timeline.awakeOffMs(span).toDouble(), span.ms.toDouble())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (part in listOf(duration(span.ms), tr("· 醒着 $awake", "· awake $awake"), tr("· 醒来 ${count(timeline.wakeCount(span))} 次", "· ${count(timeline.wakeCount(span))} ${plural(timeline.wakeCount(span), "wakeup")}"))) {
                        Text(part, style = tabularStyle(), color = soft, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
            val drained = timeline.discharge(span)
            when {
                timeline.charged(span) -> Note(tr("充过电", "Charged"))
                drained != null -> ValueWithUnit(mah(drained), "mAh", 16, 11)
            }
        }
    }
}

private fun List<Event>.within(span: Span) = filter { it.time in span }

@Composable
private fun Wakes(timeline: Timeline, span: Span) {
    val events = remember(timeline, span) { timeline.wakes.within(span) }
    Section(tr("硬件唤醒源（${count(events.size)} 次）", "Hardware wakeup sources (${count(events.size)})")) {
        if (events.isEmpty()) return@Section Note(tr("此期间无唤醒记录", "No wakeups recorded in this period"))
        val groups = events.groupBy { WakeSource.of(it.name) }.entries.sortedByDescending { it.value.size }
        for ((source, list) in groups) {
            val main = list.groupingBy { it.name }.eachCount().maxBy { it.value }.key
            RankRow(source.label, tr("${count(list.size)} 次", "${count(list.size)}×"), list.size.toDouble() / events.size, about = main, aboutMono = true)
        }
    }
}

@Composable
private fun AppWakes(timeline: Timeline, span: Span, report: Report, source: Source, ui: UiState) {
    val events = remember(timeline, span) { timeline.appWakes.within(span) }
    Section(tr("应用唤醒排行（${count(events.size)} 次）", "Top apps by wakeups (${count(events.size)})")) {
        if (events.isEmpty()) return@Section Note(tr("此期间无唤醒记录", "No wakeups recorded in this period"))
        val groups = events.groupBy { it.uid }.entries.sortedByDescending { it.value.size }
        val max = groups[0].value.size.toDouble()
        val shown = groups.take(TOP)
        val anyClickable = shown.any { (uid, _) -> report.apps.any { it.uid == uid } }
        for ((uid, list) in shown) {
            val main = list.groupingBy { it.name }.eachCount().maxBy { it.value }.key
            AppRankRow(
                report, source, ui, uid, tr("${count(list.size)} 次", "${count(list.size)}×"), list.size / max,
                about = main.ifEmpty { tr("网络数据唤醒", "Woken by network data") }, aboutMono = main.isNotEmpty(), reserveChevron = anyClickable,
            )
        }
    }
}

/** 点亮屏幕的原因，系统写的是“组件:原因”。 */
internal fun screenReason(name: String): String {
    val component = name.substringBefore(':').uppercase()
    val reason = name.substringAfter(':').uppercase()
    return when {
        "FINGERPRINT" in component || "FINGERPRINT" in reason -> tr("指纹", "Fingerprint")
        "BIOMETRIC" in reason -> tr("指纹或人脸", "Fingerprint or face")
        "FOLD" in reason || reason == "LID" -> tr("展开屏幕", "Unfolding")
        "PLUG" in reason -> tr("插拔充电器", "Charger plugged or unplugged")
        "DOUBLE_TAP" in reason -> tr("双击屏幕", "Double tap")
        "TAP" in reason -> tr("轻触屏幕", "Tap")
        "GESTURE" in reason -> tr("手势", "Gesture")
        "PICK" in reason || "LIFT" in reason || "MOTION" in reason -> tr("抬起手机", "Lift to wake")
        "NOTIFICATION" in reason -> tr("通知", "Notification")
        // 组件名 android.server.power 里也有 power，只能看原因。
        "POWER" in reason -> tr("电源键", "Power button")
        else -> name
    }
}

@Composable
private fun ScreenOns(timeline: Timeline, span: Span) {
    val events = remember(timeline, span) { timeline.screenOns.within(span) }
    if (events.isEmpty()) return
    Section(tr("亮屏原因（${count(events.size)} 次）", "Screen-on reasons (${count(events.size)})")) {
        events.groupingBy { screenReason(it.name) }.eachCount().entries.sortedByDescending { it.value }.take(TOP).forEach { (name, times) ->
            RankRow(name, tr("$times 次", "$times×"), times.toDouble() / events.size)
        }
    }
}

@Composable
private fun LongWakelocks(timeline: Timeline, span: Span, report: Report) {
    val locks = timeline.wakelocks.filter { it.span.overlap(span) > 0 }
    if (locks.isEmpty()) return
    Section(tr("长时唤醒锁（>1 分钟）", "Long wakelocks (over 1 min)")) {
        val max = locks[0].span.ms.toDouble()
        locks.take(TOP).forEach { RankRow(report.nameOf(it.uid), fineDuration(it.span.ms), it.span.ms / max, about = "${clock(it.span.from)} · ${wakelockName(it.name)}") }
    }
}

package local.powerexempt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import local.powerexempt.data.Battery
import local.powerexempt.data.Curve
import local.powerexempt.data.Report
import local.powerexempt.data.TagLevel
import local.powerexempt.data.Span
import local.powerexempt.data.Warmth
import local.powerexempt.data.clockIn
import local.powerexempt.data.count
import local.powerexempt.data.heats
import local.powerexempt.data.mah
import local.powerexempt.data.tr
import local.powerexempt.data.warmths
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val TEMPERATURE_SIZE = 54
private val PlotHeight = 88.dp

private val Steps = listOf(5, 10, 20, 50)

private class Reading(val value: String, val unit: String, val name: String)

private fun degrees(value: Float) = String.format(Locale.ROOT, "%.1f", value)

/** 电池此刻的温度，下面是这段统计里的走势和其他读数。手机没给的读数不占位置。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BatteryCard(battery: Battery, report: Report, source: Source, ui: UiState) = Section(tr("电池温度", "Battery temperature")) {
    Needs(Extra.Timeline, report, source, ui)
    LaunchedEffect(source) { source.watchBattery() }
    val spoken = listOf(tr("当前电池温度 ${degrees(battery.celsius)} 摄氏度", "Battery temperature now ${degrees(battery.celsius)} degrees Celsius"), battery.state, battery.trouble.orEmpty()).filter { it.isNotEmpty() }
    // 大字号时右边的状态放不下就换行，不挤掉温度。
    FlowRow(Modifier.fillMaxWidth().describe(spoken.joinToString(tr("，", ", "))), horizontalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.alignByBaseline().trimTop(TEMPERATURE_SIZE)) {
            Text(
                degrees(battery.celsius), Modifier.alignByBaseline(), style = tabularStyle(), fontSize = TEMPERATURE_SIZE.sp, lineHeight = TEMPERATURE_SIZE.sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp, maxLines = 1,
            )
            Text(
                tr("℃", "°C"), Modifier.alignByBaseline().padding(start = 4.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 20.sp, fontWeight = FontWeight.Medium,
            )
        }
        val trouble = battery.trouble
        if (trouble != null) {
            Pill(trouble, LocalAppColors.current.tag(TagLevel.Strong), LocalAppColors.current.tagFill(TagLevel.Strong), Modifier.alignByBaseline())
        } else if (battery.state.isNotEmpty()) {
            Note(battery.state, Modifier.alignByBaseline())
        }
    }
    val timeline = source.timeline
    val runs = remember(timeline) { timeline?.warmths().orEmpty() }
    if (runs.isNotEmpty()) {
        val range = Span(runs.first().span.from, runs.last().span.to)
        Gap(6.dp)
        TemperatureChart(runs, range)
        HourAxis(range)
        // 走势停在读历史的那一刻，之后更热或更凉了，不说清楚会像自相矛盾。
        val known = runs.flatMap { it.points }
        if (battery.celsius > known.maxOf { it.second } + 0.05f || battery.celsius < known.minOf { it.second } - 0.05f) {
            Note(tr("走势截至 ${clockIn(range.to, range)}，刷新后更新", "Trend as of ${clockIn(range.to, range)}. Refresh to update"), Modifier.padding(top = 6.dp))
        }
    } else if (timeline == null && source.awaits(Extra.Timeline)) {
        Box(Modifier.fillMaxWidth().height(PlotHeight), contentAlignment = Alignment.Center) { InfiniteProgressIndicator(size = 22.dp) }
    }
    val readings = listOfNotNull(
        battery.volts?.let { Reading(String.format(Locale.ROOT, "%.2f", it), "V", tr("电压", "Voltage")) },
        battery.currentMa?.let { Reading(count(it), "mA", tr("电流", "Current")) },
        battery.cycles?.let { Reading(count(it), tr("次", ""), tr("循环", "Cycles")) },
        battery.chargeMah?.let { Reading(mah(it), "mAh", tr("剩余电量", "Charge left")) },
        report.fullMah?.let { Reading(mah(it), "mAh", tr("满充容量", "Full-charge capacity")) },
    )
    if (readings.isEmpty()) return@Section
    // 三个以内一行，再多分两行。
    readings.chunked(if (readings.size > 3) (readings.size + 1) / 2 else 3).forEachIndexed { i, row ->
        Gap(if (i == 0) 14.dp else 8.dp)
        Metrics { row.forEach { Metric(it.value, it.unit, it.name) } }
    }
}

/** 样子和电量图一致：竖条是每段的高低范围，线是平均。最高、最低直接标在图上。关过机就断成几段。 */
@Composable
private fun TemperatureChart(runs: List<Warmth>, range: Span) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val start = plotStart()
    val parts = ((maxWidth - start - PlotEnd) / 13.dp).toInt().coerceIn(6, 48)
    val lines = remember(runs, parts) {
        runs.map { run ->
            val heats = run.heats((parts * run.span.ms.toDouble() / range.ms).roundToInt().coerceAtLeast(1))
            heats to Curve(
                longArrayOf(run.span.from, *heats.map { it.center }.toLongArray(), run.span.to),
                floatArrayOf(run.points.first().second, *heats.map { it.mean }.toFloatArray(), run.points.last().second),
            )
        }
    }
    val heats = lines.flatMap { it.first }
    val top = heats.maxBy { it.high }
    val bottom = heats.minBy { it.low }
    val colors = LocalAppColors.current
    val card = MiuixTheme.colorScheme.surfaceContainer
    val measurer = rememberTextMeasurer()
    val scale = MiuixTheme.textStyles.footnote2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.sp, fontFeatureSettings = TabularFeature)
    val mark = scale.copy(fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
    val highest = measurer.measure(tr("最高 ${degrees(top.high)}°", "High ${degrees(top.high)}°"), mark)
    val lowest = measurer.measure(tr("最低 ${degrees(bottom.low)}°", "Low ${degrees(bottom.low)}°"), mark)
    val line = with(LocalDensity.current) { highest.size.height.toDp() }
    // 上下取整到 5 度，至少隔开 10 度，温度没怎么变时线不会显得大起大落。
    val floor = floor(bottom.low / 5) * 5
    val ceiling = maxOf(ceil(top.high / 5) * 5, floor + 10)
    val degree = PlotHeight / (ceiling - floor)
    // 刻度最多四条，字再大也不能叠在一起。
    val step = Steps.firstOrNull { (ceiling - floor) / it <= 3 && degree * it.toFloat() >= line * 1.2f } ?: Steps.last()
    val marks = generateSequence(ceil(floor / step).toInt() * step) { it + step }.takeWhile { it <= ceiling }.toList()
    // 最高和最低的字放在竖条外侧，那里不会再有别的图形。离图的上下沿不够一行字高时，把缺的补上。
    val room = line + 6.dp
    val above = maxOf(room - degree * (ceiling - top.high), 7.dp)
    val below = maxOf(room - degree * (bottom.low - floor), 7.dp)
    val description = remember(runs, range) {
        val points = runs.flatMap { it.points }
        val hot = points.maxBy { it.second }
        val cold = points.minBy { it.second }
        tr("电池温度走势，${clockIn(range.from, range)} 到 ${clockIn(range.to, range)}。", "Battery temperature trend, ${clockIn(range.from, range)} to ${clockIn(range.to, range)}. ") +
            if (hot.second - cold.second < 1) tr("基本不变，约 ${degrees(hot.second)} 摄氏度", "Roughly steady at about ${degrees(hot.second)} degrees Celsius") else {
                tr("最高 ${degrees(hot.second)} 摄氏度，在 ${clockIn(hot.first, range)}；最低 ${degrees(cold.second)} 摄氏度，在 ${clockIn(cold.first, range)}", "High of ${degrees(hot.second)} degrees Celsius at ${clockIn(hot.first, range)}; low of ${degrees(cold.second)} degrees Celsius at ${clockIn(cold.first, range)}")
            }
    }
    Canvas(Modifier.fillMaxWidth().padding(start = start, end = PlotEnd).height(above + PlotHeight + below).describe(description)) {
        fun y(value: Float) = (above + degree * (ceiling - value)).toPx()
        for (value in marks) {
            val at = y(value.toFloat())
            drawLine(colors.track, Offset(0f, at), Offset(size.width, at), 1.dp.toPx())
            val text = measurer.measure("$value°", scale)
            drawText(text, topLeft = Offset(-9.dp.toPx() - text.size.width, at - text.size.height / 2f))
        }
        for (heat in heats) {
            if (heat.high - heat.low < 1) continue
            val at = x(heat.center, range)
            drawLine(colors.foreground.copy(alpha = 0.2f), Offset(at, y(heat.high)), Offset(at, y(heat.low)), 6.dp.toPx(), StrokeCap.Round)
        }
        for ((_, curve) in lines) {
            drawPath(path(curve, range) { y(it) }, colors.foreground, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val end = Offset(size.width, y(runs.last().points.last().second))
        drawCircle(card, 6.dp.toPx(), end)
        drawCircle(colors.foreground, 4.dp.toPx(), end)
        fun label(text: TextLayoutResult, at: Float, y: Float) {
            val left = (at - text.size.width / 2f).coerceIn(4.dp.toPx(), (size.width + PlotEnd.toPx() - text.size.width).coerceAtLeast(4.dp.toPx()))
            // 压在刻度线上时先垫一块底色。
            drawRect(card, Offset(left - 2.dp.toPx(), y), Size(text.size.width + 4.dp.toPx(), text.size.height.toFloat()))
            drawText(text, topLeft = Offset(left, y))
        }
        label(highest, x(top.center, range), y(top.high) - 4.dp.toPx() - highest.size.height)
        label(lowest, x(bottom.center, range), y(bottom.low) + 4.dp.toPx())
    }
}

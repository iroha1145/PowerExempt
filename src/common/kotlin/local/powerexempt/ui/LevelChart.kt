package local.powerexempt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt
import local.powerexempt.data.Curve
import local.powerexempt.data.Span
import local.powerexempt.data.Timeline
import local.powerexempt.data.Stretch
import local.powerexempt.data.clock
import local.powerexempt.data.duration
import local.powerexempt.data.tr
import local.powerexempt.data.windows
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 时间轴的左右留白，所有图共用，放大系统字体时给最长的刻度也留出空间。 */
@Composable
internal fun plotStart(): Dp = with(LocalDensity.current) { maxOf(36.dp, 27.sp.toDp() + 9.dp) }
val PlotEnd = 7.dp

private val ChartHeight = 190.dp
private val MinStep = 34.dp
private val Steps = listOf(1, 2, 3, 4, 6, 12, 24)

/** 电量图按整点分格。点一下看这段时间的读数，轴和下方的亮屏、唤醒图保持对齐。 */
@Composable
fun LevelChart(timeline: Timeline, ui: UiState, axis: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val start = plotStart()
    val width = maxWidth - start - PlotEnd
    val range = timeline.range
    if (width <= 0.dp || range.ms <= 0) return@BoxWithConstraints
    val hours = Steps.firstOrNull { width * (it * 3_600_000f / range.ms) >= MinStep } ?: Steps.last()
    val windows = remember(timeline, hours) { timeline.windows(hours) }
    if (windows.isEmpty()) return@BoxWithConstraints

    val density = LocalDensity.current
    val area = with(density) {
        Size((constraints.maxWidth - start.roundToPx() - PlotEnd.roundToPx()).coerceAtLeast(1).toFloat(), ChartHeight.roundToPx().toFloat())
    }
    val marks = remember(windows, area, density.density) { LevelMarks(range, windows, area, density.density) }
    val picked = ui.moment?.let { at -> windows.firstOrNull { at in it.span } }
    val annotate = picked == null && ui.range == null
    val steepest = if (annotate && windows.size > 2) windows.maxBy { it.drop.toDouble() / it.span.ms }.takeIf { it.drop > 1 } else null
    val measurer = rememberTextMeasurer()
    val scale = MiuixTheme.textStyles.footnote2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.sp, fontFeatureSettings = TabularFeature)
    val label = scale.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
    val last = if (annotate) measurer.measure("${windows.last().to}%", label) else null
    val lastBox = last?.let { marks.endBox(it.size.toSize()) }
    val fastest = steepest?.let { measurer.measure(tr("掉得最快", "Fastest drop"), label) }
    val spot = if (steepest != null && fastest != null) marks.spotFor(steepest, fastest.size.toSize(), lastBox) else null
    val tipBelow = width < 250.dp || density.fontScale > 1.15f
    val colors = LocalAppColors.current
    val card = MiuixTheme.colorScheme.surfaceContainer
    val line = colors.foreground
    val selected = ui.range
    val ring = when {
        picked != null -> windows.indexOf(picked) + 1
        selected == null -> marks.centers.lastIndex
        else -> null
    }
    val dots = remember(marks, ring) { marks.visibleDots(ring) }
    val description = remember(windows, steepest) {
        tr("电量图。", "Battery level chart. ") + windows.joinToString(tr("；", "; ")) {
            tr("${clock(it.span.from)} 到 ${clock(it.span.to)}，${it.from}% 到 ${it.to}%", "${clock(it.span.from)} to ${clock(it.span.to)}, ${it.from}% to ${it.to}%") + if (it === steepest) tr("，掉得最快", ", the fastest drop") else ""
        }
    }
    Column {
        Box(Modifier.fillMaxWidth().height(ChartHeight).padding(start = start, end = PlotEnd)) {
            Canvas(Modifier.matchParentSize().pointerInput(windows) {
                detectTapGestures { at ->
                    val hit = windowAt(range, windows, at.x, size.width)
                    ui.moment = if (hit == null || ui.moment?.let { it in hit.span } == true) null else hit.center
                }
            }.describe(description)) {
                for (level in marks.lines) {
                    val y = marks.y(level)
                    drawLine(colors.track, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    val text = measurer.measure("${level.roundToInt()}%", scale)
                    drawText(text, topLeft = Offset(-9.dp.toPx() - text.size.width, y - text.size.height / 2f))
                }
                for (window in windows) {
                    val x = x(window.center, range)
                    drawLine(line.copy(alpha = 0.2f), Offset(x, marks.y(window.high)), Offset(x, marks.y(window.low)), 7.dp.toPx(), StrokeCap.Round)
                }
                drawPath(path(marks.curve, range) { marks.y(it) }, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                for (index in dots) {
                    drawCircle(card, 6.5.dp.toPx(), marks.centers[index])
                    drawCircle(line, 4.5.dp.toPx(), marks.centers[index])
                }
                dim(range, selected, card, reach = 8.dp)
                if (ring != null) drawCircle(line, 8.5.dp.toPx(), marks.centers[ring], style = Stroke(2.dp.toPx()))
                if (last != null && lastBox != null) {
                    drawRect(card, lastBox.topLeft, lastBox.size)
                    drawText(last, topLeft = lastBox.topLeft)
                }
                if (fastest != null && spot != null) {
                    drawRect(card, spot, fastest.size.toSize())
                    drawText(fastest, topLeft = spot)
                }
            }
            if (picked != null && !tipBelow) {
                val share = (picked.center - range.from).toFloat() / range.ms
                Tip(picked, timeline, Modifier.above(share, marks.y(picked.mid), start))
            }
        }
        // 末端数字可伸到图底以下，按实际字框给时间轴让位。
        Gap(with(density) { maxOf(8.dp, ((lastBox?.bottom ?: 0f) - area.height).toDp() + 2.dp) })
        axis()
        Gap(6.dp)
        if (picked != null && tipBelow) {
            Tip(picked, timeline, Modifier.fillMaxWidth())
        } else {
            if (steepest != null && spot == null) {
                Note(tr("${clock(steepest.span.from)} – ${clock(steepest.span.to)} 掉得最快，下降 ${steepest.drop}%", "Fastest drop: ${clock(steepest.span.from)} – ${clock(steepest.span.to)}, down ${steepest.drop}%"))
            }
            Note(tr("竖条是每段的高低范围，点按看详情", "Bars show each stretch's high and low. Tap for details"))
        }
    }
}

/** 时间窗右端不包含在内，点在最右端的圆环时归入最后一格。 */
internal fun windowAt(range: Span, windows: List<Stretch>, x: Float, width: Int): Stretch? {
    if (width <= 0 || range.ms <= 0) return null
    val time = range.from + (range.ms * (x.toDouble() / width)).toLong().coerceIn(0, range.ms - 1)
    return windows.firstOrNull { time in it.span }
}

/** 穿过每格中点的曲线，头尾各补一个点，让线从真正的起点画到现在。 */
internal fun curveOf(range: Span, windows: List<Stretch>) = Curve(
    longArrayOf(range.from, *windows.map { it.center }.toLongArray(), range.to),
    floatArrayOf(windows.first().from.toFloat(), *windows.map { it.mid }.toFloatArray(), windows.last().to.toFloat()),
)

/** 图的下沿是多少电量：比最低的再低一点，取整十。 */
internal fun floorOf(windows: List<Stretch>) = ((windows.minOf { it.low } - 4) / 10).toInt().coerceAtLeast(0) * 10f

/** 某个电量离图顶多远，占图高的几分之几。 */
private fun levelShare(level: Float, floor: Float) = 1 - (level - floor) / (100 - floor)

/** 布局和绘制共用同一套像素坐标，窗口、密度或字号变化后重新计算。 */
internal class LevelMarks(
    private val range: Span, windows: List<Stretch>, private val area: Size, private val density: Float,
) {
    val curve = curveOf(range, windows)
    private val floor = floorOf(windows)
    val lines = (0..5).map { it * 20f }.filter { it >= floor }
    val centers = curve.times.indices.map { Offset(x(curve.times[it]), y(curve.values[it])) }
    private val gap = 4 * density

    private fun x(time: Long) = ((time - range.from).toDouble() / range.ms * area.width).toFloat()
    fun y(level: Float) = area.height * levelShare(level, floor)

    /** 头尾不满一格时，保留正在选中的点，再保留起止点。选中其他格、取消圆环时也要去重。 */
    fun visibleDots(ring: Int?): List<Int> {
        val order = listOfNotNull(ring, centers.lastIndex, 0) + (1 until centers.lastIndex)
        fun radius(i: Int) = if (i == ring) 9.5f else 6.5f
        val visible = mutableListOf<Int>()
        for (i in order) {
            if (visible.none { j -> (centers[i] - centers[j]).getDistance() < (radius(i) + radius(j)) * density }) visible += i
        }
        return visible
    }

    /** 折线段取两端的包围盒，陡降处也不会在采样点之间漏掉线段。 */
    private val marks = buildList {
        val steps = (area.width / density).toInt().coerceAtLeast(1)
        val pen = 1.5f * density
        var previous = centers.first()
        for (i in 1..steps) {
            val next = Offset(area.width * i / steps, y(curve.valueAt(range.from + range.ms * i / steps)))
            add(Rect(previous.x - pen, minOf(previous.y, next.y) - pen, next.x + pen, maxOf(previous.y, next.y) + pen))
            previous = next
        }
        for (window in windows) {
            val x = x(window.center)
            add(Rect(x, y(window.high), x, y(window.low)).inflate(3.5f * density))
        }
        for ((i, center) in centers.withIndex()) {
            val radius = (if (i == centers.lastIndex) 9.5f else 6.5f) * density
            add(Rect(center, radius))
        }
    }

    private fun band(left: Float, width: Float, avoid: Rect? = null): List<Rect> {
        fun nearby(r: Rect) = r.right > left - gap && r.left < left + width + gap
        return marks.filter(::nearby) + listOfNotNull(avoid?.takeIf(::nearby))
    }

    /** 优先在末端下方标出百分比。充电回升时检查上方，太远则只保留标题中已有的终点读数。 */
    fun endBox(text: Size): Rect? {
        if (text.width > area.width) return null
        val left = area.width + 5 * density - text.width
        val near = band(left, text.width)
        val end = centers.last().y
        val below = near.maxOf { it.bottom } + gap
        val above = near.minOf { it.top } - gap
        return when {
            below - end <= 24 * density -> Rect(Offset(left, below), text)
            above >= text.height && end - above <= 24 * density -> Rect(Offset(left, above - text.height), text)
            else -> null
        }
    }

    /** 尝试在竖条附近的上、下方放置说明，避开终点读数。上下都挤满时交由图下的文字行说明。 */
    fun spotFor(window: Stretch, text: Size, avoid: Rect? = null): Offset? {
        if (text.width > area.width) return null
        val at = x(window.center)
        val lefts = listOf(at - text.width / 2, at - gap, at + gap - text.width)
            .map { it.coerceIn(0f, area.width - text.width) }.distinct()
        val bands = lefts.associateWith { band(it, text.width, avoid) }
        val above = bands.map { (left, near) -> Offset(left, near.minOf { it.top } - gap - text.height) }.maxBy { it.y }
        if (above.y >= 0f) return above
        val below = bands.map { (left, near) -> Offset(left, near.maxOf { it.bottom } + gap) }.minBy { it.y }
        return below.takeIf { it.y + text.height <= area.height }
    }

    fun hits(at: Offset, text: Size) = marks.any { it.overlaps(Rect(at, text)) }
}

internal fun DrawScope.path(curve: Curve, range: Span, y: DrawScope.(Float) -> Float) = Path().apply {
    val times = curve.times
    val values = curve.values
    moveTo(x(times[0], range), y(values[0]))
    for (i in 0 until times.size - 1) {
        val third = (times[i + 1] - times[i]) / 3
        cubicTo(
            x(times[i] + third, range), y(values[i] + curve.slopes[i] * third), x(times[i + 1] - third, range),
            y(values[i + 1] - curve.slopes[i + 1] * third), x(times[i + 1], range), y(values[i + 1]),
        )
    }
}

/** 点中一段后的说明，底色和文字与卡片反过来。 */
@Composable
private fun Tip(window: Stretch, timeline: Timeline, modifier: Modifier) = Column(
    modifier.background(MiuixTheme.colorScheme.onSurface, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
) {
    val change = if (window.drop >= 0) tr("下降 ${window.drop}%", "Down ${window.drop}%") else tr("上升 ${-window.drop}%", "Up ${-window.drop}%")
    Text(change, style = tabularStyle(), color = MiuixTheme.colorScheme.surfaceContainer, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
    Text("${clock(window.span.from)} – ${clock(window.span.to)} · ${window.from}% → ${window.to}%", style = tabularStyle(), color = MiuixTheme.colorScheme.surfaceContainer, fontSize = 12.sp, lineHeight = 18.sp)
    val off = timeline.offMs(window.span)
    Text(tr("亮屏 ${duration(window.span.ms - off)} · 熄屏 ${duration(off)}", "Screen on ${duration(window.span.ms - off)} · off ${duration(off)}"), style = tabularStyle(), color = MiuixTheme.colorScheme.surfaceContainer, fontSize = 12.sp, lineHeight = 18.sp)
}

/** 放在点的上方，左右不出图；上面放不下就放到点的下面。 */
private fun Modifier.above(x: Float, y: Float, start: Dp) = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints(maxWidth = constraints.maxWidth + start.roundToPx()))
    val gap = 16.dp.roundToPx()
    val point = y.roundToInt()
    layout(constraints.maxWidth, constraints.maxHeight) {
        val left = (constraints.maxWidth * x - placeable.width / 2f).roundToInt().coerceIn(-start.roundToPx(), constraints.maxWidth - placeable.width)
        val top = if (point - gap >= placeable.height) point - gap - placeable.height else point + gap
        placeable.place(left, top.coerceIn(0, maxOf(0, constraints.maxHeight - placeable.height)))
    }
}

fun DrawScope.x(time: Long, range: Span) = ((time - range.from).toDouble() / range.ms * size.width).toFloat()

/** 选了一段时，其余部分盖一层卡片底色，压淡但仍看得见。[reach] 是图形会伸出画布多远，那部分也要盖住。 */
fun DrawScope.dim(range: Span, selected: Span?, color: Color, reach: Dp = 0.dp) {
    if (selected == null) return
    val veil = color.copy(alpha = 0.78f)
    val margin = reach.toPx()
    val tall = size.height + margin * 2
    drawRect(veil, Offset(-margin, -margin), Size(x(selected.from, range) + margin, tall))
    val end = x(selected.to, range)
    drawRect(veil, Offset(end, -margin), Size((size.width - end).coerceAtLeast(0f) + margin, tall))
}

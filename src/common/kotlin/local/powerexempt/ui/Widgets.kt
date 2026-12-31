package local.powerexempt.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.powerexempt.data.NONE
import local.powerexempt.data.Report
import local.powerexempt.data.Tag
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.theme.MiuixTheme

val PagePadding = 12.dp
val CardPadding = 18.dp
val CardRadius = 22.dp
val CardShape = RoundedCornerShape(CardRadius)

@Composable
fun SymbolIcon(
    symbol: VariableSymbol,
    description: String?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = MiuixTheme.colorScheme.onSurface,
) = Symbol(symbol, contentDescription = description, weight = SymbolWeights.Medium, tint = tint, modifier = modifier.size(size))

/**
 * 一组内容：标题写在卡片里面，这样卡片压在氛围色上时标题也看得清。
 * [floating] 的卡片略微透出底下的颜色。[onMore] 非空时标题右边带箭头，可点。
 */
@Composable
fun Section(
    title: String?,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(CardPadding),
    floating: Boolean = false,
    onMore: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Card(
    modifier.lifted(if (floating) Level.Floating else Level.Card, CardShape).fillMaxWidth(), cornerRadius = CardRadius, insideMargin = PaddingValues(),
    colors = CardDefaults.defaultColors(color = if (floating) LocalAppColors.current.floatingCard else MiuixTheme.colorScheme.surfaceContainer),
) {
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        if (title != null) {
            Row(
                Modifier.fillMaxWidth().then(if (onMore != null && onClick == null) Modifier.clickable(onClick = onMore) else Modifier)
                    .padding(start = CardPadding, end = CardPadding, top = padding.calculateTopPadding(), bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                if (onMore != null) Chevron()
            }
        }
        val side = padding.calculateLeftPadding(LayoutDirection.Ltr)
        Column(
            Modifier.padding(start = side, end = side, top = if (title == null) padding.calculateTopPadding() else 0.dp, bottom = padding.calculateBottomPadding()),
            content = content,
        )
    }
}

/** 标题栏上的按钮。 */
@Composable
fun BarButton(symbol: VariableSymbol, description: String, tint: Color = MiuixTheme.colorScheme.onSurface, onClick: () -> Unit) =
    GlassIconButton(onClick = onClick) { SymbolIcon(symbol, description, tint = tint) }

@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, style = tabularStyle(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    fontSize = 13.sp, lineHeight = 19.5.sp,
)

/** 极客向的系统标识、包名、进程名和规则原文：用等宽小字与中文正文拉开层级。 */
@Composable
fun MonoNote(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) = Text(
    text, modifier, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontFamily = FontFamily.Monospace,
    fontSize = 11.5.sp, lineHeight = 16.5.sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Subhead(text: String, modifier: Modifier = Modifier, first: Boolean = false) = Text(
    text, modifier.padding(top = if (first) 0.dp else 14.dp, bottom = 4.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp,
)

@Composable
fun Hairline(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(0.5.dp).background(LocalAppColors.current.track))

/** 左边名称、右边数值的一行。[dot] 是图例色点，[mono] 用于包名和进程名，[detail] 是数值左侧的次要说明（窄屏大字号放不下时自动折到名称下方）。 */
@Composable
fun ValueRow(
    name: String, value: String, modifier: Modifier = Modifier, dot: Color? = null, mono: Boolean = false, bold: Boolean = false,
    detail: String? = null, valueWidth: Dp = Dp.Unspecified, onClick: (() -> Unit)? = null,
) {
    val rowModifier = modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 7.dp)
    if (detail == null) {
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) Dot(dot)
            Text(
                name, Modifier.weight(1f), fontFamily = if (mono) FontFamily.Monospace else null,
                fontSize = if (mono) 12.5.sp else 14.5.sp, lineHeight = if (mono) 18.sp else 20.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (mono) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
            )
            Text(
                value,
                if (valueWidth != Dp.Unspecified) Modifier.widthIn(min = valueWidth) else Modifier,
                style = tabularStyle(), color = MiuixTheme.colorScheme.onSurface,
                fontSize = 14.sp, lineHeight = 20.sp,
                fontWeight = if (bold || valueWidth != Dp.Unspecified) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.End, maxLines = 1,
            )
        }
        return
    }
    Layout(
        modifier = rowModifier,
        content = {
            Text(
                name, fontFamily = if (mono) FontFamily.Monospace else null,
                fontSize = if (mono) 12.5.sp else 14.5.sp, lineHeight = if (mono) 18.sp else 20.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (mono) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
            )
            Text(
                detail, style = tabularStyle(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.5.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                value,
                if (valueWidth != Dp.Unspecified) Modifier.widthIn(min = valueWidth) else Modifier,
                style = tabularStyle(), color = MiuixTheme.colorScheme.onSurface,
                fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End, maxLines = 1,
            )
            if (dot != null) Dot(dot)
        },
    ) { children, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = 12.dp.roundToPx()
        val dotPlaceable = children.getOrNull(3)?.measure(loose)
        val start = if (dotPlaceable == null) 0 else dotPlaceable.width + gap
        val contentWidth = (width - start).coerceAtLeast(0)
        val valPlaceable = children[2].measure(loose.copy(maxWidth = contentWidth))
        val detailIntrinsic = children[1].maxIntrinsicWidth(Constraints.Infinity)
        val nameIntrinsic = children[0].maxIntrinsicWidth(Constraints.Infinity)
        val inlineNameRoom = contentWidth - valPlaceable.width - detailIntrinsic - gap * 2
        val inline = inlineNameRoom > 0 && (nameIntrinsic <= inlineNameRoom || inlineNameRoom >= contentWidth * 38 / 100)
        if (inline) {
            val detailPlaceable = children[1].measure(loose.copy(maxWidth = detailIntrinsic))
            val namePlaceable = children[0].measure(loose.copy(maxWidth = inlineNameRoom))
            val height = maxOf(namePlaceable.height, detailPlaceable.height, valPlaceable.height, dotPlaceable?.height ?: 0)
            layout(width, height) {
                dotPlaceable?.placeRelative(0, (height - dotPlaceable.height) / 2)
                namePlaceable.placeRelative(start, (height - namePlaceable.height) / 2)
                val valX = width - valPlaceable.width
                detailPlaceable.placeRelative(valX - gap - detailPlaceable.width, (height - detailPlaceable.height) / 2)
                valPlaceable.placeRelative(valX, (height - valPlaceable.height) / 2)
            }
        } else {
            val topNameRoom = (contentWidth - valPlaceable.width - gap).coerceAtLeast(0)
            val namePlaceable = children[0].measure(loose.copy(maxWidth = topNameRoom))
            val detailPlaceable = children[1].measure(loose.copy(maxWidth = contentWidth))
            val topHeight = maxOf(namePlaceable.height, valPlaceable.height, dotPlaceable?.height ?: 0)
            val vGap = 2.dp.roundToPx()
            layout(width, topHeight + vGap + detailPlaceable.height) {
                dotPlaceable?.placeRelative(0, (topHeight - dotPlaceable.height) / 2)
                namePlaceable.placeRelative(start, (topHeight - namePlaceable.height) / 2)
                valPlaceable.placeRelative(width - valPlaceable.width, (topHeight - valPlaceable.height) / 2)
                detailPlaceable.placeRelative(start, topHeight + vGap)
            }
        }
    }
}

/** 排行里的一行：名称、主数值与可选副列 [detail]，下面一条按 [fraction] 画的细条。[icon] 是行首的应用图标，[about] 是条下的小字。 */
@Composable
fun RankRow(
    name: String, value: String, fraction: Double, color: Color = LocalAppColors.current.foreground, icon: (@Composable () -> Unit)? = null,
    detail: String? = null, detailWidth: Dp = Dp.Unspecified, about: String? = null, mono: Boolean = false, aboutMono: Boolean = false,
    reserveChevron: Boolean = false, onClick: (() -> Unit)? = null,
) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    icon?.invoke()
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RankRowHeader(name, value, detail, detailWidth, mono, hasChevron = onClick != null, reserveChevron = reserveChevron)
        SegmentBar(listOf(fraction to color), fraction = fraction, height = 4.dp)
        if (about != null) {
            if (aboutMono) {
                MonoNote(about, maxLines = 1)
            } else {
                Text(about, style = tabularStyle(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RankRowHeader(
    name: String, value: String, detail: String?, detailWidth: Dp, mono: Boolean, hasChevron: Boolean, reserveChevron: Boolean,
) {
    if (detail == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                name, Modifier.weight(1f), fontFamily = if (mono) FontFamily.Monospace else null,
                fontSize = if (mono) 12.5.sp else 14.5.sp, lineHeight = if (mono) 18.sp else 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(value, style = tabularStyle(), color = MiuixTheme.colorScheme.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (hasChevron) Chevron() else if (reserveChevron) Spacer(Modifier.size(16.dp))
        }
        return
    }
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Text(
                name, fontFamily = if (mono) FontFamily.Monospace else null,
                fontSize = if (mono) 12.5.sp else 14.5.sp, lineHeight = if (mono) 18.sp else 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(value, style = tabularStyle(), color = MiuixTheme.colorScheme.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                detail,
                if (detailWidth != Dp.Unspecified) Modifier.widthIn(min = detailWidth) else Modifier,
                style = tabularStyle(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.5.sp, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (hasChevron) Chevron() else if (reserveChevron) Spacer(Modifier.size(16.dp))
        },
    ) { children, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = 8.dp.roundToPx()
        val endPlaceable = children.getOrNull(3)?.measure(loose)
        val endSpace = if (endPlaceable == null) 0 else endPlaceable.width + gap
        val valPlaceable = children[1].measure(loose.copy(maxWidth = (width - endSpace).coerceAtLeast(0)))
        val minDetail = if (detailWidth != Dp.Unspecified) detailWidth.roundToPx() else 0
        val detailTarget = maxOf(children[2].maxIntrinsicWidth(Constraints.Infinity), minDetail)
        val nameIntrinsic = children[0].maxIntrinsicWidth(Constraints.Infinity)
        val inlineNameRoom = width - endSpace - valPlaceable.width - detailTarget - gap * 2
        val inline = inlineNameRoom > 0 && (nameIntrinsic <= inlineNameRoom || inlineNameRoom >= width * 35 / 100)
        if (inline) {
            val detailPlaceable = children[2].measure(loose.copy(minWidth = minDetail.coerceAtMost(detailTarget), maxWidth = detailTarget))
            val namePlaceable = children[0].measure(loose.copy(maxWidth = inlineNameRoom))
            val height = maxOf(namePlaceable.height, valPlaceable.height, detailPlaceable.height, endPlaceable?.height ?: 0)
            layout(width, height) {
                namePlaceable.placeRelative(0, (height - namePlaceable.height) / 2)
                val endX = width - (endPlaceable?.width ?: 0)
                endPlaceable?.placeRelative(endX, (height - endPlaceable.height) / 2)
                val detailRight = if (endPlaceable == null) width else endX - gap
                val detailX = detailRight - detailPlaceable.width
                detailPlaceable.placeRelative(detailX, (height - detailPlaceable.height) / 2)
                valPlaceable.placeRelative(detailX - gap - valPlaceable.width, (height - valPlaceable.height) / 2)
            }
        } else {
            val topNameRoom = (width - endSpace - valPlaceable.width - gap).coerceAtLeast(0)
            val namePlaceable = children[0].measure(loose.copy(maxWidth = topNameRoom))
            val detailPlaceable = children[2].measure(loose.copy(maxWidth = width))
            val topHeight = maxOf(namePlaceable.height, valPlaceable.height, endPlaceable?.height ?: 0)
            val vGap = 2.dp.roundToPx()
            layout(width, topHeight + vGap + detailPlaceable.height) {
                namePlaceable.placeRelative(0, (topHeight - namePlaceable.height) / 2)
                val endX = width - (endPlaceable?.width ?: 0)
                endPlaceable?.placeRelative(endX, (topHeight - endPlaceable.height) / 2)
                val valRight = if (endPlaceable == null) width else endX - gap
                valPlaceable.placeRelative(valRight - valPlaceable.width, (topHeight - valPlaceable.height) / 2)
                detailPlaceable.placeRelative(0, topHeight + vGap)
            }
        }
    }
}

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) = Box(modifier.size(size).background(color, CircleShape))

/** 分段条。各段按数值占比排列，整体长度是轨道的 [fraction]；太小的段不放大，只是看不见。 */
@Composable
fun SegmentBar(
    segments: List<Pair<Double, Color>>,
    modifier: Modifier = Modifier,
    fraction: Double = 1.0,
    height: Dp = 10.dp,
    radius: Dp = height / 2,
    track: Color = LocalAppColors.current.track,
) = Box(modifier.fillMaxWidth().height(height).background(track, RoundedCornerShape(radius))) {
    val visible = segments.filter { it.first > 0 }
    val length = fraction.coerceIn(0.0, 1.0).toFloat()
    if (visible.isEmpty() || length <= 0f) return@Box
    Row(Modifier.fillMaxWidth(length).fillMaxHeight().clip(RoundedCornerShape(radius)), horizontalArrangement = Arrangement.spacedBy(if (height > 6.dp) 2.dp else 1.dp)) {
        for ((value, color) in visible) Box(Modifier.weight(value.toFloat()).fillMaxHeight().background(color))
    }
}

/** 先给每个指标留足数字、单位和标题的宽度，三项放不下时改成两行或三行。 */
@Composable
internal fun Metrics(content: @Composable () -> Unit) = Layout(content = content, modifier = Modifier.fillMaxWidth()) { children, constraints ->
    val width = constraints.maxWidth
    val gap = 8.dp.roundToPx()
    val natural = children.map { it.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(width) }
    // 从右向左装行，窄屏时优先让首项「放电」独占一行。
    val rows = mutableListOf<IntRange>()
    var end = children.lastIndex
    while (end >= 0) {
        var start = end
        var used = natural[end]
        while (start > 0 && used + gap + natural[start - 1] <= width) {
            used += gap + natural[--start]
        }
        rows.add(0, start..end)
        end = start - 1
    }
    val lines = rows.map { row ->
        val available = width - gap * (row.count() - 1)
        val equal = row.all { natural[it] <= available / row.count() }
        val extra = if (equal) available else available - row.sumOf { natural[it] }
        row.mapIndexed { i, index ->
            val share = extra * (i + 1) / row.count() - extra * i / row.count()
            children[index].measure(Constraints.fixedWidth(if (equal) share else natural[index] + share))
        }
    }
    val heights = lines.map { line -> line.maxOf { it.height } }
    layout(width, heights.sum() + gap * (lines.size - 1).coerceAtLeast(0)) {
        var y = 0
        for ((i, line) in lines.withIndex()) {
            var x = 0
            for (item in line) {
                item.placeRelative(x, y)
                x += item.width + gap
            }
            y += heights[i] + gap
        }
    }
}

/** 数值在上、名称在下的指标格。 */
@Composable
fun Metric(value: String, unit: String, name: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) = Column(
    modifier
        .squircleClip(14.dp)
        .background(LocalAppColors.current.tile)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier.semantics(mergeDescendants = true) { })
        .padding(horizontal = 11.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(1.dp),
) {
    ValueWithUnit(value, if (value == NONE) "" else unit, 18, 11)
    Text(name, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
}

@Composable
fun ValueWithUnit(value: String, unit: String, valueSize: Int, unitSize: Int, modifier: Modifier = Modifier) = Row(
    modifier.semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(3.dp),
) {
    Text(
        value, Modifier.alignByBaseline(), style = tabularStyle(), fontSize = valueSize.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = if (valueSize >= 18) (-0.3).sp else 0.sp, maxLines = 1,
    )
    if (unit.isNotEmpty()) {
        Text(unit, Modifier.alignByBaseline(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = unitSize.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun TagChip(tag: Tag, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) =
    Pill(tag.title, LocalAppColors.current.tag(tag.level), LocalAppColors.current.tagFill(tag.level), modifier, onClick)

@Composable
fun Pill(text: String, color: Color, fill: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) = Text(
    text,
    modifier
        .clip(RoundedCornerShape(7.dp))
        .background(fill)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 7.dp, vertical = 2.dp),
    color = color, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1,
)

/** 应用图标原样画出，不裁圆角也不垫底板：主题和图标包里的图标形状各不相同，轮廓由图标自己决定，阴影也照着它的轮廓投。 */
@Composable
fun AppIcon(icon: ImageBitmap?, size: Dp, modifier: Modifier = Modifier) {
    if (icon != null) {
        Box(modifier.size(size)) {
            IconShadow(icon, size)
            Image(icon, contentDescription = null, modifier = Modifier.size(size))
        }
    } else {
        Box(modifier.size(size).squircleClip(size * 0.26f).background(LocalAppColors.current.track), contentAlignment = Alignment.Center) {
            SymbolIcon(MiuixIcons.Symbol.Settings, null, size = size * 0.5f, tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
fun Chevron(modifier: Modifier = Modifier, tint: Color = MiuixTheme.colorScheme.onSurfaceVariantActions) =
    SymbolIcon(MiuixIcons.Symbol.ChevronForward, null, modifier, size = 16.dp, tint = tint)

/** 没有应用图标时用的图标块，大小和 [AppIcon] 对齐。 */
@Composable
fun SymbolTile(symbol: VariableSymbol, size: Dp = 38.dp) = Box(
    Modifier.size(size).squircleClip(size * 0.26f).background(LocalAppColors.current.foreground.copy(alpha = 0.12f)), contentAlignment = Alignment.Center,
) { SymbolIcon(symbol, null, size = size * 0.58f, tint = LocalAppColors.current.foreground) }

/** 可点的一行：标题、下方说明 [summary] 或右侧说明 [value]、右箭头。 */
@Composable
fun LinkRow(
    title: String, summary: String?, modifier: Modifier = Modifier, value: String? = null, start: @Composable (() -> Unit)? = null, onClick: () -> Unit,
) = Row(
    modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = CardPadding, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    start?.invoke()
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontSize = 15.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
        if (summary != null) Note(summary)
    }
    if (value != null) Note(value)
    Chevron()
}

/** 大字上方自带一截留白，不去掉的话标题离数字很远，看不出是一组。留白多少随字体变，所以从基线往上量。 */
fun Modifier.trimTop(size: Int) = layout { measurable, constraints ->
    val row = measurable.measure(constraints)
    val blank = (row[FirstBaseline] - (size * 0.8f).sp.roundToPx()).coerceAtLeast(0)
    layout(row.width, row.height - blank) { row.placeRelative(0, -blank) }
}

/** 图表的朗读文本：把里面零散的色条和图例合成一句话。 */
fun Modifier.describe(text: String) = clearAndSetSemantics { contentDescription = text }

@Composable
fun Gap(height: Dp) = Spacer(Modifier.height(height))

@Composable
fun HGap(width: Dp) = Spacer(Modifier.width(width))

/** 卡片里的文字链接，点按区域比文字略大。 */
fun Modifier.link(onClick: () -> Unit) = clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 6.dp)

/** 按 UID 排行的一行，带应用图标，点了进详情。 */
@Composable
fun AppRankRow(
    report: Report, source: Source, ui: UiState, uid: Int, value: String, fraction: Double, color: Color = LocalAppColors.current.foreground,
    about: String? = null, aboutMono: Boolean = false, reserveChevron: Boolean = false,
) {
    val app = report.apps.filter { it.uid == uid }.maxByOrNull { it.totalMah }
    RankRow(
        report.nameOf(uid), value, fraction, color, icon = { AppIcon(app?.let { source.icons[it.key] }, 32.dp) }, about = about,
        aboutMono = aboutMono, reserveChevron = reserveChevron, onClick = app?.let { { ui.open(Page.Detail(it.key)) } },
    )
}

package local.powerexempt.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import local.powerexempt.data.AppUsage
import local.powerexempt.data.Report
import local.powerexempt.data.RunState
import local.powerexempt.data.TagLevel
import local.powerexempt.data.componentName
import local.powerexempt.data.count
import local.powerexempt.data.mah
import local.powerexempt.data.percent
import local.powerexempt.data.plural
import local.powerexempt.data.spaced
import local.powerexempt.data.tr
import local.powerexempt.data.uidText
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val SORT_KEY = "sort"
private val SortBarHeight = 48.dp

@Composable
fun AppsPage(report: Report, source: Source, ui: UiState, selected: String?) {
    val apps = remember(report, ui.sort, ui.tags, ui.thirdPartyOnly, ui.runningOnly, ui.component) { ui.filter(report) }
    val subtitle = when {
        ui.component != null -> spaced(tr("${componentName(ui.component!!)} · ${apps.size} / ${report.apps.size} 项", "${componentName(ui.component!!)} · ${apps.size} of ${report.apps.size}"))
        ui.filterCount > 0 -> tr("已筛出 ${apps.size} / ${report.apps.size} 项", "Showing ${apps.size} of ${report.apps.size}")
        else -> tr("共 ${apps.size} 项", "${apps.size} ${plural(apps.size, "item")}")
    }
    SubPage(
        ui, "apps",
        title = tr("应用", "Apps"),
        subtitle = subtitle,
        largeTitle = true,
        spacing = 0.dp,
        actions = {
            BarButton(MiuixIcons.Symbol.Search, tr("搜索", "Search")) { ui.searching = true }
            HGap(8.dp)
            FilterButton(ui)
        },
        overlay = { backdrop, listState, padding -> SortBar(report, ui, backdrop, listState, padding) },
    ) {
        item(SORT_KEY) { Box(Modifier.fillMaxWidth().height(SortBarHeight + 14.dp)) }
        if (apps.isEmpty()) item("empty") { Empty() }
        appRows(apps, report, source.icons, ui.sort, selected, ui.component, ui::valueOf) { ui.show(Page.Detail(it.key)) }
    }
}

/** 排序条平时跟着列表走，到顶后停在标题栏下面并换成玻璃。它必须画在被采样的列表外面。 */
@Composable
private fun SortBar(report: Report, ui: UiState, backdrop: LayerBackdrop, listState: LazyListState, padding: PaddingValues) = BoxWithConstraints {
    val density = LocalDensity.current
    val side = maxOf(PagePadding, (maxWidth - MaxContentWidth) / 2)
    val top by rememberUpdatedState(with(density) { (padding.calculateTopPadding() + 6.dp).toPx() })
    val y by remember(listState) {
        derivedStateOf {
            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == SORT_KEY }
            if (item != null) maxOf(top + item.offset, top) else top
        }
    }
    val pinned by remember(listState) { derivedStateOf { listState.canScrollBackward && y <= top + 0.5f } }
    val glass by animateFloatAsState(if (pinned) 1f else 0f)
    // 停住时多让出一点，不然顶边会被标题栏的渐隐带盖住。
    val gap = with(density) { 6.dp.toPx() }
    val sorts = Sort.entries.filter { it != Sort.ScreenOff || report.system.hasScreenSplit }
    GlassSegmentedTabRow(
        tabs = sorts.map { it.tab }, selectedIndex = sorts.indexOf(ui.sort).coerceAtLeast(0), onSelect = { ui.sort = sorts[it] }, backdrop = backdrop,
        modifier = Modifier.offset { IntOffset(0, (y + gap * glass).roundToInt()) }.fillMaxWidth().padding(horizontal = side).lifted(Level.Card, CircleShape, rim = 1f - glass),
        surfaceAlpha = glass, height = SortBarHeight,
    )
}

@Composable
private fun FilterButton(ui: UiState) = Box {
    BarButton(
        MiuixIcons.Symbol.Filter, if (ui.filterCount > 0) tr("筛选，已选 ${ui.filterCount} 项", "Filter, ${ui.filterCount} selected") else tr("筛选", "Filter"),
        tint = if (ui.filterCount > 0) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
    ) { ui.filtering = true }
    if (ui.filterCount > 0) {
        Box(Modifier.align(Alignment.TopEnd).size(17.dp).background(MiuixTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
            Text("${ui.filterCount}", color = MiuixTheme.colorScheme.onPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 整组应用连成一张卡片：只有首尾两行带圆角。 */
fun LazyListScope.appRows(
    apps: List<AppUsage>, report: Report, icons: Map<String, ImageBitmap>, sort: Sort, selected: String?, component: String? = null,
    valueOf: (AppUsage) -> Double = sort::of, onClick: (AppUsage) -> Unit,
) {
    // 只看一个部件时，条的长度就是这个部件的耗电；平时是总耗电，再按前后台分段。
    val max = apps.maxOfOrNull { if (component == null) it.totalMah else valueOf(it) } ?: 0.0
    itemsIndexed(apps, key = { _, app -> app.key }) { index, app ->
        val top = if (index == 0) CardRadius else 0.dp
        val bottom = if (index == apps.lastIndex) CardRadius else 0.dp
        val colors = MiuixTheme.colorScheme
        Box(
            Modifier.liftedRow(first = index == 0, last = index == apps.lastIndex).fillMaxWidth().squircleClip(top, top, bottom, bottom)
                .background(if (app.key == selected) colors.tertiaryContainer else colors.surfaceContainer)
                .clickable { onClick(app) }
                .padding(start = CardPadding, end = CardPadding, top = if (index == 0) 14.dp else 11.dp, bottom = if (index == apps.lastIndex) 14.dp else 11.dp),
        ) { AppRow(app, icons[app.key], sort, max, app.heavyInBackground(report), component, valueOf(app)) }
    }
}

@Composable
private fun AppRow(app: AppUsage, icon: ImageBitmap?, sort: Sort, max: Double, heavy: Boolean, component: String?, value: Double) = Row(
    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val colors = LocalAppColors.current
    val about = if (app.estimated) "≈" else ""
    AppIcon(icon, 44.dp)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(app.label, Modifier.weight(1f, fill = false), fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ExemptPill(app)
            }
            if (sort == Sort.Wakeups) ValueWithUnit(count(app.wakeups), tr("次", "times"), 16, 11) else ValueWithUnit(about + mah(value), "mAh", 16, 11)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (heavy) Dot(colors.background, size = 7.dp)
            Text(
                subtitle(app, sort, component), style = tabularStyle(),
                color = if (heavy) colors.backgroundText else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (component != null && sort != Sort.Wakeups) {
            SegmentBar(
                listOf(1.0 to if (sort == Sort.Background) colors.background else colors.foreground), Modifier.padding(top = 4.dp),
                fraction = if (max > 0) value / max else 0.0, height = 5.dp,
            )
        } else if (app.totalMah > 0) {
            SegmentBar(
                listOf(app.foregroundMah to colors.foreground, app.otherMah to colors.neutral, app.backgroundMah to colors.background),
                Modifier.padding(top = 4.dp).describe(tr("前台 ${mah(app.foregroundMah)}，后台 ${mah(app.backgroundMah)}", "Foreground ${mah(app.foregroundMah)}, background ${mah(app.backgroundMah)}")),
                fraction = if (max > 0) app.totalMah / max else 0.0, height = 5.dp,
            )
        }
    }
}

/** 名称后面的小标：这个应用有几项豁免。具体是哪些在详情的“限制”页。 */
@Composable
private fun ExemptPill(app: AppUsage) {
    val exempt = app.tags.filter { it.level == TagLevel.Strong || it.level == TagLevel.Partial }
    if (exempt.isEmpty()) return
    val level = if (exempt.any { it.level == TagLevel.Strong }) TagLevel.Strong else TagLevel.Partial
    val colors = LocalAppColors.current
    Pill(tr("${exempt.size} 项豁免", "Exempt ×${exempt.size}"), colors.tag(level), colors.tagFill(level))
}

private fun subtitle(app: AppUsage, sort: Sort, component: String?): String = listOfNotNull(
    when {
        app.unattributed -> tr("${app.processCpuMs.size} 个原生进程与公共耗电", "${app.processCpuMs.size} native ${plural(app.processCpuMs.size, "process", "processes")} and shared drain")
        app.estimated && app.cpuMs > 0 -> tr("CPU 占 ${uidText(app.uid)} ${percent(app.cpuMs.toDouble(), app.uidCpuMs.toDouble())}", "${percent(app.cpuMs.toDouble(), app.uidCpuMs.toDouble())} of ${uidText(app.uid)} CPU time")
        app.estimated -> tr("未记录运行", "No run time recorded")
        app.totalMah <= 0 -> tr("无耗电记录", "No drain recorded")
        component != null && sort == Sort.Total -> tr("占比 ${percent(app.components[component] ?: 0.0, app.totalMah)} · 总计 ${mah(app.totalMah)} mAh", "Share ${percent(app.components[component] ?: 0.0, app.totalMah)} · total ${mah(app.totalMah)} mAh")
        component != null && sort == Sort.Background -> tr("后台总计 ${mah(app.backgroundMah)} mAh", "Background total ${mah(app.backgroundMah)} mAh")
        sort == Sort.Background -> tr("占比 ${percent(app.backgroundMah, app.totalMah)} · 总计 ${mah(app.totalMah)} mAh", "Share ${percent(app.backgroundMah, app.totalMah)} · total ${mah(app.totalMah)} mAh")
        sort == Sort.Total -> tr("后台 ${percent(app.backgroundMah, app.totalMah)}", "Background ${percent(app.backgroundMah, app.totalMah)}")
        else -> tr("总计 ${mah(app.totalMah)} mAh", "Total ${mah(app.totalMah)} mAh")
    },
    if (sort != Sort.Wakeups && app.wakeups > 0) tr("唤醒 ${count(app.wakeups)} 次", "${count(app.wakeups)} ${plural(app.wakeups, "wakeup")}") else null,
    if (app.runState != RunState.Stopped) app.runState.label else null,
).joinToString(" · ")

@Composable
fun Empty() = Card(Modifier.lifted(Level.Card, CardShape).fillMaxWidth(), cornerRadius = CardRadius, insideMargin = PaddingValues(vertical = 36.dp)) {
    Text(tr("无匹配应用", "No matching apps"), Modifier.fillMaxWidth(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp, textAlign = TextAlign.Center)
}

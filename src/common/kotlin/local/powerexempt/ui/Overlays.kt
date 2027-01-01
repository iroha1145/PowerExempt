package local.powerexempt.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.powerexempt.data.Report
import local.powerexempt.data.Tag
import local.powerexempt.data.TagGroup
import local.powerexempt.data.componentName
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.GlassSearchOverlayDefaults
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 筛选、标签说明和搜索，都浮在整个页面之上。屏幕半折时面板只放在第二栏，不压折痕；
 * 半折前后是同一个宿主，只改位置，开着的面板不会丢。
 */
@Composable
fun Overlays(source: Source, ui: UiState, backdrop: Backdrop, layout: PaneLayout, window: Dp) {
    val report = source.report
    val beside = layout.panes == Panes.SideBySide
    val start = if (beside) layout.split + layout.gap else 0.dp
    val top = if (layout.panes == Panes.Stacked) layout.split + layout.gap else 0.dp
    CompositionLocalProvider(LocalSheetArea provides SheetArea(start, top, if (beside) window - start else window)) {
        Sheets(report, ui, backdrop)
    }
    if (report != null) Search(report, source, ui)
}

/** 右栏圆角面板左 6 dp、右 12 dp 的留白，弹层正好把它盖住。 */
private val PanelMargin = 18.dp

/** 底部面板能用的区域。 */
private class SheetArea(val start: Dp, val top: Dp, val width: Dp)

private val LocalSheetArea = compositionLocalOf { SheetArea(0.dp, 0.dp, 0.dp) }

@Composable
private fun Sheets(report: Report?, ui: UiState, backdrop: Backdrop) {
    val area = LocalSheetArea.current
    val place = Modifier.padding(top = area.top).offset(x = if (area.start > 0.dp) area.start / 2 - 3.dp else 0.dp)
    val maxWidth = minOf(area.width - if (area.start > 0.dp) PanelMargin else 0.dp, 560.dp)
    val material = GlassMaterials.dialogGlass(isDark())
    val rim = barStroke()
    GlassBottomSheet(
        onDismissRequest = { ui.filtering = false }, show = ui.filtering && report != null, backdrop = backdrop, modifier = place, title = tr("筛选", "Filter"),
        sheetMaxWidth = maxWidth, material = material, stroke = rim,
    ) { if (report != null) Filters(report, ui) }

    // 收起动画期间还要画内容，所以记住最后打开的标签。
    var shown by remember { mutableStateOf(ui.openTag) }
    if (ui.openTag != null) shown = ui.openTag
    GlassBottomSheet(
        onDismissRequest = { ui.openTag = null }, show = ui.openTag != null, backdrop = backdrop, modifier = place, title = shown?.title,
        sheetMaxWidth = maxWidth, material = material, stroke = rim,
    ) { shown?.let { TagDetail(it, report, ui) } }
}

/** 下面还有内容时，底边逐渐淡出，不把标签齐刷刷切断。滚到底就不淡了。 */
private fun Modifier.fadeBelow(scroll: ScrollState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val reach = minOf((scroll.maxValue - scroll.value).toFloat(), 28.dp.toPx())
    if (reach > 0f) {
        drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - reach, endY = size.height), blendMode = BlendMode.DstIn)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(report: Report, ui: UiState) = Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
    val hyperOs = report.system.hasSmartPower || report.system.hasFreezeData
    val scroll = rememberScrollState()
    Column(Modifier.weight(1f, fill = false).fadeBelow(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FilterGroup(tr("应用范围", "Apps"), null) {
            Choice(tr("三方应用", "Third-party"), ui.thirdPartyOnly, report.apps.count { it.thirdParty }) { ui.thirdPartyOnly = !ui.thirdPartyOnly }
            Choice(tr("运行中", "Running"), ui.runningOnly, report.apps.count { it.processes.isNotEmpty() }) { ui.runningOnly = !ui.runningOnly }
        }
        val components = report.system.components.entries.sortedByDescending { it.value }.map { it.key }
        if (components.any { name -> report.apps.any { (it.components[name] ?: 0.0) > 0 } }) {
            FilterGroup(tr("硬件分项", "Hardware"), null) {
                for (name in components) {
                    val size = report.apps.count { (it.components[name] ?: 0.0) > 0 }
                    if (size > 0) Choice(componentName(name), ui.component == name, size) { ui.component = if (ui.component == name) null else name }
                }
            }
        }
        val hyperOsOnly = setOf(TagGroup.AutoStart, TagGroup.Sleep, TagGroup.Freeze, TagGroup.MiPush)
        for (group in TagGroup.entries) {
            val tags = Tag.entries.filter { it.group == group }
            val counts = tags.associateWith { tag -> report.apps.count { app -> app.hits.any { it.tag == tag } } }
            if (!hyperOs && group in hyperOsOnly && counts.values.all { it == 0 } && tags.none { it in ui.tags }) continue
            val all = ui.tags.containsAll(tags)
            val toggleAll = { ui.tags = if (all) ui.tags - tags.toSet() else ui.tags + tags }
            FilterGroup(tags[0].mechanism, if (tags.size > 1) (if (all) tr("全不选", "Deselect all") else tr("全选", "Select all")) to toggleAll else null) {
                for (tag in tags) {
                    Choice(tag.status, tag in ui.tags, counts.getValue(tag)) { ui.toggle(tag) }
                }
            }
        }
    }
    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(
            tr("清除", "Clear"), onClick = ui::clearFilters, enabled = ui.filterCount > 0, modifier = Modifier.weight(1f),
            colors = ButtonDefaults.textButtonColors(
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f), disabledColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f),
            ),
        )
        TextButton(
            tr("查看 ${ui.filter(report).size} 项", "Show ${ui.filter(report).size}"), onClick = { ui.filtering = false }, colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(title: String, action: Pair<String, () -> Unit>?, choices: @Composable () -> Unit) =
    Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
            if (action != null) Text(action.first, Modifier.link(action.second), color = LocalAppColors.current.foreground, fontSize = 13.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { choices() }
    }

@Composable
private fun Choice(name: String, selected: Boolean, count: Int, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.clip(CircleShape).background(if (selected) colors.primary else colors.onSurface.copy(alpha = 0.06f))
            .clickable(role = Role.Checkbox, onClick = onClick).padding(horizontal = 15.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(name, Modifier.alignByBaseline(), color = if (selected) colors.onPrimary else colors.onSurface, fontSize = 14.sp)
        Text(
            "$count", Modifier.alignByBaseline(), style = tabularStyle(),
            color = if (selected) colors.onPrimary.copy(alpha = 0.8f) else colors.onSurfaceVariantSummary,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun TagDetail(tag: Tag, report: Report?, ui: UiState) = Column(
    Modifier.navigationBarsPadding().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
) {
    Column(
        Modifier.weight(1f, fill = false).heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(tag.level.label, LocalAppColors.current.tag(tag.level), LocalAppColors.current.tagFill(tag.level))
            Note(tag.group.title)
        }
        Text(tag.about, Modifier.padding(top = 6.dp), fontSize = 15.sp, lineHeight = 22.sp)
        Subhead(tr("来源与终端命令", "Source and shell commands"))
        MonoNote(tag.source)
    }
    if (report != null) {
        val size = report.apps.count { app -> app.hits.any { it.tag == tag } }
        TextButton(
            tr("筛选此标签（$size 项）", "Filter by this tag ($size)"),
            onClick = {
                ui.clearFilters()
                ui.tags = setOf(tag)
                ui.openTag = null
                ui.select(Tab.Apps)
            },
            enabled = size > 0, colors = ButtonDefaults.textButtonColorsPrimary(), modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Search(report: Report, source: Source, ui: UiState) {
    val listState = rememberLazyListState()
    // 结果铺满整屏，搜索框浮在上面，要自己把它的位置让出来。
    val bar = GlassSearchOverlayDefaults.BarHeight + GlassSearchOverlayDefaults.VerticalPadding * 2
    val margin = PaddingValues(
        start = PagePadding, end = PagePadding,
        top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + bar + 12.dp,
        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp,
    )
    GlassSearchOverlay(
        expanded = ui.searching,
        onDismissRequest = { ui.searching = false },
        label = tr("搜索名称、包名或 UID", "Search name, package or UID"),
        style = glassStyle(), material = barMaterial(), stroke = barStroke(), shadow = controlShadow(),
        scrollOffset = { if (listState.firstVisibleItemIndex > 0) Float.MAX_VALUE else listState.firstVisibleItemScrollOffset.toFloat() },
    ) { query ->
        val apps = remember(report, query) { report.search(query) }
        Box(Modifier.fillMaxSize().background(if (query.isBlank()) Color.Transparent else MiuixTheme.colorScheme.surface)) {
            LazyColumn(state = listState, contentPadding = margin, modifier = Modifier.fillMaxSize()) {
                if (query.isNotBlank() && apps.isEmpty()) item { Empty() }
                appRows(apps, report, source.icons, Sort.Total, null) {
                    ui.searching = false
                    ui.open(Page.Detail(it.key))
                }
            }
        }
    }
}

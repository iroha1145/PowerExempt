package local.powerexempt.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import local.powerexempt.data.Lang
import local.powerexempt.data.Report
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.DigitalStatistics
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.TimeLapse
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val PAGE_MS = 380

private val TabIcons: List<VariableSymbol> =
    listOf(MiuixIcons.Symbol.DigitalStatistics, MiuixIcons.Symbol.GridView, MiuixIcons.Symbol.TimeLapse, MiuixIcons.Symbol.Processor)

/**
 * 按窗口大小和折痕排版，规则在 [arrange]。换排法时页面会重建，滚动位置和打开的页面记在 [ui] 里，不会丢。
 * [backHandler] 由平台提供：第一个参数为真时拦截返回手势。[onStatusBar] 告诉平台状态栏图标该用浅色还是深色。
 */
@Composable
fun App(
    source: Source, ui: UiState = remember { UiState() }, fold: Fold? = null, backHandler: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
    onStatusBar: (lightIcons: Boolean) -> Unit = {},
) {
    val backdrop = rememberLayerBackdrop()
    backHandler(ui.canDismiss, ui::dismiss)
    // 弹层要采样整个页面，所以挂在最外层的 Scaffold 上，页面本身录进 backdrop。
    Scaffold(
        Modifier.onKeyEvent { event -> (event.key == Key.Escape && event.type == KeyEventType.KeyUp && ui.canDismiss).also { if (it) ui.dismiss() } },
        containerColor = MiuixTheme.colorScheme.surface,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = maxWidth
            val height = maxHeight
            val layout = remember(width, height, fold) { arrange(width, height, fold) }
            val lightIcons = isDark() || onScene(source, ui, layout)
            LaunchedEffect(lightIcons) { onStatusBar(lightIcons) }
            LaunchedEffect(source.report) { source.report?.let(ui::keepExisting) }
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(MiuixTheme.colorScheme.surface)) {
                val report = source.report
                when {
                    report == null -> NoReport(source, ui)
                    layout.panes == Panes.Single -> Single(source, ui, layout, height)
                    else -> TwoPanes(report, source, ui, layout, width, height)
                }
            }
            Overlays(source, ui, backdrop, layout, width)
        }
    }
}

/** 窗口最上面是不是氛围色。左右双栏时详情装在圆角面板里，不顶到状态栏，所以只看主页签。 */
private fun onScene(source: Source, ui: UiState, layout: PaneLayout): Boolean {
    val page = ui.pages.lastOrNull()
    if (source.report == null) return page == null
    return when (layout.panes) {
        Panes.Single -> if (page == null) ui.tab == Tab.Overview else page is Page.Detail
        Panes.SideBySide -> ui.tab == Tab.Overview
        Panes.Stacked -> ui.tab == Tab.Overview || (ui.tab == Tab.Apps && (page == null || page is Page.Detail))
    }
}

/**
 * 主页签的内容。滚动位置和选中项都记在 [UiState] 里，折叠和旋转时直接重建。
 * 不要用 movableContentOf 让页面跟着布局搬家：搬过去的列表不会重新排版，概览会变成空白。
 */
@Composable
private fun TabContent(tab: Tab, part: Part, columns: Int, plot: Dp, source: Source, ui: UiState) {
    val report = source.report ?: return
    when (tab) {
        Tab.Overview -> OverviewPage(report, source, ui, part, columns, plot)
        Tab.Apps -> AppsPage(report, source, ui, if (part == Part.All) null else ui.selectedApp(report))
        Tab.Timeline -> TimelinePage(report, source, ui, part)
        Tab.System -> SystemPage(report, source, ui, part)
    }
}

@Composable
private fun PageContent(page: Page, source: Source, ui: UiState, canGoBack: Boolean) {
    val report = source.report
    fun app(key: String) = report?.apps?.firstOrNull { it.key == key }
    when (page) {
        is Page.Help -> HelpPage(report, source, ui, canGoBack)
        is Page.Pair -> PairPage(source, ui)
        is Page.Detail -> app(page.key)?.let { DetailPage(it, report!!, source, ui, canGoBack) }
        is Page.Raw -> app(page.key)?.let { RawPage(it, source, ui) }
    }
}

@Composable
private fun NoReport(source: Source, ui: UiState) = Box(Modifier.fillMaxSize()) {
    val page = ui.pages.lastOrNull()
    if (page != null) PageContent(page, source, ui, canGoBack = true) else UnavailablePage(source, ui)
}

/** 单栏时声纹图的高度跟着窗口高度走，保证首屏还能露出下面的卡片。 */
private fun plotHeight(window: Dp) = (window * 0.21f).coerceIn(90.dp, 190.dp)

/** 双栏时主视觉独占一栏，扣掉文字和留白，剩下的都给声纹图。 */
private fun plotToFill(pane: Dp) = (pane - 366.dp).coerceIn(80.dp, 300.dp)

/** 单栏时深色铺到声纹图下面就开始变浅；双栏时一直铺到底。 */
private const val FADE_SINGLE = 1.04f
private const val FADE_TWO_PANES = 1.34f

@Composable
private fun Single(source: Source, ui: UiState, layout: PaneLayout, height: Dp) = AnimatedContent(
    targetState = ui.pages,
    transitionSpec = {
        val forward = if (targetState.size >= initialState.size) 1 else -1
        (slideInHorizontally(tween(PAGE_MS)) { if (forward > 0) it else -it / 4 } togetherWith
            slideOutHorizontally(tween(PAGE_MS)) { if (forward > 0) -it / 4 else it })
            .apply { targetContentZIndex = targetState.size.toFloat() }
    },
    contentKey = { it.lastOrNull() },
) { stack ->
    val page = stack.lastOrNull()
    if (page != null) {
        PageContent(page, source, ui, canGoBack = true)
    } else {
        WithNavigation(ui, layout.rail, FADE_SINGLE) {
            val start = if (layout.rail) RailWidth else 0.dp
            Box(Modifier.fillMaxSize().padding(start = start)) {
                CompositionLocalProvider(LocalPaneSlice provides LocalPaneSlice.current.copy(x = start)) {
                    TabContent(ui.tab, Part.All, layout.columns, plotHeight(height), source, ui)
                }
            }
        }
    }
}

/** 每种语言各建一份，换了语言不用重启应用。 */
private val MainTabs = HashMap<Boolean, List<GlassNavigationItem>>()

private fun mainTabs() = MainTabs.getOrPut(Lang.english) { Tab.entries.map { GlassNavigationItem(TabIcons[it.ordinal].toImageVector(), it.label, it.label) } }

/** 点导航换页签时轻震一下，点当前页签不震。强弱和开关跟随系统的触感设置。 */
@Composable
private fun tabSwitch(ui: UiState): (Tab) -> Unit {
    val haptics = LocalHapticFeedback.current
    return { tab ->
        if (tab != ui.tab) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        ui.select(tab)
    }
}

/** 内容录进玻璃的采样层，导航画在它上面。 */
@Composable
private fun WithNavigation(ui: UiState, rail: Boolean, fade: Float, content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val backdrop = rememberLayerBackdrop()
    val slice = PaneSlice(width = maxWidth, height = maxHeight, fade = fade)
    val switch = tabSwitch(ui)
    Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
        Ground(ui, slice)
        CompositionLocalProvider(LocalBottomBar provides if (rail) 0.dp else BottomBarSpace, LocalPaneSlice provides slice, content = content)
    }
    if (rail) {
        SideRail(ui, backdrop, switch)
    } else {
        FloatingBar(mainTabs(), ui.tab.ordinal, { switch(Tab.entries[it]) }, backdrop, Modifier.align(Alignment.BottomCenter))
    }
}

/** 侧边导航后面露出来的底色：概览接着场景色，其他页是普通底色。 */
@Composable
private fun Ground(ui: UiState, slice: PaneSlice) {
    val accent = LocalAccent.current
    val ground = MiuixTheme.colorScheme.surface
    val dark = isDark()
    Box(Modifier.fillMaxSize().then(if (ui.tab == Tab.Overview) Modifier.scene(remember(accent, dark, ground) { homeScene(accent, dark, ground) }, slice) else Modifier.background(ground)))
}

private val RailBarWidth = 58.dp
private val RailBarPadding = 4.dp

@Composable
private fun SideRail(ui: UiState, backdrop: LayerBackdrop, onSelect: (Tab) -> Unit) = Box(Modifier.fillMaxHeight().width(RailWidth), contentAlignment = Alignment.Center) {
    // 圆角要正好是宽度的一半。只差一点的话，玻璃材质会按连续圆角去算描边，和裁切用的圆弧对不上，弯的地方高光就断了。
    val shape = GlassShape(RailBarWidth / 2)
    val onScene = ui.tab == Tab.Overview
    val content = @Composable {
        Column(
            Modifier.width(RailBarWidth).glassPanel(
                // 压在氛围色上时，深色玻璃会把底下的蓝色提得过艳，用默认材质。光照只在浅色下加：深色下它会在描边外再亮一圈，比底部的导航条刺眼。
                backdrop, shape, style = glassStyle(), material = if (onScene) GlassNavigationBarDefaults.material() else barMaterial(),
                stroke = if (onScene) GlassNavigationBarDefaults.stroke() else barStroke(), shadow = if (onScene) sceneShadow() else controlShadow(),
                shading = !onScene && !isDark(), fallback = Modifier.clip(shape).background(MiuixTheme.colorScheme.surfaceContainer),
            ).padding(RailBarPadding),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (tab in Tab.entries) {
                val selected = ui.tab == tab
                // 这时文字一律用白，主题色在上面看不清。
                val colors = LocalAppColors.current
                val ink = if (selected && !onScene) colors.foreground else MiuixTheme.colorScheme.onSurface
                val press = remember { MutableInteractionSource() }
                Box(
                    Modifier.fillMaxWidth().height(58.dp).selectable(selected, press, indication = null, role = Role.Tab) { onSelect(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    // 底色单独裁圆角。连文字一起裁的话，英文的“Overview”比弯角那里宽，头尾会缺一块。
                    Box(
                        Modifier.matchParentSize().clip(RoundedCornerShape(RailBarWidth / 2 - RailBarPadding))
                            .background(if (!selected) Color.Transparent else if (onScene) GlassNavigationBarDefaults.indicatorColor() else colors.selected)
                            .indication(press, LocalIndication.current),
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SymbolIcon(TabIcons[tab.ordinal], null, size = 24.dp, tint = ink)
                        // 英文词长，不跟系统字号放大，不然这一栏装不下。
                        val size = if (Lang.english) with(LocalDensity.current) { 10.5.dp.toSp() } else 11.sp
                        Text(tab.label, color = ink, fontSize = size, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
    if (onScene) OnScene(content) else content()
}

/** 双栏时打开的页面装在圆角面板里，和旁边的列表分开，也不顶到状态栏。 */
@Composable
private fun Panel(content: @Composable () -> Unit) = Box(
    Modifier.fillMaxSize().statusBarsPadding().padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)
        .lifted(Level.Panel, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
        .consumeWindowInsets(WindowInsets.navigationBars).background(MiuixTheme.colorScheme.surface),
) { content() }

@Composable
private fun TwoPanes(report: Report, source: Source, ui: UiState, layout: PaneLayout, width: Dp, height: Dp) {
    val stacked = layout.panes == Panes.Stacked
    WithNavigation(ui, layout.rail, FADE_TWO_PANES) {
        val slice = LocalPaneSlice.current
        val start = if (layout.rail) RailWidth else 0.dp
        val rest = layout.split + layout.gap
        val first: @Composable () -> Unit = { TabContent(ui.tab, if (stacked) Part.Top else Part.First, 1, plotToFill(if (stacked) layout.split else height), source, ui) }
        val second: @Composable () -> Unit = {
            val page = ui.pages.lastOrNull() ?: if (ui.tab == Tab.Apps) ui.selectedApp(report)?.let(Page::Detail) else null
            val canGoBack = ui.pages.size > if (ui.tab == Tab.Apps) 1 else 0
            when {
                // 应用页的列表在另一栏，这里只在筛得一个不剩时才会空着。
                page == null && ui.tab == Tab.Apps -> Unit
                page == null -> TabContent(ui.tab, if (stacked) Part.Bottom else Part.Second, 1, 0.dp, source, ui)
                stacked -> PageContent(page, source, ui, canGoBack)
                else -> Panel { PageContent(page, source, ui, canGoBack) }
            }
        }
        if (stacked) {
            // 桌面姿态：立着的上半屏放看的，平放的下半屏放点的。应用页的列表是操作区，所以放下面。
            val listBelow = ui.tab == Tab.Apps
            Box(Modifier.fillMaxWidth().height(layout.split).consumeWindowInsets(WindowInsets.navigationBars)) {
                CompositionLocalProvider(LocalBottomBar provides 0.dp) { if (listBelow) second() else first() }
            }
            Box(Modifier.offset(y = rest).fillMaxWidth().height(height - rest).consumeWindowInsets(WindowInsets.statusBars)) {
                CompositionLocalProvider(LocalPaneSlice provides slice.copy(y = rest)) { if (listBelow) first() else second() }
            }
        } else {
            CompositionLocalProvider(LocalPaneSlice provides slice.copy(x = start)) {
                Box(Modifier.offset(x = start).width(layout.split - start).fillMaxHeight()) { first() }
            }
            CompositionLocalProvider(LocalPaneSlice provides slice.copy(x = rest)) {
                Box(Modifier.offset(x = rest).width(width - rest).fillMaxHeight()) { second() }
            }
        }
    }
}

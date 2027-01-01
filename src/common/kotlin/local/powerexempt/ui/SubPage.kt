package local.powerexempt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 底部悬浮导航占的高度，列表末尾要多留出这么多。 */
val BottomBarSpace = 74.dp

/** 列表一行的最大宽度。再宽就两边留白，不把一行文字拉满整屏。 */
val MaxContentWidth = 680.dp

/** 外层悬浮导航盖住页面底部的高度，由 [App] 提供。 */
val LocalBottomBar = compositionLocalOf { 0.dp }

/** 页面底部留白：手势条、悬浮导航再加一点间距。 */
@Composable
fun bottomSpace(own: Dp = 0.dp) =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + LocalBottomBar.current + own + 18.dp

/**
 * 一页的外壳：玻璃标题栏、可选的常驻页签和底部切换条、分组列表。[id] 用来记住这一页滚到哪，每个页签各记各的。
 * 有 [scene] 时，标题栏按深色取色，页面底下垫一层不动的氛围色，正文滚到标题栏下面就淡出；[sceneFade] 非空就按这一栏自己的高度铺，不和旁边的栏连成一片。
 * [bar] 为假时不要标题栏，内容直接从顶上开始。
 */
@Composable
fun SubPage(
    ui: UiState,
    id: String,
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String = "",
    largeTitle: Boolean = false,
    tabs: List<String> = emptyList(),
    tab: Int = 0,
    onTab: (Int) -> Unit = {},
    switches: List<GlassNavigationItem> = emptyList(),
    scene: Scene? = null,
    sceneFade: Float? = null,
    bar: Boolean = true,
    titleOnScroll: Boolean = false,
    spacing: Dp = 12.dp,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable BoxScope.(LayerBackdrop, LazyListState, PaddingValues) -> Unit = { _, _, _ -> },
    content: LazyListScope.() -> Unit,
) = key(id, tab) {
    val memory = ui.scroll("$id/$tab")
    val backdrop = rememberLayerBackdrop()
    // 有场景的页面标题栏不收起，也就不能让它接管滚动，不然手势全被它吃掉。
    // 大字号时副标题可能占两行，收起动画会把主标题顶进状态栏。把它挪到正文最前面，跟着一起滚走，不留在标题栏里和正文叠字。
    val separateSubtitle = largeTitle && subtitle.isNotEmpty() && LocalDensity.current.fontScale > 1.15f
    val scrollBehavior = if (scene == null && !separateSubtitle) MiuixScrollBehavior(memory.bar) else null
    val listState = memory.list
    val ground = MiuixTheme.colorScheme.surface
    val topBar = @Composable {
        GlassTopAppBar(
            title = title,
            isContentScrolled = scene == null && listState.canScrollBackward,
            expandable = largeTitle && !separateSubtitle,
            subtitle = if (separateSubtitle) "" else subtitle,
            backdrop = backdrop,
            progressiveBlur = scene == null,
            style = glassStyle(),
            material = barMaterial(),
            scrollBehavior = scrollBehavior,
            titleAlpha = { if (!titleOnScroll || listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120) 1f else 0f },
            navigationIcon = { if (onBack != null) GlassIconButton(onClick = onBack) { SymbolIcon(MiuixIcons.Symbol.ChevronBackward, tr("返回", "Back")) } },
            actions = actions,
            bottomContent = {
                if (tabs.isNotEmpty()) {
                    // 和下面的卡片一样宽，宽屏上也一起居中。
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        GlassSegmentedTabRow(
                            tabs, tab, onTab, backdrop,
                            Modifier.widthIn(max = MaxContentWidth + PagePadding * 2).fillMaxWidth().padding(start = PagePadding, end = PagePadding, top = 4.dp, bottom = 8.dp),
                        )
                    }
                }
            },
        )
    }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = { if (bar) (if (scene != null) OnScene(topBar) else topBar()) },
    ) { padding ->
        val slice = if (sceneFade != null) PaneSlice(fade = sceneFade) else LocalPaneSlice.current
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val side = maxOf(PagePadding, (maxWidth - MaxContentWidth) / 2)
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).then(if (scene != null) Modifier.scene(scene, slice) else Modifier.background(ground))) {
                val barHeight = padding.calculateTopPadding()
                LazyColumn(
                    Modifier.fillMaxSize().then(if (scene != null && bar) Modifier.fadeUnder(barHeight) else Modifier).scrollEndHaptic().overScrollVertical()
                        .then(if (scrollBehavior != null) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier),
                    state = listState,
                    contentPadding = PaddingValues(
                        start = side, end = side, top = barHeight + if (bar) 6.dp else 12.dp,
                        bottom = bottomSpace(if (switches.isEmpty()) 0.dp else BottomBarSpace),
                    ),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    if (separateSubtitle) item("subtitle") { Note(subtitle, Modifier.padding(horizontal = 12.dp)) }
                    content()
                }
            }
            overlay(backdrop, listState, padding)
            if (switches.isNotEmpty()) FloatingBar(switches, tab, onTab, backdrop, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** 内容往上滚进标题栏时逐渐消失，露出底下的场景色，标题就不会和正文叠在一起。 */
private fun Modifier.fadeUnder(bar: Dp) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = (bar - 16.dp).toPx(), endY = (bar + 4.dp).toPx()),
        blendMode = BlendMode.DstIn,
    )
}

/** 底部居中的玻璃导航条，不占满整个宽度。 */
@Composable
fun FloatingBar(items: List<GlassNavigationItem>, selected: Int, onSelect: (Int) -> Unit, backdrop: LayerBackdrop, modifier: Modifier = Modifier) {
    val colors = LocalAppColors.current
    val scheme = MiuixTheme.colorScheme
    val ground = scheme.surface
    // 两侧和手势条附近逐渐淡出下方文字，胶囊仍从未遮盖的原始页面实时取色。
    Box(modifier.fillMaxWidth().background(Brush.verticalGradient(
        0f to ground.copy(alpha = 0f), 0.42f to ground.copy(alpha = 0.28f), 1f to ground.copy(alpha = 0.96f),
    )), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 8.dp).widthIn(max = 340.dp)) {
            GlassNavigationBar(
                items, selected, onSelect, backdrop, defaultWindowInsetsPadding = false,
                style = glassStyle(), material = barMaterial(), stroke = barStroke(), shadow = controlShadow(),
                indicatorColor = colors.selected, selectedColor = colors.foreground, unselectedColor = scheme.onSurface,
            )
        }
    }
}

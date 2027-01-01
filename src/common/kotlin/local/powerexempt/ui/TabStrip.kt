package local.powerexempt.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRowDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 每个页签文字两边至少留这么多。 */
private val MinTabPadding = 6.dp

/**
 * 胶囊页签条。几格平分放得下文字时用 miuix 的分段条；英文或大字号放不下时，它会把字截成“Back…”，
 * 这时改成按各自的字宽分，样子不变；还是放不下就能横着滑。
 */
@Composable
fun TabStrip(
    tabs: List<String>, selected: Int, onSelect: (Int) -> Unit, backdrop: LayerBackdrop, modifier: Modifier = Modifier,
    surfaceAlpha: Float = 1f, height: Dp = GlassSegmentedTabRowDefaults.Height,
) = BoxWithConstraints(modifier) {
    val measurer = rememberTextMeasurer()
    val style = MiuixTheme.textStyles.subtitle
    val density = LocalDensity.current
    // 选中的那个是粗体，都按粗体量，换选时宽度不跳。多留 1dp 给取整。
    val words = remember(tabs, style, density) { tabs.map { with(density) { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width.toDp() } + 1.dp } }
    val inner = maxWidth - GlassSegmentedTabRowDefaults.TrackPadding * 2
    val even = (inner - GlassSegmentedTabRowDefaults.TabGap * (tabs.size - 1)) / tabs.size - GlassSegmentedTabRowDefaults.TabPaddingHorizontal * 2
    if (words.all { it <= even }) {
        GlassSegmentedTabRow(tabs, selected, onSelect, backdrop, Modifier.fillMaxWidth(), surfaceAlpha = surfaceAlpha, height = height)
    } else {
        val total = words.fold(0.dp) { sum, word -> sum + word }
        val side = maxOf((inner - total) / (tabs.size * 2), MinTabPadding)
        FittedTabs(tabs, words.map { it + side * 2 }, selected, onSelect, backdrop, surfaceAlpha, height)
    }
}

@Composable
private fun FittedTabs(
    tabs: List<String>, widths: List<Dp>, selected: Int, onSelect: (Int) -> Unit, backdrop: LayerBackdrop, surfaceAlpha: Float, height: Dp,
) = Box(Modifier.fillMaxWidth().height(height)) {
    val colors = MiuixTheme.colorScheme
    val start = widths.take(selected).fold(0.dp) { sum, width -> sum + width }
    val left by animateFloatAsState(start.value)
    val right by animateFloatAsState((start + widths[selected]).value)
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(selected, widths, scroll.maxValue) {
        // 选中的尽量停在中间，两边的页签都露出来。maxValue 在量好之前是无穷大。
        if (scroll.maxValue in 1..<Int.MAX_VALUE) {
            val center = with(density) { (start + widths[selected] / 2).toPx() }
            scroll.animateScrollTo((center - scroll.viewportSize / 2f).roundToInt().coerceIn(0, scroll.maxValue))
        }
    }
    Box(Modifier.matchParentSize().clip(CircleShape).background(GlassSegmentedTabRowDefaults.restingTrackColor()))
    if (surfaceAlpha > 0.001f) {
        Box(
            Modifier.matchParentSize().graphicsLayer { alpha = surfaceAlpha }.glassPanel(
                backdrop, GlassShape(height / 2), style = glassStyle(), material = GlassSegmentedTabRowDefaults.material(),
                stroke = GlassSegmentedTabRowDefaults.stroke(), shadow = GlassShadows.Float, shading = false, fallback = Modifier,
            ),
        )
    }
    val indicator = GlassSegmentedTabRowDefaults.indicatorColor()
    Row(
        Modifier.fillMaxHeight().padding(GlassSegmentedTabRowDefaults.TrackPadding).clip(CircleShape).horizontalScroll(scroll)
            .drawBehind {
                drawRoundRect(indicator, Offset(left.dp.toPx(), 0f), Size((right - left).dp.toPx(), size.height), CornerRadius(size.height / 2))
            }.selectableGroup(),
    ) {
        tabs.forEachIndexed { index, tab ->
            Box(
                Modifier.width(widths[index]).fillMaxHeight().clip(CircleShape).selectable(index == selected, role = Role.Tab) { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    tab, color = if (index == selected && MiuixTheme.isDynamicColor) colors.primary else colors.onSurface,
                    style = if (index == selected) MiuixTheme.textStyles.subtitle else MiuixTheme.textStyles.body2, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

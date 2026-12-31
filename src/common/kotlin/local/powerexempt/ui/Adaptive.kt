package local.powerexempt.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp

/** 安卓窗口大小分档的下限。只看应用分到的窗口，不看设备是手机还是平板。 */
val MediumWidth = 600.dp
val ExpandedWidth = 840.dp
val MediumHeight = 480.dp

val RailWidth = 76.dp
private val MinPane = 300.dp
private val TwoColumns = 640.dp
private val HalfOpenGap = 32.dp

/** 窗口里的折痕，坐标相对窗口。[vertical] 表示折痕竖着，把窗口分成左右两半。 */
@Immutable
data class Fold(val start: Dp, val end: Dp, val vertical: Boolean, val halfOpen: Boolean, val separating: Boolean = halfOpen) {
    val center get() = (start + end) / 2
}

enum class Panes { Single, SideBySide, Stacked }

/**
 * 当前窗口的排法。双栏时第一栏占窗口开头到 [split]，隔 [gap] 之后是第二栏；[split] 含侧边导航。
 * [columns] 是单栏时卡片排几列。
 */
@Immutable
data class PaneLayout(val panes: Panes, val rail: Boolean, val split: Dp = 0.dp, val gap: Dp = 0.dp, val columns: Int = 1)

/**
 * - 折痕横着且半折（桌面姿态）：上下两栏，分界压在折痕上，导航放下半屏。
 * - 折痕竖着且半折（书本姿态），或折痕会挡内容：左右两栏，中缝让开折痕。
 * - 宽度够 840 dp 且高度够 480 dp：左右两栏。屏幕摊平时，分栏线也尽量落在折痕上。
 * - 其余单栏：宽度够 600 dp 用侧边导航，再窄用底部导航。
 */
fun arrange(width: Dp, height: Dp, fold: Fold?): PaneLayout {
    val rail = width >= MediumWidth
    if (fold != null && fold.separating) {
        val gap = if (fold.halfOpen) maxOf(fold.end - fold.start, HalfOpenGap) else fold.end - fold.start
        if (!fold.vertical) return PaneLayout(Panes.Stacked, rail = false, split = fold.center - gap / 2, gap = gap)
        val navigation = if (rail) RailWidth else 0.dp
        val first = fold.center - gap / 2
        if (first - navigation >= MinPane - 20.dp && width - first - gap >= MinPane) return PaneLayout(Panes.SideBySide, rail, first, gap)
    }
    if (width >= ExpandedWidth && height >= MediumHeight) {
        val split = fold?.takeIf { it.vertical && it.center in width * 0.36f..width * 0.6f }?.center
            ?: (RailWidth + ((width - RailWidth) * 0.42f).coerceIn(320.dp, 460.dp))
        return PaneLayout(Panes.SideBySide, rail = true, split = split)
    }
    return PaneLayout(Panes.Single, rail, columns = if (rail && width - RailWidth >= TwoColumns) 2 else 1)
}

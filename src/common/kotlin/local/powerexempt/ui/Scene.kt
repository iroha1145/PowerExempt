package local.powerexempt.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme

/** 页面顶部的氛围色。[deep] 和 [body] 上要放文字，白字的对比度留到 5.9，这样半透明的次级小字也不低于 4.5。 */
@Immutable
class Scene(val deep: Color, val body: Color, val glow: Color, val shade: Color, val horizon: Color, val ground: Color)

/** 场景上的文字和图形用色，明暗两套主题相同。 */
object SceneInk {
    val main = Color.White
    val soft = Color.White.copy(alpha = 0.88f)
    val faint = Color.White.copy(alpha = 0.55f)
    val background = Color(0xFFFFB03A)
}

private const val BODY_CONTRAST = 5.9f

/** 场景里到这个位置为止都能放白字，再往下就变浅了。 */
private const val SCENE_TEXT_END = 0.76f

fun contrast(a: Color, b: Color): Float {
    val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
    return (high + 0.05f) / (low + 0.05f)
}

/** 把颜色压暗到白字能看清为止。 */
fun Color.underWhiteText(ratio: Float = BODY_CONTRAST): Color {
    var color = this
    while (contrast(color, Color.White) < ratio) color = lerp(color, Color.Black, 0.04f)
    return color
}

/** 应用详情的氛围色，色相取自图标；明度和概览一样，太艳的颜色压低浓度，灰的图标就用很淡的石板蓝。橙黄色压暗会发棕，再淡一些。 */
fun appScene(icon: ImageBitmap?, dark: Boolean, ground: Color): Scene {
    val (hue, chroma) = icon?.let(::mainColor)?.hueAndChroma() ?: (258f to 0.05f)
    val muddy = (1 - abs(hue - 70f) / 45f).coerceIn(0f, 1f)
    return scene(hue - 14f * muddy, (chroma / 0.2f).coerceIn(0.2f, 0.72f) * (1 - 0.55f * muddy), 24f, dark, ground)
}

/** 图标的主色：按饱和度加权平均，忽略透明和接近黑白的像素。 */
private fun mainColor(icon: ImageBitmap): Color? {
    val pixels = icon.toPixelMap()
    var r = 0f
    var g = 0f
    var b = 0f
    var total = 0f
    val step = maxOf(1, minOf(pixels.width, pixels.height) / 24)
    for (y in 0 until pixels.height step step) for (x in 0 until pixels.width step step) {
        val color = pixels[x, y]
        val max = maxOf(color.red, color.green, color.blue)
        val saturation = if (max <= 0f) 0f else (max - minOf(color.red, color.green, color.blue)) / max
        if (color.alpha < 0.5f || saturation < 0.25f || max < 0.2f) continue
        r += color.red * saturation
        g += color.green * saturation
        b += color.blue * saturation
        total += saturation
    }
    return if (total < 8f) null else Color(r / total, g / total, b / total)
}

/**
 * 一栏在窗口里的位置。各栏各画各的场景，靠它把渐变和柔光接上；不填窗口大小就按自己的大小画。
 * [fade] 是场景退到底色的位置，占窗口高度的比例；超过 1 就一直到底都是深色。
 */
@Immutable
data class PaneSlice(val x: Dp = 0.dp, val y: Dp = 0.dp, val width: Dp? = null, val height: Dp? = null, val fade: Float = 1f)

val LocalPaneSlice = compositionLocalOf { PaneSlice() }

/** 画在页面最底下，不跟着滚动。 */
fun Modifier.scene(scene: Scene, slice: PaneSlice) = drawBehind {
    val top = -slice.y.toPx()
    val end = top + (slice.height?.toPx() ?: size.height) * slice.fade
    val window = slice.width?.toPx() ?: size.width
    // 高度取整，否则边界上半透明的一行会露出一根细线。
    val area = size.copy(height = ceil(end).coerceIn(0f, size.height))
    drawRect(scene.ground)
    drawRect(Brush.verticalGradient(0f to scene.deep, SCENE_TEXT_END to scene.body, 1f to scene.body, startY = top, endY = end), size = area)
    // 左侧中间的一团暗光，和正文同样深，只换一点色相，不影响白字。
    val side = Offset(window * 0.04f - slice.x.toPx(), top + (end - top) * 0.62f)
    drawRect(
        Brush.radialGradient(0f to scene.shade.copy(alpha = 0.75f), 1f to scene.shade.copy(alpha = 0f), center = side, radius = minOf(window * 0.75f, (end - top) * 0.5f)),
        size = area,
    )
    // 右上方的一团柔光，只提亮没有小字的角落。
    val corner = Offset(window * 0.98f - slice.x.toPx(), top)
    drawRect(
        Brush.radialGradient(
            0f to scene.glow.copy(alpha = 0.55f), 0.55f to scene.glow.copy(alpha = 0.16f), 1f to scene.glow.copy(alpha = 0f),
            center = corner, radius = minOf(window * 0.72f, (end - top) * 0.8f),
        ),
        size = area,
    )
    // 最后一起退到页面底色，这样上面几层都不会在末尾留下硬边。
    drawRect(
        Brush.verticalGradient(SCENE_TEXT_END to scene.horizon.copy(alpha = 0f), 0.93f to scene.horizon, 1f to scene.ground, startY = top, endY = end),
        size = area,
    )
}

/** 场景上的标题栏和按钮按深色主题取色，这样标题是白的，玻璃也是深色玻璃。 */
@Composable
fun OnScene(content: @Composable () -> Unit) = MiuixTheme(colors = darkColorScheme(), textStyles = MiuixTheme.textStyles, content = content)

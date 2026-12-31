package local.powerexempt.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.squircle.addSquircleRect
import kotlin.math.ceil

/**
 * 界面从低到高的层次：底色上的卡片、氛围色上的卡片、双栏时的详情面板。再往上的导航条、按钮和弹层是玻璃，用 [controlShadow]。
 * 越高的层阴影越大越远。
 */
enum class Level { Card, Floating, Panel }

/**
 * 每层两道影子：远的一道大而淡，托起高度；近的一道小而实，勾出边。
 * 卡片离栏边只有 12 dp，所以远的一道往里收，两侧伸不出这个距离，不会在栏的边界被切断。
 */
private fun shadows(level: Level, dark: Boolean): List<Shadow> {
    val color = if (dark) Color.Black else if (level == Level.Floating) Color(0xFF0B2A6B) else Color(0xFF1D2F52)
    fun cast(y: Dp, blur: Dp, alpha: Float, inset: Dp = 0.dp) = Shadow(radius = blur, color = color, spread = -inset, offset = DpOffset(0.dp, y), alpha = alpha)
    return when (level) {
        Level.Card -> listOf(cast(12.dp, 22.dp, if (dark) 0.45f else 0.20f, inset = 11.dp), cast(1.dp, 3.dp, if (dark) 0.35f else 0.08f))
        Level.Floating -> listOf(cast(13.dp, 22.dp, if (dark) 0.48f else 0.38f, inset = 11.dp), cast(1.dp, 4.dp, if (dark) 0.35f else 0.12f))
        Level.Panel -> listOf(cast(9.dp, 26.dp, if (dark) 0.55f else 0.22f), cast(1.dp, 5.dp, if (dark) 0.40f else 0.10f))
    }
}

/**
 * 深色下影子几乎看不见，改用上沿的一道细高光表示这一层更高。光从上面来：顺着圆角收淡，两侧和底边只剩很淡的一圈。
 * 收淡的距离是固定的，不随卡片高矮变，不然高的卡片两侧会亮成一个框。
 */
private val RimLight = arrayOf(0f to Color.White.copy(alpha = 0.18f), 0.4f to Color.White.copy(alpha = 0.09f), 1f to Color.White.copy(alpha = 0.04f))
private val RimFade = 24.dp
private val RimWidth = 0.5.dp

/** 卡片用的是 Miuix 的连续圆角，比 [CardShape] 的圆弧饱满一点，高光沿着它画才贴边。影子模糊后看不出差别，仍用圆弧。 */
private object CardEdge : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(Path().apply { addSquircleRect(size.width, size.height, with(density) { CardRadius.toPx() }) })
}

private fun CacheDrawScope.rim(shape: Shape, size: Size): DrawScope.(Float) -> Unit {
    val width = ceil(RimWidth.toPx())
    val inner = Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f))
    val path = Path().apply {
        addOutline((if (shape == CardShape) CardEdge else shape).createOutline(inner, layoutDirection, this@rim))
        translate(Offset(width / 2, width / 2))
    }
    val light = Brush.verticalGradient(*RimLight, startY = 0f, endY = RimFade.toPx())
    return { alpha -> drawPath(path, light, alpha, Stroke(width)) }
}

/** [rim] 是深色下高光的强弱，换成玻璃时它自带描边，就把这一道收掉。 */
@Composable
fun Modifier.lifted(level: Level, shape: Shape, rim: Float = 1f): Modifier {
    val dark = isDark()
    val cast = shadows(level, dark).fold(this) { modifier, shadow -> modifier.dropShadow(shape, shadow) }
    return if (!dark || rim <= 0f) cast else cast.drawWithCache {
        val light = rim(shape, size)
        onDrawWithContent {
            drawContent()
            light(rim)
        }
    }
}

/** 列表里一行只画整张卡片影子和高光的一截，各行拼起来是连着的。 */
@Composable
fun Modifier.liftedRow(first: Boolean, last: Boolean): Modifier {
    val dark = isDark()
    val painters = remember(dark) { shadows(Level.Card, dark).map { DropShadowPainter(CardShape, it) } }
    return drawWithCache {
        // 往看不见的方向把卡片接长，裁掉伸出这一行的部分，圆角和阴影的收尾只留在首尾两行。
        val hidden = 60.dp.toPx()
        val above = if (first) 0f else hidden
        val below = if (last) 0f else hidden
        val reach = if (first || last) 48.dp.toPx() else 0f
        val whole = Size(size.width, size.height + above + below)
        val light = if (dark) rim(CardShape, whole) else null
        onDrawWithContent {
            clipRect(left = -hidden, right = size.width + hidden, top = if (first) -reach else 0f, bottom = size.height + if (last) reach else 0f) {
                translate(top = -above) { for (painter in painters) with(painter) { draw(whole) } }
            }
            drawContent()
            if (light != null) clipRect { translate(top = -above) { light(1f) } }
        }
    }
}

/** 统一使用 Miuix 的应用内采样与明暗光照。读取局部主题，氛围色上的标题栏也能使用深色材质。 */
@Composable
internal fun glassStyle() = GlassDefaults.style(isDark())

@Composable
internal fun barMaterial() = GlassMaterials.puredThinGlass(isDark())

@Composable
internal fun barStroke() = GlassEdgeStrokes.forTheme(isDark())

@Composable
internal fun controlShadow() = if (isDark()) GlassShadows.Regular.copy(color = Color.Black.copy(alpha = 0.28f))
    else GlassShadows.Regular.copy(color = Color(0xFF132341).copy(alpha = 0.10f))

/** 氛围色上的玻璃，影子要淡，不然像一圈黑边。 */
@Composable
internal fun sceneShadow() = GlassShadows.Regular.copy(color = Color(0xFF0B1B3A).copy(alpha = 0.12f))

/** 图标的影子：图标自己染成深色再模糊，所以圆的、方的、镂空的都对得上轮廓。 */
@Composable
fun IconShadow(icon: ImageBitmap, size: Dp) = Image(
    icon, contentDescription = null, alpha = if (isDark()) 0.45f else 0.24f, colorFilter = ColorFilter.tint(Color(0xFF0B1B3A), BlendMode.SrcIn),
    modifier = Modifier.offset(y = size * 0.05f).size(size).blur(size * 0.06f, BlurredEdgeTreatment.Unbounded),
)

/** 氛围色上的图形，比如声纹图的柱子，轻轻浮起一点。 */
fun Modifier.markShadow(radius: Dp) =
    dropShadow(RoundedCornerShape(radius), Shadow(radius = 5.dp, color = Color(0xFF051538), offset = DpOffset(0.dp, 2.dp), alpha = 0.26f))

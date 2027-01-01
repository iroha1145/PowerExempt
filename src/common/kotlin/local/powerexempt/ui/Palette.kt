package local.powerexempt.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.compositeOver
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import local.powerexempt.data.TagLevel
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * 主题色只定色相 [hue] 和浓淡 [strength]，其余颜色都由 [tone] 按统一的明度算出来，所以换哪套都一样清楚。
 * [turn] 是氛围色里柔光往旁边偏的色相。[light]、[dark] 是图形在明暗两种卡片上的明度。
 * 橙色专门表示后台耗电，所以没有橙色主题。
 */
enum class Accent(private val zh: String, private val en: String, val hue: Float, val strength: Float, val turn: Float, val light: Float = 0.53f, val dark: Float = 0.70f) {
    Ocean("海蓝", "Ocean", 260f, 1f, -42f),
    Pine("松石", "Turquoise", 187f, 0.62f, -30f, light = 0.515f),
    Iris("鸢尾", "Iris", 293f, 0.95f, 34f),
    Berry("莓红", "Berry", 4f, 0.95f, -34f),
    Graphite("石墨", "Graphite", 262f, 0.12f, -20f, light = 0.40f, dark = 0.82f),
    ;

    val label get() = tr(zh, en)
}

/** 按感知明度、浓度和色相取色（OKLCH）。超出屏幕能显示的范围就降低浓度，明度和色相不变。 */
fun tone(lightness: Float, chroma: Float, hue: Float): Color {
    val angle = hue / 180 * PI
    var c = chroma.toDouble()
    while (true) {
        val rgb = linear(lightness.toDouble(), c * cos(angle), c * sin(angle))
        if (c < 0.002 || rgb.all { it in -0.0005..1.0005 }) return rgb.map { encode(it.coerceIn(0.0, 1.0)) }.let { Color(it[0], it[1], it[2]) }
        c *= 0.96
    }
}

private fun linear(lightness: Double, a: Double, b: Double): List<Double> {
    val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3)
    val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3)
    val s = (lightness - 0.0894841775 * a - 1.2914855480 * b).pow(3)
    return listOf(
        4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
        -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
    )
}

private fun encode(value: Double) = (if (value <= 0.0031308) 12.92 * value else 1.055 * value.pow(1 / 2.4) - 0.055).toFloat()

/** 一个颜色的色相和浓度。 */
fun Color.hueAndChroma(): Pair<Float, Float> {
    val lab = convert(ColorSpaces.Oklab)
    return ((atan2(lab.blue, lab.green) / PI * 180 + 360) % 360).toFloat() to hypot(lab.green, lab.blue)
}

/** 主题色的浓度基准，[Accent.strength] 是它的倍数。 */
private const val CHROMA = 0.2f

private val Accent.chroma get() = CHROMA * strength

/** 卡片、页面、分隔这些中性色带一点点主题色，和它放在一起不发闷。 */
private fun Accent.gray(lightness: Float, tint: Float = 0.006f) = tone(lightness, tint, hue)

fun appScheme(accent: Accent, dark: Boolean) = if (dark) {
    val card = accent.gray(0.245f)
    darkColorScheme(
        primary = accent.fill(true), onPrimary = Color.White, surface = Color.Black, background = Color.Black, surfaceContainer = card,
        tertiaryContainer = accent.mark(true).copy(alpha = 0.20f).compositeOver(card),
    )
} else {
    val ground = accent.gray(0.962f)
    lightColorScheme(
        primary = accent.fill(false), onPrimary = Color.White, surface = ground, background = ground, surfaceContainer = Color.White,
        tertiaryContainer = accent.mark(false).copy(alpha = 0.10f).compositeOver(Color.White),
    )
}

/** 图形、选中的图标和可点的文字用它。 */
private fun Accent.mark(dark: Boolean) = tone(if (dark) this.dark else light, chroma, hue)

/** 按钮的底色，上面压白字，所以深色模式下也不提亮。 */
private fun Accent.fill(dark: Boolean) = tone(if (dark) minOf(light, 0.53f) else light, chroma, hue)

fun appColors(accent: Accent, dark: Boolean) = if (dark) {
    AppColors(
        foreground = accent.mark(true),
        background = Color(0xFFE08A35),
        backgroundText = Color(0xFFF2A65A),
        neutral = accent.gray(0.52f, 0.02f),
        track = accent.gray(0.345f),
        tile = accent.gray(0.30f),
        floatingCard = accent.gray(0.22f, 0.012f).copy(alpha = 0.86f),
        // 石墨的主色本身就很亮，休眠两档往下错开。
        lightSleep = tone(if (accent.dark > 0.8f) 0.64f else 0.86f, accent.chroma * 0.45f, accent.hue),
        deepSleep = tone(if (accent.dark > 0.8f) 0.42f else 0.44f, accent.chroma * 0.6f, accent.hue),
        components = listOf(Color(0xFF4F93F7), Color(0xFF2BA795), Color(0xFFCF9320), Color(0xFF9A7BEF), accent.gray(0.60f, 0.02f), accent.gray(0.42f, 0.015f)),
        steps = listOf(0.38f to 0.45f, 0.50f to 0.7f, 0.62f to 0.85f, 0.74f to 0.65f, 0.88f to 0.3f).map { (l, c) -> tone(l, accent.chroma * c, accent.hue) },
        strong = Color(0xFFFF8478),
        partial = Color(0xFFF2A65A),
        ability = accent.gray(0.74f, 0.015f),
        restricted = Color(0xFF63C98E),
        tint = 0.14f,
    )
} else {
    AppColors(
        foreground = accent.mark(false),
        background = Color(0xFFE07318),
        backgroundText = Color(0xFFAA5600),
        neutral = accent.gray(0.70f, 0.022f),
        track = accent.gray(0.945f),
        tile = accent.gray(0.972f),
        floatingCard = Color.White.copy(alpha = 0.95f),
        // 石墨的主色本身就很深，休眠两档往上错开。
        lightSleep = tone(if (accent.light < 0.5f) 0.86f else 0.80f, accent.chroma * 0.5f, accent.hue),
        deepSleep = tone(if (accent.light < 0.5f) 0.66f else 0.36f, accent.chroma * 0.55f, accent.hue),
        components = listOf(Color(0xFF3B82F0), Color(0xFF16A08F), Color(0xFFDB9410), Color(0xFF8A63E8), accent.gray(0.64f, 0.022f), accent.gray(0.87f, 0.015f)),
        steps = listOf(0.88f to 0.3f, 0.76f to 0.6f, 0.65f to 0.9f, 0.52f to 1f, 0.37f to 0.7f).map { (l, c) -> tone(l, accent.chroma * c, accent.hue) },
        strong = Color(0xFFBF372B),
        partial = Color(0xFFAA5600),
        ability = accent.gray(0.52f, 0.015f),
        restricted = Color(0xFF177A42),
        tint = 0.10f,
    )
}

/** 图表和标签用的颜色。 */
@Immutable
class AppColors(
    val foreground: Color,
    /** 后台耗电，所有主题都是橙色。 */
    val background: Color,
    /** 橙色的文字用这个，比色块深一档，在卡片上看得清。 */
    val backgroundText: Color,
    val neutral: Color,
    val track: Color,
    /** 卡片里指标格的底色。 */
    val tile: Color,
    /** 压在氛围色上的卡片，略微透底。 */
    val floatingCard: Color,
    /** 浅度和深度休眠：同一色相，一浅一深。 */
    val lightSleep: Color,
    val deepSleep: Color,
    /** 屏幕、CPU、移动网络、蓝牙、其他、未分项，顺序固定，不随主题变。 */
    val components: List<Color>,
    /** 五档由低到高，同一色相由浅到深（深色下由暗到亮）。 */
    val steps: List<Color>,
    private val strong: Color,
    private val partial: Color,
    private val ability: Color,
    private val restricted: Color,
    private val tint: Float,
) {
    /** 导航选中项的底色。 */
    val selected = foreground.copy(alpha = tint)

    fun tag(level: TagLevel) = when (level) {
        TagLevel.Strong -> strong
        TagLevel.Partial -> partial
        TagLevel.Ability -> ability
        TagLevel.Restricted -> restricted
    }

    fun tagFill(level: TagLevel) = tag(level).copy(alpha = tint)
}

/** 概览的氛围色。 */
fun homeScene(accent: Accent, dark: Boolean, ground: Color) = scene(accent.hue, accent.strength, accent.turn, dark, ground)

/**
 * 所有氛围色用同一组明度，只换色相：顶上深，往下变亮，再退到页面底色。
 * [strength] 是浓淡，[turn] 是右上角柔光偏的色相；左侧另有一团偏向反方向的暗光，让大片颜色不发平。
 */
fun scene(hue: Float, strength: Float, turn: Float, dark: Boolean, ground: Color): Scene {
    val c = CHROMA * strength
    return if (dark) {
        Scene(
            deep = tone(0.21f, c * 0.36f, hue), body = tone(0.345f, c * 0.5f, hue), glow = tone(0.62f, c * 0.65f, hue + turn), shade = tone(0.27f, c * 0.5f, hue - turn * 0.6f),
            horizon = tone(0.19f, c * 0.22f, hue), ground = ground,
        )
    } else {
        Scene(
            deep = tone(0.425f, c * 0.76f, hue).underWhiteText(), body = tone(0.53f, c * 0.84f, hue).underWhiteText(), glow = tone(0.80f, c * 0.62f, hue + turn),
            shade = tone(0.43f, c * 0.8f, hue - turn * 0.6f).underWhiteText(), horizon = tone(0.885f, c * 0.28f, hue + turn * 0.4f), ground = ground,
        )
    }
}

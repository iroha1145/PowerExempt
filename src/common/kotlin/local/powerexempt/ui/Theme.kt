package local.powerexempt.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.defaultTextStyles

val LocalAppColors = staticCompositionLocalOf { appColors(Accent.Ocean, dark = false) }
val LocalAccent = staticCompositionLocalOf { Accent.Ocean }

const val TabularFeature = "tnum"

/** 等宽数字样式：表格、排行、百分比和主读数对齐不跳动，汉字仍保持比例字宽。 */
@Composable
fun tabularStyle(): TextStyle = MiuixTheme.textStyles.main.copy(fontFeatureSettings = TabularFeature)

/** [fontFamily] 只给截图用；手机上为空，直接用系统字体（HyperOS 上是 MiSans）。 */
@Composable
fun AppTheme(accent: Accent = Accent.Ocean, dark: Boolean = isSystemInDarkTheme(), fontFamily: FontFamily? = null, content: @Composable () -> Unit) {
    val base = defaultTextStyles()
    fun TextStyle.font() = if (fontFamily == null) this else copy(fontFamily = fontFamily)
    val styles = defaultTextStyles(
        main = base.main.font(), paragraph = base.paragraph.font(), body1 = base.body1.font(), body2 = base.body2.font(),
        button = base.button.font(), footnote1 = base.footnote1.font(), footnote2 = base.footnote2.font(),
        headline1 = base.headline1.font(), headline2 = base.headline2.font(), subtitle = base.subtitle.font(),
        title1 = base.title1.font(), title2 = base.title2.font(), title3 = base.title3.font(), title4 = base.title4.font(),
    )
    MiuixTheme(colors = remember(accent, dark) { appScheme(accent, dark) }, textStyles = styles) {
        CompositionLocalProvider(LocalAccent provides accent, LocalAppColors provides remember(accent, dark) { appColors(accent, dark) }, content = content)
    }
}

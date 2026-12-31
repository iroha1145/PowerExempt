@file:OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)

package local.powerexempt.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Density
import local.powerexempt.data.Timeline
import local.powerexempt.data.clock
import kotlin.math.roundToInt

private val StatusBar = 36.dp
private val GestureBar = 18.dp

/** 模拟手机的状态栏和手势条占位，让界面按真机的安全区排版。 */
@Composable
fun PhoneFrame(dark: Boolean, lightIcons: Boolean, chart: Timeline? = null, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val top = PlatformInsets(top = with(density) { StatusBar.toPx().roundToInt() })
    val bottom = PlatformInsets(bottom = with(density) { GestureBar.toPx().roundToInt() })
    val insets = object : PlatformWindowInsets {
        override val statusBars = top
        override val navigationBars = bottom
        override val systemBars = PlatformInsets(top = top.top, bottom = bottom.bottom)
    }
    val ink = if (lightIcons) Color.White else Color.Black
    val gesture = if (dark) Color.White else Color.Black
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalPlatformWindowInsets provides insets, content = content)
        CompositionLocalProvider(LocalDensity provides Density(density.density)) {
            Row(
                Modifier.fillMaxWidth().height(StatusBar).padding(horizontal = 22.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(chart?.let { clock(it.range.to) } ?: "22:36", style = TextStyle(color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                Box(Modifier.size(25.dp, 14.dp).background(ink, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                    BasicText(chart?.levels?.last()?.second?.toString() ?: "36", style = TextStyle(color = if (lightIcons) Color.Black else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold))
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).offset(y = (-6).dp).size(120.dp, 4.dp).background(gesture.copy(alpha = 0.8f), CircleShape))
    }
}

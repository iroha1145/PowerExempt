package local.powerexempt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.powerexempt.data.AppUsage
import local.powerexempt.data.Report
import local.powerexempt.data.mah
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.basic.Text

private val SlotWidth = 46.dp
private val AxisHeight = 34.dp

private val AppUsage.up get() = foregroundMah + otherMah

/** 图里默认选中的应用：后台耗电最多的三方应用，没有就取第一个。 */
fun focusOf(report: Report, ui: UiState): AppUsage? =
    report.apps.firstOrNull { it.key == ui.focus }
        ?: report.apps.filter { it.thirdParty }.maxByOrNull { it.backgroundMah }
        ?: report.apps.maxByOrNull { it.totalMah }

/**
 * 耗电声纹：每根柱子是一个应用，轴上是它的图标。往上是前台和屏幕，往下是后台。
 * 上下同一把尺，柱高严格按 mAh 等比例，矮得画不出来的用一个空心点表示。
 * 放不下的应用不画合计柱，免得它把别的柱子都压矮，只在末尾写项数和合计。
 */
@Composable
fun Voiceprint(report: Report, icons: Map<String, ImageBitmap>, ui: UiState, plot: Dp, modifier: Modifier = Modifier) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val slots = (maxWidth / SlotWidth).toInt().coerceIn(2, 14)
    val slotWidth = maxWidth / slots
    val apps = remember(report) { report.apps.filter { it.totalMah > 0 }.sortedByDescending { it.totalMah } }
    if (apps.isEmpty()) return@BoxWithConstraints
    val shown = if (apps.size <= slots) apps else apps.take(slots - 1)
    val rest = apps.drop(shown.size)
    val maxUp = shown.maxOf { it.up }
    val maxDown = shown.maxOf { it.backgroundMah }
    val scale = plot / (maxUp + maxDown).coerceAtLeast(1.0).toFloat()
    val focus = focusOf(report, ui)
    Row(Modifier.fillMaxWidth()) {
        for (app in shown) {
            val selected = app === focus
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(role = Role.Button) { if (selected) ui.open(Page.Detail(app.key)) else ui.focus = app.key }
                    .semantics(mergeDescendants = true) {
                        this.selected = selected
                        contentDescription = tr("${app.label}，前台 ${mah(app.foregroundMah)} 毫安时，${app.otherLabel} ${mah(app.otherMah)} 毫安时，后台 ${mah(app.backgroundMah)} 毫安时", "${app.label}, foreground ${mah(app.foregroundMah)} milliamp hours, ${app.otherLabel} ${mah(app.otherMah)} milliamp hours, background ${mah(app.backgroundMah)} milliamp hours")
                    }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(scale * maxUp.toFloat()), contentAlignment = Alignment.BottomCenter) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Mark(scale * app.otherMah.toFloat(), SceneInk.faint, dotted = false)
                        Mark(scale * app.foregroundMah.toFloat(), SceneInk.main, dotted = app.otherMah <= 0)
                    }
                }
                Box(Modifier.height(AxisHeight), contentAlignment = Alignment.Center) { AppIcon(icons[app.key], 26.dp) }
                Box(Modifier.height(scale * maxDown.toFloat()), contentAlignment = Alignment.TopCenter) {
                    Mark(scale * app.backgroundMah.toFloat(), SceneInk.background, dotted = true)
                }
            }
        }
        if (rest.isNotEmpty()) {
            val total = mah(rest.sumOf { it.totalMah })
            // 常规字号下和其他柱等宽。大字号或数字较多时，先为合计留出实际字宽和两边的空隙。
            Column(
                Modifier.widthIn(min = slotWidth).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { ui.select(Tab.Apps) }
                    .semantics(mergeDescendants = true) { contentDescription = tr("其余 ${rest.size} 项，合计 $total 毫安时", "${rest.size} more, $total milliamp hours in total") }
                    .padding(horizontal = 6.dp).padding(top = 6.dp + scale * maxUp.toFloat(), bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(AxisHeight), contentAlignment = Alignment.Center) {
                    Text("+${rest.size}", style = tabularStyle(), color = SceneInk.main, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(total, style = tabularStyle(), color = SceneInk.soft, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
                Text("mAh", color = SceneInk.soft, fontSize = 10.sp, lineHeight = 13.sp)
            }
        }
    }
}

@Composable
private fun Mark(height: Dp, color: Color, dotted: Boolean) {
    when {
        height >= 1.dp -> Box(Modifier.width(12.dp).height(height).markShadow(minOf(4.dp, height / 2)).background(color, RoundedCornerShape(minOf(4.dp, height / 2))))
        dotted -> Box(Modifier.width(12.dp).height(5.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(4.dp).border(1.dp, color, CircleShape)) }
    }
}

/** 选中应用的名称和三段数值，点一下进详情。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusRow(report: Report, ui: UiState, modifier: Modifier = Modifier) {
    val app = focusOf(report, ui) ?: return
    Layout(modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .clickable { ui.open(Page.Detail(app.key)) }.padding(horizontal = 10.dp, vertical = 9.dp), content = {
        Text(app.label, color = SceneInk.main, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Key(tr("前台", "Foreground"), app.foregroundMah, SceneInk.main)
            Key(app.otherLabel, app.otherMah, SceneInk.faint)
            Key(tr("后台", "Background"), app.backgroundMah, SceneInk.background)
        }
        Chevron(tint = SceneInk.soft)
    }) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val keys = children[1].measure(loose)
        val arrow = children[2].measure(loose)
        val nameSpace = (width - arrow.width - 12.dp.roundToPx()).coerceAtLeast(0)
        val remaining = nameSpace - keys.width - 12.dp.roundToPx()
        // 短名称保留全名，长名称至少留出四个汉字的位置，不够便把图例放在下一行。
        val inline = remaining >= minOf(children[0].maxIntrinsicWidth(loose.maxHeight), 60.sp.roundToPx())
        val name = children[0].measure(loose.copy(maxWidth = if (inline) remaining else nameSpace))
        val first = maxOf(name.height, arrow.height, if (inline) keys.height else 0)
        val height = if (inline) first else first + 5.dp.roundToPx() + keys.height
        layout(width, height) {
            name.placeRelative(0, (first - name.height) / 2)
            arrow.placeRelative(width - arrow.width, (first - arrow.height) / 2)
            if (inline) keys.placeRelative(nameSpace - keys.width, (first - keys.height) / 2)
            else keys.placeRelative(0, height - keys.height)
        }
    }
}

/** 兼作图例：色点、名称、数值。 */
@Composable
private fun Key(name: String, value: Double, color: Color) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
    Dot(color, size = 7.dp)
    Text(name, color = SceneInk.soft, fontSize = 12.sp, maxLines = 1)
    Text(mah(value), style = tabularStyle(), color = SceneInk.main, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

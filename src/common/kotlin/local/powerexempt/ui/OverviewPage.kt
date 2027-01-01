package local.powerexempt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import local.powerexempt.data.AppUsage
import local.powerexempt.data.Report
import local.powerexempt.data.TagLevel
import local.powerexempt.data.averageMa
import local.powerexempt.data.clock
import local.powerexempt.data.clockSince
import local.powerexempt.data.componentName
import local.powerexempt.data.count
import local.powerexempt.data.duration
import local.powerexempt.data.mah
import local.powerexempt.data.percent
import local.powerexempt.data.plural
import local.powerexempt.data.spaced
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.BatteryPowerSavingMode
import top.yukonga.miuix.kmp.icon.symbol.Help
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Sleep
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 一页在双栏时拆成两半：主视觉一半，卡片一半。左右分是 [First]、[Second]，按钮在右上角；
 * 上下分是 [Top]、[Bottom]，按钮留在上半屏，下半屏不要标题栏。
 */
enum class Part(val main: Boolean, val rest: Boolean, val actions: Boolean, val bar: Boolean = true) {
    All(main = true, rest = true, actions = true),
    First(main = true, rest = false, actions = false),
    Second(main = false, rest = true, actions = true),
    Top(main = true, rest = false, actions = true),
    Bottom(main = false, rest = true, actions = false, bar = false),
}

@Composable
fun isDark() = MiuixTheme.colorScheme.surface.luminance() < 0.5f

@Composable
fun OverviewPage(report: Report, source: Source, ui: UiState, part: Part, columns: Int, plot: Dp) {
    val accent = LocalAccent.current
    val dark = isDark()
    val ground = MiuixTheme.colorScheme.surface
    val findings = remember(report) { findings(report) }
    SubPage(
        ui, "overview-$part",
        title = if (part.main) tr("耗电透视", "Battery Lens") else "",
        bar = part.bar,
        scene = remember(accent, dark, ground) { homeScene(accent, dark, ground) },
        actions = { if (part.actions) TopActions(source, ui) },
    ) {
        if (part.main) {
            item("hero") {
                Column {
                    // 不单独放一项：插在最前面的话，列表会停在原来那项上，它就藏在屏幕上边外面了。
                    source.problem?.let { Stale(it, source, ui) }
                    Hero(report, source, ui, plot, oneLine = part == Part.Top)
                }
            }
        }
        if (part.rest) cards(report, source.icons, ui, findings, columns)
    }
}

@Composable
fun RowScope.TopActions(source: Source, ui: UiState) {
    if (source.busy == null) {
        BarButton(MiuixIcons.Symbol.Refresh, tr("刷新", "Refresh"), onClick = source::refresh)
    } else {
        GlassIconButton(onClick = {}) { InfiniteProgressIndicator(size = 20.dp, color = MiuixTheme.colorScheme.onSurface) }
    }
    HGap(8.dp)
    BarButton(MiuixIcons.Symbol.Help, tr("说明", "Help")) { ui.open(Page.Help) }
}

/** 没刷新成，屏幕上还是旧数据：写明原因，点按钮接着处理。 */
@Composable
private fun Stale(problem: Problem, source: Source, ui: UiState) = Row(
    // 氛围色上再压深一点，小字才看得清。
    Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.18f)).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(problem.title, color = SceneInk.main, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        SceneNote(tr("没能刷新，下面还是旧数据", "Couldn't refresh. Showing older data"))
    }
    Text(
        problem.action, Modifier.clip(CircleShape).clickable(role = Role.Button) { problem.fix(source, ui) }.background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 9.dp),
        color = SceneInk.main, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1,
    )
}

private fun Problem.fix(source: Source, ui: UiState) = when (fix) {
    Fix.Retry -> source.refresh()
    Fix.Pair -> ui.open(Page.Pair)
    Fix.OpenDebugging -> source.openDebugging()
}

@Composable
private fun Hero(report: Report, source: Source, ui: UiState, plot: Dp, oneLine: Boolean) = Column(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 10.dp)) {
        HeroHeader(report, source.readAt)
        if (oneLine) {
            Text(
                conclusion(report, tr("，", ". ")), Modifier.padding(top = 12.dp), style = tabularStyle(),
                color = SceneInk.main, fontSize = 15.sp, lineHeight = 22.sp,
                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        } else {
            Column(Modifier.padding(top = 12.dp)) {
                for (line in conclusionLines(report)) {
                    Text(
                        line, style = tabularStyle(), color = SceneInk.main,
                        fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    Gap(10.dp)
    Voiceprint(report, source.icons, ui, plot)
    FocusRow(report, ui)
}

@Composable
private fun HeroHeader(report: Report, readAt: Long?) = Layout(
    modifier = Modifier.fillMaxWidth(),
    content = {
        HeroPercent(report)
        SceneNote("${mah(report.drainMah)} / ${mah(report.capacityMah)} mAh", tabular = true)
        if (report.batteryMs > 0) {
            SceneNote(tr("${clock(report.startedAt)}${if (report.sinceUnplugged) " 拔电" else " 起"} · ${duration(report.batteryMs)}", "${if (report.sinceUnplugged) "Unplugged" else "Since"} ${clock(report.startedAt)} · ${duration(report.batteryMs)}"), tabular = true)
        }
        if (readAt != null) SceneNote(tr("${clockSince(readAt)} 更新", "Updated ${clockSince(readAt)}"), tabular = true)
    },
) { children, constraints ->
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val percent = children[0].measure(loose)
    val notes = children.drop(1).map { it.measure(loose) }
    val noteGap = 2.dp.roundToPx()
    val metaWidth = notes.maxOfOrNull { it.width } ?: 0
    val metaHeight = notes.sumOf { it.height } + (notes.size - 1).coerceAtLeast(0) * noteGap
    val gap = 12.dp.roundToPx()
    if (percent.width + gap + metaWidth <= constraints.maxWidth) {
        val bottomPad = 4.dp.roundToPx()
        val height = maxOf(percent.height, metaHeight + bottomPad)
        layout(constraints.maxWidth, height) {
            percent.placeRelative(0, height - percent.height)
            var y = height - metaHeight - bottomPad
            for (note in notes) {
                note.placeRelative(constraints.maxWidth - note.width, y)
                y += note.height + noteGap
            }
        }
    } else {
        val vGap = 6.dp.roundToPx()
        layout(constraints.maxWidth, percent.height + vGap + metaHeight) {
            percent.placeRelative(0, 0)
            var y = percent.height + vGap
            for (note in notes) {
                note.placeRelative(0, y)
                y += note.height + noteGap
            }
        }
    }
}

private const val HERO_SIZE = 64

@Composable
private fun HeroPercent(report: Report) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(tr("已用电量", "Battery used"), color = SceneInk.soft, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
    Row(Modifier.trimTop(HERO_SIZE)) {
        Text(
            "${(report.share * 100).roundToInt()}", Modifier.alignByBaseline(), style = tabularStyle(),
            color = SceneInk.main, fontSize = HERO_SIZE.sp, lineHeight = 58.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.5).sp,
        )
        Text("%", Modifier.alignByBaseline().padding(start = 4.dp), color = SceneInk.soft, fontSize = 22.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SceneNote(text: String, modifier: Modifier = Modifier, tabular: Boolean = false, align: TextAlign? = null) = Text(
    text, modifier, style = if (tabular) tabularStyle() else MiuixTheme.textStyles.main,
    color = SceneInk.soft, fontSize = 13.sp, lineHeight = 18.sp, textAlign = align,
)

private fun conclusionLines(report: Report): List<String> {
    if (report.backgroundMah <= 0) return listOf(tr("暂无后台耗电记录", "No background drain recorded yet"))
    val first = tr("后台耗电 ${mah(report.backgroundMah)} mAh，占已用 ${percent(report.backgroundMah, report.drainMah)}", "Background drain: ${mah(report.backgroundMah)} mAh, ${percent(report.backgroundMah, report.drainMah)} of total")
    val top = report.apps.filter { it.uid >= FIRST_APP_UID && it.backgroundMah > 0 }.sortedByDescending { it.backgroundMah }.take(2)
    return if (top.isEmpty()) listOf(first) else listOf(first, spaced(tr("应用里${top.joinToString("、") { it.label }}最多", "${plural(top.size, "Top app")}: ${top.joinToString(", ") { it.label }}")))
}

/** 首页的一句话结论，只呈现统计事实。只比较应用，不含系统进程，所以要写明“应用里”。分两行排版，桌面姿态高度紧时并成一行。 */
fun conclusion(report: Report, separator: String): String = conclusionLines(report).joinToString(separator)

/** “重点关注”里的一条。 */
private class Finding(val app: AppUsage?, val title: String, val detail: String, val detailTab: Int = 0)

private const val FIRST_APP_UID = 10_000
private const val HEAVY_SHARE = 0.01
private const val MANY_WAKEUPS_PER_HOUR = 10
private const val SHALLOW_SLEEP = 0.6

/** 主要耗在后台，而且用掉了电池容量的 1% 以上。 */
fun AppUsage.heavyInBackground(report: Report) = backgroundMah > totalMah / 2 && backgroundMah >= report.capacityMah * HEAVY_SHARE

/** 按固定规则从统计里挑，不和“平时”比较：系统没有给历史数据。 */
private fun findings(report: Report): List<Finding> = buildList {
    val used = mutableSetOf<AppUsage>()
    val apps = report.apps.filter { !it.unattributed && it.uid >= FIRST_APP_UID }
    apps.filter { it.heavyInBackground(report) }.maxByOrNull { it.backgroundMah }?.let {
        used += it
        add(Finding(it, tr("${it.label} · 主要耗在后台", "${it.label} · mostly in the background"), tr("后台 ${mah(it.backgroundMah)} mAh · 占自身 ${percent(it.backgroundMah, it.totalMah)}", "Background ${mah(it.backgroundMah)} mAh · ${percent(it.backgroundMah, it.totalMah)} of its total")))
    }
    val hours = report.batteryMs / 3_600_000.0
    apps.filter { it !in used && hours > 0 && it.wakeups / hours >= MANY_WAKEUPS_PER_HOUR }.maxByOrNull { it.wakeups }?.let {
        used += it
        add(Finding(it, tr("${it.label} · 唤醒频繁", "${it.label} · frequent wakeups"), tr("唤醒闹钟 ${count(it.wakeups)} 次 · 每小时 ${(it.wakeups / hours).roundToInt()} 次", "${count(it.wakeups)} wakeup alarms · ${(it.wakeups / hours).roundToInt()} per hour")))
    }
    apps.filter { it !in used && it.thirdParty && it.exempt && it.backgroundMah >= report.capacityMah * HEAVY_SHARE }.maxByOrNull { it.backgroundMah }?.let {
        val exemptTags = it.tags.filter { tag -> tag.level == TagLevel.Strong || tag.level == TagLevel.Partial }
        val kinds = exemptTags.map { tag -> tag.mechanism }.distinct().take(3).joinToString(tr("、", ", "))
        add(Finding(it, tr("${it.label} · ${exemptTags.size} 项豁免", "${it.label} · ${exemptTags.size} ${plural(exemptTags.size, "exemption")}"), spaced(tr("$kinds · 后台 ${mah(it.backgroundMah)} mAh", "$kinds · background ${mah(it.backgroundMah)} mAh")), detailTab = 2))
    }
    val deep = report.system.deepIdleMs
    if (report.screenOffMs > 3_600_000 && deep < report.screenOffMs * SHALLOW_SLEEP) {
        add(Finding(null, tr("深度休眠偏少", "Not much deep Doze"), tr("共 ${duration(deep)} · 占熄屏 ${percent(deep.toDouble(), report.screenOffMs.toDouble())}", "${duration(deep)} in total · ${percent(deep.toDouble(), report.screenOffMs.toDouble())} of screen-off time")))
    }
}

private fun LazyListScope.cards(report: Report, icons: Map<String, ImageBitmap>, ui: UiState, findings: List<Finding>, columns: Int) {
    val cards = listOfNotNull<@Composable (Modifier) -> Unit>(
        if (findings.isEmpty()) null else { modifier -> Findings(findings, icons, ui, modifier) },
        { modifier -> Breakdown(report, ui, modifier) },
        { modifier -> ScreenOff(report, ui, modifier) },
    )
    if (columns == 1) {
        cards.forEachIndexed { i, card -> item("card$i") { card(Modifier) } }
    } else {
        item("cards") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (column in 0 until columns) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        cards.filterIndexed { i, _ -> i % columns == column }.forEach { it(Modifier) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Findings(findings: List<Finding>, icons: Map<String, ImageBitmap>, ui: UiState, modifier: Modifier) =
    Section(tr("重点关注", "Worth a look"), modifier, PaddingValues(top = CardPadding, bottom = 6.dp), floating = true) {
        for (finding in findings) {
            LinkRow(
                finding.title, finding.detail,
                start = {
                    if (finding.app != null) AppIcon(icons[finding.app.key], 38.dp) else SymbolTile(MiuixIcons.Symbol.Sleep)
                },
            ) {
                if (finding.app == null) {
                    ui.select(Tab.Timeline)
                } else {
                    ui.open(Page.Detail(finding.app.key))
                    ui.detailTab = finding.detailTab
                }
            }
        }
    }

/** 各分项归并成固定的六类：屏幕、CPU、移动网络、蓝牙、其他、未分项。 */
private fun breakdown(report: Report): List<Pair<String, Double>> {
    val all = report.system.components
    val named = listOf("screen" to tr("屏幕", "Screen"), "cpu" to "CPU", "mobile_radio" to tr("移动网络", "Mobile network"), "bluetooth" to tr("蓝牙", "Bluetooth"))
    val main = named.map { (key, name) -> name to (all[key] ?: 0.0) }
    return main + (tr("其他", "Other") to all.values.sum() - main.sumOf { it.second }) + (tr("未分项", "Unaccounted") to report.system.unallocated)
}

@Composable
private fun Breakdown(report: Report, ui: UiState, modifier: Modifier) = Section(tr("硬件耗电", "Hardware drain"), modifier, floating = true, onMore = { ui.tab = Tab.System }) {
    val colors = LocalAppColors.current
    val parts = breakdown(report)
    val missing = report.system.missingComponents.map { componentName(it) }
    fun text(part: Pair<String, Double>) = (if (part.first == "CPU" && report.system.cpuEstimated) "≈" else "") + mah(part.second)
    BoxWithConstraints(Modifier.describe(parts.joinToString(tr("，", ", ")) { if (it.first in missing) tr("${it.first} 未提供", "${it.first} not reported") else tr("${it.first} ${text(it)} 毫安时", "${it.first} ${text(it)} milliamp hours") })) {
        val perRow = if (maxWidth < 290.dp) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            SegmentBar(parts.mapIndexed { i, part -> part.second to colors.components[i] }, Modifier.padding(bottom = 3.dp), height = 22.dp, radius = 7.dp)
            for (row in parts.withIndex().chunked(perRow)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    for ((i, part) in row) {
                        val known = part.first !in missing
                        Legend(
                            part.first, if (known) text(part) else tr("未提供", "N/A"), if (known) percent(part.second, report.drainMah) else "",
                            colors.components[i], Modifier.weight(1f).alignByBaseline(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend(name: String, value: String, share: String, color: Color, modifier: Modifier) = Row(
    modifier, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Dot(color, Modifier.align(Alignment.CenterVertically))
    Text(name, Modifier.weight(1f).alignByBaseline(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp, maxLines = 1)
    Text(value, Modifier.alignByBaseline(), style = tabularStyle(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    if (share.isNotEmpty()) {
        Text(
            share, Modifier.widthIn(min = 36.dp).alignByBaseline(), style = tabularStyle(),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp, textAlign = TextAlign.End, maxLines = 1,
        )
    }
}

@Composable
private fun ScreenOff(report: Report, ui: UiState, modifier: Modifier) = Section(tr("熄屏表现", "While the screen is off"), modifier, floating = true, onMore = { ui.tab = Tab.System }) {
    val system = report.system
    Metrics {
        Metric(averageMa(system.screenOffMah, report.screenOffMs), "mA", tr("熄屏均值", "Screen-off avg"))
        Metric(averageMa(system.deepDozeMah, system.deepIdleMs), "mA", tr("深睡均值", "Deep Doze avg"))
        Metric(percent(system.deepIdleMs.toDouble(), report.screenOffMs.toDouble()).removeSuffix("%"), "%", tr("深睡占比", "Deep Doze share"))
    }
}

/** 还没有数据：正在读，或读取的路还没打通。 */
@Composable
fun UnavailablePage(source: Source, ui: UiState) {
    val accent = LocalAccent.current
    val dark = isDark()
    val ground = MiuixTheme.colorScheme.surface
    SubPage(
        ui, "unavailable", title = tr("耗电透视", "Battery Lens"), scene = remember(accent, dark, ground) { homeScene(accent, dark, ground) },
        actions = { BarButton(MiuixIcons.Symbol.Help, tr("说明", "Help")) { ui.open(Page.Help) } },
    ) {
        item {
            // 平时居中偏上；横屏或大字号放不下时撑高，往下滚就能看到按钮。
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Spacer(Modifier.fillParentMaxHeight(0.8f))
                Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) { Unavailable(source, ui) }
            }
        }
    }
}

@Composable
private fun Unavailable(source: Source, ui: UiState) {
    val problem = source.problem
    if (problem == null) {
        InfiniteProgressIndicator(size = 30.dp, color = SceneInk.main)
        SceneNote(source.busy.orEmpty(), Modifier.padding(top = 14.dp))
        return
    }
    SymbolIcon(MiuixIcons.Symbol.BatteryPowerSavingMode, null, size = 60.dp, tint = SceneInk.main)
    Text(
        problem.title, Modifier.padding(top = 18.dp), color = SceneInk.main, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
    )
    Text(
        problem.hint, Modifier.padding(top = 8.dp).widthIn(max = 340.dp), color = SceneInk.soft, fontSize = 14.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
    )
    TextButton(
        problem.action, modifier = Modifier.padding(top = 28.dp).lifted(Level.Floating, RoundedCornerShape(16.dp)).width(264.dp).heightIn(min = 50.dp),
        onClick = { problem.fix(source, ui) },
        colors = ButtonDefaults.textButtonColors(color = Color.White, textColor = Color(0xFF1C46B4)),
    )
    if (problem.fix == Fix.OpenDebugging) {
        // 分屏时在旁边打开了无线调试，应用收不到通知，得让用户自己点。
        SceneButton(tr("已经打开，重新连接", "I've turned it on, reconnect"), Modifier.padding(top = 12.dp).width(264.dp), source::refresh)
    }
    if (problem.others.isEmpty()) return
    Row(Modifier.padding(top = 12.dp).width(264.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (way in problem.others) {
            SceneButton(spaced(tr("改用${way.label}", if (way == Way.Wireless) "Use wireless" else "Use ${way.label}")), Modifier.weight(1f)) { source.use(way) }
        }
    }
    SceneNote(tr("只执行固定的只读命令，选了 root 才会请求", "Only fixed, read-only commands are run. Root is requested only if you choose it"), Modifier.padding(top = 12.dp), align = TextAlign.Center)
}

@Composable
private fun SceneButton(text: String, modifier: Modifier, onClick: () -> Unit) = TextButton(
    text, onClick, modifier.heightIn(min = 50.dp), insideMargin = PaddingValues(6.dp),
    colors = ButtonDefaults.textButtonColors(color = Color.White.copy(alpha = 0.16f), textColor = Color.White),
)

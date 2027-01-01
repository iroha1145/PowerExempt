package local.powerexempt.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.powerexempt.data.Alarm
import local.powerexempt.data.AppUsage
import local.powerexempt.data.NONE
import local.powerexempt.data.ProcessLog
import local.powerexempt.data.ProcessStates
import local.powerexempt.data.PushChannel
import local.powerexempt.data.Report
import local.powerexempt.data.bucketName
import local.powerexempt.data.bytes
import local.powerexempt.data.clock
import local.powerexempt.data.componentName
import local.powerexempt.data.count
import local.powerexempt.data.duration
import local.powerexempt.data.fineDuration
import local.powerexempt.data.mah
import local.powerexempt.data.percent
import local.powerexempt.data.processStateName
import local.powerexempt.data.readings
import local.powerexempt.data.spaced
import local.powerexempt.data.uidText
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Alarm
import top.yukonga.miuix.kmp.icon.symbol.Battery
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Layers
import top.yukonga.miuix.kmp.icon.symbol.Log1
import top.yukonga.miuix.kmp.icon.symbol.Prohibit
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val TAB_POWER = 0
private const val TAB_ACTIVITY = 1
private const val TAB_LIMITS = 2
private const val TOP = 8
private const val HITS = 12
private const val TAB_PROCESS = 3

private val DetailTabs by lazy {
    listOf(
        GlassNavigationItem(MiuixIcons.Symbol.Battery.toImageVector(), "耗电", "耗电"),
        GlassNavigationItem(MiuixIcons.Symbol.Alarm.toImageVector(), "活动", "活动"),
        GlassNavigationItem(MiuixIcons.Symbol.Prohibit.toImageVector(), "限制", "限制与豁免"),
        GlassNavigationItem(MiuixIcons.Symbol.Layers.toImageVector(), "进程", "进程"),
    )
}

@Composable
fun DetailPage(app: AppUsage, report: Report, source: Source, ui: UiState, canGoBack: Boolean) {
    // 折叠或刷新后可能直接恢复到日志深处，不能依赖第一张进程卡片进入视口。
    if (ui.detailTab == TAB_PROCESS) Needs(Extra.Processes, report, source, ui)
    val icon = source.icons[app.key]
    val dark = isDark()
    val ground = MiuixTheme.colorScheme.surface
    SubPage(
        ui, Page.Detail(app.key).toString(),
        title = app.label,
        onBack = if (canGoBack) ui::back else null,
        tab = ui.detailTab,
        onTab = { ui.detailTab = it },
        switches = DetailTabs,
        scene = remember(icon, dark, ground) { appScene(icon, dark, ground) },
        sceneFade = 0.78f,
        titleOnScroll = true,
        actions = {
            if (app.raw.isNotEmpty()) BarButton(MiuixIcons.Symbol.Log1, "原始数据") { ui.open(Page.Raw(app.key)) }
        },
    ) {
        item("header") { Header(app, icon) }
        when (ui.detailTab) {
            TAB_ACTIVITY -> activity(app, report)
            TAB_LIMITS -> limits(app, ui)
            TAB_PROCESS -> processes(app, source)
            else -> power(app, report)
        }
    }
}

/** 系统统计里关于这个应用的原文。 */
@Composable
fun RawPage(app: AppUsage, source: Source, ui: UiState) = SubPage(
    ui, Page.Raw(app.key).toString(), title = "${app.label} · 原始数据", onBack = ui::back,
    actions = { BarButton(MiuixIcons.Symbol.Copy, "复制") { source.copy(app.raw) } },
) { item { Section(null) { RawText(app.raw) } } }

@Composable
private fun Header(app: AppUsage, icon: ImageBitmap?) = Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 10.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(icon, 54.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(app.label, color = SceneInk.main, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val uid = uidText(app.uid) + if (app.sharedBy > 1) "（${app.sharedBy} 包共用）" else ""
            SceneNote(listOfNotNull(app.runState.label, if (app.thirdParty) "三方应用" else null, uid).joinToString(" · "), tabular = true)
        }
    }
    Row(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
        Text(
            (if (app.estimated) "≈" else "") + mah(app.totalMah), Modifier.alignByBaseline(), style = tabularStyle(), color = SceneInk.main,
            fontSize = 56.sp, lineHeight = 62.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp,
        )
        Text("mAh", Modifier.alignByBaseline().padding(start = 6.dp), color = SceneInk.soft, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
    Shares(app)
}

private class Share(val name: String, val value: Double, val color: Color)

/** 前台、屏幕/亮屏、后台三段。后台含前台服务和缓存。 */
@Composable
private fun Shares(app: AppUsage) {
    if (app.totalMah <= 0) return SceneNote("无耗电记录")
    val shares = listOf(
        Share("前台", app.foregroundMah, SceneInk.main), Share(app.otherLabel, app.otherMah, SceneInk.faint), Share("后台", app.backgroundMah, SceneInk.background),
    )
    val description = shares.joinToString("，") { "${it.name} ${mah(it.value)} 毫安时，占 ${percent(it.value, app.totalMah)}" }
    Column(Modifier.describe(description), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SegmentBar(shares.map { it.value to it.color }, height = 18.dp, radius = 6.dp, track = Color.Transparent)
        ShareLegend(shares, app.totalMah)
    }
}

/** 按实际字宽统一切换三项图例的排法。数值和百分比始终作为一组，避免右侧的百分号被挤掉。 */
@Composable
private fun ShareLegend(shares: List<Share>, total: Double) {
    Layout(modifier = Modifier.fillMaxWidth(), content = {
        for (share in shares) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Dot(share.color)
                Text(share.name, color = SceneInk.soft, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(mah(share.value), Modifier.alignByBaseline(), style = tabularStyle(), color = SceneInk.main, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(percent(share.value, total), Modifier.alignByBaseline(), style = tabularStyle(), color = SceneInk.soft, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }) { children, constraints ->
        val pairs = children.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }.chunked(2)
        val width = constraints.maxWidth
        val gap = 5.dp.roundToPx()
        val columnGap = 8.dp.roundToPx()
        val cell = (width - columnGap * (pairs.size - 1)) / pairs.size
        val inline = pairs.all { (key, amount) -> key.width + gap + amount.width <= cell }
        val columns = pairs.all { (key, amount) -> maxOf(key.width, amount.width) <= cell }
        val labelHeight = pairs.maxOf { it[0].height }
        val valueHeight = pairs.maxOf { it[1].height }
        val rowHeight = maxOf(labelHeight, valueHeight)
        val height = when {
            inline -> rowHeight
            columns -> labelHeight + 2.dp.roundToPx() + valueHeight
            else -> pairs.sumOf { (key, amount) ->
                if (key.width + gap + amount.width <= width) rowHeight else key.height + amount.height
            } + (pairs.size - 1) * gap
        }
        layout(width, height) {
            var top = 0
            pairs.forEachIndexed { i, (key, amount) ->
                val left = i * (cell + columnGap)
                when {
                    inline -> {
                        key.placeRelative(left, (rowHeight - key.height) / 2)
                        amount.placeRelative(left + key.width + gap, (rowHeight - amount.height) / 2)
                    }
                    columns -> {
                        key.placeRelative(left, 0)
                        amount.placeRelative(left, height - valueHeight)
                    }
                    else -> {
                        // 大字号下三列也放不下时，每项独占一行。
                        val fits = key.width + gap + amount.width <= width
                        key.placeRelative(0, top + if (fits) (rowHeight - key.height) / 2 else 0)
                        amount.placeRelative(width - amount.width, top + if (fits) (rowHeight - amount.height) / 2 else key.height)
                        top += gap + if (fits) rowHeight else key.height + amount.height
                    }
                }
            }
        }
    }
}

/** 关键指标用三格直给，下方只补充非重复提示。 */
@Composable
private fun Summary(app: AppUsage, report: Report) = Section("重点速览") {
    val ranked = remember(report) { report.apps.filter { it.totalMah > 0 }.sortedByDescending { it.totalMah } }
    val rank = ranked.indexOf(app) + 1
    Metrics {
        Metric(if (rank > 0) "#$rank" else "—", if (rank > 0) "/ ${ranked.size}" else "", "全机排名")
        Metric(percent(app.totalMah, report.drainMah).removeSuffix("%"), "%", "占已用电量")
        Metric(if (report.system.hasScreenSplit) mah(app.screenOffMah) else NONE, "mAh", "熄屏耗电")
    }
    val notes = remember(app, report) { readings(app, report) }
    if (notes.isNotEmpty()) {
        Gap(14.dp)
        Hairline()
        Gap(12.dp)
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            for (reading in notes) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        reading.aspect, Modifier.alignByBaseline(),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Text(reading.text, Modifier.weight(1f).alignByBaseline(), style = tabularStyle(), fontSize = 13.5.sp, lineHeight = 20.sp)
                }
            }
        }
    }
}

private fun LazyListScope.packages(app: AppUsage) {
    if (app.packages.isEmpty()) return
    item {
        Section("待机分组") {
            app.packages.forEachIndexed { i, pkg ->
                if (i > 0) Hairline(Modifier.padding(vertical = 3.dp))
                ValueRow(pkg, app.buckets[pkg]?.let(::bucketName) ?: "未记录", mono = true)
            }
        }
    }
}

private fun LazyListScope.power(app: AppUsage, report: Report) {
    val whole = app.whole
    if (app.totalMah > 0) item { Summary(app, report) }
    if (whole != null) {
        item { Section("共享 UID 分摊") { Estimate(app, whole, report) } }
        item {
            Section((if (app.unattributed) "未归属进程" else "归属进程") + "（${app.processCpuMs.size}）") {
                if (app.processCpuMs.isEmpty()) Note("无运行进程记录")
                app.processCpuMs.entries.take(30).forEach { ValueRow(it.key, fineDuration(it.value), mono = true) }
            }
        }
    }
    val suffix = if (app.estimated) " · 估算" else ""
    if (app.totalMah > 0) {
        if (app.components.isNotEmpty()) {
            item { Section("硬件构成（mAh$suffix）") { ComponentBreakdown(app, report) } }
        }
        val activeStates = ProcessStates.filter { (state, _) -> app.state(state) >= 0.005 || (app.stateMs[state] ?: 0L) >= 1_000L }
        if (activeStates.isNotEmpty()) {
            item {
                Section("运行状态（mAh$suffix）") {
                    for ((state, name) in activeStates) {
                        val time = app.stateMs[state]?.takeIf { it >= 1_000L && !app.estimated }?.let(::duration)
                        ValueRow(name, mah(app.state(state)), detail = time, valueWidth = 52.dp)
                    }
                    val cpuNote = report.system.cpuEstimated && app.screenOnCpuMah > 0
                    val chargingTime = !app.estimated && app.stateMs.values.sum() > report.batteryMs + 60_000
                    if (cpuNote || chargingTime) {
                        Gap(6.dp)
                        if (cpuNote) Note("亮屏估算 CPU 未区分前后台，仅熄屏部分计入后台。")
                        if (chargingTime) Note("时长包含充电时段，耗电只算放电部分。")
                    }
                }
            }
        }
    } else if (whole == null) {
        item { Section(null) { Note(noUsage(report)) } }
    }
}

private fun noUsage(report: Report): String {
    val missing = report.system.missingComponents.joinToString("、") { componentName(it) }
    return "无耗电记录" + if (missing.isEmpty()) "" else spaced("（系统未提供${missing}分项）")
}

/** 总耗电与后台构成合并为一张卡片：色条严格对齐前台（主色）、未拆分屏幕/亮屏（中性灰）与后台（橙色）。 */
@Composable
private fun ComponentBreakdown(app: AppUsage, report: Report) {
    val colors = LocalAppColors.current
    val bgMap = app.backgroundComponents
    val fgMap = app.stateComponents["fg"]
    val entries = app.components.entries.filter { it.value >= 0.005 }.ifEmpty { app.components.entries }.sortedByDescending { it.value }
    entries.forEachIndexed { index, (name, value) ->
        if (index > 0) Gap(4.dp)
        val tag = when {
            name == "bluetooth" && report.system.bluetoothShared -> "均摊"
            name == "cpu" && report.system.cpuEstimated -> "估算"
            else -> null
        }
        // 色条不能画出界，文字照写系统给的数。
        val background = bgMap[name] ?: 0.0
        val bg = background.coerceAtMost(value)
        val fg = (fgMap?.get(name) ?: 0.0).coerceAtMost((value - bg).coerceAtLeast(0.0))
        // 系统只给三位有效数字，差额不到 1% 的是舍入零头，不单独画一段；自己估算的 CPU 没有这种零头。
        val estimated = name == "cpu" && report.system.cpuEstimated
        val other = (value - fg - bg).takeIf { estimated || it >= value * 0.01 } ?: 0.0
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f).alignByBaseline()) {
                    Text(componentName(name), Modifier.alignByBaseline(), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                    if (tag != null) {
                        Text(" · $tag", Modifier.alignByBaseline(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.5.sp, lineHeight = 18.sp)
                    }
                }
                Text(
                    mah(value), Modifier.alignByBaseline(), style = tabularStyle(),
                    color = MiuixTheme.colorScheme.onSurface, fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    percent(value, app.totalMah), Modifier.widthIn(min = 44.dp).alignByBaseline(), style = tabularStyle(),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.5.sp, lineHeight = 18.sp, textAlign = TextAlign.End,
                )
            }
            SegmentBar(
                listOf(fg to colors.foreground, other to colors.neutral, bg to colors.background),
                fraction = if (app.totalMah > 0) value / app.totalMah else 0.0, height = 5.dp,
            )
            if (background >= 0.005) {
                val unsplit = if (estimated) "亮屏" else "未拆分"
                Text(
                    (if (other >= 0.005) "$unsplit ${mah(other)} · " else "") + "后台 ${mah(background)} mAh", style = tabularStyle(),
                    color = colors.backgroundText, fontSize = 12.sp, lineHeight = 16.sp,
                )
            }
        }
    }
}

/** 熄屏与后台活动：闹钟、唤醒锁、任务、流量、硬件、蓝牙扫描、冻结。无记录项直接隐去。 */
private fun LazyListScope.activity(app: AppUsage, report: Report) {
    val scope = if (app.ownsUidStats) "" else " · ${uidText(app.uid)}"
    val stats = app.stats
    val alarmTitle = "唤醒闹钟" + (if (stats.wakeups > 0) "（${count(stats.wakeups)} 次）" else "") + scope
    item {
        Section(alarmTitle) {
            if (stats.wakeups == 0) return@Section Note("无唤醒闹钟记录")
            stats.alarms.entries.sortedByDescending { it.value }.take(TOP).forEach {
                RankRow(it.key, "${count(it.value)} 次", it.value.toDouble() / stats.wakeups, mono = true)
            }
        }
    }
    val pending = app.alarms.filter { it.pending > 0 }
    if (pending.isNotEmpty()) item { Queue(pending) }
    if (stats.wakelocks.isNotEmpty()) item { Wakelocks(app, scope) }
    if (stats.jobs.isNotEmpty()) {
        item {
            Section("后台任务$scope") {
                val max = stats.jobs[0].timeMs.coerceAtLeast(1).toDouble()
                stats.jobs.take(TOP).forEach {
                    RankRow(shortName(it.name), fineDuration(it.timeMs), it.timeMs / max, detail = "${count(it.count)} 次", detailWidth = 48.dp, mono = true)
                }
            }
        }
    }
    if (stats.traffic.bytes > 0 || stats.traffic.wakeups > 0) item { Network(app, report, scope) }
    if (stats.hardware.isNotEmpty()) {
        item {
            Section("硬件使用$scope") {
                stats.hardware.sortedByDescending { it.timeMs }.forEach {
                    ValueRow(it.name, fineDuration(it.timeMs), detail = it.count?.let { times -> "${count(times)} 次" })
                }
            }
        }
    }
    val realBluetooth = app.bluetoothMah > 0 && !report.system.bluetoothShared
    val scanned = stats.scanCount > 0 || stats.proxyScans.isNotEmpty() || stats.managedScans > 0
    if (realBluetooth || scanned) item { Section("蓝牙$scope") { Bluetooth(app, realBluetooth, scanned) } }
    if (report.system.hasFreezeData && (stats.frozen > 0 || stats.thawed > 0 || stats.died > 0)) item { Freezing(app, scope) }
}

/** 组件名只留最后一段，前面的包名和应用重复。 */
private fun shortName(name: String) = name.substringAfter('/').let { if ('/' in name) it.substringAfterLast('.') else name }

/** 系统替应用拿的锁名字很长，译成来由加组件名；应用自己起的名字照写。 */
fun wakelockName(name: String) = when {
    name.startsWith("*alarm*") -> "处理闹钟"
    name.startsWith("*job*") -> "后台任务 · " + shortName(name)
    else -> name
}

@Composable
private fun Queue(pending: List<Alarm>) = Section("待触发闹钟（${count(pending.sumOf { it.pending })} 个）") {
    val alarms = pending.sortedWith(compareByDescending<Alarm> { it.wakes }.thenBy { it.next })
    alarms.take(TOP).forEachIndexed { i, alarm ->
        if (i > 0) {
            Gap(10.dp)
            Hairline()
            Gap(10.dp)
        }
        Text(alarm.name, fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Gap(2.dp)
        val next = alarm.next?.let { if (it > 0) "${duration(it)}后" else "已到点" }
        val repeat = if (alarm.repeat > 0) "每 ${duration(alarm.repeat)}" else null
        val window = if (alarm.window > 0) "可推迟 ${duration(alarm.window)}" else null
        Note(listOfNotNull(next, repeat, window, if (alarm.wakes) "会叫醒手机" else "不叫醒手机").joinToString(" · "))
        val ago = alarm.lastAgo
        if (alarm.served > 0 && ago != null) Note("开机后触发 ${count(alarm.served)} 次 · 最近 ${duration(ago)}前")
    }
}

@Composable
private fun Wakelocks(app: AppUsage, scope: String) = Section("唤醒锁$scope") {
    val stats = app.stats
    if (stats.wakelockMs > 0) {
        Note("累计持锁 ${fineDuration(stats.wakelockMs)} · 后台 ${fineDuration(stats.wakelockBgMs)}")
        Gap(4.dp)
    }
    val max = stats.wakelocks[0].timeMs.toDouble()
    stats.wakelocks.take(TOP).forEach {
        val translated = wakelockName(it.name)
        RankRow(translated, fineDuration(it.timeMs), it.timeMs / max, detail = "${count(it.count)} 次", detailWidth = 48.dp, mono = translated == it.name)
    }
}

@Composable
private fun Network(app: AppUsage, report: Report, scope: String) = Section("网络流量$scope") {
    val traffic = app.stats.traffic
    ValueRow("移动数据", bytes(traffic.mobileBytes), detail = "后台 ${bytes(traffic.mobileBgBytes)}", valueWidth = 62.dp)
    ValueRow("Wi-Fi", bytes(traffic.wifiBytes), detail = "后台 ${bytes(traffic.wifiBgBytes)}", valueWidth = 62.dp)
    if (traffic.wakeups > 0) ValueRow("网络唤醒", "${count(traffic.wakeups)} 次", detail = "移动 ${count(traffic.mobileWakeups)} · Wi-Fi ${count(traffic.wifiWakeups)}", valueWidth = 62.dp)
    val whole = report.system.traffic
    val all = report.system.components["mobile_radio"] ?: 0.0
    if (all <= 0 || whole.mobilePackets <= 0 || traffic.radioMs <= 0) return@Section
    Subhead("移动网络全机占比")
    val power = (app.whole ?: app).components["mobile_radio"] ?: 0.0
    val radio = report.uidStats.values.sumOf { it.traffic.radioMs }.toDouble()
    for ((name, part, total) in listOf(
        Triple("移动网络耗电", power, all), Triple("数据包", traffic.mobilePackets.toDouble(), whole.mobilePackets.toDouble()), Triple("射频活跃（占各应用合计）", traffic.radioMs.toDouble(), radio),
    )) RankRow(name, percent(part, total), part / total)
}

@Composable
private fun Estimate(app: AppUsage, whole: AppUsage, report: Report) {
    val uid = uidText(app.uid)
    val share = percent(app.cpuMs.toDouble(), app.uidCpuMs.toDouble())
    Note(
        "${app.sharedBy} 个组件共用 $uid。" + if (app.unattributed) {
            "汇总不属于具体包名的系统进程 CPU，以及屏幕、网络等公共耗电。"
        } else {
            "按进程 CPU 时间拆分，本包占 $share；屏幕、网络等公共耗电归入“未归属到包”。"
        },
    )
    Gap(8.dp)
    ValueRow("$uid 总耗电", "${mah(whole.totalMah)} mAh")
    ValueRow("其中 CPU", "${mah(whole.components["cpu"] ?: 0.0)} mAh")
    if (report.system.hasScreenSplit) ValueRow("其中熄屏", "${mah(whole.screenOffMah)} mAh")
    ValueRow(if (app.unattributed) "未归属进程 CPU" else "本包进程 CPU", fineDuration(app.cpuMs), detail = share)
    ValueRow("$uid 进程总 CPU", fineDuration(app.uidCpuMs))
}

@Composable
private fun Bluetooth(app: AppUsage, realBluetooth: Boolean, scanned: Boolean) {
    if (!scanned) {
        if (realBluetooth) Note("蓝牙通信耗电 ${mah(app.bluetoothMah)} mAh，无扫描记录")
        return
    }
    val stats = app.stats
    ValueRow("扫描次数", "${count(stats.scanCount)} 次")
    ValueRow("扫描时长", fineDuration(stats.scanMs))
    ValueRow("后台扫描", fineDuration(stats.scanBgMs))
    ValueRow("扫描结果", "${count(stats.scanResults)} 个")
    if (stats.proxyScans.isNotEmpty()) ValueRow("系统代扫", "${stats.proxyScans.size} 次", detail = "最近 ${stats.proxyScans.last()}")
    if (stats.managedScans > 0) ValueRow("后台扫描受控", "${stats.managedScans} 次")
}

private fun LazyListScope.limits(app: AppUsage, ui: UiState) {
    val tags = app.tags
    if (tags.isEmpty()) {
        item { Section(null) { Note("无特殊省电豁免或限制") } }
    } else {
        item("tags") {
            Section("豁免与限制（${tags.size}）", padding = PaddingValues(top = CardPadding, bottom = 6.dp)) {
                tags.forEachIndexed { index, tag ->
                    if (index > 0) Hairline(Modifier.padding(horizontal = CardPadding))
                    Column(
                        Modifier.fillMaxWidth().clickable { ui.openTag = tag }.padding(horizontal = CardPadding, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(tag.title, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                            Pill(tag.level.label, LocalAppColors.current.tag(tag.level), LocalAppColors.current.tagFill(tag.level))
                            Chevron()
                        }
                        Note(tag.about)
                        val entries = app.hits.filter { it.tag == tag }.map { it.entry }.distinct()
                        if (entries.isNotEmpty()) MonoNote(entries.take(HITS).joinToString("\n") + if (entries.size > HITS) "\n等 ${entries.size} 条" else "")
                    }
                }
            }
        }
    }
    packages(app)
    if (app.pushChannels.isNotEmpty()) item { Push(app) }
    else if (app.notificationsOff) item { Section("通知") { Note("已关闭全部通知") } }
}

private fun LazyListScope.processes(app: AppUsage, source: Source) {
    item {
        val log = source.processLog
        Section("当前进程（${app.processes.size}）") {
            if (app.processes.isEmpty()) Note("未在运行")
            app.processes.forEach { process ->
                val state = processStateName(process.state) + if (process.frozen) " · 已冻结" else ""
                val memory = log?.memoryKb?.get(process.pid)?.let { bytes(it * 1024) }
                if (memory != null) {
                    ValueRow(process.name, memory, detail = state, valueWidth = 62.dp, mono = true)
                } else {
                    ValueRow(process.name, state, mono = true)
                }
            }
            if (log != null && app.processes.size > 1) {
                val total = app.processes.sumOf { log.memoryKb[it.pid] ?: 0 }
                if (total > 0) {
                    Hairline(Modifier.padding(vertical = 4.dp))
                    ValueRow("内存合计", bytes(total * 1024), bold = true, valueWidth = 62.dp)
                }
            }
        }
    }
    if (app.services.isNotEmpty()) item { Services(app) }
    item {
        val log = source.processLog
        if (log == null) Pending(source.awaits(Extra.Processes), "未读到系统事件日志") else Starts(app, log)
    }
}

/** 进程什么时候启动、被谁拉起、为什么结束。 */
@Composable
private fun Starts(app: AppUsage, log: ProcessLog) {
    val scope = if (app.ownsUidStats) "" else " · ${uidText(app.uid)}"
    Section("进程启停（${clock(log.from)} 起$scope）") {
        val events = log.byUid[app.uid].orEmpty()
        if (events.isEmpty()) return@Section Note("此期间无进程启停记录")
        val (starts, ends) = events.partition { it.started }
        var firstGroup = true
        for ((title, list) in listOf("启动原因（${starts.size}）" to starts, "结束原因（${ends.size}）" to ends)) {
            if (list.isEmpty()) continue
            Subhead(title, first = firstGroup)
            firstGroup = false
            list.groupingBy { it.reason }.eachCount().entries.sortedByDescending { it.value }.take(5).forEach { RankRow(it.key, "${it.value} 次", it.value.toDouble() / list.size) }
        }
        Subhead("最近记录")
        events.take(TOP).forEach { event ->
            Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(clock(event.time), style = tabularStyle(), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.5.sp, lineHeight = 19.sp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text((if (event.started) "启动 · " else "结束 · ") + event.reason, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
                    val detail = listOf(event.process, shortName(event.detail)).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (detail.isNotEmpty()) MonoNote(detail, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Services(app: AppUsage) = Section("当前服务（${app.services.size}）") {
    app.services.sortedByDescending { it.foreground }.forEachIndexed { i, service ->
        if (i > 0) {
            Gap(9.dp)
            Hairline()
            Gap(9.dp)
        }
        Text(service.cls.substringAfterLast('.'), fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val state = if (service.foreground) "前台服务" + (if (service.types.isEmpty()) "" else "（${service.types}）") else null
        val caller = if (service.caller.isEmpty()) null else "由 ${service.caller} 启动或绑定"
        val clients = if (service.clients.isEmpty()) null else "被 ${service.clients.take(4).joinToString("、")} 绑定"
        listOfNotNull(state, caller, clients).joinToString(" · ").ifEmpty { null }?.let {
            Gap(2.dp)
            Note(it)
        }
    }
}

private fun importance(channel: PushChannel) = when (channel.importance) {
    0 -> "已关"
    1 -> "最低（折叠静音）"
    2 -> "低（静音）"
    3 -> "默认（响铃）"
    4, 5 -> "紧急（横幅）"
    else -> "开启"
}

@Composable
private fun Push(app: AppUsage) = Section("小米推送渠道（${app.pushChannels.size}）") {
    if (app.notificationsOff) {
        Note("已关闭全部通知，推送不会弹出。")
        Gap(4.dp)
    }
    app.pushChannels.forEach { ValueRow(it.name.ifEmpty { it.id }, importance(it)) }
}

@Composable
private fun Freezing(app: AppUsage, scope: String) = Section("冻结与解冻$scope") {
    val stats = app.stats
    ValueRow("冻结次数", "${count(stats.frozen)} 次")
    ValueRow("解冻次数", "${count(stats.thawed)} 次")
    if (stats.died > 0) ValueRow("冻结期退出", "${stats.died} 次")
    Reasons("解冻原因", stats.thawReasons, stats.thawed)
    Reasons("冻结原因", stats.freezeReasons, stats.frozen)
    if (stats.recent.isNotEmpty()) {
        Subhead("最近记录")
        stats.recent.forEach { MonoNote(it) }
    }
}

@Composable
private fun Reasons(title: String, reasons: Map<String, Int>, total: Int) {
    if (reasons.isEmpty() || total <= 0) return
    Subhead(title)
    reasons.entries.sortedByDescending { it.value }.take(6).forEach { RankRow(it.key, "${count(it.value)} 次", it.value.toDouble() / total) }
}

@Composable
private fun RawText(text: String) = SelectionContainer {
    Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp)
}

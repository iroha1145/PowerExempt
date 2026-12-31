package local.powerexempt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.powerexempt.data.AppUsage
import local.powerexempt.data.NONE
import local.powerexempt.data.Report
import local.powerexempt.data.Tag
import local.powerexempt.data.TagLevel
import local.powerexempt.data.UidStats
import local.powerexempt.data.WakeSource
import local.powerexempt.data.averageMa
import local.powerexempt.data.bytes
import local.powerexempt.data.componentName
import local.powerexempt.data.count
import local.powerexempt.data.duration
import local.powerexempt.data.exemptGroups
import local.powerexempt.data.fineDuration
import local.powerexempt.data.mah
import local.powerexempt.data.percent
import local.powerexempt.data.spaced
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val TOP = 5

/** 整机数据。双栏时左栏看状态耗电与硬件分布，右栏看唤醒与后台持锁。 */
@Composable
fun SystemPage(report: Report, source: Source, ui: UiState, part: Part) = SubPage(
    ui, "system-$part", title = if (part.main) "系统" else "", subtitle = if (part.main) sinceText(report) else "", largeTitle = part.main, bar = part.bar,
    actions = { if (part.actions) TopActions(source, ui) },
) {
    fun open(uid: Int) {
        report.apps.filter { it.uid == uid }.maxByOrNull { it.totalMah }?.let { ui.open(Page.Detail(it.key)) }
    }
    val system = report.system
    val hasBluetooth = (system.components["bluetooth"] ?: 0.0) >= 0.5 ||
        report.uidStats.values.any { it.scanMs > 0 || it.proxyScans.isNotEmpty() }
    val hasLevels = listOf(system.brightnessMs, system.signalMs, system.wifiSignalMs).any { it.sum() > 0 }
    if (part.main) {
        source.battery?.let { battery -> item("battery") { BatteryCard(battery, report, source, ui) } }
        if (report.warnings.isNotEmpty()) item { Section("读取异常") { report.warnings.forEach { Note(it) } } }
        item { StatesAndPower(report) }
        if (system.components.values.any { it >= 0.5 } || system.unallocated >= 0.5) item { Components(report, ui) }
        item { Exempt(report) }
        if (hasLevels) item { Levels(report) }
        if (hasBluetooth) item { Bluetooth(report, ::open) }
    }
    if (!part.rest) return@SubPage
    if (system.wakeReasons.isNotEmpty()) item { WakeReasons(report) }
    val hasLocks = report.uidStats.values.any { it.wakelockBgMs > 0 }
    val hasNetWakes = report.uidStats.values.any { it.traffic.wakeups > 0 }
    if (hasLocks || hasNetWakes) item { AppWakeAndLock(report, source, ui, hasLocks, hasNetWakes) }
    if (system.traffic.bytes > 0 || hasNetWakes) item { Network(report) }
    if (system.kernelWakelocks.isNotEmpty()) item { Wakelocks(report) }
    if (system.hasFreezeData) item { Freezes(report, ::open) }
    val push = report.apps.filter { it.pushChannels.isNotEmpty() }.sortedByDescending { it.pushChannels.size }
    val integrated = report.apps.count { app -> app.hits.any { it.tag == Tag.MiPush } }
    if (integrated > 0 || push.isNotEmpty()) item { MiPush(push, integrated) { ui.open(Page.Detail(it.key)) } }
}

private class Phase(val name: String, val ms: Long, val mah: Double, val color: Color)

/** 状态时长与实测电流合并为一张卡片，消除连续两张卡重复列出相同三段休眠时长与均值。 */
@Composable
private fun StatesAndPower(report: Report) = Section("状态与耗电（${duration(report.batteryMs)}）") {
    val colors = LocalAppColors.current
    val system = report.system
    val screenOnMs = (report.batteryMs - report.screenOffMs).coerceAtLeast(0)
    val screenOnMah = (system.dischargeMah - system.screenOffMah).coerceAtLeast(0.0)
    val awakeOffMs = (report.screenOffMs - system.lightIdleMs - system.deepIdleMs).coerceAtLeast(0)
    val awakeOffMah = (system.screenOffMah - system.lightDozeMah - system.deepDozeMah).coerceAtLeast(0.0)
    val phases = listOf(
        Phase("亮屏", screenOnMs, screenOnMah, colors.foreground),
        Phase("熄屏未休眠", awakeOffMs, awakeOffMah, colors.background),
        Phase("浅度休眠", system.lightIdleMs, system.lightDozeMah, colors.lightSleep),
        Phase("深度休眠", system.deepIdleMs, system.deepDozeMah, colors.deepSleep),
    )
    val hasMeasured = system.dischargeMah > 0 || system.screenOffMah > 0
    val hasOff = hasMeasured && (report.screenOffMs > 0 || system.screenOffMah > 0)
    fun spoken(name: String, ms: Long, mah: Double) = "$name ${duration(ms)}，占 ${percent(ms.toDouble(), report.batteryMs.toDouble())}" +
        (if (hasMeasured) "，放电 ${mah(mah)} 毫安时" else "") + averageMa(mah, ms).let { if (!hasMeasured || it == NONE) "" else "，平均 $it 毫安" }
    val description = phases.map { spoken(it.name, it.ms, it.mah) } +
        if (hasOff) listOf(spoken("熄屏合计", report.screenOffMs, system.screenOffMah)) else emptyList()
    Column(Modifier.describe(description.joinToString("；"))) {
        SegmentBar(phases.map { it.ms.toDouble() to it.color }, Modifier.padding(bottom = 10.dp), height = 20.dp, radius = 7.dp)
        for (phase in phases) {
            StatePhaseRow(
                phase.name, percent(phase.ms.toDouble(), report.batteryMs.toDouble()), duration(phase.ms),
                if (hasMeasured) mah(phase.mah) else null, averageMa(phase.mah, phase.ms), dot = phase.color,
            )
        }
        if (hasOff) {
            Hairline(Modifier.padding(vertical = 4.dp))
            StatePhaseRow(
                "熄屏合计", percent(report.screenOffMs.toDouble(), report.batteryMs.toDouble()), duration(report.screenOffMs),
                mah(system.screenOffMah), averageMa(system.screenOffMah, report.screenOffMs), bold = true,
            )
        }
    }
    val hasExtras = system.deepIdleCount > 0 || system.screenDozeMah > 0 || system.powerSaveMs > 0 || system.dischargePercent > 0
    if (hasExtras) {
        Hairline(Modifier.padding(vertical = 4.dp))
        if (system.deepIdleCount > 0) ValueRow("深睡次数", "${count(system.deepIdleCount)} 次")
        if (system.screenDozeMah > 0) ValueRow("熄屏显示", "${mah(system.screenDozeMah)} mAh")
        if (system.powerSaveMs > 0) {
            ValueRow("省电模式", duration(system.powerSaveMs), detail = "占 ${percent(system.powerSaveMs.toDouble(), report.batteryMs.toDouble())}")
        }
        if (system.dischargePercent > 0) ValueRow("状态栏累计下降", "${system.dischargePercent}%")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatePhaseRow(
    name: String, share: String, time: String, drained: String?, average: String,
    dot: Color? = null, bold: Boolean = false,
) {
    val soft = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val ink = MiuixTheme.colorScheme.onSurface
    // 窄屏大字号时名称、时长、占比放不进一行，占比挪到第二行。
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        val narrow = maxWidth < with(LocalDensity.current) { 230.sp.toDp() }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (dot != null) Dot(dot) else HGap(8.dp)
                Text(name, Modifier.weight(1f), fontSize = 14.5.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium)
                Text(time, style = tabularStyle(), color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (!narrow) Text(share, Modifier.widthIn(min = 40.dp), style = tabularStyle(), color = soft, fontSize = 12.5.sp, textAlign = TextAlign.End, maxLines = 1)
            }
            val second = listOfNotNull(if (narrow) share else null, drained?.let { "放电 $it mAh" }, if (drained != null && average != NONE) "均值 $average mA" else null)
            // 一项一个 Text，放不下时整项换行，不把一个数拆成两行。
            FlowRow(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                second.forEachIndexed { i, part ->
                    Text(if (i > 0) "· $part" else part, style = tabularStyle(), color = soft, fontSize = 12.5.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

/** 不同豁免等级的应用后台各用掉多少。 */
@Composable
private fun Exempt(report: Report) = Section("豁免与后台耗电") {
    val groups = remember(report) { exemptGroups(report) }
    val max = groups.maxOf { it.backgroundMah }.coerceAtLeast(1.0)
    for (group in groups) {
        val name = when (group.level) {
            TagLevel.Strong -> "强豁免"
            TagLevel.Partial -> "一般豁免"
            else -> "无豁免"
        }
        RankRow(
            name, "后台 ${mah(group.backgroundMah)} mAh", group.backgroundMah / max,
            LocalAppColors.current.background, detail = "${group.apps} 项", detailWidth = 38.dp,
        )
    }
    Note("不含未归属到包的部分" + if (report.system.bluetoothShared) "，已扣掉系统均摊的蓝牙" else "")
}

/** 亮度和信号各分五档，用同一种颜色由浅到深表示由低到高。 */
@Composable
private fun Levels(report: Report) = Section("亮度与信号分布") {
    val system = report.system
    LevelBar("屏幕亮度", system.brightnessMs, listOf("极暗", "较暗", "中等", "较亮", "极亮"))
    if (system.signalMs.sum() > 0) {
        if (system.brightnessMs.sum() > 0) Gap(16.dp)
        LevelBar("移动信号", system.signalMs, listOf("无信号", "弱", "中等", "良好", "极好"))
    }
    if (system.wifiSignalMs.sum() > 0) {
        if (system.brightnessMs.sum() + system.signalMs.sum() > 0) Gap(16.dp)
        LevelBar("Wi-Fi 信号", system.wifiSignalMs, listOf("极弱", "弱", "中等", "良好", "极好"))
    }
}

@Composable
private fun LevelBar(title: String, times: List<Long>, names: List<String>) {
    val steps = LocalAppColors.current.steps
    val total = times.sum().toDouble()
    if (total <= 0) return
    Text(title, Modifier.padding(bottom = 7.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Column(Modifier.describe("$title，" + times.indices.joinToString("，") { "${names[it]} ${percent(times[it].toDouble(), total)}" }), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SegmentBar(times.mapIndexed { i, ms -> ms.toDouble() to steps[i] }, height = 16.dp, radius = 5.dp)
        Row {
            times.forEachIndexed { i, ms ->
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(steps[i], size = 7.dp)
                        Text(names[i], color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp, maxLines = 1)
                    }
                    Text(percent(ms.toDouble(), total), Modifier.padding(start = 12.dp), style = tabularStyle(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** 后台持锁与网络唤醒合并为单张排行卡；闹钟唤醒已在“应用 → 唤醒”提供完整排序与筛选。 */
@Composable
private fun AppWakeAndLock(report: Report, source: Source, ui: UiState, hasLocks: Boolean, hasNetWakes: Boolean) {
    val mode = when {
        !hasLocks -> 1
        !hasNetWakes -> 0
        else -> ui.systemRank.coerceIn(0, 1)
    }
    val title = when {
        hasLocks && hasNetWakes -> "后台持锁与网络唤醒"
        hasLocks -> "后台唤醒锁排行"
        else -> "网络唤醒排行"
    }
    Section(title) {
        if (hasLocks && hasNetWakes) {
            InlineSwitch(listOf("后台唤醒锁", "网络唤醒"), mode) { ui.systemRank = it }
            Gap(8.dp)
        }
        val stats = report.uidStats.entries
        val of: (UidStats) -> Double = if (mode == 0) ({ it.wakelockBgMs.toDouble() }) else ({ it.traffic.wakeups.toDouble() })
        val text: (UidStats) -> String = if (mode == 0) ({ fineDuration(it.wakelockBgMs) }) else ({ "${count(it.traffic.wakeups)} 次" })
        val top = stats.filter { of(it.value) > 0 }.sortedByDescending { of(it.value) }.take(TOP)
        val anyClickable = top.any { (uid, _) -> report.apps.any { it.uid == uid } }
        top.forEach { (uid, one) -> AppRankRow(report, source, ui, uid, text(one), of(one) / of(top[0].value), reserveChevron = anyClickable) }
    }
}

@Composable
private fun InlineSwitch(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = LocalAppColors.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.tile).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                    .background(if (active) MiuixTheme.colorScheme.surfaceContainer else Color.Transparent)
                    .selectable(active, role = Role.Tab) { onSelect(index) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (active) colors.foreground else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun Network(report: Report) = Section("全机流量") {
    val traffic = report.system.traffic
    ValueRow("移动数据", bytes(traffic.mobileBytes))
    ValueRow("Wi-Fi", bytes(traffic.wifiBytes))
    if (traffic.radioMs > 0) ValueRow("移动射频活跃", duration(traffic.radioMs), detail = "${count(traffic.radioCount)} 次")
    val wakeups = report.uidStats.values.map { it.traffic }
    val mobile = wakeups.sumOf { it.mobileWakeups }
    val wifi = wakeups.sumOf { it.wifiWakeups }
    ValueRow("网络唤醒", "${count(mobile + wifi)} 次", detail = "移动 ${count(mobile)} · Wi-Fi ${count(wifi)}")
}

@Composable
private fun WakeReasons(report: Report) {
    val reasons = report.system.wakeReasons
    Section("内核唤醒源（${count(reasons.sumOf { it.count })} 次）") {
        val groups = reasons.groupBy { WakeSource.of(it.name) }.entries.sortedByDescending { group -> group.value.sumOf { it.count } }
        val max = groups[0].value.sumOf { it.count }.coerceAtLeast(1).toDouble()
        val anyTime = groups.any { (_, list) -> list.sumOf { it.timeMs } > 0 }
        for ((source, list) in groups) {
            val times = list.sumOf { it.count }
            val ms = list.sumOf { it.timeMs }
            RankRow(
                source.label, "${count(times)} 次", times / max,
                detail = if (!anyTime) null else if (ms > 0) fineDuration(ms) else NONE,
                detailWidth = if (anyTime) 62.dp else Dp.Unspecified,
                about = list[0].name, aboutMono = true,
            )
        }
    }
}

@Composable
private fun Wakelocks(report: Report) = Section("内核唤醒锁") {
    val locks = report.system.kernelWakelocks
    val max = locks[0].timeMs.coerceAtLeast(1).toDouble()
    // 别处看不到内核唤醒锁，多列几条。
    locks.take(8).forEach {
        RankRow(
            it.name, fineDuration(it.timeMs), it.timeMs / max, detail = "${count(it.count)} 次", detailWidth = 58.dp, mono = true,
            about = if (it.name == "PowerManagerService.WakeLocks") "应用层唤醒锁合计" else null,
        )
    }
}

@Composable
private fun Components(report: Report, ui: UiState) = Section("硬件分项（系统估算）") {
    val system = report.system
    val shown = system.components.entries.filter { it.value >= 0.5 }.sortedByDescending { it.value }
    val anyClickable = shown.any { (name, _) -> report.apps.any { (it.components[name] ?: 0.0) > 0 } }
    shown.forEach { (name, value) ->
        val used = report.apps.any { (it.components[name] ?: 0.0) > 0 }
        val estimated = name == "cpu" && system.cpuEstimated
        val title = componentName(name) + if (estimated) " · 估算" else ""
        val prefix = if (estimated) "≈" else ""
        RankRow(
            title, "$prefix${mah(value)} mAh", value / report.drainMah,
            detail = percent(value, report.drainMah), detailWidth = 40.dp,
            reserveChevron = anyClickable, onClick = if (used) ({ ui.showComponent(name) }) else null,
        )
    }
    if (system.unallocated >= 0.5) {
        val missing = system.missingComponents.joinToString("、") { componentName(it) }
        RankRow(
            "未分项", "${mah(system.unallocated)} mAh", system.unallocated / report.drainMah,
            LocalAppColors.current.neutral,
            detail = percent(system.unallocated, report.drainMah), detailWidth = 40.dp,
            about = missing.takeIf { it.isNotEmpty() }?.let { spaced("系统没有单独列出$it") },
            reserveChevron = anyClickable,
        )
    }
}

@Composable
private fun Freezes(report: Report, open: (Int) -> Unit) {
    val system = report.system
    val range = if (system.freezeLogFrom.isEmpty()) "" else "（${system.freezeLogFrom} – ${system.freezeLogTo}）"
    Section("冻结与解冻$range") {
        system.frozenNow?.let { ValueRow("当前冻结进程", "$it 个") }
        val total = system.thawReasons.values.sum()
        if (total > 0) Subhead("解冻原因", first = system.frozenNow == null)
        system.thawReasons.entries.sortedByDescending { it.value }.take(TOP).forEach {
            RankRow(it.key, "${count(it.value)} 次", it.value.toDouble() / total)
        }
        val thawed = report.uidStats.entries.filter { it.value.thawed > 0 }.sortedByDescending { it.value.thawed }.take(TOP)
        if (thawed.isEmpty()) return@Section
        Subhead("解冻排行")
        val max = thawed[0].value.thawed.toDouble()
        val anyClickable = thawed.any { (uid, _) -> report.apps.any { it.uid == uid } }
        thawed.forEach { (uid, stats) ->
            val canOpen = report.apps.any { it.uid == uid }
            RankRow(
                report.nameOf(uid), "${count(stats.thawed)} 次", stats.thawed / max,
                reserveChevron = anyClickable, onClick = if (canOpen) ({ open(uid) }) else null,
            )
        }
    }
}

@Composable
private fun Bluetooth(report: Report, open: (Int) -> Unit) = Section("蓝牙") {
    val system = report.system
    val btMah = system.components["bluetooth"] ?: 0.0
    Note(
        "总计 ${mah(btMah)} mAh" + if (system.bluetoothShared) {
            " · 系统均摊到 ${system.bluetoothSharedCount} 项（各 ${mah(system.bluetoothSharedMah)} mAh），不代表实际用量"
        } else {
            ""
        },
    )
    val scans = report.uidStats.entries.filter { it.value.scanMs > 0 || it.value.proxyScans.isNotEmpty() }.sortedByDescending { it.value.scanMs }
    if (scans.isEmpty()) return@Section
    Subhead("扫描时长")
    val max = scans[0].value.scanMs.coerceAtLeast(1).toDouble()
    val shown = scans.take(TOP)
    val anyClickable = shown.any { (uid, _) -> report.apps.any { it.uid == uid } }
    shown.forEach { (uid, stats) ->
        val detail = "后台 ${fineDuration(stats.scanBgMs)}" + if (stats.proxyScans.isEmpty()) "" else " · 代扫 ${stats.proxyScans.size} 次"
        val canOpen = report.apps.any { it.uid == uid }
        RankRow(
            report.nameOf(uid), fineDuration(stats.scanMs), stats.scanMs / max, detail = detail,
            reserveChevron = anyClickable, onClick = if (canOpen) ({ open(uid) }) else null,
        )
    }
}

@Composable
private fun MiPush(apps: List<AppUsage>, integrated: Int, open: (AppUsage) -> Unit) = Section("小米推送") {
    Note("装有推送组件 $integrated 项 · 已建渠道 ${apps.size} 项")
    Gap(4.dp)
    for (app in apps) {
        val size = app.pushChannels.size
        val off = app.pushChannels.count { it.importance == 0 }
        val detail = listOfNotNull(if (off > 0) "$off 个已关" else null, if (app.notificationsOff) "通知全关" else null).joinToString(" · ").ifEmpty { null }
        RankRow(app.label, "$size 个渠道", (size - off).toDouble() / size, detail = detail) { open(app) }
    }
}

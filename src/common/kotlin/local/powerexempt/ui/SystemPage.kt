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
import local.powerexempt.data.plural
import local.powerexempt.data.spaced
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val TOP = 5

/** 整机数据。双栏时左栏看状态耗电与硬件分布，右栏看唤醒与后台持锁。 */
@Composable
fun SystemPage(report: Report, source: Source, ui: UiState, part: Part) = SubPage(
    ui, "system-$part", title = if (part.main) tr("系统", "System") else "", subtitle = if (part.main) sinceText(report) else "", largeTitle = part.main, bar = part.bar,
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
        if (report.warnings.isNotEmpty()) item { Section(tr("读取异常", "Read problems")) { report.warnings.forEach { Note(it) } } }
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
private fun StatesAndPower(report: Report) = Section(tr("状态与耗电（${duration(report.batteryMs)}）", "States and drain (${duration(report.batteryMs)})")) {
    val colors = LocalAppColors.current
    val system = report.system
    val screenOnMs = (report.batteryMs - report.screenOffMs).coerceAtLeast(0)
    val screenOnMah = (system.dischargeMah - system.screenOffMah).coerceAtLeast(0.0)
    val awakeOffMs = (report.screenOffMs - system.lightIdleMs - system.deepIdleMs).coerceAtLeast(0)
    val awakeOffMah = (system.screenOffMah - system.lightDozeMah - system.deepDozeMah).coerceAtLeast(0.0)
    val phases = listOf(
        Phase(tr("亮屏", "Screen on"), screenOnMs, screenOnMah, colors.foreground),
        Phase(tr("熄屏未休眠", "Screen off, awake"), awakeOffMs, awakeOffMah, colors.background),
        Phase(tr("浅度休眠", "Light Doze"), system.lightIdleMs, system.lightDozeMah, colors.lightSleep),
        Phase(tr("深度休眠", "Deep Doze"), system.deepIdleMs, system.deepDozeMah, colors.deepSleep),
    )
    val hasMeasured = system.dischargeMah > 0 || system.screenOffMah > 0
    val hasOff = hasMeasured && (report.screenOffMs > 0 || system.screenOffMah > 0)
    fun spoken(name: String, ms: Long, mah: Double) = tr("$name ${duration(ms)}，占 ${percent(ms.toDouble(), report.batteryMs.toDouble())}", "$name ${duration(ms)}, ${percent(ms.toDouble(), report.batteryMs.toDouble())}") +
        (if (hasMeasured) tr("，放电 ${mah(mah)} 毫安时", ", discharged ${mah(mah)} milliamp hours") else "") + averageMa(mah, ms).let { if (!hasMeasured || it == NONE) "" else tr("，平均 $it 毫安", ", averaging $it milliamps") }
    val description = phases.map { spoken(it.name, it.ms, it.mah) } +
        if (hasOff) listOf(spoken(tr("熄屏合计", "Screen off total"), report.screenOffMs, system.screenOffMah)) else emptyList()
    Column(Modifier.describe(description.joinToString(tr("；", "; ")))) {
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
                tr("熄屏合计", "Screen off total"), percent(report.screenOffMs.toDouble(), report.batteryMs.toDouble()), duration(report.screenOffMs),
                mah(system.screenOffMah), averageMa(system.screenOffMah, report.screenOffMs), bold = true,
            )
        }
    }
    val hasExtras = system.deepIdleCount > 0 || system.screenDozeMah > 0 || system.powerSaveMs > 0 || system.dischargePercent > 0
    if (hasExtras) {
        Hairline(Modifier.padding(vertical = 4.dp))
        if (system.deepIdleCount > 0) ValueRow(tr("深睡次数", "Deep Doze sessions"), tr("${count(system.deepIdleCount)} 次", "${count(system.deepIdleCount)}"))
        if (system.screenDozeMah > 0) ValueRow(tr("熄屏显示", "Always-on display"), "${mah(system.screenDozeMah)} mAh")
        if (system.powerSaveMs > 0) {
            ValueRow(tr("省电模式", "Battery Saver"), duration(system.powerSaveMs), detail = tr("占 ${percent(system.powerSaveMs.toDouble(), report.batteryMs.toDouble())}", "${percent(system.powerSaveMs.toDouble(), report.batteryMs.toDouble())} of the time"))
        }
        if (system.dischargePercent > 0) ValueRow(tr("状态栏累计下降", "Total status-bar drop"), "${system.dischargePercent}%")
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
            val second = listOfNotNull(if (narrow) share else null, drained?.let { tr("放电 $it mAh", "Discharged $it mAh") }, if (drained != null && average != NONE) tr("均值 $average mA", "Avg $average mA") else null)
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
private fun Exempt(report: Report) = Section(tr("豁免与后台耗电", "Exemptions and background drain")) {
    val groups = remember(report) { exemptGroups(report) }
    val max = groups.maxOf { it.backgroundMah }.coerceAtLeast(1.0)
    for (group in groups) {
        val name = when (group.level) {
            TagLevel.Strong -> tr("强豁免", "Strong exemption")
            TagLevel.Partial -> tr("一般豁免", "Partial exemption")
            else -> tr("无豁免", "No exemption")
        }
        RankRow(
            name, tr("后台 ${mah(group.backgroundMah)} mAh", "Background ${mah(group.backgroundMah)} mAh"), group.backgroundMah / max,
            LocalAppColors.current.background, detail = tr("${group.apps} 项", "${group.apps} ${plural(group.apps, "app")}"), detailWidth = 38.dp,
        )
    }
    Note(tr("不含未归属到包的部分", "Excludes unattributed drain") + if (report.system.bluetoothShared) tr("，已扣掉系统均摊的蓝牙", ", and leaves out Bluetooth drain that the system split evenly") else "")
}

/** 亮度和信号各分五档，用同一种颜色由浅到深表示由低到高。 */
@Composable
private fun Levels(report: Report) = Section(tr("亮度与信号分布", "Brightness and signal levels")) {
    val system = report.system
    LevelBar(tr("屏幕亮度", "Screen brightness"), system.brightnessMs, listOf(tr("极暗", "Dark"), tr("较暗", "Dim"), tr("中等", "Medium"), tr("较亮", "Light"), tr("极亮", "Bright")))
    if (system.signalMs.sum() > 0) {
        if (system.brightnessMs.sum() > 0) Gap(16.dp)
        LevelBar(tr("移动信号", "Mobile signal"), system.signalMs, listOf(tr("无信号", "None"), tr("弱", "Weak"), tr("中等", "Fair"), tr("良好", "Good"), tr("极好", "Great")))
    }
    if (system.wifiSignalMs.sum() > 0) {
        if (system.brightnessMs.sum() + system.signalMs.sum() > 0) Gap(16.dp)
        LevelBar(tr("Wi-Fi 信号", "Wi-Fi signal"), system.wifiSignalMs, listOf(tr("极弱", "Faint"), tr("弱", "Weak"), tr("中等", "Fair"), tr("良好", "Good"), tr("极好", "Great")))
    }
}

@Composable
private fun LevelBar(title: String, times: List<Long>, names: List<String>) {
    val steps = LocalAppColors.current.steps
    val total = times.sum().toDouble()
    if (total <= 0) return
    Text(title, Modifier.padding(bottom = 7.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Column(Modifier.describe(tr("$title，", "$title, ") + times.indices.joinToString(tr("，", ", ")) { "${names[it]} ${percent(times[it].toDouble(), total)}" }), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
        hasLocks && hasNetWakes -> tr("后台持锁与网络唤醒", "Background wakelocks and network wakeups")
        hasLocks -> tr("后台唤醒锁排行", "Top background wakelocks")
        else -> tr("网络唤醒排行", "Top network wakeups")
    }
    Section(title) {
        if (hasLocks && hasNetWakes) {
            InlineSwitch(listOf(tr("后台唤醒锁", "Background wakelocks"), tr("网络唤醒", "Network wakeups")), mode) { ui.systemRank = it }
            Gap(8.dp)
        }
        val stats = report.uidStats.entries
        val of: (UidStats) -> Double = if (mode == 0) ({ it.wakelockBgMs.toDouble() }) else ({ it.traffic.wakeups.toDouble() })
        val text: (UidStats) -> String = if (mode == 0) ({ fineDuration(it.wakelockBgMs) }) else ({ tr("${count(it.traffic.wakeups)} 次", "${count(it.traffic.wakeups)}×") })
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
private fun Network(report: Report) = Section(tr("全机流量", "Device-wide traffic")) {
    val traffic = report.system.traffic
    ValueRow(tr("移动数据", "Mobile data"), bytes(traffic.mobileBytes))
    ValueRow("Wi-Fi", bytes(traffic.wifiBytes))
    if (traffic.radioMs > 0) ValueRow(tr("移动射频活跃", "Mobile radio active"), duration(traffic.radioMs), detail = tr("${count(traffic.radioCount)} 次", "${count(traffic.radioCount)}×"))
    val wakeups = report.uidStats.values.map { it.traffic }
    val mobile = wakeups.sumOf { it.mobileWakeups }
    val wifi = wakeups.sumOf { it.wifiWakeups }
    ValueRow(tr("网络唤醒", "Network wakeups"), tr("${count(mobile + wifi)} 次", "${count(mobile + wifi)}"), detail = tr("移动 ${count(mobile)} · Wi-Fi ${count(wifi)}", "Mobile ${count(mobile)} · Wi-Fi ${count(wifi)}"))
}

@Composable
private fun WakeReasons(report: Report) {
    val reasons = report.system.wakeReasons
    Section(tr("内核唤醒源（${count(reasons.sumOf { it.count })} 次）", "Kernel wakeup sources (${count(reasons.sumOf { it.count })})")) {
        val groups = reasons.groupBy { WakeSource.of(it.name) }.entries.sortedByDescending { group -> group.value.sumOf { it.count } }
        val max = groups[0].value.sumOf { it.count }.coerceAtLeast(1).toDouble()
        val anyTime = groups.any { (_, list) -> list.sumOf { it.timeMs } > 0 }
        for ((source, list) in groups) {
            val times = list.sumOf { it.count }
            val ms = list.sumOf { it.timeMs }
            RankRow(
                source.label, tr("${count(times)} 次", "${count(times)}×"), times / max,
                detail = if (!anyTime) null else if (ms > 0) fineDuration(ms) else NONE,
                detailWidth = if (anyTime) 62.dp else Dp.Unspecified,
                about = list[0].name, aboutMono = true,
            )
        }
    }
}

@Composable
private fun Wakelocks(report: Report) = Section(tr("内核唤醒锁", "Kernel wakelocks")) {
    val locks = report.system.kernelWakelocks
    val max = locks[0].timeMs.coerceAtLeast(1).toDouble()
    // 别处看不到内核唤醒锁，多列几条。
    locks.take(8).forEach {
        RankRow(
            it.name, fineDuration(it.timeMs), it.timeMs / max, detail = tr("${count(it.count)} 次", "${count(it.count)}×"), detailWidth = 58.dp, mono = true,
            about = if (it.name == "PowerManagerService.WakeLocks") tr("应用层唤醒锁合计", "All app-level wakelocks combined") else null,
        )
    }
}

@Composable
private fun Components(report: Report, ui: UiState) = Section(tr("硬件分项（系统估算）", "By hardware (system estimate)")) {
    val system = report.system
    val shown = system.components.entries.filter { it.value >= 0.5 }.sortedByDescending { it.value }
    val anyClickable = shown.any { (name, _) -> report.apps.any { (it.components[name] ?: 0.0) > 0 } }
    shown.forEach { (name, value) ->
        val used = report.apps.any { (it.components[name] ?: 0.0) > 0 }
        val estimated = name == "cpu" && system.cpuEstimated
        val title = componentName(name) + if (estimated) tr(" · 估算", " · estimated") else ""
        val prefix = if (estimated) "≈" else ""
        RankRow(
            title, "$prefix${mah(value)} mAh", value / report.drainMah,
            detail = percent(value, report.drainMah), detailWidth = 40.dp,
            reserveChevron = anyClickable, onClick = if (used) ({ ui.showComponent(name) }) else null,
        )
    }
    if (system.unallocated >= 0.5) {
        val missing = system.missingComponents.joinToString(tr("、", ", ")) { componentName(it) }
        RankRow(
            tr("未分项", "Unaccounted"), "${mah(system.unallocated)} mAh", system.unallocated / report.drainMah,
            LocalAppColors.current.neutral,
            detail = percent(system.unallocated, report.drainMah), detailWidth = 40.dp,
            about = missing.takeIf { it.isNotEmpty() }?.let { spaced(tr("系统没有单独列出$it", "The system doesn't list $it separately")) },
            reserveChevron = anyClickable,
        )
    }
}

@Composable
private fun Freezes(report: Report, open: (Int) -> Unit) {
    val system = report.system
    val range = if (system.freezeLogFrom.isEmpty()) "" else tr("（${system.freezeLogFrom} – ${system.freezeLogTo}）", " (${system.freezeLogFrom} – ${system.freezeLogTo})")
    Section(tr("冻结与解冻$range", "Freezing and unfreezing$range")) {
        system.frozenNow?.let { ValueRow(tr("当前冻结进程", "Processes frozen now"), tr("$it 个", "$it")) }
        val total = system.thawReasons.values.sum()
        if (total > 0) Subhead(tr("解冻原因", "Unfreeze reasons"), first = system.frozenNow == null)
        system.thawReasons.entries.sortedByDescending { it.value }.take(TOP).forEach {
            RankRow(it.key, tr("${count(it.value)} 次", "${count(it.value)}×"), it.value.toDouble() / total)
        }
        val thawed = report.uidStats.entries.filter { it.value.thawed > 0 }.sortedByDescending { it.value.thawed }.take(TOP)
        if (thawed.isEmpty()) return@Section
        Subhead(tr("解冻排行", "Most unfrozen"))
        val max = thawed[0].value.thawed.toDouble()
        val anyClickable = thawed.any { (uid, _) -> report.apps.any { it.uid == uid } }
        thawed.forEach { (uid, stats) ->
            val canOpen = report.apps.any { it.uid == uid }
            RankRow(
                report.nameOf(uid), tr("${count(stats.thawed)} 次", "${count(stats.thawed)}×"), stats.thawed / max,
                reserveChevron = anyClickable, onClick = if (canOpen) ({ open(uid) }) else null,
            )
        }
    }
}

@Composable
private fun Bluetooth(report: Report, open: (Int) -> Unit) = Section(tr("蓝牙", "Bluetooth")) {
    val system = report.system
    val btMah = system.components["bluetooth"] ?: 0.0
    Note(
        tr("总计 ${mah(btMah)} mAh", "Total ${mah(btMah)} mAh") + if (system.bluetoothShared) {
            tr(" · 系统均摊到 ${system.bluetoothSharedCount} 项（各 ${mah(system.bluetoothSharedMah)} mAh），不代表实际用量", " · the system split it evenly across ${system.bluetoothSharedCount} apps (${mah(system.bluetoothSharedMah)} mAh each), so it doesn't reflect real use")
        } else {
            ""
        },
    )
    val scans = report.uidStats.entries.filter { it.value.scanMs > 0 || it.value.proxyScans.isNotEmpty() }.sortedByDescending { it.value.scanMs }
    if (scans.isEmpty()) return@Section
    Subhead(tr("扫描时长", "Scan time"))
    val max = scans[0].value.scanMs.coerceAtLeast(1).toDouble()
    val shown = scans.take(TOP)
    val anyClickable = shown.any { (uid, _) -> report.apps.any { it.uid == uid } }
    shown.forEach { (uid, stats) ->
        val detail = tr("后台 ${fineDuration(stats.scanBgMs)}", "Background ${fineDuration(stats.scanBgMs)}") + if (stats.proxyScans.isEmpty()) "" else tr(" · 代扫 ${stats.proxyScans.size} 次", " · proxied ${stats.proxyScans.size}×")
        val canOpen = report.apps.any { it.uid == uid }
        RankRow(
            report.nameOf(uid), fineDuration(stats.scanMs), stats.scanMs / max, detail = detail,
            reserveChevron = anyClickable, onClick = if (canOpen) ({ open(uid) }) else null,
        )
    }
}

@Composable
private fun MiPush(apps: List<AppUsage>, integrated: Int, open: (AppUsage) -> Unit) = Section(tr("小米推送", "Mi Push")) {
    Note(tr("装有推送组件 $integrated 项 · 已建渠道 ${apps.size} 项", "Push component in $integrated ${plural(integrated, "app")} · channels created by ${apps.size}"))
    Gap(4.dp)
    for (app in apps) {
        val size = app.pushChannels.size
        val off = app.pushChannels.count { it.importance == 0 }
        val detail = listOfNotNull(if (off > 0) tr("$off 个已关", "$off off") else null, if (app.notificationsOff) tr("通知全关", "All notifications off") else null).joinToString(" · ").ifEmpty { null }
        RankRow(app.label, tr("$size 个渠道", "$size ${plural(size, "channel")}"), (size - off).toDouble() / size, detail = detail) { open(app) }
    }
}

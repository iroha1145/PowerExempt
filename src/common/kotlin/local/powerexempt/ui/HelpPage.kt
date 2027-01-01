package local.powerexempt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.powerexempt.data.Report
import local.powerexempt.data.Tag
import local.powerexempt.data.TagGroup
import local.powerexempt.data.TagLevel
import local.powerexempt.data.bucketName
import local.powerexempt.data.clockSince
import local.powerexempt.data.count
import local.powerexempt.data.duration
import local.powerexempt.data.hasBatchThaw
import local.powerexempt.data.mainThawReason
import local.powerexempt.data.percent
import local.powerexempt.data.spaced
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 一套省电机制。[here] 是本机当前实测状态，[hyperOs] 标记小米专属机制。 */
private class Mechanism(
    val title: String,
    val about: String,
    val here: String?,
    vararg val tags: Tag,
    val hyperOs: Boolean = false,
    val visible: Boolean = true,
)

@Composable
fun HelpPage(report: Report?, source: Source, ui: UiState, canGoBack: Boolean) = SubPage(
    ui, Page.Help.toString(), "说明与设置", if (canGoBack) ui::back else null,
    tabs = listOf("省电机制", "统计口径", "设置"), tab = ui.helpTab, onTab = { ui.helpTab = it },
) {
    when (ui.helpTab) {
        0 -> mechanisms(report, ui)
        1 -> dataNotes()
        else -> settings(source, ui)
    }
}

private fun LazyListScope.settings(source: Source, ui: UiState) {
    item("refresh") { AutoRefresh(source) }
    item("access") {
        Section("读取方式") {
            Note("三种方式执行的是同一组只读查询，不改动系统设置，数据也不会传出手机。用哪种读成了就记住，下次打开直接用。用无线调试或免 root 的 Shizuku 时，重启手机后要重新打开。")
            Note("用无线调试连上一次后，会在后台留一个只读的服务，之后刷新直接找它，不用再连，系统也就不会反复弹“已连接到无线调试”。更新应用、重启手机、把调试全关掉，或者一周没有读过，要再连一次。", Modifier.padding(top = 8.dp))
            for (way in Way.entries) {
                Hairline(Modifier.padding(top = 12.dp))
                val current = source.way == way
                ValueRow(way.label, if (current) "正在使用" else "改用", Modifier.padding(top = 10.dp), onClick = if (current) null else { { source.use(way) } })
                if (way == Way.Wireless && source.resident) ValueRow("后台服务正在运行", "停止", onClick = source::stopResident)
            }
        }
    }
    item("accents") { Accents(ui) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoRefresh(source: Source) = Section("自动刷新") {
    Note("打开应用时会自动读一次新数据，读完之前先显示上次的（一天以内的）。这份数据只存在应用里。")
    Subhead("不在屏幕上时，隔多久读一次")
    FlowRow(Modifier.padding(top = 4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (every in Every.entries) Option(every.label, source.every == every) { source.refreshEvery(every) }
    }
    Note(
        "只走已经放行的读取方式，不会弹提示：Shizuku 没有运行，或者无线调试的后台服务不在时，这次就跳过；用 root 时不在后台读。具体时间由系统安排，熄屏久了会推迟，电量低时暂停；重启手机后，打开一次应用才会恢复。",
        Modifier.padding(top = 12.dp),
    )
    source.lastBackground?.let {
        Hairline(Modifier.padding(top = 12.dp))
        ValueRow("上次后台刷新", clockSince(it.at), Modifier.padding(top = 4.dp), detail = it.failure?.let { why -> spaced("没读成，$why") })
    }
}

@Composable
private fun Option(name: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Text(
        name,
        Modifier.clip(CircleShape).background(if (selected) colors.primary else colors.onSurface.copy(alpha = 0.06f))
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 15.dp, vertical = 10.dp),
        color = if (selected) colors.onPrimary else colors.onSurface, fontSize = 14.sp,
    )
}

@Composable
private fun Accents(ui: UiState) = Section("主题配色") {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        for (accent in Accent.entries) Swatch(accent, ui.accent == accent, Modifier.weight(1f)) { ui.accent = accent }
    }
    Gap(10.dp)
    Note("橙色固定代表后台耗电；应用详情页顶部的背景色自动取自应用图标。")
}

/** 一个色样：左上到右下从氛围色到柔光，选中时外面套一圈。 */
@Composable
private fun Swatch(accent: Accent, selected: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(16.dp)).selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    val dark = isDark()
    val scene = remember(accent, dark) { homeScene(accent, dark, Color.White) }
    val ring = appColors(accent, dark).foreground
    Box(Modifier.size(52.dp).then(if (selected) Modifier.border(2.5.dp, ring, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
        Box(Modifier.size(42.dp).background(Brush.linearGradient(listOf(scene.deep, scene.body, scene.glow)), CircleShape), contentAlignment = Alignment.Center) {
            if (selected) SymbolIcon(MiuixIcons.Symbol.Ok, null, size = 20.dp, tint = Color.White)
        }
    }
    Text(accent.label, color = if (selected) ring else MiuixTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
}

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.mechanisms(report: Report?, ui: UiState) {
    item("guide") {
        Section("怎么管住后台耗电") {
            Bullets(
                "关自启动：不让应用随开机、网络变化启动，或被其他应用顺带拉起。",
                "恢复电池优化：移出 Doze 白名单，熄屏静置后自动断网并推迟同步。",
                "限制后台运行：关掉后台定时任务，前台服务也不能一直留着。",
            )
            Gap(8.dp)
            Note("聊天软件限制后台前，建议先确认它能收到系统推送，避免漏收消息。")
        }
    }
    val all = describe(report)
    val androidList = all.filter { !it.hyperOs }
    val hyperList = all.filter { it.hyperOs }
    item("android") {
        Section("安卓省电机制") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (level in TagLevel.entries) {
                    Pill(level.label, LocalAppColors.current.tag(level), LocalAppColors.current.tagFill(level))
                }
            }
            Gap(4.dp)
            Note("点按标签查看终端查询命令，或筛选带此标签的应用。")
            androidList.forEach { item ->
                Hairline(Modifier.padding(vertical = 12.dp))
                MechanismBlock(item, ui)
            }
        }
    }
    if (hyperList.isNotEmpty()) {
        item("hyper") {
            Section("HyperOS 后台管控") {
                hyperList.forEachIndexed { index, item ->
                    if (index > 0) Hairline(Modifier.padding(vertical = 12.dp))
                    MechanismBlock(item, ui)
                }
            }
        }
    }
}

@Composable
internal fun Layer(name: String, text: String, first: Boolean = false) {
    Subhead(name, first = first)
    Note(text)
}

@Composable
internal fun Bullets(vararg lines: String) = lines.forEachIndexed { i, line ->
    if (i > 0) Gap(8.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${i + 1}", style = tabularStyle(), color = LocalAppColors.current.foreground, fontSize = 13.sp, lineHeight = 19.5.sp, fontWeight = FontWeight.SemiBold)
        Note(line, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MechanismBlock(mechanism: Mechanism, ui: UiState) = Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    Text(mechanism.title, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
    Note(mechanism.about)
    if (!mechanism.here.isNullOrEmpty()) {
        Text(
            mechanism.here, style = tabularStyle(),
            color = MiuixTheme.colorScheme.onSurface, fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
        )
    }
    if (mechanism.tags.isNotEmpty()) {
        FlowRow(
            Modifier.padding(top = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            mechanism.tags.forEach { TagChip(it) { ui.openTag = it } }
        }
    }
}

private fun Report?.showsGroup(group: TagGroup): Boolean {
    if (this == null) return true
    fun anyTag(g: TagGroup) = apps.any { app -> app.hits.any { it.tag.group == g } }
    return when (group) {
        TagGroup.AutoStart -> system.hasSmartPower || anyTag(TagGroup.AutoStart)
        TagGroup.Sleep -> system.hasSmartPower || anyTag(TagGroup.Sleep)
        TagGroup.Freeze -> system.hasFreezeData || anyTag(TagGroup.Freeze)
        TagGroup.MiPush -> anyTag(TagGroup.MiPush) || apps.any { it.pushChannels.isNotEmpty() }
        TagGroup.Location -> anyTag(TagGroup.Location)
        else -> true
    }
}

private fun describe(report: Report?): List<Mechanism> {
    fun having(tag: Tag) = report?.apps.orEmpty().filter { app -> app.hits.any { it.tag == tag } }
    val system = report?.system
    val restricted = having(Tag.BackgroundRestricted)
    val foreground = report?.apps.orEmpty().filter { it.foregroundServices > 0 }
    return listOf(
        Mechanism(
            "省电模式",
            "手动或低电量时开启，限制后台联网并推迟同步与闹钟；白名单应用不受影响。",
            system?.takeIf { it.powerSaveMs > 0 }
                ?.let { "本轮开启 ${duration(it.powerSaveMs)}（${percent(it.powerSaveMs.toDouble(), report.batteryMs.toDouble())}）" },
            Tag.PowerSaveExempt,
        ),
        Mechanism(
            "Doze 熄屏休眠",
            "拔电熄屏后先进入浅度休眠，静置一段时间再进入深度休眠：非白名单应用断网、唤醒锁失效，后台任务推迟到维护窗口集中执行。",
            report?.let(::doze), Tag.DozeSystem, Tag.DozeUser, Tag.DozeRemoved,
        ),
        Mechanism(
            "待机分组（App Standby）",
            "系统按近期使用频率将应用分入活跃、工作集、常用、极少、受限等组，限制每天的后台任务与闹钟次数。",
            report?.let(::buckets), Tag.BucketExempt, Tag.BucketRestricted,
        ),
        Mechanism(
            "后台运行限制",
            "手动开关，力度严于待机分组：后台任务与闹钟不运行，前台服务也会被撤掉前台状态。",
            report?.let {
                val names = if (restricted.isEmpty()) "" else restricted.joinToString("、", "（", "）") { it.label }
                "已限制 ${restricted.size} 项$names"
            },
            Tag.BackgroundRestricted,
        ),
        Mechanism(
            "后台移动数据",
            "控制移动数据下的后台联网权限，普通 Wi-Fi 不受影响。",
            report?.let { "豁免 ${having(Tag.DataExempt).size} 项 · 受限 ${having(Tag.DataRestricted).size} 项" },
            Tag.DataExempt, Tag.DataRestricted,
        ),
        Mechanism(
            "前台服务",
            "音乐、导航、通话、手环连接等通过常驻通知保持运行，熄屏休眠期间一般也不会被断网。",
            report?.let {
                if (foreground.isEmpty()) "当前无前台服务运行"
                else "运行中 ${foreground.size} 项：" + foreground.take(6).joinToString("、") { it.label } + if (foreground.size > 6) " 等" else ""
            },
        ),
        Mechanism(
            "定位开关",
            "关闭系统定位后，普通应用拿不到位置。旧版安卓有一份例外名单，Android 12 起原生系统已不再读取。",
            report?.let { "旧名单里有 ${having(Tag.LocationExempt).size} 项" }, Tag.LocationExempt, visible = report.showsGroup(TagGroup.Location),
        ),
        Mechanism(
            "自启动",
            "控制应用未打开时能否随开机、系统广播或被其他应用拉起。",
            report?.takeIf { it.showsGroup(TagGroup.AutoStart) }?.let { "${having(Tag.AutoStart).size} 个应用允许自启动" },
            Tag.AutoStart, hyperOs = true, visible = report.showsGroup(TagGroup.AutoStart),
        ),
        Mechanism(
            "SmartPower 休眠",
            "应用退到后台闲置后收紧内存，并按类别拦截闹钟、服务、广播与数据接口（Provider）。",
            report?.takeIf { it.system.hasSmartPower }?.let {
                "整包豁免 ${having(Tag.SleepExempt).size} 项 · 进程豁免 ${having(Tag.SleepProcess).size} 项 · 临时豁免 ${having(Tag.SleepTemporary).size} 项"
            },
            Tag.SleepExempt, Tag.SleepProcess, Tag.SleepScreenOn, Tag.SleepAlarm, Tag.SleepService, Tag.SleepProvider, Tag.SleepBroadcast, Tag.SleepTemporary,
            hyperOs = true, visible = report.showsGroup(TagGroup.Sleep),
        ),
        Mechanism(
            "Greeze 进程冻结",
            "暂停后台进程运行，不占 CPU；收到网络包、闹钟或跨进程调用时再临时解冻处理。",
            report?.takeIf { it.system.hasFreezeData }?.let(::freezing), Tag.FreezeExempt, Tag.FreezeWakeable,
            hyperOs = true, visible = report.showsGroup(TagGroup.Freeze),
        ),
        Mechanism(
            "小米系统推送",
            "由系统常驻推送服务统一收发通知；应用未运行或已冻结也能收到消息。",
            report?.let { "${having(Tag.MiPush).size} 个应用装有推送组件" }, Tag.MiPush,
            hyperOs = true, visible = report.showsGroup(TagGroup.MiPush),
        ),
    ).filter { it.visible }
}

private fun doze(report: Report): String? {
    val system = report.system
    val settings = system.idleSettings
    fun time(key: String) = settings[key] ?: 0L
    val parts = buildList {
        if ("light_after_inactive_to" in settings) {
            add("浅度：熄屏 ${duration(time("light_after_inactive_to"))}后进入")
        }
        if ("idle_to" in settings) {
            val still = listOf("inactive_to", "sensing_to", "locating_to", "idle_after_inactive_to").sumOf { time(it) }
            add("深度：静止约 ${duration(still)}后进入")
        }
        if (system.deepIdleMs > 0) {
            add("本轮深睡 ${duration(system.deepIdleMs)}（${system.deepIdleCount} 次）、浅睡 ${duration(system.lightIdleMs)}")
        }
    }
    return parts.joinToString(" · ").ifEmpty { null }
}

private fun buckets(report: Report): String? {
    val sizes = report.apps.flatMap { it.buckets.values }.groupingBy { it }.eachCount().toSortedMap()
    return if (sizes.isEmpty()) null else sizes.entries.joinToString(" · ") { "${bucketName(it.key)} ${it.value}" }
}

private fun freezing(report: Report): String {
    val thawed = report.uidStats.values.sumOf { it.thawed }
    val top = mainThawReason(report.system.thawReasons)
    val reason = if (top == null) "" else "，" + (if (hasBatchThaw(report.system.thawReasons)) "除批量解冻外" else "") + "最多因为“$top”"
    val now = report.system.frozenNow?.let { "当前冻结 $it 个进程" }.orEmpty()
    return when {
        report.system.freezeLogFrom.isEmpty() -> now
        now.isEmpty() -> "累计解冻 ${count(thawed)} 次$reason"
        else -> "$now · 累计解冻 ${count(thawed)} 次$reason"
    }
}

private fun LazyListScope.dataNotes() {
    item("metrics") {
        Section("读数说明") {
            Layer("已用电量", "首页大字百分比 = 放电量 ÷ 电池容量（mAh）。放电量取电量计实测和系统估算里较大的一个。拔掉充电器时电量够高，系统会清零重算，门槛因机型而异：小米和 Pixel 实测 80%，也有充满都不清零的；中途充电不抵扣已放掉的电量。状态栏的百分比由系统换算，两者常差一两个点。", first = true)
            Layer("前台与后台", "后台耗电 = 后台进程 + 前台服务 + 缓存进程；屏幕耗电单独统计。时长不足 10 分钟的阶段误差较大，不显示平均电流。")
            Layer("约等号（≈）", "多个组件共用同一 UID 时，按各自进程的 CPU 时间比例拆分；系统未提供 CPU 耗电的机型（如 ColorOS），按各频点运行时长与内置功耗表估算。")
            Layer("实测与估算", "系统页各阶段的放电量来自电量计，平均电流 = 放电量 ÷ 时长；各应用、各硬件的耗电是估算，加起来和实测对不齐是正常的。")
            Layer("电池温度", "停在系统页时每 3 秒左右读一次。温度和电压要变化够大，系统才会更新，所以可能暂时不动。走势来自电池历史，一般变化 1 度才记一笔，两笔之间是估算，关机时断开。满充容量取这段统计里学到的最大值；和系统的估算容量完全一样时，分不清是不是实测，先不显示。各家给电流的单位不一样，没认出来之前也不显示。插着电却用得更多时，会写“仍在掉电”；各家标的方向也不一样，要先在没插电时打开这张卡片十秒左右，应用才认得出。")
            Layer("醒着、醒来与唤醒锁", "醒着：熄屏后处理器没有休眠。醒来：休眠中被硬件叫醒一次。唤醒锁：有应用或系统拿着它时，熄屏后处理器也不能休眠。")
            Layer("时间线与日志", "系统只保留最近一段电池历史和进程启停记录，写满后会自动覆盖更早的记录。")
        }
    }
}

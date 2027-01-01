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
import local.powerexempt.data.plural
import local.powerexempt.data.spaced
import local.powerexempt.data.tr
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
    ui, Page.Help.toString(), tr("说明与设置", "Help & settings"), if (canGoBack) ui::back else null,
    tabs = listOf(tr("省电机制", "Power saving"), tr("统计口径", "About the data"), tr("设置", "Settings")), tab = ui.helpTab, onTab = { ui.helpTab = it },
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
        Section(tr("读取方式", "Access method")) {
            Note(tr("三种方式执行的是同一组只读查询，不改动系统设置，数据也不会传出手机。用哪种读成了就记住，下次打开直接用。用无线调试或免 root 的 Shizuku 时，重启手机后要重新打开。", "All three methods run the same set of read-only queries. They don't change any system settings, and no data leaves the phone. Whichever one works is remembered and used the next time you open the app. With wireless debugging, or Shizuku without root, you'll need to turn it on again after restarting the phone."))
            Note(tr("用无线调试连上一次后，会在后台留一个只读的服务，之后刷新直接找它，不用再连，系统也就不会反复弹“已连接到无线调试”。更新应用、重启手机、把调试全关掉，或者一周没有读过，要再连一次。", "After connecting once over wireless debugging, a read-only service stays in the background. Later refreshes go straight to it without reconnecting, so the system doesn't keep showing “Wireless debugging connected”. You'll need to connect again after updating the app, restarting the phone, turning debugging off completely, or going a week without a refresh."), Modifier.padding(top = 8.dp))
            for (way in Way.entries) {
                Hairline(Modifier.padding(top = 12.dp))
                val current = source.way == way
                ValueRow(way.label, if (current) tr("正在使用", "In use") else tr("改用", "Switch"), Modifier.padding(top = 10.dp), onClick = if (current) null else { { source.use(way) } })
                if (way == Way.Wireless && source.resident) ValueRow(tr("后台服务正在运行", "Background service is running"), tr("停止", "Stop"), onClick = source::stopResident)
            }
        }
    }
    item("accents") { Accents(ui) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoRefresh(source: Source) = Section(tr("自动刷新", "Auto-refresh")) {
    Note(tr("打开应用时会自动读一次新数据，读完之前先显示上次的（一天以内的）。这份数据只存在应用里。", "Fresh data is read automatically when you open the app. Until that finishes, the last reading is shown (if it's less than a day old). That copy is stored only inside the app."))
    Subhead(tr("不在屏幕上时，隔多久读一次", "How often to read while the app isn't on screen"))
    FlowRow(Modifier.padding(top = 4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (every in Every.entries) Option(every.label, source.every == every) { source.refreshEvery(every) }
    }
    Note(
        tr("只走已经放行的读取方式，不会弹提示：Shizuku 没有运行，或者无线调试的后台服务不在时，这次就跳过；用 root 时不在后台读。具体时间由系统安排，熄屏久了会推迟，电量低时暂停；重启手机后，打开一次应用才会恢复。", "Background reads only use an access method you've already allowed and never show a prompt. If Shizuku isn't running, or the wireless debugging background service is gone, that run is skipped. With root, nothing is read in the background. The system decides the exact timing: runs are delayed when the screen has been off for a while and paused when the battery is low. After a restart, they resume once you've opened the app."),
        Modifier.padding(top = 12.dp),
    )
    source.lastBackground?.let {
        Hairline(Modifier.padding(top = 12.dp))
        ValueRow(tr("上次后台刷新", "Last background refresh"), clockSince(it.at), Modifier.padding(top = 4.dp), detail = it.failure?.let { why -> spaced(tr("没读成，$why", "Failed: $why")) })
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
private fun Accents(ui: UiState) = Section(tr("主题配色", "Accent color")) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        for (accent in Accent.entries) Swatch(accent, ui.accent == accent, Modifier.weight(1f)) { ui.accent = accent }
    }
    Gap(10.dp)
    Note(tr("橙色固定代表后台耗电；应用详情页顶部的背景色自动取自应用图标。", "Orange always stands for background drain. The color at the top of an app's detail page is taken from its icon."))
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
        Section(tr("怎么管住后台耗电", "How to rein in background drain")) {
            Bullets(
                tr("关自启动：不让应用随开机、网络变化启动，或被其他应用顺带拉起。", "Turn off autostart: stop the app from starting at boot or on network changes, or being woken by other apps."),
                tr("恢复电池优化：移出 Doze 白名单，熄屏静置后自动断网并推迟同步。", "Restore battery optimization: take the app off the Doze allowlist, so it loses network access and its syncs are deferred once the phone sits idle with the screen off."),
                tr("限制后台运行：关掉后台定时任务，前台服务也不能一直留着。", "Restrict background activity: stop its scheduled background jobs and keep foreground services from lingering."),
            )
            Gap(8.dp)
            Note(tr("聊天软件限制后台前，建议先确认它能收到系统推送，避免漏收消息。", "Before restricting a messaging app, check that it can receive system push notifications, or you may miss messages."))
        }
    }
    val all = describe(report)
    val androidList = all.filter { !it.hyperOs }
    val hyperList = all.filter { it.hyperOs }
    item("android") {
        Section(tr("安卓省电机制", "Android power-saving mechanisms")) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (level in TagLevel.entries) {
                    Pill(level.label, LocalAppColors.current.tag(level), LocalAppColors.current.tagFill(level))
                }
            }
            Gap(4.dp)
            Note(tr("点按标签查看终端查询命令，或筛选带此标签的应用。", "Tap a tag to see the shell commands behind it, or to filter apps that have it."))
            androidList.forEach { item ->
                Hairline(Modifier.padding(vertical = 12.dp))
                MechanismBlock(item, ui)
            }
        }
    }
    if (hyperList.isNotEmpty()) {
        item("hyper") {
            Section(tr("HyperOS 后台管控", "HyperOS background control")) {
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
            tr("省电模式", "Battery Saver"),
            tr("手动或低电量时开启，限制后台联网并推迟同步与闹钟；白名单应用不受影响。", "Turned on by hand or at low battery. Limits background network access and defers syncs and alarms. Allowlisted apps aren't affected."),
            system?.takeIf { it.powerSaveMs > 0 }
                ?.let { tr("本轮开启 ${duration(it.powerSaveMs)}（${percent(it.powerSaveMs.toDouble(), report.batteryMs.toDouble())}）", "On for ${duration(it.powerSaveMs)} this round (${percent(it.powerSaveMs.toDouble(), report.batteryMs.toDouble())})") },
            Tag.PowerSaveExempt,
        ),
        Mechanism(
            tr("Doze 熄屏休眠", "Doze"),
            tr("拔电熄屏后先进入浅度休眠，静置一段时间再进入深度休眠：非白名单应用断网、唤醒锁失效，后台任务推迟到维护窗口集中执行。", "Once unplugged with the screen off, the phone first enters light Doze, then deep Doze after sitting still for a while. Apps not on the allowlist lose network access, their wakelocks are ignored, and background jobs are deferred to maintenance windows."),
            report?.let(::doze), Tag.DozeSystem, Tag.DozeUser, Tag.DozeRemoved,
        ),
        Mechanism(
            tr("待机分组（App Standby）", "App Standby buckets"),
            tr("系统按近期使用频率将应用分入活跃、工作集、常用、极少、受限等组，限制每天的后台任务与闹钟次数。", "The system sorts apps into buckets by how recently and how often they're used (Active, Working set, Frequent, Rare, Restricted) and caps each bucket's daily background jobs and alarms."),
            report?.let(::buckets), Tag.BucketExempt, Tag.BucketRestricted,
        ),
        Mechanism(
            tr("后台运行限制", "Background restriction"),
            tr("手动开关，力度严于待机分组：后台任务与闹钟不运行，前台服务也会被撤掉前台状态。", "A manual switch, stricter than standby buckets: background jobs and alarms don't run, and foreground services lose their foreground status."),
            report?.let {
                val names = if (restricted.isEmpty()) "" else tr(restricted.joinToString("、", "（", "）") { it.label }, restricted.joinToString(", ", " (", ")") { it.label })
                tr("已限制 ${restricted.size} 项$names", "${restricted.size} restricted$names")
            },
            Tag.BackgroundRestricted,
        ),
        Mechanism(
            tr("后台移动数据", "Background mobile data"),
            tr("控制移动数据下的后台联网权限，普通 Wi-Fi 不受影响。", "Controls background network access over mobile data. Ordinary Wi-Fi isn't affected."),
            report?.let { tr("豁免 ${having(Tag.DataExempt).size} 项 · 受限 ${having(Tag.DataRestricted).size} 项", "${having(Tag.DataExempt).size} exempt · ${having(Tag.DataRestricted).size} restricted") },
            Tag.DataExempt, Tag.DataRestricted,
        ),
        Mechanism(
            tr("前台服务", "Foreground services"),
            tr("音乐、导航、通话、手环连接等通过常驻通知保持运行，熄屏休眠期间一般也不会被断网。", "Music, navigation, calls, wearable connections and the like keep running behind an ongoing notification, and usually stay online during Doze."),
            report?.let {
                if (foreground.isEmpty()) tr("当前无前台服务运行", "No foreground services running right now")
                else tr("运行中 ${foreground.size} 项：" + foreground.take(6).joinToString("、") { it.label } + if (foreground.size > 6) " 等" else "", "${foreground.size} running: " + foreground.take(6).joinToString(", ") { it.label } + if (foreground.size > 6) " and more" else "")
            },
        ),
        Mechanism(
            tr("定位开关", "Location toggle"),
            tr("关闭系统定位后，普通应用拿不到位置。旧版安卓有一份例外名单，Android 12 起原生系统已不再读取。", "With system location turned off, ordinary apps can't get your location. Old Android versions had an exception list, which stock Android has ignored since Android 12."),
            report?.let { tr("旧名单里有 ${having(Tag.LocationExempt).size} 项", "${having(Tag.LocationExempt).size} on the legacy list") }, Tag.LocationExempt, visible = report.showsGroup(TagGroup.Location),
        ),
        Mechanism(
            tr("自启动", "Autostart"),
            tr("控制应用未打开时能否随开机、系统广播或被其他应用拉起。", "Controls whether an app that isn't open can be started at boot, by system broadcasts or by other apps."),
            report?.takeIf { it.showsGroup(TagGroup.AutoStart) }?.let { tr("${having(Tag.AutoStart).size} 个应用允许自启动", "Apps allowed to autostart: ${having(Tag.AutoStart).size}") },
            Tag.AutoStart, hyperOs = true, visible = report.showsGroup(TagGroup.AutoStart),
        ),
        Mechanism(
            tr("SmartPower 休眠", "SmartPower sleep"),
            tr("应用退到后台闲置后收紧内存，并按类别拦截闹钟、服务、广播与数据接口（Provider）。", "Once an app sits idle in the background, its memory is trimmed and its alarms, services, broadcasts and content providers are blocked by category."),
            report?.takeIf { it.system.hasSmartPower }?.let {
                tr("整包豁免 ${having(Tag.SleepExempt).size} 项 · 进程豁免 ${having(Tag.SleepProcess).size} 项 · 临时豁免 ${having(Tag.SleepTemporary).size} 项", "Whole-package exempt: ${having(Tag.SleepExempt).size} · Process exempt: ${having(Tag.SleepProcess).size} · Temporarily exempt: ${having(Tag.SleepTemporary).size}")
            },
            Tag.SleepExempt, Tag.SleepProcess, Tag.SleepScreenOn, Tag.SleepAlarm, Tag.SleepService, Tag.SleepProvider, Tag.SleepBroadcast, Tag.SleepTemporary,
            hyperOs = true, visible = report.showsGroup(TagGroup.Sleep),
        ),
        Mechanism(
            tr("Greeze 进程冻结", "Greeze process freezing"),
            tr("暂停后台进程运行，不占 CPU；收到网络包、闹钟或跨进程调用时再临时解冻处理。", "Pauses background processes so they use no CPU, and briefly unfreezes them to handle network packets, alarms or calls from other processes."),
            report?.takeIf { it.system.hasFreezeData }?.let(::freezing), Tag.FreezeExempt, Tag.FreezeWakeable,
            hyperOs = true, visible = report.showsGroup(TagGroup.Freeze),
        ),
        Mechanism(
            tr("小米系统推送", "Xiaomi system push"),
            tr("由系统常驻推送服务统一收发通知；应用未运行或已冻结也能收到消息。", "A persistent system service handles push notifications for every app, so messages arrive even when an app isn't running or is frozen."),
            report?.let { tr("${having(Tag.MiPush).size} 个应用装有推送组件", "Apps with the push component: ${having(Tag.MiPush).size}") }, Tag.MiPush,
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
            add(tr("浅度：熄屏 ${duration(time("light_after_inactive_to"))}后进入", "Light: ${duration(time("light_after_inactive_to"))} after the screen turns off"))
        }
        if ("idle_to" in settings) {
            val still = listOf("inactive_to", "sensing_to", "locating_to", "idle_after_inactive_to").sumOf { time(it) }
            add(tr("深度：静止约 ${duration(still)}后进入", "Deep: after about ${duration(still)} of sitting still"))
        }
        if (system.deepIdleMs > 0) {
            add(tr("本轮深睡 ${duration(system.deepIdleMs)}（${system.deepIdleCount} 次）、浅睡 ${duration(system.lightIdleMs)}", "This round: ${duration(system.deepIdleMs)} deep (${system.deepIdleCount}×), ${duration(system.lightIdleMs)} light"))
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
    val reason = if (top == null) "" else tr("，" + (if (hasBatchThaw(report.system.thawReasons)) "除批量解冻外" else "") + "最多因为“$top”", (if (hasBatchThaw(report.system.thawReasons)) ", top reason besides batch unfreezes: " else ", top reason: ") + top)
    val now = report.system.frozenNow?.let { tr("当前冻结 $it 个进程", "$it ${plural(it, "process", "processes")} frozen now") }.orEmpty()
    return when {
        report.system.freezeLogFrom.isEmpty() -> now
        now.isEmpty() -> tr("累计解冻 ${count(thawed)} 次$reason", "${count(thawed)} ${plural(thawed, "unfreeze")} in total$reason")
        else -> tr("$now · 累计解冻 ${count(thawed)} 次$reason", "$now · ${count(thawed)} ${plural(thawed, "unfreeze")} in total$reason")
    }
}

private fun LazyListScope.dataNotes() {
    item("metrics") {
        Section(tr("读数说明", "Reading the numbers")) {
            Layer(tr("已用电量", "Battery used"), tr("首页大字百分比 = 放电量 ÷ 电池容量（mAh）。放电量取电量计实测和系统估算里较大的一个。拔掉充电器时电量够高，系统会清零重算，门槛因机型而异：小米和 Pixel 实测 80%，也有充满都不清零的；中途充电不抵扣已放掉的电量。状态栏的百分比由系统换算，两者常差一两个点。", "The big percentage on the home page = discharge ÷ battery capacity (mAh). Discharge is the larger of the fuel gauge's measurement and the system's estimate. If the battery is full enough when you unplug, the system resets the stats and starts over. The threshold varies by device: 80% as measured on Xiaomi and Pixel phones, while some never reset even at a full charge. Charging partway through doesn't offset what has already been discharged. The status-bar percentage is converted by the system, so the two often differ by a point or two."), first = true)
            Layer(tr("前台与后台", "Foreground and background"), tr("后台耗电 = 后台进程 + 前台服务 + 缓存进程；屏幕耗电单独统计。时长不足 10 分钟的阶段误差较大，不显示平均电流。", "Background drain = background processes + foreground services + cached processes. Screen drain is counted separately. Phases shorter than 10 minutes are too imprecise, so no average current is shown for them."))
            Layer(tr("约等号（≈）", "The ≈ sign"), tr("多个组件共用同一 UID 时，按各自进程的 CPU 时间比例拆分；系统未提供 CPU 耗电的机型（如 ColorOS），按各频点运行时长与内置功耗表估算。", "When several packages share one UID, the drain is split in proportion to each one's process CPU time. On devices where the system doesn't report CPU drain (ColorOS, for example), it is estimated from the time spent at each CPU frequency and the built-in power profile."))
            Layer(tr("实测与估算", "Measured vs. estimated"), tr("系统页各阶段的放电量来自电量计，平均电流 = 放电量 ÷ 时长；各应用、各硬件的耗电是估算，加起来和实测对不齐是正常的。", "On the System page, the discharge for each phase comes from the fuel gauge, and average current = discharge ÷ duration. Per-app and per-component drain is estimated, so it's normal for the sums not to match the measured figures."))
            Layer(tr("电池温度", "Battery temperature"), tr("停在系统页时每 3 秒左右读一次。温度和电压要变化够大，系统才会更新，所以可能暂时不动。走势来自电池历史，一般变化 1 度才记一笔，两笔之间是估算，关机时断开。满充容量取这段统计里学到的最大值；和系统的估算容量完全一样时，分不清是不是实测，先不显示。各家给电流的单位不一样，没认出来之前也不显示。插着电却用得更多时，会写“仍在掉电”；各家标的方向也不一样，要先在没插电时打开这张卡片十秒左右，应用才认得出。", "Read about every 3 seconds while you stay on the System page. The system only updates temperature and voltage after a big enough change, so they may hold still for a while. The trend comes from the battery history, which usually logs a point per 1° change. Values in between are estimated, and the line breaks where the phone was off. Full-charge capacity is the highest value learned during this round. If it's exactly the same as the system's estimated capacity, there's no telling whether it was measured, so it isn't shown. Manufacturers report current in different units, so it's hidden until the unit is recognized. If the phone uses more than the charger supplies, you'll see “still draining”. The sign convention varies too, so the app needs this card open for about ten seconds while unplugged before it can tell."))
            Layer(tr("醒着、醒来与唤醒锁", "Awake, wakeups and wakelocks"), tr("醒着：熄屏后处理器没有休眠。醒来：休眠中被硬件叫醒一次。唤醒锁：有应用或系统拿着它时，熄屏后处理器也不能休眠。", "Awake: the processor didn't sleep after the screen turned off. Wakeup: hardware woke it from sleep once. Wakelock: while an app or the system holds one, the processor can't sleep even with the screen off."))
            Layer(tr("时间线与日志", "Timeline and logs"), tr("系统只保留最近一段电池历史和进程启停记录，写满后会自动覆盖更早的记录。", "The system keeps only a recent stretch of battery history and process start/stop records. Once full, older entries are overwritten."))
        }
    }
}

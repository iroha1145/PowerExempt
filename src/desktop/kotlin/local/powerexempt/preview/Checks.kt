package local.powerexempt.preview

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.system.exitProcess
import local.powerexempt.data.AppUsage
import local.powerexempt.data.Curve
import local.powerexempt.data.Lang
import local.powerexempt.data.UidStats
import local.powerexempt.data.Ammeter
import local.powerexempt.data.Battery
import local.powerexempt.data.Parser
import local.powerexempt.data.Query
import local.powerexempt.data.Report
import local.powerexempt.data.Span
import local.powerexempt.data.Tag
import local.powerexempt.data.TagLevel
import local.powerexempt.data.Timeline
import local.powerexempt.data.WakeSource
import local.powerexempt.data.Warmth
import local.powerexempt.data.Installed
import local.powerexempt.data.hasUsage
import local.powerexempt.data.parseAlarms
import local.powerexempt.data.heats
import local.powerexempt.data.parseHistory
import local.powerexempt.data.parseProcessLog
import local.powerexempt.data.parseProcesses
import local.powerexempt.data.parseTimeline
import local.powerexempt.data.NONE
import local.powerexempt.data.averageMa
import local.powerexempt.data.componentName
import local.powerexempt.data.duration
import local.powerexempt.data.fineDuration
import local.powerexempt.data.mah
import local.powerexempt.data.mainThawReason
import local.powerexempt.data.endReason
import local.powerexempt.ui.screenReason
import local.powerexempt.data.parseUid
import local.powerexempt.data.readings
import local.powerexempt.data.warmths
import local.powerexempt.data.windows
import local.powerexempt.ui.Accent
import local.powerexempt.ui.App
import local.powerexempt.ui.AppTheme
import local.powerexempt.ui.Extra
import local.powerexempt.ui.Fold
import local.powerexempt.ui.Page
import local.powerexempt.ui.Panes
import local.powerexempt.ui.Problem
import local.powerexempt.ui.SceneInk
import local.powerexempt.ui.Source
import local.powerexempt.ui.Tab
import local.powerexempt.ui.UiState
import local.powerexempt.ui.Way
import local.powerexempt.ui.appColors
import local.powerexempt.ui.appScheme
import local.powerexempt.ui.arrange
import local.powerexempt.ui.binShares
import local.powerexempt.ui.LevelMarks
import local.powerexempt.ui.windowAt
import local.powerexempt.ui.conclusion
import local.powerexempt.ui.contrast
import local.powerexempt.ui.homeScene
import local.powerexempt.ui.sinceText

private var failures = 0

private fun check(name: String, ok: Boolean, detail: String = "") {
    if (!ok) failures++
    println("${if (ok) "通过" else "失败"}  $name${if (ok || detail.isEmpty()) "" else "：$detail"}")
}

/** 解析、排版规则和折叠状态保留的自动检查。[args] 选一组，五组可以同时跑。用法：tools/check.sh */
fun main(args: Array<String>) {
    // 检查都对着中文文案写，不跟这台电脑的系统语言走。
    Lang.pinned = false
    val output = Sample.output()
    val report = Parser(output) { Sample.labels[it] ?: it }.parse()
    val history = parseTimeline(output.getValue(Query.History))
    val source = object : Source {
        override val report = report
        override val icons = emptyMap<String, androidx.compose.ui.graphics.ImageBitmap>()
        override val busy: String? = null
        override val problem = null
        override val timeline = history
        override val processLog = parseProcesses(report, output.getValue(Query.ProcessLog), output.getValue(Query.Memory))
        override val loading = emptySet<Extra>()
        override fun refresh() = Unit
        override fun use(way: Way) = Unit
        override fun load(extra: Extra) = Unit
        override fun copy(text: String) = Unit
    }
    val app = report.apps.maxBy { it.totalMah }.key
    when (args.single()) {
        "排版和概览" -> {
            layouts()
            overviewScrolls(source)
            edgeCases(output, report)
        }
        "折叠" -> {
            foldKeepsPlace("展开再折回，应用列表", source, "apps/0") { UiState(tab = Tab.Apps) }
            foldKeepsPlace("展开再折回，详情页", source, "${Page.Detail(app)}/0") { UiState(tab = Tab.Apps, page = Page.Detail(app)) }
        }
        "配色" -> palette()
        "返回" -> {
            detailKeepsList(source, app)
            componentFilter(report)
        }
        "解析" -> {
            check("示例覆盖每条查询，系统页不误报读取失败", output.keys == Query.entries.toSet() && report.warnings.isEmpty(), report.warnings.joinToString())
            val usage = output.getValue(Query.Usage)
            check("有耗电记录才算读到东西，刚清零时不算", hasUsage(usage) && !hasUsage(usage.filter { "UID " !in it } + "    UID u0a1: 0") && !hasUsage(emptyList()))
            check("小米名单和冻结信息保留", report.system.hasSmartPower && report.system.frozenNow == 6)
            val absent = Parser(output + mapOf(Query.SmartPower to listOf("Can't find service: smartpower"),
                Query.Greezer to listOf("Can't find service: greezer"))) { it }.parse()
            check("系统不提供小米服务时，不误报故障或显示冻结 0 个", absent.warnings.isEmpty() && !absent.system.hasSmartPower && !absent.system.hasFreezeData)
            val low = Parser(output + (Query.Reset to output.getValue(Query.Reset).map { it.replace(" 099 ", " 072 ") })) { it }.parse()
            check("电量不高时清零的，不说成拔下充电器", report.sinceUnplugged && low.startLevel == 72 && !low.sinceUnplugged && "拔" !in sinceText(low), sinceText(low))
            val denied = Parser(output + (Query.SmartPower to listOf("Permission Denial"))) { it }.parse()
            check("权限拒绝时仍提示名单不可用", denied.warnings.any { "SmartPower" in it } && !denied.system.hasSmartPower)
            val empty = Parser(output + (Query.Greezer to listOf("Frozen processes:"))) { it }.parse()
            check("确实读到空的冻结名单时显示 0", empty.system.hasFreezeData && empty.system.frozenNow == 0)
            commandsAreReadOnly()
            wirelessDebugging(::check)
            alarms()
            history()
            battery(history!!)
            curve(history!!)
            fastestLabel()
            chartEdges()
            processLog()
            checkin()
            chargeAndReboot()
            drainWhileCharging()
            usedWhileCharging()
            olderUsage()
            runningProcesses()
            clonedApps()
            estimatedCpu()
            roundingIsNotScreen()
            severalUsers()
            sharedUid()
            sampleAgrees(report, history)
            rootOnlyOnTap()
        }
        // 组名传进来变了样（系统编码不是 UTF-8 时会这样）就什么都没跑，不能算通过。
        else -> {
            println("没有这一组检查：${args.single()}")
            exitProcess(2)
        }
    }
    println(if (failures == 0) "全部通过" else "$failures 项失败")
    exitProcess(if (failures == 0) 0 else 1)
}

/** 五套主题色、明暗两种模式下，文字和图形在各自底色上都要看得清。图形颜色另外打印出来，给色盲区分度脚本用。 */
private fun palette() {
    for (accent in Accent.entries) for (dark in listOf(false, true)) {
        val name = accent.label + if (dark) "深色" else "浅色"
        val scheme = appScheme(accent, dark)
        val colors = appColors(accent, dark)
        val card = scheme.surfaceContainer
        val scene = homeScene(accent, dark, scheme.surface)
        val texts = buildList {
            for ((ground, color) in listOf("页面" to scheme.surface, "卡片" to card, "指标格" to colors.tile)) {
                add(Triple("正文在${ground}上", scheme.onSurface, color))
                add(Triple("说明在${ground}上", scheme.onSurfaceVariantSummary, color))
            }
            for ((ground, color) in listOf("顶部" to scene.deep, "中部" to scene.body, "暗光" to scene.shade)) {
                add(Triple("氛围色${ground}的白字", SceneInk.soft.compositeOver(color), color))
            }
            add(Triple("链接", colors.foreground, card))
            add(Triple("导航选中项", colors.foreground, colors.selected.compositeOver(card)))
            add(Triple("后台提示", colors.backgroundText, card))
            add(Triple("按钮上的字", scheme.onPrimary, scheme.primary))
            for (level in TagLevel.entries) add(Triple("标签“${level.label}”", colors.tag(level), colors.tagFill(level).compositeOver(card)))
        }
        val weak = texts.map { it.first to contrast(it.second, it.third) }.sortedBy { it.second }
        check("$name：文字对比度都不低于 4.5", weak.first().second >= 4.5f, weak.takeWhile { it.second < 4.5f }.joinToString { "${it.first} %.2f".format(it.second) })
        val marks = listOf("主色" to colors.foreground, "后台橙" to colors.background).map { it.first to contrast(it.second, card) }
        check("$name：图形和卡片的对比度都不低于 3", marks.all { it.second >= 3f }, marks.joinToString { "${it.first} %.2f".format(it.second) })
        fun hex(color: Color) = "#%06x".format(color.toArgb() and 0xFFFFFF)
        println("色值 $name ${hex(card)} 主次后台 ${listOf(colors.foreground, colors.neutral, colors.background).joinToString(",", transform = ::hex)}" +
            " 休眠 ${listOf(colors.foreground, colors.background, colors.lightSleep, colors.deepSleep).joinToString(",", transform = ::hex)}" +
            " 分项 ${colors.components.joinToString(",", transform = ::hex)}")
    }
}

private fun layouts() {
    fun expect(name: String, width: Dp, height: Dp, fold: Fold?, panes: Panes, rail: Boolean, split: Dp? = null) {
        val layout = arrange(width, height, fold)
        check("排版：$name", layout.panes == panes && layout.rail == rail && (split == null || layout.split == split), "$layout")
    }
    val flat = Fold(430.dp, 430.dp, vertical = true, halfOpen = false)
    expect("外屏", 425.dp, 623.dp, null, Panes.Single, rail = false)
    expect("内屏摊平，分栏线落在折痕上", 860.dp, 608.dp, flat, Panes.SideBySide, rail = true, split = 430.dp)
    expect("内屏书本姿态，让开折痕", 860.dp, 608.dp, flat.copy(halfOpen = true, separating = true), Panes.SideBySide, rail = true, split = 414.dp)
    expect("内屏竖持", 608.dp, 860.dp, null, Panes.Single, rail = true)
    expect("内屏桌面姿态，上下分", 608.dp, 860.dp, Fold(430.dp, 430.dp, vertical = false, halfOpen = true), Panes.Stacked, rail = false, split = 414.dp)
    expect("内屏左右分屏", 425.dp, 608.dp, null, Panes.Single, rail = false)
    expect("外屏横过来，高度不够不分栏", 623.dp, 425.dp, null, Panes.Single, rail = true)
    expect("宽但很矮的窗口不分栏", 900.dp, 400.dp, null, Panes.Single, rail = true)
    expect("599 dp 仍用底部导航", 599.dp, 800.dp, null, Panes.Single, rail = false)
    expect("839 dp 不分栏", 839.dp, 800.dp, null, Panes.Single, rail = true)
    expect("840 dp 分栏", 840.dp, 800.dp, null, Panes.SideBySide, rail = true)
    expect("平板横屏", 1280.dp, 800.dp, null, Panes.SideBySide, rail = true, split = 536.dp)
}

private class Stage(source: Source, val ui: UiState) {
    val screen = Screen(OUTER.maxWidth, OUTER.maxHeight, 2.75f) { AppTheme(dark = false) { App(source, ui) } }

    fun settle() = screen.advance(32)

    fun resize(size: Constraints) {
        screen.resize(size)
        settle()
    }

    /** 改界面状态，然后等动画走完。 */
    fun act(change: UiState.() -> Unit) {
        onUi { ui.change() }
        settle()
    }
}

private val OUTER = Constraints.fixed(1168, 1712)
private val INNER = Constraints.fixed(2365, 1672)

private fun UiState.place(id: String) = scroll(id).list.let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset }

private fun overviewScrolls(source: Source) {
    val stage = Stage(source, UiState())
    stage.settle()
    stage.screen.scroll(4)
    stage.settle()
    check("概览能滚动", stage.ui.place("overview-All/0") != 0 to 0)
    stage.screen.close()
}

private fun foldKeepsPlace(name: String, source: Source, id: String, state: () -> UiState) {
    val stage = Stage(source, state())
    stage.settle()
    stage.screen.scroll(4)
    stage.settle()
    val before = stage.ui.place(id)
    val list = stage.ui.scroll(id).list
    stage.resize(INNER)
    val open = stage.ui.place(id)
    val shownOpen = list.layoutInfo.visibleItemsInfo.isNotEmpty() && list.layoutInfo.viewportSize.width in 1 until 2365
    stage.resize(OUTER)
    val after = stage.ui.place(id)
    check("$name：先确实滚动过", before != 0 to 0, "$before")
    check("$name：展开后还在同一项", open.first == before.first && shownOpen, "$before → $open，视口 ${list.layoutInfo.viewportSize}")
    check("$name：折回后位置不变", after == before, "$before → $after")
    check("$name：打开的页面没变", stage.ui.pages == state().pages, "${stage.ui.pages}")
    stage.screen.close()
}

private fun detailKeepsList(source: Source, app: String) {
    val stage = Stage(source, UiState(tab = Tab.Apps))
    stage.settle()
    stage.screen.scroll(4)
    stage.settle()
    val before = stage.ui.place("apps/0")
    val title = stage.ui.scroll("apps/0").bar.collapsedFraction
    stage.act { show(Page.Detail(app)) }
    stage.resize(INNER)
    stage.resize(OUTER)
    stage.act { back() }
    check("看过详情又折叠过，列表还在原处", stage.ui.place("apps/0") == before, "$before → ${stage.ui.place("apps/0")}")
    check("标题栏也还是收起的样子", title > 0.9f && stage.ui.scroll("apps/0").bar.collapsedFraction == title, "$title → ${stage.ui.scroll("apps/0").bar.collapsedFraction}")
    stage.act { select(Tab.System) }
    stage.act { select(Tab.Apps) }
    check("换页签再回来，列表还在原处", stage.ui.place("apps/0") == before, "$before → ${stage.ui.place("apps/0")}")
    stage.screen.close()
}

/** 命令里不能出现会改设置、停应用、写文件的写法。 */
private fun commandsAreReadOnly() {
    val writes = Regex("""settings put|appops set|force-stop|am kill|pm (disable|enable|grant|revoke|clear|uninstall|suspend)|whitelist [+-]|setprop|--reset|logcat.* -c\b|\brm\b|[^|]>""")
    val bad = Query.entries.filter { writes.containsMatchIn(it.command) }
    check("${Query.entries.size} 条命令都是只读的", bad.isEmpty(), "$bad")
}

private fun alarms() {
    val parsed = parseAlarms(
        """
  nowRTC=1=2026-12-27 22:36:00.000 nowELAPSED=402840000
  3 pending alarms:
    ELAPSED_WAKEUP #1: Alarm{a1 type 2 origWhen 1 whenElapsed 2 com.a}
      tag=*walarm*:com.a/.Beat
      type=ELAPSED_WAKEUP origWhen=+4m59s window=+3m45s repeatInterval=300000 count=0
      whenElapsed=+1m12s400ms maxWhenElapsed=+4m57s
    ELAPSED_WAKEUP #0: Alarm{a2 type 2 origWhen 1 whenElapsed 2 com.a}
      tag=*walarm*:com.a/.Beat
      type=ELAPSED_WAKEUP origWhen=+4m59s window=0 repeatInterval=0 count=0
      whenElapsed=-3s maxWhenElapsed=+4m57s
    RTC #0: Alarm{a3 type 1 origWhen 1 whenElapsed 2 com.b}
      tag=*alarm*:com.b.DAILY
      type=RTC origWhen=2026-12-28 window=+45m repeatInterval=86400000 count=0
      whenElapsed=+1h24m maxWhenElapsed=+2h9m
  LazyAlarmStore stats:
    tag=*walarm*:not/this
  Alarm Stats:
  u0a1:com.a +6m23s41ms running, 12 wakeups:
    +4m2s10ms 9 wakes 10 alarms, last -3m48s:
      *walarm*:com.a/.Beat
  1000:android +1s running, 5 wakeups:
    +1s 5 wakes 5 alarms, last -8s:
      *walarm*:TIME_TICK
""".lines(),
    )
    fun main(pkg: String) = parsed[Installed(0, pkg)]
    val beat = main("com.a")?.single()
    check("闹钟：同名的合成一条，取最近的一次", beat?.run { pending == 2 && next == -3000L && repeat == 300_000L && window == 225_000L && wakes } == true)
    check("闹钟：开机以来的次数和最近一次", beat?.run { served == 10 && lastAgo == 228_000L } == true, "${beat?.served} ${beat?.lastAgo}")
    check("闹钟：不叫醒手机的分得出来", main("com.b")?.single()?.run { !wakes && next == 5_040_000L && served == 0 } == true)
    check("闹钟：别的段落不混进来", parsed.keys == setOf("com.a", "com.b", "android").map { Installed(0, it) }.toSet(), "${parsed.keys}")
    val oppo = parseAlarms(
        """
  3 pending alarms:
    RTC_WAKEUP #1: Alarm{a1 type 0 origWhen 1 whenElapsed 2 com.a} uid 10007 whenElapsed 2 windowLength 1 maxWhenElapsed 3 repeatInterval 900000 action null component ComponentInfo{com.a/com.a.Beat} flags 0x8 procName com.a:push
      tag=*walarm*:com.a/.Beat
    ELAPSED #0: Alarm{a2 type 3 origWhen 1 whenElapsed 2 com.a} uid 10007 whenElapsed 2 windowLength 0 maxWhenElapsed 2 repeatInterval 0 action null flags 0x8 procName com.a
      tag=*alarm*:x
    ELAPSED_WAKEUP #2: Alarm{a3 type 2 origWhen 1 whenElapsed 2 com.a} uid 99910007 whenElapsed 2 windowLength 1 maxWhenElapsed 3 repeatInterval 0 action null flags 0x8 procName com.a
      tag=*walarm*:com.a/.Beat
  Alarm Stats:
  u0a7:com.a +6m23s41ms running, 12 wakeups:
    +4m2s10ms 9 wakes 10 alarms, last -3m48s:
      *walarm*:com.a/.Beat
  u999a7:com.a +1s running, 5 wakeups:
    +1s 5 wakes 5 alarms, last -8s:
      *walarm*:com.a/.Beat
""".lines(),
    )
    fun counts(user: Int) = oppo[Installed(user, "com.a")]?.map { it.pending to it.served }
    check("闹钟：OPPO 的写法也认得，双开的分开算", oppo.size == 2 && counts(0) == listOf(1 to 10, 1 to 0) && counts(999) == listOf(1 to 5), "${oppo.mapValues { it.value.map { alarm -> alarm.name } }}")
    // 原生安卓在闹钟正派发时加“*ACTIVE* ”，累计时长是零时只写 0。认不出这一行的话，它后面所有应用的次数都会丢。
    val busy = parseAlarms(
        """
  Alarm Stats:
  *ACTIVE* 1000:android +1s running, 5 wakeups:
    *ACTIVE* +1s 5 wakes 5 alarms, last -8s:
      *walarm*:TIME_TICK
  u0a1:com.a 0 running, 2 wakeups:
    0 2 wakes 2 alarms, last -3m48s:
      *walarm*:com.a/.Beat
  u0a2:com.b +6m23s41ms running, 12 wakeups:
    +4m2s10ms 9 wakes 10 alarms, last -1s:
      *walarm*:com.b/.Beat
""".lines(),
    ).map { (owner, alarms) -> owner.pkg to alarms.single().served }
    check("闹钟：正在派发和时长为零的行也认得，后面的应用不受连累", busy == listOf("android" to 5, "com.a" to 2, "com.b" to 10), "$busy")
}

private fun clonedApps() {
    val output = mapOf(
        Query.Packages to listOf("package:com.a uid:10007,99910007", "package:com.quiet uid:10008", "package:com.idle uid:10009"),
        Query.Usage to """
    Capacity: 7050, Computed drain: 100, actual drain: 100
    Global
      screen: 40.0 apps: 40.0
      wifi: 4.00 apps: 4.00
    UID u0a7: 40.0
      screen=40.0
    UID u999a7: 4.00 bg: 4.00
      wifi=4.00 wifi:bg=4.00""".lines(),
        Query.Buckets to listOf("com.a: 10"),
        Query.Lru to listOf("  #1: cch  +45 CEM  --------- 6827:com.quiet:autofill/u0a8"),
        Query.Services to listOf("  * ServiceRecord{1 u999 com.a/.Push c:com.a}", "  * ServiceRecord{2 u0 com.a/.Main c:com.a}"),
        Query.Notifications to listOf("      AppSettings: com.a (99910007) importance=NONE userSet=true", "      AppSettings: com.a (10007) importance=DEFAULT userSet=true"),
    )
    val report = Parser(output) { it }.parse()
    val apps = report.apps.associateBy { it.uid }
    val main = apps.getValue(10007)
    val clone = apps.getValue(99910007)
    check("双开：没有进程的服务归到各自的用户", main.services.single().cls == ".Main" && clone.services.single().cls == ".Push")
    check("双开：关掉的通知只算自己的", clone.notificationsOff && !main.notificationsOff)
    check("双开：待机分组只查了主用户的，不套给双开", main.buckets == mapOf("com.a" to 10) && clone.buckets.isEmpty())
    check("没有耗电记录但开着进程的应用也列出来", apps[10008]?.processes?.single()?.pid == 6827 && 10009 !in apps, "${apps.keys}")
    check("系统没给的部件说得出来", report.system.missingComponents == listOf("cpu", "mobile_radio"), "${report.system.missingComponents}")
}

private fun history() {
    val line = parseHistory(
        """
Battery History:
                    12-31 23:50:00.000 RESET:TIME: 2026-12-31-23-50-00
                    12-31 23:50:00.000 099 c0100020 status=discharging plug=none charge=5000 +running +screen
                    12-31 23:52:00.000 099 -screen
                    12-31 23:52:10.000 099 -running
                    01-01 00:00:10.000 098 +running charge=4980 wake_reason=0:"214 glink, wlan" wakeupap=u0a7:"*walarm*:com.a/.Beat, x"
                    01-01 00:00:20.000 098 -running
                    01-01 00:05:00.000 098 +running wake_reason=0:"Abort: Pending" +longwake=u0a7:"*job*/com.a"
                    01-01 00:07:00.000 098 -running -longwake=u0a7:"*job*/com.a"
                    01-01 00:12:00.000 097 +running +screen charge=4940 screenwake=1000:"android.policy:POWER"
                    01-01 00:13:00.000 097 -screen
""".lines(),
    )!!
    val off = line.offSpans.single()
    check("历史：跨年的时间接得上", line.range.ms == 23 * 60_000L, "${line.range.ms}")
    check("历史：满 10 分钟的熄屏段", off.ms == 20 * 60_000L, "${off.ms}")
    check("历史：熄屏时醒着的时长", line.awakeOffMs(off) == 140_000L, "${line.awakeOffMs(off)}")
    check("历史：醒来次数不算刚熄屏那一下", line.wakeCount(off) == 2, "${line.wakeCount(off)}")
    check("历史：整段的醒来次数也不算刚熄屏那一下", line.wakeCount(line.range) == 2, "${line.wakeCount(line.range)}")
    check("历史：放电按读数插值", line.discharge(off)!! in 55.7..56.2, "${line.discharge(off)}")
    check("历史：带逗号和空格的名称", line.wakes[0].name == "214 glink, wlan" && line.appWakes.single().run { uid == 10007 && name == "com.a/.Beat, x" })
    check("历史：唤醒来源归类", WakeSource.of(line.wakes[0].name) == WakeSource.Wifi && WakeSource.of(line.wakes[1].name) == WakeSource.Aborted)
    check("历史：长唤醒锁从拿到锁算起", line.wakelocks.single().run { uid == 10007 && span.ms == 180_000L })
    val shares = binShares(Span(0, 100), listOf(Span(0, 10), Span(15, 45)), 4)
    check("历史：每格的醒着比例", shares.map { (it * 100).toInt() } == listOf(80, 80, 0, 0), "${shares.toList()}")
    check("历史：没有内容时不出错", parseHistory(listOf("", "Battery History:")) == null)
}

/** 电池温度：历史里的读数、分格、满充容量，还有各家单位不一的电流。 */
private fun battery(sample: Timeline) {
    fun parse(text: String) = parseHistory(text.trimIndent().lines().map { "   $it" }, java.time.ZoneOffset.UTC)!!
    fun Timeline.values() = temps.map { run -> run.points.map { it.second } }
    val line = parse(
        """
        12-31 10:00:00.000 RESET:TIME: 2026-12-31-10-00-00
        12-31 10:00:00.000 080 status=discharging health=good plug=none temp=300 volt=4100 charge=4000 +running
        12-31 10:30:00.000 079 temp=400
        12-31 10:40:00.000 078 temp=398 ap_temp=99 +wake_lock=u0a7:"x temp=999 y"
        12-31 11:00:00.000 078 temp=-15 charge=3900
        """,
    )
    check("温度：读数一笔不少，引号里的和别的部件的不算", line.values() == listOf(listOf(30f, 40f, 39.8f, -1.5f)), "${line.values()}")
    val halves = line.warmths().single().heats(2)
    check("温度：每格的最高最低", halves[0].low == 30f && halves[0].high == 40f && halves[1].low == -1.5f && halves[1].high == 40f)
    check("温度：平均按时间算", kotlin.math.abs(halves[0].mean - 35f) < 0.01f, "${halves[0].mean}")
    val whole = sample.temps.single()
    for (parts in listOf(1, 6, 21, 48)) {
        val heats = whole.heats(parts)
        check("温度分 $parts 格：首尾相接", heats.first().span.from == whole.span.from && heats.last().span.to == whole.span.to && heats.zipWithNext().all { (a, b) -> a.span.to == b.span.from })
        check("温度分 $parts 格：最高最低和原始读数一致", heats.maxOf { it.high } == whole.points.maxOf { it.second } && heats.minOf { it.low } == whole.points.minOf { it.second })
        check("温度分 $parts 格：平均在高低之间", heats.all { it.mean >= it.low - 0.01f && it.mean <= it.high + 0.01f })
    }
    val back = parse(
        """
        12-20 10:00:00.000 RESET:TIME: 2026-12-20-10-00-00
        12-20 10:00:00.000 080 temp=250 charge=4000 +running
        12-20 10:30:00.000 079 temp=370
        12-20 10:29:56.000 079 temp=360
        12-20 10:05:00.000 TIME: 2026-12-20-10-05-00
        12-20 10:05:00.000 078 temp=380 +screen
        12-20 10:15:00.000 077 temp=390 -running
        """,
    )
    check("温度：时间往回调过，只留后面的", back.values() == listOf(listOf(38f, 39f)) && back.range.ms == 600_000L && back.levels.map { it.second } == listOf(78, 77), "${back.values()} ${back.range.ms}")
    check("历史：时间往回调过，还开着的从那时算起", back.awake.single() == back.range)
    val jitter = parse(
        """
        12-20 10:00:00.000 RESET:TIME: 2026-12-20-10-00-00
        12-20 10:00:00.000 080 temp=250
        12-20 10:30:00.000 079 temp=370
        12-20 10:29:56.000 079 temp=380
        12-20 10:40:00.000 079 temp=390
        """,
    )
    check("温度：校准时钟倒退几秒，读数都留着、时间仍递增", jitter.temps.single().points.let { all -> all.size == 4 && all.zipWithNext().all { (a, b) -> a.first < b.first } })
    val reboot = parse(
        """
        12-20 10:00:00.000 RESET:TIME: 2026-12-20-10-00-00
        12-20 10:00:00.000 080 temp=420
        12-20 10:20:00.000 079 temp=440
        12-20 10:21:00.000 SHUTDOWN
        12-20 14:00:00.000 START
        12-20 14:00:01.000 079 temp=220
        12-20 14:30:00.000 078 temp=260
        """,
    )
    check("温度：关机时断开", reboot.warmths().map { it.span.ms } == listOf(21 * 60_000L, 30 * 60_000L - 1000), "${reboot.warmths().map { it.span.ms }}")
    val old = parse(
        """
        0 (9) RESET:TIME: 2026-12-31-23-50-00
        0 (2) 100 status=discharging health=good plug=none temp=313 volt=4312 charge=1670 +running +screen
        +21m36s279ms (2) 097 -screen temp=300
        +1h00m00s000ms (3) 096 temp=280 charge=1600
        +1d02h00m00s000ms (12) TIME: 2027-01-02-03-00-00
        +1d02h10m00s000ms (3) 095 temp=275
        """,
    )
    check("历史：安卓 13 到 15 的相对时间", old.values() == listOf(listOf(31.3f, 30f, 28f, 27.5f)) && old.screen.single().ms == 1_296_279L, "${old.values()} ${old.screen.map { it.ms }}")
    check("历史：相对时间遇到新的钟点要重新对齐", old.range.ms == (27 * 60 + 20) * 60_000L, "${old.range.ms / 60_000}")
    fun flat(vararg points: Pair<Long, Float>) = Timeline(Span(0, points.last().first), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), listOf(Warmth(Span(0, points.last().first), points.toList())))
    check("温度：几毫秒里的读数不画走势", flat(0L to 30f, 1L to 31f, 2L to 32f).warmths().isEmpty())
    check("温度：读数太少不画走势", flat(0L to 30f, 3_600_000L to 31f).warmths().isEmpty())
    fun full(tail: String) = Parser(mapOf(Query.Checkin to listOf("9,0,l,bt,0,1,1,1,1,1,1,1,$tail"))) { it }.parse().fullMah
    check("满充容量：微安时换成毫安时", full("5941,5913000,5913000,0") == 5913.0, "${full("5941,5913000,5913000,0")}")
    check("满充容量：最小和最大不同时取最大", full("5941,5800000,5913000,0") == 5913.0)
    check("满充容量：和估算容量一样时不显示", full("7050,7050000,7050000,0") == null)
    check("满充容量：没学到或没给", full("6000,-1,-1,0") == null && full("6000,0,0,0") == null && full("6000") == null)
    check("电流：没接电源，微安一次就认得出", Ammeter().run { read(-386_400, true) == 386 && unit == "uA" && read(5_200, false) == 5 })
    check("电流：一上来就是小数，分不出单位时不显示", Ammeter().run { read(5_200, false) == null && read(-800, false) == null && read(12_000, false) == null && unit == null })
    check("电流：接着电源，大到不可能是毫安才算微安", Ammeter().run { read(243_750, false) == 244 })
    check("电流：没接电源，连着三次都小才认作毫安", Ammeter().run { read(-412, true) == null && read(-405, true) == null && read(-398, true) == 398 && read(12_000, false) == 12_000 })
    check("电流：认错了会改回来", Ammeter("mA").run { read(-386_400, true) == 386 && unit == "uA" })
    fun Ammeter.states(unplugged: Boolean, vararg raw: Int) = raw.map { read(it, unplugged); draining }
    for ((name, out) in listOf("放电为负" to -1, "放电为正" to 1)) {
        val meter = Ammeter()
        check("方向（$name）：没认出来时不说掉电", meter.states(false, 135_000 * out, 135_000 * out, 135_000 * out).none { it } && meter.outflow == 0)
        check("方向（$name）：没接电源时连着三次同号才认", meter.states(true, 300_000 * out, 300_000 * out).none { it } && meter.outflow == 0 && !meter.states(true, 300_000 * out).single() && meter.outflow == out)
        check("方向（$name）：接电后仍掉电，连着两次才说", meter.states(false, 135_000 * out, 135_000 * out, 135_000 * out) == listOf(false, true, true))
        check("方向（$name）：充得进去就不说", meter.states(false, -300_000 * out, 135_000 * out, -300_000 * out, -300_000 * out).none { it })
        check("方向（$name）：几毫安的进出不算", meter.states(false, 5_000 * out, 5_000 * out, 5_000 * out).none { it })
        check("方向（$name）：拔掉电源后不再说", meter.states(false, 135_000 * out, 135_000 * out).last() && !meter.states(true, 400_000 * out).single())
    }
    check("方向：刚拔线时一两个旧读数不会认反", Ammeter("uA", -1).run { states(true, 300_000, 300_000, -300_000, 300_000, 300_000, -300_000); outflow == -1 })
    check("方向：忽正忽负时不认", Ammeter("uA").run { states(true, 300_000, -300_000, 300_000, -300_000, 300_000); outflow == 0 })
    check("方向：认反了会改回来", Ammeter("uA", 1).run { states(true, -300_000, -300_000, -300_000); outflow == -1 })
    check("方向：没有读数时不算掉电", Ammeter("uA", -1).run { states(false, -135_000, -135_000).last() && !states(false, 0).single() })
    check("状态：充电时才写仍在掉电", Battery(30f, status = "charging", draining = true).state == "充电中，仍在掉电" && Battery(30f, status = "charging").state == "充电中" && Battery(30f, status = "full", draining = true).state == "已充满")
    check("电流：没有读数时不显示", Ammeter("uA").run { read(Int.MIN_VALUE, false) == null && read(0, true) == null })
    for ((name, reset) in listOf("月日" to "12-31 23:50:00.000 099 status=discharging plug=none", "相对时间" to "0 (2) 099 status=discharging health=good plug=none")) {
        val started = java.time.LocalDateTime.of(2026, 12, 31, 23, 50).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val level = Parser(mapOf(Query.Checkin to listOf("9,0,l,bt,0,1,1,1,1,$started,1,1,6000"), Query.Reset to listOf("    $reset"))) { it }.parse().startLevel
        check("起始电量：$name 的写法", level == 99, "$level")
    }
}

/** 电量图的分格和曲线：格子首尾相接，竖条盖住这段时间的读数，圆滑曲线不画出数据里没有的走势。 */
private fun curve(sample: Timeline) {
    val range = sample.range
    for (hours in listOf(1, 2, 4)) {
        val windows = sample.windows(hours)
        val joined = windows.first().span.from == range.from && windows.last().span.to == range.to && windows.zipWithNext().all { (a, b) -> a.span.to == b.span.from && a.to == b.from }
        check("电量图每 $hours 小时一格：首尾相接，不漏不重", joined, windows.joinToString { "${it.from}-${it.to}" })
        check("电量图每 $hours 小时一格：各格掉的加起来等于全程", windows.sumOf { it.drop } == 99 - 36, "${windows.sumOf { it.drop }}")
        check("电量图每 $hours 小时一格：点落在竖条里", windows.all { it.mid in it.low..it.high && it.high >= it.from && it.low <= it.to })
        check("电量图每 $hours 小时一格：没有太窄的格子", windows.all { it.span.ms >= hours * 3_600_000L * 0.39 })
        val curve = Curve(LongArray(windows.size) { windows[it].center }, FloatArray(windows.size) { windows[it].mid })
        val line = (0..400).map { curve.valueAt(range.from + range.ms * it / 400) }
        check("电量图每 $hours 小时一格：一直在放电，曲线就一直往下", line.zipWithNext().all { (a, b) -> b <= a + 0.001f })
        check("电量图每 $hours 小时一格：曲线穿过每个点", windows.all { kotlin.math.abs(curve.valueAt(it.center) - it.mid) < 0.01f })
    }
    val turning = Curve(longArrayOf(0, 330_000, 480_000, 1_000_000), floatArrayOf(100f, 60f, 95f, 50f))
    val line = (0..1000).map { turning.valueAt(it * 1000L) }
    check("充过电的曲线：转折处不冲过头", line.subList(0, 481).min() >= 59.99f && line.subList(330, 1001).max() <= 95.01f, "${line.min()} ${line.max()}")
    val hour = 3_600_000L
    val charging = Timeline(
        Span(0, 6 * hour), listOf(0L to 50, 2 * hour + 1 to 20, 3 * hour to 90, 6 * hour to 80), emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), emptyList(), emptyList(), emptyList(),
    )
    val charged = charging.windows(2, java.time.ZoneOffset.UTC)[1]
    check("充过电的一格：竖条从最低画到最高", charged.low == 20f && charged.high == 90f && charged.drop < 0, "${charged.low} ${charged.high} ${charged.drop}")
}

/** “掉得最快”不能压到线、竖条和圆点，哪一格最快、图多宽、字多大都一样。 */
private fun fastestLabel() {
    val minute = 60_000L
    fun line(vararg levels: Int) = (listOf(0L to levels[0]) + levels.drop(1).mapIndexed { i, level -> 55 * minute + i * 60 * minute to level }).let { points ->
        Timeline(
            Span(0, points.last().first + 1), points, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
        )
    }
    val shapes = mapOf(
        "最后一格最快" to line(72, 66, 64, 62, 56, 51, 46, 44, 43, 36), "第一格最快" to line(100, 80, 78, 76, 74, 73, 72), "中间最快" to line(90, 88, 86, 60, 58, 57, 56),
        "一路猛掉" to line(100, 86, 73, 61, 48, 36, 22, 5), "充过电" to line(80, 60, 35, 90, 85, 60, 55), "刚拔下来" to line(100, 99, 99, 95, 95),
    )
    var bad = ""
    for ((name, line) in shapes) for (width in 200..700 step 25) for (scale in listOf(1f, 1.3f, 1.5f)) for (hours in listOf(1, 2)) {
        val windows = line.windows(hours, java.time.ZoneOffset.UTC)
        val size = Size(width * 3f, 190 * 3f)
        val marks = LevelMarks(line.range, windows, size, 3f)
        val text = Size(49 * 3 * scale, 17 * 3 * scale)
        val end = marks.endBox(Size(29 * 3 * scale, text.height))
        val spot = marks.spotFor(windows.maxBy { it.drop.toDouble() / it.span.ms }, text, end)
        val endOk = end == null || (!marks.hits(end.topLeft, end.size) && end.left >= 0 && end.right <= size.width + 7 * 3f)
        val inside = spot != null && spot.x >= 0 && spot.x + text.width <= size.width && spot.y >= 0 && spot.y + text.height <= size.height
        if (!endOk || !inside || marks.hits(spot, text) || end?.overlaps(Rect(spot, text)) == true) {
            bad += "$name 宽 $width 字 $scale 每 $hours 小时；"
        }
    }
    check("电量图：“掉得最快”不压线也不出图", bad.isEmpty(), bad.take(400))
}

/** 独立覆盖图形和文字框相撞、半小时尾格、充电回升以及最右像素点按。 */
private fun chartEdges() {
    val minute = 60_000L
    fun timeline(vararg levels: Pair<Int, Int>): Timeline {
        val points = levels.map { (m, v) -> m * minute to v }
        return Timeline(Span(points.first().first, points.last().first), points, emptyList(), emptyList(), emptyList(),
            emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
    fun Timeline.grid(hours: Int = 1) = windows(hours, java.time.ZoneOffset.UTC)
    fun Timeline.marks(hours: Int = 1) = LevelMarks(range, grid(hours), Size(257f, 190f), 1f)
    val fast = Size(49f, 17f)
    val number = Size(29f, 17f)
    val high = timeline(0 to 100, 360 to 100, 375 to 91, 390 to 91)
    val marks = high.marks()
    val end = marks.endBox(number)
    val spot = marks.spotFor(high.grid().last(), fast, end)
    check("末段从 100% 到 91%：两处文字都显示且不相交",
        spot != null && end != null && !end.overlaps(Rect(spot, fast)) && !marks.hits(spot, fast) && !marks.hits(end.topLeft, end.size))
    val charge = timeline(0 to 80, 375 to 90, 390 to 100).marks()
    val full = charge.endBox(Size(36f, 17f))
    check("充到 100%：图内重复读数须避开上升曲线", full == null || !charge.hits(full.topLeft, full.size))
    val extreme = timeline(0 to 100, 720 to 100, 960 to 34)
    val steep = extreme.marks(3)
    check("末段跨越几乎整张图：说明退到图下", steep.spotFor(extreme.grid(3).last(), fast, steep.endBox(number)) == null)
    val flat = timeline(30 to 80, 390 to 80)
    val dots = flat.marks()
    val safe = (listOf(null) + dots.centers.indices).all { ring ->
        val visible = dots.visibleDots(ring)
        (ring == null || ring in visible) && visible.distinct().size == visible.size && visible.all { i ->
            visible.all { j -> i == j || (dots.centers[i] - dots.centers[j]).getDistance() >= if (ring == i || ring == j) 16f else 13f }
        }
    }
    check("首尾半格：选中、未选中和筛选后圆点不重叠", safe)
    val spans = high.grid()
    check("触碰起点和终点圆环时选择首末格", windowAt(high.range, spans, 0f, 257) === spans.first() &&
        windowAt(high.range, spans, 257f, 257) === spans.last() && windowAt(high.range, spans, 0f, 0) == null)
    val state = UiState(moment = spans.last().center)
    state.selectRange(spans.first().span)
    check("改看另一个熄屏段时收起旧提示", state.moment == null && state.range == spans.first().span)
}

private fun processLog() {
    val log = parseProcessLog(
        """
--------- beginning of events
  1798370000.500  1  2 I sysui_action: [1,2]
  1798370001.000  1  2 I am_proc_start: [0,100,10007,com.a:push,service,{com.a/.Core}]
  1798370002.000  1  2 I am_kill : [0,100,com.a:push,905,SwipeUpClean: com.a,1234]
  1798370002.040  1  2 I am_proc_died: [0,100,com.a:push,905,19]
  1798370003.000  1  2 I am_proc_died: [0,101,com.b,905,19]
""".lines(),
        listOf("time,1,2", "proc,cached,com.a,77,2048,N/A,e", "oom,native,5,N/A"),
    ) { if (it == "com.b") 10008 else null }
    val a = log.byUid[10007].orEmpty()
    check("启停：启动方式和结束原因", a.map { it.reason } == listOf("上滑清理", "服务被启动"), "${a.map { it.reason }}")
    check("启停：没有原因的照实写", log.byUid[10008]?.single()?.reason == "没有记录原因")
    check("启停：日志起点和内存", log.from == 1798370000500L && log.memoryKb == mapOf(77 to 2048L), "${log.from} ${log.memoryKb}")
}

private fun chargeAndReboot() {
    val line = parseHistory(
        """
                    12-31 10:00:00.000 RESET:TIME: 2026-12-31-10-00-00
                    12-31 10:00:00.000 080 charge=4000 +running
                    12-31 10:10:00.000 070 charge=3500 wakeupap=u0a7:"" wakeupap=u0a8:"*walarm*:com.b/.Beat"
                    12-31 10:11:00.000 070 +plugged +longwake=u0a7:"lock"
                    12-31 10:40:00.000 090 -plugged charge=4500
                    12-31 10:50:00.000 088 charge=4400
                    12-31 10:51:00.000 START
                    12-31 11:30:00.000 088 +running
""".lines(),
    )!!
    check("历史：充进去的不抵扣放掉的", line.discharge(line.range) == 600.0, "${line.discharge(line.range)}")
    check("历史：重启时锁和运行都到此为止", line.wakelocks.single().span.ms == 41 * 60_000L && line.awake.first().ms == 51 * 60_000L, "${line.wakelocks.map { it.span.ms }}")
    check("历史：网络唤醒不算成闹钟", line.appWakes.map { it.uid to it.name } == listOf(10007 to "", 10008 to "com.b/.Beat"), "${line.appWakes.map { it.name }}")
}

/** 插着充电器时，系统给的总数会减去充进去的，要用实测的放电量。 */
private fun drainWhileCharging() {
    val usage = listOf("    Capacity: 5941, Computed drain: 100, actual drain: 100", "    Global", "      cpu: 290 apps: 280", "    UID u0a7: 280 bg: 280", "      cpu=280")
    val report = Parser(mapOf(Query.Packages to listOf("package:com.a uid:10007"), Query.Usage to usage, Query.Checkin to listOf("9,0,l,dc,58,61,57,4,3510,599,57,96,2,0,137"))) { it }.parse()
    val measured = report.system.dischargeMah
    check("充电中：已用按实测放电算", measured > 290 && report.drainMah == measured && report.warnings.none { "不可信" in it }, "${report.drainMah} $measured ${report.warnings}")
    check("充电中：未分项按同一个总数算", report.system.unallocated == measured - 290, "${report.system.unallocated}")
    check("时间太短不算平均", averageMa(57.0, 54_000) == NONE && averageMa(100.0, 3_600_000) == mah(100.0), averageMa(57.0, 54_000))
}

/** 安卓 13 到 15 初版：各部件接在应用那一行后面，没有时长和熄屏的明细，全机的还夹着各进程状态的。 */
private fun olderUsage() {
    fun parse(usage: String) = Parser(mapOf(Query.Packages to listOf("package:com.a uid:10007", "package:com.b uid:10008"), Query.Usage to usage.lines())) { it }.parse()
    val old = parse(
        """Unknown option: --usage
  Estimated power use (mAh):
    Capacity: 5000, Computed drain: 120, actual drain: 100-150
    Global
      screen: 50.0 apps: 50.0 duration: 1h 0m 0s 0ms
      cpu: 40.0 [measured energy] apps: 38.0
      cpu(fg): 20.0 apps: 20.0
      wifi: 6.00 apps: 6.00
    UID u0a7: 70.0 fg: 20.0 bg: 8.00 cached: 2.00 ( screen=40.0 cpu=26.0 (12m3s400ms) cpu:fg=18.0 cpu:bg=6.00 cpu:cached=2.00 audio=4.00 (20m0s0ms) audio:fg=2.00 audio:bg=2.00 ) ${""}
    UID u0a8: 12.0 ( cpu=12.0 ) ${""}
""",
    )
    val (a, b) = listOf(10007, 10008).map { uid -> old.apps.single { it.uid == uid } }
    check(
        "旧系统：同一行里的部件和前后台都读得到",
        a.totalMah == 70.0 && a.stateMah == mapOf("fg" to 20.0, "bg" to 8.0, "cached" to 2.0) && a.stateMs.isEmpty() &&
            a.components == mapOf("screen" to 40.0, "cpu" to 26.0, "audio" to 4.0) && a.stateComponents.getValue("bg") == mapOf("cpu" to 6.0, "audio" to 2.0) &&
            a.stats.hardware.any { it.name == "播放声音" && it.timeMs == 20 * 60_000L } && b.components == mapOf("cpu" to 12.0),
        "${a.stateMah} ${a.stateMs} ${a.components} ${a.stateComponents} ${a.stats.hardware.map { it.timeMs }}",
    )
    check("旧系统：全机的部件不缺也不重复", old.system.components == mapOf("screen" to 50.0, "cpu" to 40.0, "wifi" to 6.0) && old.capacityMah == 5000.0, "${old.system.components}")
    check("旧系统：不分熄屏就不当成零", !old.system.hasScreenSplit && Parser(Sample.output()) { it }.parse().system.hasScreenSplit)
}

/** 系统的总数含插电时用掉的，要按明细扣掉；播放时长新版系统只写在这里。 */
private fun usedWhileCharging() {
    val usage = """
    Capacity: 6000, Computed drain: 60, actual drain: 60
    Global
      screen: 50.0 apps: 0
      cpu: 40.0 apps: 40.0 duration: 1h 0m 0s 0ms
      GPU: 3.00 apps: 2.00
      (on battery, screen on)
        cpu: 30.0 apps: 30.0 duration: 45m 0s 0ms
      (not on battery, screen on)
        screen: 20.0 apps: 0
        cpu: 10.0 apps: 10.0 duration: 15m 0s 0ms
        GPU: 1.00 apps: 1.00
    UID u0a7: 44.0 fg: 30.0 (30m 0s 0ms) bg: 14.0 (1h 0m 0s 0ms)
      cpu=40.0 cpu:fg=30.0 cpu:bg=10.0 audio=4.00 (20m 0s 0ms) audio:bg=4.00 (20m 0s 0ms) camera=0 (0ms)
      (on battery, screen on) cpu=28.0 cpu:fg=20.0 cpu:bg=8.0 audio=3.00 (15m 0s 0ms) audio:bg=3.00 (15m 0s 0ms)
      (on battery, screen off/doze) cpu=2.00 cpu:bg=2.00
      (not on battery, screen on) cpu=10.0 cpu:fg=10.0 audio=1.00 (5m 0s 0ms) audio:bg=1.00 (5m 0s 0ms)""".lines()
    val report = Parser(mapOf(Query.Packages to listOf("package:com.a uid:10007"), Query.Usage to usage, Query.Checkin to listOf("9,0,l,dc,10,10,10,0,65,2,0,0,0,0"))) { it }.parse()
    val app = report.apps.single()
    fun near(a: Double, b: Double) = kotlin.math.abs(a - b) < 0.001
    check("插电时用的不算：应用", near(app.totalMah, 33.0) && near(app.foregroundMah, 20.0) && near(app.backgroundMah, 13.0) && near(app.screenOffMah, 2.0), "${app.totalMah} ${app.stateMah}")
    check("插电时用的不算：部件", near(app.components.getValue("cpu"), 30.0) && near(app.components.getValue("audio"), 3.0) && near(app.backgroundComponents.getValue("audio"), 3.0), "${app.components}")
    check("插电时用的不算：全机", report.system.components == mapOf("screen" to 30.0, "cpu" to 30.0, "GPU" to 2.0) && report.system.unallocated == 3.0, "${report.system.components} ${report.system.unallocated}")
    // Pixel 上碰到过：充了四十分钟、只用了五分钟电池，全机扣完剩得少，不等于系统没给全。
    val mostlyCharging = """
    Capacity: 4592, Computed drain: 0, actual drain: 0
    Global
      screen: 27.7 apps: 0
      cpu: 12.4 apps: 12.4 duration: 41m 0s 0ms
      mobile_radio: 37.3 apps: 32.5
      (not on battery, screen on)
        screen: 27.6 apps: 0
        cpu: 11.6 apps: 11.6 duration: 40m 0s 0ms
        mobile_radio: 33.1 apps: 32.5
    UID u0a7: 44.9 fg: 44.9 (41m 0s 0ms)
      cpu=12.4 cpu:fg=12.4 mobile_radio=32.5 mobile_radio:fg=32.5
      (not on battery, screen on) cpu=11.6 cpu:fg=11.6 mobile_radio=32.5 mobile_radio:fg=32.5""".lines()
    val mostly = Parser(mapOf(Query.Packages to listOf("package:com.a uid:10007"), Query.Usage to mostlyCharging, Query.Checkin to listOf("9,0,l,dc,17,17,17,0,0,17,2,0,0,0"))) { it }.parse()
    check("大半时间在充电时，不误报估算不完整", mostly.warnings.none { "不完整" in it }, "${mostly.warnings}")
    check("播放时长从耗电估算里取", app.stats.hardware.single().run { name == "播放声音" && timeMs == 15 * 60_000L && count == null }, "${app.stats.hardware.map { it.name to it.timeMs }}")
}

/** 系统的数只有三位有效数字，相减剩下的零头不能当成屏幕耗电。 */
/** 两组核心：100 mA、200 mA 和 400 mA 三档。1 小时跑 100 mA 就是 100 mAh。 */
private fun estimatedCpu() {
    val hour = 3_600_000L
    val profile = listOf("    cpu.core_power.cluster0=[100.0, 200.0] ", "    cpu.core_power.cluster1=[400.0] ", "    cpu.core_speeds.cluster0=[300000.0, 600000.0] ", "    cpu.core_speeds.cluster1=[900000.0] ")
    val checkin = listOf(
        "9,0,l,gcf,300000,600000,900000", "9,0,l,dc,10,10,10,0,1000,300,0,0,0,0",
        // 亮屏 100 + 200，熄屏 100
        "9,10007,l,ctf,A,3,${2 * hour},$hour,0,$hour,0,0",
        // 只有熄屏时的 50，系统没有给它耗电记录
        "9,10008,l,ctf,A,3,${hour / 2},0,0,${hour / 2},0,0",
        // 从没到过前台，亮屏 400
        "9,99910007,l,ctf,A,3,0,0,$hour,0,0,0", "9,99910007,l,ctf,B,3,0,0,$hour,0,0,0",
    )
    val usage = """
    Capacity: 7050, Computed drain: 40, actual drain: 40
    Global
      screen: 40.0 apps: 40.0
    UID u0a7: 40.0 fg: 0 (1h 0m 0s 0ms)
      screen=40.0
    UID u999a7: 2.00 bg: 2.00 (1h 0m 0s 0ms)
      wifi=2.00 wifi:bg=2.00""".lines()
    fun parse(checkin: List<String>, profile: List<String>) = Parser(
        mapOf(Query.Packages to listOf("package:com.a uid:10007,99910007", "package:com.b uid:10008"), Query.Usage to usage, Query.Checkin to checkin, Query.PowerProfile to profile),
    ) { it }.parse()
    fun near(a: Double, b: Double) = kotlin.math.abs(a - b) < 0.001
    val report = parse(checkin, profile)
    val apps = report.apps.associateBy { it.uid }
    val main = apps.getValue(10007)
    val clone = apps.getValue(99910007)
    check("估算 CPU：电流乘时间，逐档相加", near(main.components.getValue("cpu"), 400.0) && near(main.totalMah, 440.0) && near(clone.components.getValue("cpu"), 400.0), "${main.components} ${clone.components}")
    check("估算 CPU：熄屏时的算后台，到过前台的应用亮屏时的不分", near(main.backgroundMah, 100.0) && near(main.otherMah, 340.0) && near(main.screenOffMah, 100.0), "${main.stateMah} ${main.otherMah}")
    check("未拆前后台标签：含亮屏估算标“亮屏”，纯屏幕标“屏幕”", main.otherLabel == "亮屏" && clone.otherLabel == "屏幕", "${main.otherLabel} / ${clone.otherLabel}")
    check("估算 CPU：从没到过前台的全算后台", near(clone.backgroundMah, 402.0) && near(clone.otherMah, 0.0), "${clone.stateMah}")
    check("估算 CPU：没有耗电记录的应用也有了", near(apps.getValue(10008).totalMah, 50.0) && near(apps.getValue(10008).backgroundMah, 50.0))
    check("估算 CPU：全机合计和未分项", report.system.run { cpuEstimated && near(components.getValue("cpu"), 850.0) && near(unallocated, 110.0) && "cpu" !in missingComponents }, "${report.system.components} ${report.system.unallocated}")
    val scaled = parse(checkin.map { it.replace(",1000,300,", ",465,300,") }, profile)
    check("估算 CPU：不超过实测的放电量", near(scaled.system.components.getValue("cpu"), 425.0) && near(scaled.apps.first { it.uid == 10008 }.totalMah, 25.0), "${scaled.system.components}")
    for ((why, bad) in listOf("频率表对不上" to parse(checkin.map { it.replace("gcf,300000", "gcf,310000") }, profile), "没有功耗表" to parse(checkin, listOf("Unknown option: --power-profile")))) {
        check("估算 CPU：${why}就不算", !bad.system.cpuEstimated && "cpu" in bad.system.missingComponents && near(bad.apps.first { it.uid == 10007 }.totalMah, 40.0))
    }
    val given = Parser(mapOf(Query.Packages to listOf("package:com.a uid:10007"), Query.Usage to usage.map { it.replace("screen", "cpu") }, Query.Checkin to checkin, Query.PowerProfile to profile)) { name -> name }.parse()
    check("估算 CPU：系统给了就用系统的", !given.system.cpuEstimated && near(given.system.components.getValue("cpu"), 40.0))
}
private fun roundingIsNotScreen() {
    fun other(total: Double) = AppUsage(10007, UidStats()).apply { totalMah = total; stateMah["fg"] = 23.0; stateMah["bg"] = 45.4 }.otherMah
    check("舍入的零头不算屏幕耗电", other(68.5) == 0.0 && other(68.3) == 0.0 && other(75.0) > 6.5, "${other(68.5)} ${other(75.0)}")
    val small = AppUsage(10007, UidStats()).apply {
        totalMah = 32.4; stateMah["bg"] = 32.1
        components["cpu"] = 32.1; components["screen"] = 0.28; stateComponents["bg"] = linkedMapOf("cpu" to 32.1)
    }
    check("很小但真实的屏幕耗电要留着", small.otherMah == 0.28, "${small.otherMah}")
}

/** 优先级偏移的几种写法都要认得，隔离进程算到所属应用头上。 */
private fun runningProcesses() {
    val lru = """
  #79: fg   + 1 BTOP ---NFUATI 32204:com.a:widgets:org.a.Engine${'$'}Forked:w6/u0a7i-8975 act:client
  #62: prev + 1 CAC  --------I 2451:com.a/u0a7 act:activities|recents
  #53: cch  + 5 CEM  --------- 29488:com.b/u0a8
  #40: cch  +45 CEM  --------- 26003:com.webview:sandboxed_process0:org.Sandboxed0:1/u0a8i8
  #20: vis       BFGS ---NFUATI 16546:com.c/1000""".lines()
    val packages = listOf("package:com.a uid:10007", "package:com.b uid:10008", "package:com.c uid:1000")
    val usage = listOf("    UID u0a7: 3 bg: 3", "    UID u0a8: 2 bg: 2", "    UID 1000: 1 bg: 1")
    val apps = Parser(mapOf(Query.Packages to packages, Query.Usage to usage, Query.Lru to lru)) { it }.parse().apps.associateBy { it.uid }
    check("进程：偏移带不带空格都认得", apps.getValue(10007).processes.any { it.pid == 2451 && it.state == "CAC" } && apps.getValue(10008).processes.any { it.pid == 29488 && it.state == "CEM" } && apps.getValue(1000).processes.single().state == "BFGS")
    check("进程：隔离进程算到所属应用", apps.getValue(10007).processes.map { it.pid } == listOf(32204, 2451) && apps.getValue(10008).processes.map { it.pid } == listOf(29488, 26003), "${apps.mapValues { app -> app.value.processes.map { it.pid } }}")
    // 原生安卓的 cch 和 vis 后面不留空格，偏移不足 10 时写成“cch+ 5”“vis+ 1”。
    val stock = """
  #62: cch+ 5 CEM  --------- 2451:com.a/u0a7
  #61: cch+15 CEM  --------- 2452:com.a:x/u0a7
  #60: cch    CEM  --------- 2453:com.a:y/u0a7
  #59: vis+ 1 BFGS -CN------ 2454:com.a:z/u0a7
  #58: fg + 5 TOP  LCMN----- 2455:com.a:w/u0a7""".lines()
    val found = Parser(mapOf(Query.Packages to packages, Query.Usage to usage, Query.Lru to stock)) { it }.parse().apps.single { it.uid == 10007 }.processes.map { it.pid to it.state }
    check("进程：原生安卓的偏移写法也认得", found == listOf(2451 to "CEM", 2452 to "CEM", 2453 to "CEM", 2454 to "BFGS", 2455 to "TOP"), "$found")
}

private fun severalUsers() {
    check("双开：各种 UID 写法", listOf("u0a7", "u999a7", "u10s1000", "u0i5", "u0ai5", "1000", "u0a280i8", "u0a275i-8975", "u0a154p154", "u0p154").map(::parseUid) == listOf(10007, 99910007, 1001000, 99005, 90005, 1000, 10280, 10275, 10154, 30154))
    val usage = listOf("    Capacity: 6000, Computed drain: 30, actual drain: 30", "    UID u0a7: 20 bg: 20", "      cpu=20", "    UID u999a7: 10 bg: 10", "      cpu=10")
    val report = Parser(mapOf(Query.Packages to listOf("package:com.a uid:10007,99910007"), Query.Usage to usage)) { "甲" }.parse()
    check("双开：两份都认得出", report.apps.map { it.label }.sorted() == listOf("甲", "甲（双开）"), "${report.apps.map { it.label }}")
    val log = parseProcessLog(
        """
  1798370001.000  1  2 I am_proc_start: [0,100,10007,com.a,service,{com.a/.Core}]
  1798370001.500  1  2 I am_proc_start: [999,101,99910007,com.a,service,{com.a/.Core}]
  1798370002.040  1  2 I am_proc_died: [0,100,com.a,905,19]
  1798370003.000  1  2 I am_proc_died: [999,102,com.a,905,19]
""".lines(),
        emptyList(),
    ) { 10007 }
    check("双开：启停不串", log.byUid[10007]?.map { it.started } == listOf(false, true) && log.byUid[99910007]?.map { it.started } == listOf(false, true), "${log.byUid.mapValues { it.value.size }}")
}

/** 系统把一部分耗电改记到别处时，CPU 一项比总数大，拆给各包以后加起来仍要等于总数。 */
private fun sharedUid() {
    val usage = listOf("    Capacity: 6000, Computed drain: 80, actual drain: 80", "    UID u0a7: 80 bg: 80", "      cpu=100 cpu:bg=100 reattributed=-20")
    val checkin = listOf("9,10007,l,pr,\"com.a\",70,0,0,0,0,0", "9,10007,l,pr,\"com.b\",30,0,0,0,0,0")
    val report = Parser(mapOf(Query.Packages to listOf("package:com.a uid:10007", "package:com.b uid:10007"), Query.Usage to usage, Query.Checkin to checkin)) { it }.parse()
    check("共用 UID：拆开后总数不变", kotlin.math.abs(report.apps.sumOf { it.totalMah } - 80) < 0.01 && kotlin.math.abs(report.apps.sumOf { it.backgroundMah } - 80) < 0.01, "${report.apps.map { it.label to it.totalMah }}")
    check("读取：没跑完的命令要提醒", report.warnings.any { "没有跑完" in it && "dumpsys -t 30 alarm" in it })
}

private fun checkin() {
    val report = Parser(
        mapOf(
            Query.Packages to listOf("package:com.a uid:10007"),
            Query.Usage to listOf("    Capacity: 6000, Computed drain: 100, actual drain: 0", "    Global", "      cpu: 180 apps: 40", "    UID u0a7: 40 bg: 40", "      cpu=40"),
            Query.Checkin to listOf(
                "9,10007,l,wl,*job*r/com.a/.Job,x,0,f,0,0,0,0,900,p,12,0,300,4500,5000,bp,3,0,0,0,0,w,0,0,0,0",
                "9,10007,l,jb,com.a/.Sync,b,7000,4,100,1", "9,10007,l,nt,10,20,30,40,5,6,0,0,2000000,9,0,0,3,4,7,8,9,10",
                "9,10007,l,sr,-10000,30000,2,0,60000,0", "9,10007,l,sr,12,60000,2,0,60000,0",
            ),
        ),
    ) { it }.parse()
    val stats = report.statsOf(10007)
    check("统计：名称带逗号的唤醒锁和任务", stats.wakelocks.single().run { name == "*job*r/com.a/.Job,x" && timeMs == 4500L && count == 12 } && stats.jobs.single().run { name == "com.a/.Sync,b" && timeMs == 7000L && count == 4 })
    check("统计：流量", stats.traffic.run { mobileBytes == 30L && wifiBytes == 70L && mobileBgBytes == 15L && wifiBgBytes == 19L && radioMs == 2000L && wakeups == 7 })
    check("统计：只认得出 GPS，用没有分摊过的时长", stats.hardware.single().run { name == "GPS" && timeMs == 60_000L && count == 2 })
    check("统计：分项比总量大时提醒", report.warnings.any { "不可信" in it }, "${report.warnings}")
    check("统计：没有重置记录就不写电量", report.startLevel == null)
    val short = runCatching {
        Parser(mapOf(Query.Packages to listOf("package:com.a uid:10007"), Query.Usage to listOf("    UID u0a7: 40 bg: 40"), Query.Checkin to listOf("9,0,l,wr,3", "9,0,l,kwl", "9,10007,l,wua", "9,10007,l,jb,1", "9,0,l,bt,0,3600000"))) { it }.parse()
    }
    check("统计：残缺的一行只跳过它自己，不连累整份报告", short.getOrNull()?.apps?.single()?.totalMah == 40.0, "${short.exceptionOrNull()}")
}

/** 示例里的过程和总量是分开编的，两边要对得上，截图才不会自相矛盾。 */
private fun sampleAgrees(report: Report, line: Timeline) {
    fun near(name: String, a: Double, b: Double) = check("示例一致：$name", kotlin.math.abs(a - b) <= b * 0.02, "$a / $b")
    near("时长", line.range.ms.toDouble(), report.batteryMs.toDouble())
    near("熄屏时长", line.offMs(line.range).toDouble(), report.screenOffMs.toDouble())
    near("放电量", line.discharge(line.range)!!, report.system.dischargeMah)
    check("示例一致：长唤醒锁都超过一分钟", line.wakelocks.isNotEmpty() && line.wakelocks.all { it.span.ms >= 60_000 }, "${line.wakelocks.map { it.span.ms }}")
    check("示例一致：起点电量", report.startLevel == 99 && line.levels.last().second == 36, "${report.startLevel} ${line.levels.last()}")
}

/** Shizuku 没开时，界面自己不能去要 root。 */
private fun rootOnlyOnTap() {
    var asked = 0
    val source = object : Source {
        override val report = null
        override val icons = emptyMap<String, androidx.compose.ui.graphics.ImageBitmap>()
        override val busy: String? = null
        override val problem = Problem("Shizuku 未运行", "", "重试", others = listOf(Way.Wireless, Way.Root))
        override val timeline = null
        override val processLog = null
        override val loading = emptySet<Extra>()
        override fun refresh() = Unit
        override fun use(way: Way) { asked++ }
        override fun load(extra: Extra) = Unit
        override fun copy(text: String) = Unit
    }
    val stage = Stage(source, UiState())
    stage.settle()
    check("没点按钮就不请求 root", asked == 0)
    stage.screen.close()
}

private fun componentFilter(report: Report) {
    val ui = UiState()
    ui.showComponent("mobile_radio")
    val apps = ui.filter(report)
    check("只看一个部件：都用了它，并按它排", apps.isNotEmpty() && apps.all { (it.components["mobile_radio"] ?: 0.0) > 0 } &&
        apps.zipWithNext().all { (a, b) -> a.components.getValue("mobile_radio") >= b.components.getValue("mobile_radio") } && ui.tab == Tab.Apps)
    ui.clearFilters()
    check("清除筛选后回到全部", ui.filter(report).size == report.apps.size)
}

/** 边界与跨厂商场景：空后台、非小米系统、零耗电应用、零值内核锁、共享 UID 与文案统一。 */
private fun edgeCases(output: Map<Query, List<String>>, sample: Report) {
    check("空报告结论不崩溃且无冗余", conclusion(Report(), "\n") == "暂无后台耗电记录")
    val summary = conclusion(sample, "\n")
    check("概览结论标明占已用比例且去文言腔", "占已用 " in summary && "\n应用里" in summary && summary.endsWith("最多") && "居首" !in summary, summary)
    check(
        "术语与时长单位统一（不足一小时用“分钟”，极短时长不写 0.0 秒）",
        componentName("wifi") == "Wi-Fi" && componentName("ambient_display") == "熄屏显示" &&
            duration(0) == "0 秒" && duration(450) == "< 1 秒" && duration(180_000) == "3 分钟" && duration(5_040_000) == "1 小时 24 分" &&
            fineDuration(0) == "0 秒" && fineDuration(35) == "< 0.1 秒" && fineDuration(100) == "0.1 秒" && fineDuration(90_000) == "1.5 分钟",
    )
    val singleWake = AppUsage(10999, UidStats().apply {
        wakeups = 1
        thawed = 4
        thawReasons["启动结束"] = 4
    }).apply { totalMah = 12.0 }
    val singleReport = Report().apply {
        batteryMs = 51_840_000L
        drainMah = 1000.0
        uidStats[10999] = singleWake.stats
        apps += singleWake
    }
    val singleNotes = readings(singleWake, singleReport)
    val stormWake = AppUsage(10998, UidStats().apply {
        wakeups = 20
        thawed = 3
        thawReasons["net_rx"] = 3
    }).apply { totalMah = 12.0 }
    val stormReport = Report().apply {
        batteryMs = 5_000L
        drainMah = 1000.0
        uidStats[10998] = stormWake.stats
        apps += stormWake
    }
    val stormNotes = readings(stormWake, stormReport)
    check(
        "重点速览边界：单次唤醒不写周期、高频唤醒不写 0 秒、场景结束不误报解冻主因",
        singleNotes.any { it.aspect == "唤醒" && "一次" !in it.text } &&
            singleNotes.any { it.aspect == "冻结" && it.text == "解冻 4 次" } &&
            stormNotes.any { it.aspect == "唤醒" && "平均不到 1 秒一次" in it.text } &&
            stormNotes.any { it.aspect == "冻结" && "最多因为 net_rx" in it.text },
        "${singleNotes.map { it.aspect to it.text }} / ${stormNotes.map { it.aspect to it.text }}",
    )
    check(
        "解冻主因：同类写法合起来算，并列第一不挑",
        mainThawReason(mapOf("启动结束" to 90, "网络（packet）" to 5, "跨进程调用（sync）" to 3, "跨进程调用（check）" to 4)) == "跨进程调用" &&
            mainThawReason(mapOf("网络（packet）" to 5, "闹钟（alarm）" to 5)) == null && mainThawReason(emptyMap()) == null,
    )
    fun part(build: AppUsage.() -> Unit) = AppUsage(10007, UidStats()).apply { totalMah = 10.0; stateMah["bg"] = 6.0; build() }.otherLabel
    check(
        "没分前后台的部分：来源说不清就不写成屏幕",
        part { components["screen"] = 4.0 } == "屏幕" && part { components["wifi"] = 4.0 } == "未拆分" && part { components["screen"] = 1.0 } == "屏幕等" &&
            part { components["cpu"] = 4.0; screenOnCpuMah = 4.0 } == "亮屏" && part { components["wifi"] = 3.0; screenOnCpuMah = 1.0 } == "未拆分",
    )
    check(
        "进程结束原因：包名里带 anr、crash 不会认错",
        endReason("fully stop com.tianrun.app/0 by user request") == "用户结束" && endReason("bg anr") == "无响应" && endReason("stop com.crash.demo due to update") == "stop com.crash.demo due to update" && endReason("crash") == "崩溃",
    )
    val wakes = mapOf(
        "android.server.power:UNFOLD_DEVICE" to "展开屏幕", "android.server.power:PLUGGED:false" to "插拔充电器", "android.policy:POWER" to "电源键",
        "android.service.fingerprint:WAKEUP" to "指纹", "android.policy:BIOMETRIC" to "指纹或人脸", "oplus.wakeup.gesture:SINGLE_TAP_ON_PANORAMIC" to "轻触屏幕",
    )
    check("亮屏原因：只按原因认，不被组件名带偏", wakes.all { (raw, name) -> screenReason(raw) == name }, wakes.keys.joinToString { screenReason(it) })
    check("终端命令能直接照抄，没有竖线", Tag.entries.none { " | " in it.source })
    val wechat = sample.apps.first { "com.tencent.mm" in it.packages && !it.unattributed }
    val notes = readings(wechat, sample)
    check(
        "重点速览不重复顶部读数、不将微小均摊蓝牙置顶且文案自然",
        notes.none { it.aspect in setOf("总量", "后台", "熄屏", "蓝牙") || "主因被" in it.text || "多因" in it.text || "实耗约" in it.text } &&
            notes.any { it.aspect == "唤醒" && "平均每 4 分钟一次" in it.text } &&
            notes.any { it.aspect == "冻结" && "解冻 " in it.text && "冻结 " !in it.text } &&
            wechat.otherLabel == "屏幕",
        "${notes.map { it.aspect to it.text }}",
    )
    val lowApp = sample.apps.first { "com.dianping.v1" in it.packages }
    val lowNotes = readings(lowApp, sample)
    check(
        "低耗电应用受均摊蓝牙显著影响时在末尾补充说明",
        lowNotes.lastOrNull()?.let { it.aspect == "蓝牙" && "扣不出实际用量" in it.text } == true,
        "${lowNotes.map { it.aspect to it.text }}",
    )

    val crossRomLog = parseProcessLog(
        """
  1798370001.000  1  2 I am_proc_start: [0,100,10007,com.a,FastRestart,{com.a/.Main}]
  1798370002.000  1  2 I am_kill : [0,100,com.a,905,Sync transaction while frozen,1234]
  1798370002.020  1  2 I am_proc_died: [0,100,com.a,905,19]
  1798370003.000  1  2 I am_kill : [0,101,com.a,905,Cached(nirvana)[(cch-empty)],1234]
  1798370003.020  1  2 I am_proc_died: [0,101,com.a,905,19]
""".lines(),
        emptyList(),
    ) { 10007 }
    check(
        "跨厂商进程启停原因转译",
        crossRomLog.byUid[10007]?.map { it.reason } == listOf("缓存回收", "冻结期同步调用", "快速重启"),
        "${crossRomLog.byUid[10007]?.map { it.reason }}",
    )

    val nonXiaomi = Parser(
        mapOf(
            Query.Packages to listOf("package:com.a uid:10007", "package:com.idle uid:10008"),
            Query.ThirdParty to listOf("package:com.a", "package:com.idle"),
            Query.Usage to listOf("    Capacity: 5000, Computed drain: 120, actual drain: 120", "    Global", "      screen: 80.0 apps: 80.0", "    UID u0a7: 80.0", "      screen=80.0"),
            Query.Checkin to listOf("9,0,l,kwl,\"\",0,0,0,0", "9,0,l,kwl,\"idle_ws\",0,0,0,0", "9,0,l,wr,\"unused_irq\",0,0"),
            Query.Lru to listOf("  #1: cch  + 5 CEM  --------- 6827:com.idle/u0a8"),
            Query.MiPush to listOf("  com.a/.push.MiReceiver"),
            Query.SmartPower to listOf("Can't find service: smartpower"),
            Query.Greezer to listOf("Can't find service: greezer"),
        ),
    ) { it }.parse()
    check("非小米系统不因第三方包内置 SDK 误标小米推送", sample.apps.any { Tag.MiPush in it.tags } && nonXiaomi.apps.none { Tag.MiPush in it.tags })
    check("零时长零次数的空内核唤醒锁自动过滤", nonXiaomi.system.kernelWakelocks.isEmpty() && nonXiaomi.system.wakeReasons.isEmpty())
    val source = object : Source {
        override val report = nonXiaomi
        override val icons = emptyMap<String, androidx.compose.ui.graphics.ImageBitmap>()
        override val busy: String? = null
        override val problem = null
        override val timeline = null
        override val processLog = null
        override val loading = emptySet<Extra>()
        override fun refresh() = Unit
        override fun use(way: Way) = Unit
        override fun load(extra: Extra) = Unit
        override fun copy(text: String) = Unit
    }
    val stage = Stage(source, UiState())
    stage.settle()
    stage.act { select(Tab.System) }
    stage.act { filtering = true }
    stage.act { filtering = false; open(Page.Help); helpTab = 0 }
    stage.act { helpTab = 1 }
    stage.act { show(Page.Detail(nonXiaomi.apps.first { it.totalMah == 0.0 }.key)); detailTab = 2 }
    stage.screen.close()
    check("非小米机型：无专属服务时说明、筛选、系统与零耗电详情渲染正常", !nonXiaomi.system.hasSmartPower && !nonXiaomi.system.hasFreezeData)

    val fullSource = object : Source {
        override val report = sample
        override val icons = emptyMap<String, androidx.compose.ui.graphics.ImageBitmap>()
        override val busy: String? = null
        override val problem = null
        override val timeline = null
        override val processLog = null
        override val loading = emptySet<Extra>()
        override fun refresh() = Unit
        override fun use(way: Way) = Unit
        override fun load(extra: Extra) = Unit
        override fun copy(text: String) = Unit
    }
    val fullStage = Stage(fullSource, UiState(tab = Tab.System))
    fullStage.settle()
    fullStage.act { systemRank = 1 }
    fullStage.act { show(Page.Detail(wechat.key)); detailTab = 1 }
    fullStage.act { detailTab = 2 }
    fullStage.act { openTag = Tag.DozeUser }
    fullStage.act { dismiss(); open(Page.Help); helpTab = 0 }
    fullStage.act { helpTab = 1 }
    fullStage.screen.close()
    val overCharged = Parser(
        output + (Query.Usage to output.getValue(Query.Usage).map {
            it.replace("Capacity: 6000, Computed drain: 3842", "Capacity: 2500, Computed drain: 8100")
        }),
    ) { if (it == "com.tencent.mm") "SuperLongAppName超长自定义测试应用名称" else Sample.labels[it] ?: it }.parse()
    val overSource = object : Source {
        override val report = overCharged
        override val icons = emptyMap<String, androidx.compose.ui.graphics.ImageBitmap>()
        override val busy: String? = null
        override val problem = null
        override val timeline = null
        override val processLog = null
        override val loading = emptySet<Extra>()
        override fun refresh() = Unit
        override fun use(way: Way) = Unit
        override fun load(extra: Extra) = Unit
        override fun copy(text: String) = Unit
    }
    val narrowLarge = Screen(880, 1920, 2.75f, 1.5f) { AppTheme(dark = false) { App(overSource, UiState()) } }
    narrowLarge.advance(32)
    narrowLarge.close()
    check("合并后的系统排行切换、限制卡片、标签弹层、超 100% 放电与超长应用名渲染正常", wechat.tags.size >= 5 && overCharged.share > 1.3)
}

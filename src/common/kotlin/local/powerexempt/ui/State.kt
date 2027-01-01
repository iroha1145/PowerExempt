package local.powerexempt.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import local.powerexempt.data.AppUsage
import local.powerexempt.data.Battery
import local.powerexempt.data.ProcessLog
import local.powerexempt.data.Query
import local.powerexempt.data.Report
import local.powerexempt.data.Span
import local.powerexempt.data.Tag
import local.powerexempt.data.Timeline
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.basic.TopAppBarState

/** 读系统数据的几条路。普通应用读不到这些统计，所以每条路都要用户先放行一次。 */
enum class Way(private val zh: String, private val en: String) {
    Wireless("无线调试", "Wireless debugging"), Shizuku("Shizuku", "Shizuku"), Root("root", "root");

    val label get() = tr(zh, en)
}

/** 出了问题以后，主按钮做什么。 */
enum class Fix { Retry, Pair, OpenDebugging }

/** 没有数据时给用户看的情况。主按钮写着 [action]，点了做 [fix]；[others] 是还可以改用的路。 */
class Problem(val title: String, val hint: String, val action: String, val fix: Fix = Fix.Retry, val others: List<Way> = emptyList())

/** 无线调试的配对走到哪一步，[over] 为真时已经停下。 */
enum class PairStep(private val zh: String, private val en: String, val over: Boolean = false) {
    Idle("", ""),
    Waiting("正在等系统弹出配对码。请在“无线调试”里点“使用配对码配对设备”。", "Waiting for the system to show a pairing code. In Wireless debugging, tap “Pair device with pairing code”."),
    Ready("已找到配对弹窗。把 6 位配对码填进通知，或者分屏后填在这里。", "Found the pairing dialog. Enter the 6-digit code in the notification, or use split screen and enter it here."),
    Working("正在配对…", "Pairing…"),
    Wrong("配对码不对，或者弹窗已经关了。请再点一次“使用配对码配对设备”。", "That code was wrong, or the dialog has closed. Tap “Pair device with pairing code” again."),
    Done("配对成功，正在读取耗电统计…", "Paired. Reading battery stats…", over = true),
    Unsaved("系统已经同意配对，但密钥没能存下来。请看看手机是不是没有空间了，再配对一次。", "The system accepted the pairing, but the key couldn't be saved. Check that the phone has free storage, then pair again.", over = true),
    Failed("系统的查找服务没有启动，找不到配对弹窗。请再点一次上面的按钮。", "The system's discovery service didn't start, so the pairing dialog can't be found. Tap the button above again.", over = true),
    TimedOut("等了三分钟，已经停下。准备好以后再点上面的按钮。", "Stopped after waiting three minutes. Tap the button above when you're ready.", over = true),
    ;

    val text get() = tr(zh, en)
}

/** 打开对应页面才读的数据，命令较慢。 */
enum class Extra(vararg val queries: Query) { Timeline(Query.History), Processes(Query.ProcessLog, Query.Memory) }

/** 应用不在屏幕上时，隔多久自动读一次。系统最短只给 15 分钟。 */
enum class Every(private val zh: String, private val en: String, val minutes: Int) {
    Off("关闭", "Off", 0), Quarter("15 分钟", "15 min", 15), Half("30 分钟", "30 min", 30), Hour("1 小时", "1 hour", 60);

    val label get() = tr(zh, en)
}

/** 一次后台刷新。没读成时 [failure] 是原因。 */
class BackgroundRun(val at: Long, val failure: String?)

/** 数据来源。手机上由会话实现，截图时用示例数据。 */
@Stable
interface Source {
    val report: Report?

    /** [report] 是什么时候读的。 */
    val readAt: Long? get() = null
    val icons: Map<String, ImageBitmap>
    val busy: String?

    /** 最近一次没读成的原因。已经有 [report] 时，说明它是旧的。 */
    val problem: Problem?
    val timeline: Timeline?
    val processLog: ProcessLog?

    /** 电池此刻的读数。 */
    val battery: Battery? get() = null

    /** 不停更新 [battery]，直到被取消。 */
    suspend fun watchBattery() = Unit
    val loading: Set<Extra>

    /** 当前报告是怎么读来的。 */
    val way: Way? get() = null

    /** 后台是不是留着无线调试拉起来的读取服务。 */
    val resident: Boolean get() = false
    val pairing: PairStep get() = PairStep.Idle

    /** 用户不让发通知，配对码就没法从通知里填。 */
    val noticeBlocked: Boolean get() = false
    fun refresh()

    /** 换一条路。只在用户点了按钮之后才调用，不会自己去请求 root。 */
    fun use(way: Way)

    /** 让后台的读取服务退出。 */
    fun stopResident() = Unit

    /** 后台自动刷新的间隔。 */
    val every: Every get() = Every.Off

    /** 上次后台刷新，还没有过时为空。 */
    val lastBackground: BackgroundRun? get() = null
    fun refreshEvery(every: Every) = Unit

    /** 开始等配对码，并打开系统的开发者选项。 */
    fun startPairing() = Unit
    fun openNoticeSettings() = Unit

    /** 不靠通知，分屏后在应用里填。 */
    fun pairInSplit() = Unit
    fun pair(code: String) = Unit
    fun openDebugging() = Unit
    fun load(extra: Extra)
    fun copy(text: String)
}

/** 这一块要用 [extra]：出现时去读，留在屏幕上时跟着刷新一起读。 */
@Composable
fun Needs(extra: Extra, report: Report, source: Source, ui: UiState) {
    DisposableEffect(extra) {
        ui.needs += extra
        onDispose { ui.needs -= extra }
    }
    LaunchedEffect(report) { source.load(extra) }
}

/** 是不是还等得到：正在读，或者正在刷新，读完就有。 */
fun Source.awaits(extra: Extra) = extra in loading || busy != null

enum class Sort(private val zhTab: String, private val enTab: String, private val zhLabel: String, private val enLabel: String) {
    Total("总计", "Total", "总耗电", "Total drain"), Background("后台", "Background", "后台耗电", "Background drain"), ScreenOff("熄屏", "Screen off", "熄屏耗电", "Screen-off drain"), Wakeups("唤醒", "Wakeups", "唤醒次数", "Wakeup count");

    val tab get() = tr(zhTab, enTab)
    val label get() = tr(zhLabel, enLabel)

    fun of(app: AppUsage) = when (this) {
        Total -> app.totalMah
        Background -> app.backgroundMah
        ScreenOff -> app.screenOffMah
        Wakeups -> app.wakeups.toDouble()
    }
}

enum class Tab(private val zh: String, private val en: String) {
    Overview("概览", "Overview"), Apps("应用", "Apps"), Timeline("时间线", "Timeline"), System("系统", "System");

    val label get() = tr(zh, en)
}

/** 盖在主页签上面的页面。 */
sealed interface Page {
    data class Detail(val key: String) : Page
    data class Raw(val key: String) : Page
    data object Help : Page
    data object Pair : Page
}

/** 一页的滚动位置和标题栏收起的程度。 */
class ScrollMemory {
    val list = LazyListState()
    val bar = TopAppBarState(-Float.MAX_VALUE, 0f, 0f)
}

@Stable
class UiState(
    sort: Sort = Sort.Total, page: Page? = null, detailTab: Int = 0, helpTab: Int = 0, filtering: Boolean = false, searching: Boolean = false,
    tags: Set<Tag> = emptySet(), openTag: Tag? = null, tab: Tab = Tab.Overview, component: String? = null, range: Span? = null,
    moment: Long? = null, accent: Accent = Accent.Ocean,
) {
    var tab by mutableStateOf(tab)

    /** 主题色，在“说明”页里换。 */
    var accent by mutableStateOf(accent)

    /** 声纹图里选中的应用，空着就用后台耗电最多的那个。 */
    var focus by mutableStateOf<String?>(null)

    var sort by mutableStateOf(sort)
    var thirdPartyOnly by mutableStateOf(false)
    var runningOnly by mutableStateOf(false)
    var tags by mutableStateOf(tags)

    /** 只看用了这个部件的应用，并按它的耗电排列。 */
    var component by mutableStateOf(component)

    /** 时间线上选中的时段，空着就是全程。 */
    var range by mutableStateOf(range)

    /** 电量图上点中的时刻，落在哪一格就显示哪一格的数。 */
    var moment by mutableStateOf(moment)

    /** 改看另一段熄屏记录时，收起上一次点选的时段。 */
    fun selectRange(span: Span?) {
        moment = null
        range = span
    }

    var pages by mutableStateOf(listOfNotNull(page))
    var detailTab by mutableStateOf(detailTab)
    var helpTab by mutableStateOf(helpTab)
    var systemRank by mutableStateOf(0)

    var filtering by mutableStateOf(filtering)
    var searching by mutableStateOf(searching)
    var openTag by mutableStateOf(openTag)

    private val scrolls = HashMap<String, ScrollMemory>()

    /** 每页滚到哪了。放在这里而不是页面里，折叠、换页签、被详情盖住都不会丢。 */
    fun scroll(id: String) = scrolls.getOrPut(id) { ScrollMemory() }

    /** 重新打开的页面从头看起。 */
    private fun forget(page: Page) {
        scrolls.keys.removeAll { it.startsWith("$page/") }
    }

    val filterCount get() = tags.size + (if (component != null) 1 else 0) + (if (thirdPartyOnly) 1 else 0) + (if (runningOnly) 1 else 0)

    /** 屏幕上正在用的附加数据，由 [Needs] 登记，用的地方有几处就记几次。刷新时要一起读，不然那一块会先变空。 */
    val needs = mutableListOf<Extra>()

    /** 刷新时要一起读的。时间线被别的页面盖住时也算，不然回来时它变空过，滚到哪了就丢了。 */
    val extras get() = needs.toSet() + listOfNotNull(Extra.Timeline.takeIf { tab == Tab.Timeline })

    val canDismiss get() = pages.isNotEmpty() || searching || filtering || openTag != null || tab != Tab.Overview

    /** 返回手势和 Esc：先关弹层，再退页面，最后回到概览。 */
    fun dismiss() = when {
        openTag != null -> openTag = null
        filtering -> filtering = false
        searching -> searching = false
        pages.isNotEmpty() -> back()
        else -> tab = Tab.Overview
    }

    fun select(tab: Tab) {
        this.tab = tab
        pages = emptyList()
    }

    /** 双栏时列表旁边显示的应用：正打开着的，没有就是列表里的第一个。 */
    fun selectedApp(report: Report?): String? =
        pages.filterIsInstance<Page.Detail>().lastOrNull()?.key ?: report?.let { filter(it).firstOrNull()?.key }

    /** 从列表里点开。列表旁边已经开着别的应用时直接换掉，不往返回栈里堆。 */
    fun show(page: Page) {
        detailTab = 0
        if (pages.lastOrNull() != page) forget(page)
        pages = listOf(page)
    }

    fun open(page: Page) {
        if (page is Page.Detail) detailTab = 0
        if (pages.lastOrNull() == page) return
        forget(page)
        pages = pages + page
    }

    /** 刷新后有的应用不在了，关掉它的页面。 */
    fun keepExisting(report: Report) {
        val keys = report.apps.mapTo(hashSetOf()) { it.key }
        pages = pages.filter { page ->
            when (page) {
                is Page.Detail -> page.key in keys
                is Page.Raw -> page.key in keys
                Page.Help, Page.Pair -> true
            }
        }
    }

    fun back() {
        pages = pages.dropLast(1)
    }

    fun toggle(tag: Tag) {
        tags = if (tag in tags) tags - tag else tags + tag
    }

    fun clearFilters() {
        thirdPartyOnly = false
        runningOnly = false
        tags = emptySet()
        component = null
    }

    /** 列表按这个数排，也显示这个数。选了部件时，总计和后台都只算这个部件。 */
    fun valueOf(app: AppUsage): Double {
        val part = component
        return when {
            part == null -> sort.of(app)
            sort == Sort.Total -> app.components[part] ?: 0.0
            sort == Sort.Background -> app.backgroundComponents[part] ?: 0.0
            else -> sort.of(app)
        }
    }

    fun showComponent(name: String) {
        clearFilters()
        component = name
        sort = Sort.Total
        select(Tab.Apps)
    }

    /** 选了几个标签时，带其中任何一个都算符合。 */
    fun filter(report: Report) = report.apps.filter { app ->
        (!thirdPartyOnly || app.thirdParty) && (!runningOnly || app.processes.isNotEmpty()) &&
            (tags.isEmpty() || app.hits.any { it.tag in tags }) && (component == null || (app.components[component] ?: 0.0) > 0)
    }.sortedByDescending { valueOf(it) }
}

fun Report.search(query: String): List<AppUsage> {
    val text = query.trim().lowercase()
    if (text.isEmpty()) return emptyList()
    return apps.filter { app ->
        text in app.label.lowercase() || app.packages.any { text in it.lowercase() } || app.uid.toString() == text ||
            local.powerexempt.data.uidText(app.uid) == text
    }.sortedByDescending { it.totalMah }
}

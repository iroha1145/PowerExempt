package local.powerexempt.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font as AwtFont
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import local.powerexempt.data.Battery
import local.powerexempt.data.Lang
import local.powerexempt.data.Parser
import local.powerexempt.data.ProcessLog
import local.powerexempt.data.Query
import local.powerexempt.data.Report
import local.powerexempt.data.Span
import local.powerexempt.data.Tag
import local.powerexempt.data.Timeline
import local.powerexempt.data.parseProcesses
import local.powerexempt.data.parseTimeline
import local.powerexempt.data.tr
import local.powerexempt.ui.App
import local.powerexempt.ui.Accent
import local.powerexempt.ui.AppTheme
import local.powerexempt.ui.BackgroundRun
import local.powerexempt.ui.Every
import local.powerexempt.ui.Extra
import local.powerexempt.ui.Fix
import local.powerexempt.ui.Fold
import local.powerexempt.ui.Page
import local.powerexempt.ui.PairStep
import local.powerexempt.ui.Problem
import local.powerexempt.ui.Sort
import local.powerexempt.ui.Source
import local.powerexempt.ui.Tab
import local.powerexempt.ui.UiState
import local.powerexempt.ui.Way

private const val DENSITY = 2.75f

/** 18 Fold 内屏的折痕在正中间。摊平时宽度按 0 算，半折时系统报的也是一条线。 */
private val flat = Fold(430.dp, 430.dp, vertical = true, halfOpen = false)
private val book = Fold(430.dp, 430.dp, vertical = true, halfOpen = true)
private val tabletop = Fold(430.dp, 430.dp, vertical = false, halfOpen = true)

private class Shot(
    val name: String, val width: Int, val height: Int, val dark: Boolean = false, val scroll: Int = 0, val problem: Problem? = null, val fold: Fold? = null,
    val iconPack: Boolean = false, val fontScale: Float = 1f, val chart: Timeline? = null, val density: Float = DENSITY, val pairing: PairStep = PairStep.Idle, val noticeBlocked: Boolean = false,
    /** 有数据，但没刷新成。 */
    val old: Boolean = false, val battery: Battery? = null, val ui: () -> UiState,
)

private class SampleSource(
    override val report: Report?, override val icons: Map<String, ImageBitmap>, override val problem: Problem?, override val timeline: Timeline?,
    override val processLog: ProcessLog?, override val pairing: PairStep, override val noticeBlocked: Boolean, override val battery: Battery?, override val readAt: Long?,
) : Source {
    override val way = Way.Wireless
    override val resident = true
    override val every = Every.Half
    override val lastBackground = BackgroundRun(readAt!! - 240_000, if (problem == null) null else tr("后台服务不在", "Background service isn't running"))
    override val busy = if (report == null) tr("正在读取耗电统计…", "Reading battery stats…") else null
    override val loading = emptySet<Extra>()
    override fun refresh() = Unit
    override fun use(way: Way) = Unit
    override fun load(extra: Extra) = Unit
    override fun copy(text: String) = Unit
}

private val Palette = listOf(0x34C759, 0x1C1C1E, 0xFB7299, 0x4285F4, 0x2E9BFF, 0x12B7F5, 0xFF6A00, 0x5B6CFF, 0x1677FF, 0xFF7A1A)

/**
 * 示例图标：纯色底加首字，不用真实应用的图标。[pack] 为真时模拟第三方图标包：
 * 圆的、圆角方的、没有底板只有线条的混在一起，检查界面不会裁掉或垫坏它们。
 */
private fun icon(label: String, index: Int, pack: Boolean = false): ImageBitmap {
    val size = 132
    val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    val base = Color(Palette[index % Palette.size])
    val outlineOnly = pack && index % 3 == 2
    if (!pack) {
        g.paint = GradientPaint(0f, 0f, base.brighter(), 0f, size.toFloat(), base)
        g.fillRoundRect(0, 0, size, size, 68, 68)
    } else if (outlineOnly) {
        g.color = base.brighter()
        g.stroke = BasicStroke(9f)
        g.drawOval(12, 12, size - 24, size - 24)
    } else {
        g.color = Color(0xF4EFE6)
        if (index % 3 == 0) g.fillOval(4, 4, size - 8, size - 8) else g.fillRoundRect(6, 6, size - 12, size - 12, 36, 36)
    }
    g.color = if (pack) base else Color.WHITE
    g.font = AwtFont("Microsoft YaHei", AwtFont.BOLD, 62)
    val text = label.take(1)
    val metrics = g.fontMetrics
    g.drawString(text, (size - metrics.stringWidth(text)) / 2, (size - metrics.height) / 2 + metrics.ascent)
    g.dispose()
    return image.toComposeImageBitmap()
}

private fun font(path: String) = FontFamily(
    listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(File(path), it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

fun main(args: Array<String>) {
    val (fontPath, out) = args
    // 截图默认是中文，不跟这台电脑的系统语言走。设环境变量 PREVIEW_LANG=en 就渲染英文界面，用来看英文排版。
    Lang.pinned = System.getenv("PREVIEW_LANG") == "en"
    val only = args.drop(2)
    // 加上 -Dphone=<输出目录> 就改用手机上拉下来的数据，图里有隐私，只在本机看。
    val phone = System.getProperty("phone")?.let { PhoneData(File(it)) }
    val output = Sample.output()
    val report = phone?.report ?: Parser(output) { Sample.labels[it] ?: it }.parse()
    val timeline = if (phone != null) phone.timeline else parseTimeline(output.getValue(Query.History))
    val processLog = phone?.processLog ?: parseProcesses(report, output.getValue(Query.ProcessLog), output.getValue(Query.Memory))
    // 示例里的实时读数，和示例历史的末尾对得上。
    val battery = if (phone != null) phone.battery else timeline?.temps?.lastOrNull()?.points?.lastOrNull()?.let { Battery(it.second, 3.81f, 2112.0, 386, 128, "discharging") }
    fun icons(pack: Boolean) = report.apps.filter { !it.unattributed && it.uid >= 1000 }.withIndex().associate { (i, app) -> app.key to icon(app.label, i, pack) }
    val icons = icons(pack = false)
    val family = font(fontPath)
    val busiest = report.apps.filter { !it.unattributed && it.thirdParty }.maxBy { it.totalMah }
    fun app(pkg: String) = Page.Detail((report.apps.firstOrNull { pkg in it.packages && !it.unattributed } ?: busiest).key)
    val stopped = Problem(tr("Shizuku 未运行", "Shizuku isn't running"), tr("耗电透视通过 Shizuku 读取系统的耗电统计。请先在 Shizuku 中启动服务，再返回重试。", "Battery Lens reads the system's battery stats through Shizuku. Start the service in Shizuku, then come back and try again."), tr("重试", "Retry"), others = listOf(Way.Wireless, Way.Root))
    val lost = Problem(tr("没有找到无线调试", "Wireless debugging not found"), tr("请连上 Wi-Fi，在开发者选项里打开“无线调试”，再回到这里。重启手机或换 Wi-Fi 后，系统可能会关掉它。", "Connect to Wi-Fi, turn on Wireless debugging in Developer options, then come back here. The system may turn it off after a restart or a change of Wi-Fi network."), tr("去打开", "Turn on"), Fix.OpenDebugging, listOf(Way.Shizuku, Way.Root))
    val first = Problem(tr("还差一次授权", "One-time access needed"), tr("普通应用读不到耗电统计。用手机自带的无线调试配对一次就行，不用电脑，也不用装别的应用。", "Ordinary apps can't read battery stats. Pairing once with the phone's built-in wireless debugging is all it takes. No computer or extra app needed."), tr("开始配对", "Start pairing"), Fix.Pair, listOf(Way.Shizuku, Way.Root))
    val wechat = app("com.tencent.mm")
    val night = timeline?.offSpans?.firstOrNull()
    val noon = timeline?.range?.let { it.from + it.ms * 3 / 10 }
    val lateDrop = testChart(18, 5, listOf(0 to 72, 27 to 67, 55 to 66, 115 to 63, 175 to 62, 235 to 56, 295 to 51,
        355 to 46, 415 to 44, 475 to 43, 493 to 41, 510 to 39))
    val high = testChart(0, 0, listOf(0 to 100, 360 to 100, 375 to 91, 390 to 91))
    val charging = testChart(0, 0, listOf(0 to 80, 360 to 80, 375 to 90, 390 to 100))
    // 可选的本地电量点回放，仅渲染到单独的输出目录，默认只使用上面的合成数据。
    val replay = System.getProperty("curveFile")?.let { file ->
        check(File(out).canonicalFile != File("build/shots").canonicalFile)
        requireNotNull(parseTimeline(File(file).readLines().map { it.trimEnd() + " " }))
    } ?: lateDrop
    val shots = listOf(
        Shot("01-概览", 1168, 1712) { UiState() },
        Shot("02-概览-下滑", 1168, 1712, scroll = 5) { UiState() },
        Shot("03-应用", 1168, 1712) { UiState(tab = Tab.Apps) },
        Shot("04-应用-下滑", 1168, 1712, scroll = 4) { UiState(tab = Tab.Apps, sort = Sort.Background) },
        Shot("05-应用-只看移动网络", 1168, 1712) { UiState(tab = Tab.Apps, component = "mobile_radio") },
        Shot("06-筛选", 1168, 1712) { UiState(tab = Tab.Apps, filtering = true, tags = setOf(Tag.DozeUser, Tag.AutoStart)) },
        Shot("07-时间线", 1168, 1712) { UiState(tab = Tab.Timeline) },
        Shot("08-时间线-下滑", 1168, 1712, scroll = 10) { UiState(tab = Tab.Timeline) },
        Shot("09-时间线-只看一段", 1168, 1712) { UiState(tab = Tab.Timeline, range = night) },
        Shot("10-系统", 1168, 1712) { UiState(tab = Tab.System) },
        Shot("11-系统-下滑", 1168, 1712, scroll = 13) { UiState(tab = Tab.System) },
        Shot("12-详情-耗电", 1168, 1712) { UiState(page = wechat) },
        Shot("13-详情-耗电-下滑", 1168, 1712, scroll = 5) { UiState(page = wechat) },
        Shot("14-详情-活动", 1168, 1712, scroll = 8) { UiState(page = wechat, detailTab = 1) },
        Shot("15-详情-限制", 1168, 1712) { UiState(page = app("com.google.android.gms"), detailTab = 2) },
        Shot("16-详情-进程", 1168, 1712, scroll = 6) { UiState(page = wechat, detailTab = 3) },
        Shot("17-说明", 1168, 1712) { UiState(page = Page.Help) },
        Shot("18-Shizuku-未运行", 1168, 1712, problem = stopped) { UiState() },
        Shot("19-概览-深色", 1168, 1712, dark = true) { UiState() },
        Shot("20-时间线-深色", 1168, 1712, dark = true) { UiState(tab = Tab.Timeline) },
        Shot("21-详情-深色", 1168, 1712, dark = true) { UiState(page = app("tv.danmaku.bili")) },
        Shot("22-内屏-概览", 2365, 1672, fold = flat) { UiState() },
        Shot("23-内屏-应用", 2365, 1672, fold = flat) { UiState(tab = Tab.Apps) },
        Shot("24-内屏-时间线", 2365, 1672, fold = flat) { UiState(tab = Tab.Timeline) },
        Shot("25-内屏-系统", 2365, 1672, fold = flat) { UiState(tab = Tab.System) },
        Shot("26-内屏-深色", 2365, 1672, dark = true, fold = flat) { UiState(tab = Tab.Apps, page = app("tv.danmaku.bili")) },
        Shot("27-书本姿态-筛选", 2365, 1672, fold = book) { UiState(tab = Tab.Apps, filtering = true, tags = setOf(Tag.DozeUser)) },
        Shot("28-桌面姿态", 1672, 2365, fold = tabletop) { UiState() },
        Shot("29-内屏-竖持", 1672, 2365) { UiState() },
        Shot("30-换图标包", 2365, 1672, fold = flat, iconPack = true) { UiState() },
        Shot("31-换图标包-列表", 1168, 1712, iconPack = true) { UiState(tab = Tab.Apps) },
        Shot("32-时间线-点一段", 1168, 1712) { UiState(tab = Tab.Timeline, moment = noon) },
        Shot("33-设置", 1168, 1712) { UiState(page = Page.Help, helpTab = 2, accent = Accent.Iris) },
        Shot("34-松石-概览", 1168, 1712) { UiState(accent = Accent.Pine) },
        Shot("35-鸢尾-概览", 1168, 1712) { UiState(accent = Accent.Iris) },
        Shot("36-莓红-概览", 1168, 1712) { UiState(accent = Accent.Berry) },
        Shot("37-石墨-概览", 1168, 1712) { UiState(accent = Accent.Graphite) },
        Shot("38-松石-时间线", 1168, 1712) { UiState(tab = Tab.Timeline, accent = Accent.Pine) },
        Shot("39-鸢尾-应用", 1168, 1712) { UiState(tab = Tab.Apps, accent = Accent.Iris) },
        Shot("40-莓红-系统", 1168, 1712) { UiState(tab = Tab.System, accent = Accent.Berry) },
        Shot("41-石墨-时间线-深色", 1168, 1712, dark = true) { UiState(tab = Tab.Timeline, accent = Accent.Graphite) },
        // 普通直板手机，比折叠屏的外屏窄。
        Shot("42-直板-概览", 1080, 2400) { UiState() },
        Shot("43-直板-应用", 1080, 2400) { UiState(tab = Tab.Apps) },
        Shot("44-直板-时间线", 1080, 2400) { UiState(tab = Tab.Timeline) },
        Shot("45-直板-系统", 990, 2145) { UiState(tab = Tab.System) },
        Shot("46-直板-详情", 990, 2145) { UiState(page = wechat) },
        Shot("47-直板-窄屏概览", 990, 2145) { UiState() },
        Shot("48-直板-窄屏时间线", 990, 2145) { UiState(tab = Tab.Timeline) },
        Shot("49-直板-大字详情", 990, 2145, fontScale = 1.3f) { UiState(page = wechat) },
        Shot("50-直板-大字概览", 990, 2145, fontScale = 1.3f) { UiState() },
        Shot("51-直板-大字点选末段", 990, 2145, fontScale = 1.3f) { UiState(tab = Tab.Timeline, moment = timeline?.range?.to?.minus(1L)) },
        Shot("52-小屏-详情", 880, 1920) { UiState(page = wechat) },
        Shot("53-小屏-概览", 880, 1920) { UiState() },
        Shot("54-小屏-大字时间线", 880, 1920, fontScale = 1.5f) { UiState(tab = Tab.Timeline) },
        Shot("55-直板-末段掉得最快", 810, 1780, chart = lateDrop, density = 1.96875f) { UiState(tab = Tab.Timeline) },
        Shot("56-直板-高电量末段", 990, 2145, chart = high) { UiState(tab = Tab.Timeline) },
        Shot("57-直板-充电回升", 990, 2145, dark = true, chart = charging) { UiState(tab = Tab.Timeline) },
        Shot("58-直板-末段点选", 1080, 2400, chart = lateDrop, density = 2.625f) { UiState(tab = Tab.Timeline, moment = lateDrop.range.to - 1) },
        Shot("59-直板-末段深色", 1080, 2400, dark = true, chart = lateDrop, density = 2.625f) { UiState(tab = Tab.Timeline) },
        Shot("60-直板-411dp时间线", 1440, 3168, chart = replay, density = 3.5f) { UiState(tab = Tab.Timeline) },
        Shot("61-直板-411dp深色", 1440, 3168, dark = true, chart = replay, density = 3.5f) { UiState(tab = Tab.Timeline) },
        Shot("62-直板-411dp详情", 1440, 3168, density = 3.5f) { UiState(page = wechat) },
        Shot("63-直板-411dp概览", 1440, 3168, density = 3.5f) { UiState() },
        Shot("64-直板-411dp滚动", 1440, 3168, density = 3.5f, scroll = 6) { UiState(tab = Tab.Apps) },
        Shot("65-直板-411dp筛选", 1440, 3168, density = 3.5f) { UiState(tab = Tab.Apps, filtering = true, tags = setOf(Tag.DozeUser)) },
        Shot("66-直板-411dp深色详情", 1440, 3168, density = 3.5f, dark = true) { UiState(page = wechat) },
        Shot("67-小屏-大字时间线指标", 880, 2440, fontScale = 1.5f, scroll = 9) { UiState(tab = Tab.Timeline) },
        Shot("68-小屏-大字系统", 880, 2440, fontScale = 1.3f, scroll = 7) { UiState(tab = Tab.System) },
        Shot("69-小屏-最大字系统", 880, 2440, fontScale = 1.5f, scroll = 4) { UiState(tab = Tab.System) },
        Shot("70-标签弹层", 1168, 1712) { UiState(page = wechat, detailTab = 2).apply { openTag = Tag.MiPush } },
        Shot("71-第一次打开", 1080, 2400, problem = first, density = 2.625f) { UiState() },
        Shot("72-配对引导", 1080, 2400, problem = first, density = 2.625f) { UiState(page = Page.Pair) },
        Shot("73-配对引导-填码", 1080, 2400, dark = true, problem = first, density = 2.625f, pairing = PairStep.Ready) { UiState(page = Page.Pair) },
        Shot("74-配对引导-小屏大字", 880, 1920, problem = first, fontScale = 1.5f, pairing = PairStep.Wrong) { UiState(page = Page.Pair) },
        Shot("75-第一次打开-小屏大字", 880, 1920, problem = first, fontScale = 1.5f) { UiState() },
        Shot("76-第一次打开-横屏", 2400, 1080, problem = first, density = 2.625f) { UiState() },
        Shot("77-配对引导-内屏", 2365, 1672, fold = flat, problem = first, pairing = PairStep.Ready) { UiState(page = Page.Pair) },
        Shot("78-配对引导-通知关着", 1080, 2400, problem = first, density = 2.625f, noticeBlocked = true) { UiState(page = Page.Pair) },
        Shot("79-没找到无线调试", 1080, 2400, problem = lost, density = 2.625f) { UiState() },
        Shot("80-系统-深色", 1168, 1712, dark = true) { UiState(tab = Tab.System) },
        Shot("81-小屏-最大字电池", 880, 2440, fontScale = 1.5f) { UiState(tab = Tab.System) },
        Shot("82-小屏-电池过热", 880, 2440, dark = true, fontScale = 1.3f, battery = Battery(46.2f, 4.31f, currentMa = 2860, status = "charging", health = "overheat")) { UiState(tab = Tab.System) },
        Shot("83-小屏-两倍字电池", 990, 2640, fontScale = 2f) { UiState(tab = Tab.System) },
        Shot("84-小屏-充着仍掉电", 880, 2440, battery = Battery(35.4f, 4.02f, 3967.0, 135, 22, "charging", draining = true)) { UiState(tab = Tab.System) },
        Shot("85-小屏-大字无线充着仍掉电", 880, 2440, fontScale = 1.3f, battery = Battery(35.4f, 4.02f, 3967.0, 135, 22, "charging", "wireless", draining = true)) { UiState(tab = Tab.System) },
        Shot("86-没刷新成", 1080, 2400, problem = stopped, old = true, density = 2.625f) { UiState() },
        Shot("87-没刷新成-小屏大字", 880, 1920, problem = lost, old = true, fontScale = 1.5f) { UiState() },
        Shot("88-没刷新成-内屏", 2365, 1672, fold = flat, problem = lost, old = true) { UiState() },
        Shot("89-设置-小屏大字", 880, 2440, problem = lost, old = true, fontScale = 1.5f) { UiState(page = Page.Help, helpTab = 2) },
        Shot("90-内屏-深色概览和说明", 2365, 1672, dark = true, fold = flat) { UiState(page = Page.Help) },
        Shot("91-内屏-深色筛选", 2365, 1672, dark = true, fold = flat) { UiState(tab = Tab.Apps, filtering = true) },
        Shot("92-应用-深色下滑", 1168, 1712, dark = true, scroll = 4) { UiState(tab = Tab.Apps) },
        // 整页长图，只在核对内容时点名渲染。
        Shot("长图-时间线", 1168, 8100) { UiState(tab = Tab.Timeline) },
        Shot("长图-系统", 1168, 12600) { UiState(tab = Tab.System) },
        Shot("长图-耗电", 1168, 3300) { UiState(page = wechat) },
        Shot("长图-活动", 1168, 8100) { UiState(page = wechat, detailTab = 1) },
        Shot("长图-进程", 1168, 5000) { UiState(page = wechat, detailTab = 3) },
        Shot("长图-说明", 1168, 5700) { UiState(page = Page.Help, helpTab = 0) },
        Shot("长图-统计口径", 1168, 2700) { UiState(page = Page.Help, helpTab = 1) },
        Shot("长图-设置", 1168, 3000) { UiState(page = Page.Help, helpTab = 2) },
    )
    File(out).mkdirs()
    for (shot in shots.filter { s -> only.isEmpty() || only.any { s.name.startsWith(it) } }) {
        val ui = shot.ui()
        val header = shot.chart?.let { chart -> Report().apply {
            startedAt = chart.range.from
            startLevel = chart.levels.first().second
        } } ?: report
        val source = SampleSource(if (shot.problem == null || shot.old) header else null, if (shot.iconPack) icons(pack = true) else icons, shot.problem, shot.chart ?: timeline, processLog, shot.pairing, shot.noticeBlocked, shot.battery ?: battery, LocalDate.now().atTime(14, 36).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        render(shot, File(out, "${shot.name}.png"), phone?.timeline) { onStatusBar -> AppTheme(ui.accent, shot.dark, family) { App(source, ui, shot.fold, onStatusBar = onStatusBar) } }
    }
}

private fun render(shot: Shot, file: File, real: Timeline?, content: @Composable ((Boolean) -> Unit) -> Unit) {
    val screen = Screen(shot.width, shot.height, shot.density, shot.fontScale) {
        var lightIcons by remember { mutableStateOf(shot.dark) }
        PhoneFrame(shot.dark, lightIcons, shot.chart ?: real) { content { lightIcons = it } }
    }
    try {
        screen.advance(50)
        if (shot.scroll > 0) {
            screen.scroll(shot.scroll)
            screen.advance(50)
        }
        file.writeBytes(screen.png())
        println(file.name)
    } finally {
        screen.close()
    }
}

/** 用指定的分钟数和电量构造图形回归场景。所有时间、亮屏与唤醒区间均为示例。 */
private fun testChart(hour: Int, minute: Int, values: List<Pair<Int, Int>>): Timeline {
    val start = LocalDateTime.of(2026, 12, 20, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    fun time(m: Int) = start + m * 60_000L
    val last = values.last().first
    val levels = values.map { (m, value) -> time(m) to value }
    val screen = (0 until last step 84).map { Span(time(it), time(minOf(it + 36, last))) }
    val awake = (0 until last step 84).flatMap { m ->
        listOf(Span(time(m), time(minOf(m + 38, last)))) + (m + 42 until last step 6)
            .takeWhile { it < m + 84 }.map { Span(time(it), time(it) + 12_000) }
    }
    val plugged = if (levels.last().second == 100) listOf(Span(time(360), time(last))) else emptyList()
    return Timeline(Span(start, time(last)), levels, levels.map { it.first to it.second * 64.0 }, awake, screen,
        plugged, emptyList(), emptyList(), emptyList(), emptyList())
}

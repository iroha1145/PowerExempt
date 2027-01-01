package local.powerexempt.app

import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.view.children
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.BatteryManager
import android.os.Looper
import android.os.Parcel
import android.view.HapticFeedbackConstants
import android.view.PixelCopy
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import java.io.DataInputStream
import java.io.File
import kotlin.math.abs
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.coroutines.Continuation
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.MainScope
import local.powerexempt.adb.Identity
import local.powerexempt.data.Lang
import local.powerexempt.data.Query
import local.powerexempt.data.mah
import local.powerexempt.data.percent
import local.powerexempt.ui.Accent
import local.powerexempt.ui.Extra
import local.powerexempt.ui.Fix
import local.powerexempt.ui.Page
import local.powerexempt.ui.PairStep
import local.powerexempt.ui.Tab
import local.powerexempt.ui.Way
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IShizukuService
import moe.shizuku.server.IShizukuServiceConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants

/** 密度调低，像素少，画得快；大小和真机一样。 */
private const val OUTER = "w424dp-h622dp-port-notnight-mdpi"
private const val INNER = "w859dp-h608dp-land-notnight-mdpi"
private const val INNER_UPRIGHT = "w608dp-h859dp-port-notnight-mdpi"
private const val SHARP = "hdpi"
private const val QQ = "com.tencent.mobileqq"

/** 在模拟安卓里启动真正的界面。默认使用合成样例，可选本地回放。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {
    private lateinit var controller: ActivityController<MainActivity>
    private val activity get() = controller.get()
    private val session get() = ViewModelProvider(activity)[Session::class.java]
    private val phone = File(System.getProperty("phone")!!)

    private val fake = object : Reader {
        val asked = mutableListOf<Query>()
        val unfinished = mutableSetOf<Query>()
        override suspend fun read(queries: List<Query>): Output {
            asked += queries
            return (queries - unfinished).associateWith { File(phone, "${it.name}.txt").readLines() }
        }
    }

    @Before
    fun prepare() {
        // 这里的断言都对着中文界面写；模拟环境的系统语言是英文，得固定住。
        Lang.pinned = false
        // 模拟环境画一帧要 0.15 秒，按每秒 10 帧走，免得动画把时间耗光。
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(100))
        install(QQ, "QQ", Color.CYAN)
        install("com.tencent.mm", "微信", Color.GREEN)
    }

    private fun install(name: String, label: String, color: Int) {
        val packages = shadowOf(RuntimeEnvironment.getApplication().packageManager)
        packages.installPackage(PackageInfo().apply { packageName = name; applicationInfo = ApplicationInfo().apply { packageName = name; nonLocalizedLabel = label; icon = 1 } })
        packages.addDrawableResolution(name, 1, ColorDrawable(color))
    }

    private fun open(qualifiers: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle()
    }

    private fun settle(ms: Long = 600) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** 后台线程的活要真等，界面的钟要手动拨。 */
    private fun waitFor(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!done()) {
            check(System.nanoTime() < end) { "等不到：$what" }
            Thread.sleep(30)
            settle(100)
        }
        settle()
    }

    /** 绕过 Shizuku，其余都走真正的代码。 */
    private fun feed() {
        val load = Session::class.java.declaredMethods.single { it.name == "load" && it.parameterTypes.contains(Reader::class.java) }.apply { isAccessible = true }
        var result: Result<Any?>? = null
        MainScope().launch {
            result = runCatching {
                kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Any?> { next: Continuation<Any?> ->
                    try { load.invoke(session, fake, next) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
                }
            }
        }
        waitFor("报告") { result != null }
        result!!.exceptionOrNull()?.let { throw it }
    }

    private fun shot(name: String): Bitmap {
        settle()
        val view = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        var result = -1
        PixelCopy.request(activity.window, Rect(0, 0, view.width, view.height), bitmap, { result = it }, android.os.Handler(Looper.getMainLooper()))
        waitFor("截图") { result >= 0 }
        assertEquals(PixelCopy.SUCCESS, result)
        File(System.getProperty("shots")!!, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun colorOf(name: String): Int {
        val key = session.report!!.apps.first { name in it.packages && !it.unattributed }.key
        return session.icons.getValue(key).asAndroidBitmap().run { getPixel(width / 2, height / 2) }
    }

    @Test
    fun startsWithoutShizuku() {
        open(OUTER)
        val jobs = activity.getSystemService(android.app.job.JobScheduler::class.java)
        waitFor("提示") { session.problem != null }
        assertEquals("还差一次授权", session.problem!!.title)
        assertEquals("主推内置的无线调试，另外两条路也给", Fix.Pair to listOf(Way.Shizuku, Way.Root), session.problem!!.run { fix to others })
        assertNull(session.busy)
        shot("第一次打开")
        session.use(Way.Shizuku)
        waitFor("提示") { session.busy == null && session.problem != null }
        assertEquals("没有安装 Shizuku", session.problem!!.title)
        install(ShizukuReader.MANAGER, "Shizuku", Color.BLUE)
        session.refresh()
        assertNotNull("点了重试要马上有反应", session.busy)
        waitFor("提示") { session.problem != null }
        assertEquals("Shizuku 未运行", session.problem!!.title)
        assertEquals(listOf(Way.Wireless, Way.Root), session.problem!!.others)
        session.use(Way.Root)
        waitFor("root 失败的提示") { session.busy == null && session.problem != null }
        leave()
        comeBack()
        assertTrue("没读成过就不在后台读", jobs.allPendingJobs.isEmpty())
        assertEquals("没有取得 root 权限", session.problem!!.title)
    }

    /** 没配对过就先去引导页；有密钥但无线调试没开时，说清楚怎么开。 */
    @Test
    fun wirelessGuidesThroughPairing() {
        open(OUTER)
        waitFor("提示") { session.problem != null }
        session.use(Way.Wireless)
        settle()
        assertEquals(listOf(Page.Pair), session.ui.pages)
        shot("配对引导")
        PairingService.step.value = PairStep.Ready
        waitFor("填码的地方") { session.pairing == PairStep.Ready && nodes().any { it.config.contains(SemanticsActions.SetText) } }
        KeyStore(activity).save(Identity.create())
        PairingService.step.value = PairStep.Done
        waitFor("配对后自动去读") { session.ui.pages.isEmpty() && session.busy == null && session.problem != null }
        assertEquals("没有找到无线调试", session.problem!!.title)
        assertEquals(Fix.OpenDebugging, session.problem!!.fix)
        assertEquals("用过的配对结果不能留给下一个界面", PairStep.Idle, PairingService.step.value)
        leave()
        assertEquals("配对成功不能多算一个界面，不然后台再也不刷新", 0, Session.shown)
    }

    /** 配对服务：通知跟着进度变，填码的入口只在有弹窗时给，超时会停下并说明。 */
    @Test
    fun pairingServiceTellsWhatToDo() {
        PairingService.step.value = PairStep.Idle
        val service = Robolectric.buildService(PairingService::class.java).create().startCommand(0, 1)
        fun posted() = shadowOf(service.get()).lastForegroundNotification ?: error("没有前台通知")
        fun latest() = shadowOf(service.get().getSystemService(NotificationManager::class.java)).allNotifications.last()
        assertEquals(PairStep.Waiting, PairingService.step.value)
        assertEquals("正在等配对码", posted().extras.getString("android.title"))
        val port = PairingService::class.java.getDeclaredMethod("onPort", Integer::class.java).apply { isAccessible = true }
        port.invoke(service.get(), 40000)
        assertEquals(PairStep.Ready, PairingService.step.value)
        assertEquals("填写", latest().actions.single().title)
        assertEquals("只收在通知里填的码，别的应用够不到", service.get().packageName, shadowOf(latest().actions.single().actionIntent).savedIntent.component!!.packageName)
        service.get().onStartCommand(Intent().putExtra("code", "12"), 0, 2)
        assertEquals("位数不对时弹窗还开着，改对就行", PairStep.Ready, PairingService.step.value)
        assertEquals("刚才填的不是 6 位数字", latest().extras.getString("android.title"))
        assertEquals("填写", latest().actions.single().title)
        assertEquals("没配完时点通知不能跳走", null, latest().contentIntent)
        port.invoke(service.get(), null)
        assertEquals(PairStep.Waiting, PairingService.step.value)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(160))
        assertEquals("三分钟内一直等着", PairStep.Waiting, PairingService.step.value)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))
        assertEquals(PairStep.TimedOut, PairingService.step.value)
        assertTrue("超时要停下", shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
        assertEquals("停下的原因要留给界面看", PairStep.TimedOut, PairingService.step.value)
        PairingService.step.value = PairStep.Idle
    }

    /** 不让发通知时不能直接把人送去设置，配对码会没地方填。 */
    @Test
    fun blockedNoticeIsExplainedFirst() {
        PairingService.step.value = PairStep.Idle
        open(OUTER)
        waitFor("提示") { session.problem != null }
        val notices = shadowOf(activity.getSystemService(NotificationManager::class.java))
        notices.setNotificationsEnabled(false)
        session.ui.open(Page.Pair)
        session.beginPairing()
        settle()
        assertTrue(session.noticeBlocked)
        assertEquals("还没开始等", null, shadowOf(activity.application).nextStartedService)
        shot("配对引导-通知关着")
        notices.setNotificationsEnabled(true)
        session.onShow()
        assertTrue("打开通知回来，提示就该收起", !session.noticeBlocked)
        session.beginPairing()
        assertEquals(PairingService::class.java.name, shadowOf(activity.application).nextStartedService.component!!.className)
    }

    /** 等不下去的读取要马上放手，不然后面换了读法还得排在它后面。 */
    @Test
    fun cancelledReadLetsGo() = runBlocking {
        val far = PipedOutputStream()
        val talk = Conversation(PipedInputStream(far), ByteArrayOutputStream()) { far.close() }
        val job = launch(Dispatchers.Default) { runCatching { talk.ask(listOf(Query.Usage)) } }
        delay(300)
        assertTrue("一直在等", job.isActive)
        job.cancel()
        withTimeout(5_000) { job.join() }
    }

    @Test
    fun bottomBarVibratesOnlyWhenSwitching() {
        open(OUTER)
        feed()
        settle()
        val root = activity.window.decorView.composeRoot()!!
        fun tap(tab: Tab) {
            val button = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).first {
                SemanticsActions.OnClick in it.config && (it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == tab.label } == true ||
                    it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(tab.label) == true)
            }
            button.config[SemanticsActions.OnClick].action!!()
            settle()
        }
        val shadow = shadowOf(root as View)
        val before = shadow.lastHapticFeedbackPerformed()
        tap(Tab.Overview)
        assertEquals("点当前页签不震", before, shadow.lastHapticFeedbackPerformed())
        tap(Tab.Apps)
        assertEquals(Tab.Apps, session.ui.tab)
        assertEquals("换页签时震一下", HapticFeedbackConstants.CONTEXT_CLICK, shadow.lastHapticFeedbackPerformed())
    }

    @Test
    fun showsReportWithSystemIconsAndLabels() {
        open(OUTER.replace("mdpi", SHARP))
        feed()
        assertFalse("首次读取不跑慢的几条", fake.asked.any { it.onDemand })
        assertEquals("QQ", session.report!!.apps.first { QQ in it.packages && !it.unattributed }.label)
        assertEquals(Color.CYAN, colorOf(QQ))
        shot("外屏-概览")
        session.ui.tab = Tab.Apps
        shot("外屏-应用")
        // 换了主题图标再回到应用，排在后面的应用也要换
        install("com.tencent.mm", "微信", Color.MAGENTA)
        controller.pause().stop().start().resume()
        waitFor("换图标") { colorOf("com.tencent.mm") == Color.MAGENTA }
        assertEquals(Color.CYAN, colorOf(QQ))
        shot("外屏-应用-换主题图标")
    }

    @Test
    fun searchResultsStartBelowTheBar() {
        open(OUTER)
        feed()
        session.ui.searching = true
        settle()
        val root = controller.get().window.decorView.composeRoot()!!
        fun nodes() = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
        val field = nodes().last { SemanticsActions.SetText in it.config }
        assertTrue(field.config[SemanticsActions.SetText].action!!(AnnotatedString("tencent")))
        settle()
        val first = nodes().last { node -> node.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text == "QQ" }
        assertTrue("${field.boundsInRoot} ${first.boundsInRoot}", first.boundsInRoot.top >= field.boundsInRoot.bottom)
        shot("搜索结果")
    }

    private fun View.composeRoot(): RootForTest? = this as? RootForTest ?: (this as? ViewGroup)?.children?.firstNotNullOfOrNull { it.composeRoot() }

    private fun nodes() = activity.window.decorView.composeRoot()!!.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)

    /** 检查实际排版结果，文字存在于无障碍树中不代表最后一个字画了出来。 */
    private fun completeText(text: String, margin: Int = 12): androidx.compose.ui.geometry.Rect {
        val nodes = nodes().filter { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }
        assertTrue("未找到文字 $text", nodes.isNotEmpty())
        val node = nodes.first()
        val result = mutableListOf<TextLayoutResult>()
        assertTrue("取不到 $text 的排版", node.config[SemanticsActions.GetTextLayoutResult].action!!(result))
        val layout = result.single()
        val bounds = node.boundsInRoot
        // 简单文本的语义接口按父约束重建段落，段落宽可大于文字自身。逐字核对实际边界和可见末尾。
        val details = "$text 文字区域 $bounds，尺寸 ${layout.size}，行数 ${layout.lineCount}，末字 ${layout.getBoundingBox(text.lastIndex)}"
        assertEquals(details, 1, layout.lineCount)
        assertFalse(details, layout.isLineEllipsized(0) || layout.didOverflowHeight)
        assertEquals(details, text.length, layout.getLineEnd(0, visibleEnd = true))
        assertTrue(details, text.indices.all { i ->
            val box = layout.getBoundingBox(i)
            box.width > 0 && box.left >= 0 && box.right <= layout.size.width && box.top >= 0 && box.bottom <= layout.size.height
        })
        assertTrue("$text 被上层裁切 $bounds", bounds.width >= layout.size.width - 1 && bounds.height >= layout.size.height - 1)
        assertTrue("$text 超出页面边距 $bounds", bounds.left >= margin && bounds.right <= activity.window.decorView.width - margin)
        return bounds
    }

    @Test
    fun narrowSharesStayComplete() {
        open("w360dp-h780dp-port-notnight-mdpi")
        feed()
        val app = session.report!!.apps.first { "com.tencent.mm" in it.packages && !it.unattributed }
        session.ui.show(Page.Detail(app.key))
        settle()
        fun checkLegend() {
            val boxes = listOf(app.foregroundMah, app.otherMah, app.backgroundMah).flatMap {
                listOf(completeText(mah(it)), completeText(percent(it, app.totalMah)))
            }
            assertTrue("图例的数字相互重叠", boxes.indices.all { i -> boxes.take(i).none { it.overlaps(boxes[i]) } })
        }
        shot("直板-360dp详情")
        checkLegend()
        RuntimeEnvironment.setFontScale(1.3f)
        fold("w320dp-h740dp-port-notnight-mdpi")
        assertEquals(1.3f, activity.resources.configuration.fontScale, 0.01f)
        shot("直板-320dp大字详情")
        checkLegend()
    }

    @Test
    fun narrowVoiceprintKeepsMargin() {
        open("w360dp-h780dp-port-notnight-mdpi")
        feed()
        fun checkSum() {
            val description = nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }.first { it.startsWith("其余 ") }
            val total = description.substringAfter("合计 ").substringBefore(" 毫安时")
            val amount = completeText(total, 17)
            val unit = completeText("mAh", 17)
            assertTrue("声纹图合计和单位应分行居中", amount.bottom <= unit.top + 1 && abs(amount.center.x - unit.center.x) <= 1)
            completeText("微信")
        }
        shot("直板-360dp概览")
        checkSum()
        fold("w320dp-h740dp-port-notnight-mdpi")
        shot("直板-320dp概览")
        checkSum()
    }

    @Test
    fun phoneTimelineEndTapTogglesDetails() {
        open("w411dp-h905dp-port-notnight-mdpi")
        feed()
        session.ui.select(Tab.Timeline)
        waitFor("时间线") { session.timeline != null }
        val chart = nodes().first { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("电量图。") } == true
        }.boundsInRoot
        fun tapEnd() {
            val now = android.os.SystemClock.uptimeMillis()
            for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val event = android.view.MotionEvent.obtain(now, now + action * 50, action, chart.right - 1, chart.center.y, 0)
                activity.dispatchTouchEvent(event)
                event.recycle()
                settle(60)
            }
            settle(200)
        }
        assertNull(session.ui.moment)
        tapEnd()
        val range = session.timeline!!.range
        assertTrue("末格应选中时间线后半段", session.ui.moment?.let { it in range && it > range.from + range.ms / 2 } == true)
        shot("直板-411dp点按末格")
        tapEnd()
        assertNull("再点同一格应关闭详情", session.ui.moment)
        assertEquals("历史按需读取一次", 1, fake.asked.count { it == Query.History })
        session.ui.select(Tab.Overview)
        settle()
        feed()
        assertNull("刷新后不显示旧报告的曲线", session.timeline)
        session.ui.select(Tab.Timeline)
        waitFor("新报告的时间线") { session.timeline != null }
        assertEquals("新报告重新查询历史", 2, fake.asked.count { it == Query.History })
    }

    @Test
    fun largeFontKeepsDrainUnit() {
        RuntimeEnvironment.setFontScale(1.5f)
        open("w320dp-h1000dp-port-notnight-mdpi")
        feed()
        session.ui.select(Tab.Timeline)
        waitFor("大字时间线") { session.timeline != null }
        assertEquals(1.5f, activity.resources.configuration.fontScale, 0.01f)
        val chart = session.timeline!!
        val drained = requireNotNull(chart.discharge(chart.range))
        val value = completeText(mah(drained))
        val unit = completeText("mAh")
        assertTrue("放电单位应和数值同排且不重叠", value.right <= unit.left && value.top < unit.bottom && unit.top < value.bottom)
        completeText("熄屏时醒着")
        shot("直板-320dp大字指标")
    }

    @Test
    fun largeFontOverviewSystemSwitchAndProcessRowsStayComplete() {
        RuntimeEnvironment.setFontScale(1.3f)
        open("w360dp-h900dp-port-notnight-mdpi")
        feed()
        val report = session.report!!
        val lines = local.powerexempt.ui.conclusion(report, "\n").lines()
        assertEquals("概览结论应包含后台总计与最多应用两段", 2, lines.size)
        for (line in lines) {
            val node = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == line } == true }
            assertNotNull("概览大字号下丢失结论行：$line", node)
            val result = mutableListOf<TextLayoutResult>()
            assertTrue(node!!.config[SemanticsActions.GetTextLayoutResult].action!!(result))
            val layout = result.single()
            assertFalse("结论行被截断：$line", layout.didOverflowHeight || layout.isLineEllipsized(layout.lineCount - 1))
            assertEquals("结论行末尾未完整画出：$line", line.length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
        }
        shot("直板-360dp大字概览结论")

        // 系统页“后台持锁与网络唤醒”页内切换按钮语义点击校验
        session.ui.select(Tab.System)
        settle()
        val systemList = session.ui.scroll("system-All/0").list
        val composeRoot = activity.window.decorView.composeRoot()!!
        for (step in 0 until systemList.layoutInfo.totalItemsCount) {
            val switchTab = composeRoot.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull {
                it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == "网络唤醒" } == true &&
                    SemanticsActions.OnClick in it.config
            }
            if (switchTab != null) {
                assertEquals(0, session.ui.systemRank)
                assertTrue(switchTab.config[SemanticsActions.OnClick].action!!())
                settle()
                assertEquals(1, session.ui.systemRank)
                break
            }
            systemList.requestScrollToItem(step + 1)
            settle(150)
        }
        assertEquals("应找到并点击系统页“网络唤醒”切换项", 1, session.ui.systemRank)

        // 320dp + 1.5x 极端字号下详情页运行状态与当前进程不挤压、不重叠
        RuntimeEnvironment.setFontScale(1.5f)
        fold("w320dp-h1100dp-port-notnight-mdpi")
        val wechat = report.apps.first { "com.tencent.mm" in it.packages && !it.unattributed }
        session.ui.show(Page.Detail(wechat.key))
        settle()
        val detailList = session.ui.scroll("${Page.Detail(wechat.key)}/0").list
        detailList.requestScrollToItem(detailList.layoutInfo.totalItemsCount - 1)
        settle()
        val fgsLabel = completeText("前台服务")
        val fgsText = mah(wechat.state("fgs"))
        val fgsNode = nodes().first { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == fgsText } == true }
        val fgsLayout = mutableListOf<TextLayoutResult>().also { assertTrue(fgsNode.config[SemanticsActions.GetTextLayoutResult].action!!(it)) }.single()
        assertEquals(1, fgsLayout.lineCount)
        assertEquals(fgsText.length, fgsLayout.getLineEnd(0, visibleEnd = true))
        assertFalse("运行状态标签与数值重叠", fgsLabel.overlaps(fgsNode.boundsInRoot))

        session.ui.detailTab = 3
        waitFor("进程日志") { session.processLog != null }
        val procNode = nodes().first { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == "com.tencent.mm" } == true }
        assertTrue("320dp 1.5x 下进程名宽度被挤压：${procNode.boundsInRoot}", procNode.boundsInRoot.width >= 90)
        completeText("内存合计")
        shot("直板-320dp最大字进程")
    }

    @Test
    fun processLogRefreshesWithTheReport() {
        open(INNER)
        feed()
        fun detail() = Page.Detail(session.report!!.apps.first { "com.tencent.mm" in it.packages && !it.unattributed }.key)
        session.ui.select(Tab.Apps)
        session.ui.show(detail())
        session.ui.detailTab = 3
        waitFor("进程页") { session.processLog != null }
        val old = session.processLog
        val list = session.ui.scroll("${detail()}/3").list
        list.requestScrollToItem(list.layoutInfo.totalItemsCount - 1)
        settle()
        feed()
        waitFor("刷新后的进程日志") { session.processLog != null && session.processLog !== old }
        for (query in listOf(Query.ProcessLog, Query.Memory)) assertEquals("每份报告只取一次 $query", 2, fake.asked.count { it == query })
    }

    @Test
    fun unfinishedCommandsAreNotShownAsZero() {
        open(OUTER)
        fake.unfinished += Query.Checkin
        val failure = runCatching { feed() }.exceptionOrNull()
        assertEquals("没有读完整", (failure as ReadFailure).message)
        assertNull(session.report)
        fake.unfinished.clear()
        fake.unfinished += Query.Greezer
        feed()
        assertTrue("${session.report!!.warnings}", session.report!!.warnings.single { "没有跑完" in it }.endsWith("dumpsys -t 30 greezer"))
        // 没跑完的命令，管道里没有结尾标记
        assertNull("abc\n".byteInputStream().readOutput())
        assertEquals(listOf("abc", ""), "abc\n\n\u0004DONE".byteInputStream().readOutput())
    }

    private fun reportBattery(tenths: Int, status: Int, microAmps: Int, plugged: Int = 0) {
        val app = RuntimeEnvironment.getApplication()
        val manager = shadowOf(app.getSystemService(BatteryManager::class.java))
        manager.setIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, microAmps)
        manager.setIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER, 2_632_000)
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_TEMPERATURE, tenths).putExtra(BatteryManager.EXTRA_VOLTAGE, 3735).putExtra(BatteryManager.EXTRA_PLUGGED, plugged)
                .putExtra(BatteryManager.EXTRA_STATUS, status).putExtra(BatteryManager.EXTRA_CYCLE_COUNT, 128).putExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_GOOD),
        )
    }

    private fun shows(text: String) = nodes().any { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }
    private fun speaks(text: String) = nodes().any { node -> node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { text in it } == true }

    /** 界面协程里的 3 秒间隔走真实时钟，拨不快，只能真等到下一次读取。 */
    private fun letBatteryRead() = repeat(12) {
        Thread.sleep(300)
        settle(100)
    }

    /** 从通知或安装器打开过以后，再点图标时系统认不出是同一个入口，不这样写就会再开一个窗口，像被重置了一样。 */
    @Test
    fun iconReturnsToTheOpenWindow() {
        val app = RuntimeEnvironment.getApplication()
        val info = app.packageManager.getActivityInfo(android.content.ComponentName(app, MainActivity::class.java), 0)
        assertEquals(android.content.pm.ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
    }

    @Test
    fun batteryCardFollowsThePhone() {
        reportBattery(336, BatteryManager.BATTERY_STATUS_DISCHARGING, -386_400)
        open(OUTER)
        feed()
        session.ui.select(Tab.System)
        waitFor("温度走势") { session.timeline != null && speaks("电池温度走势") }
        assertTrue("温度和状态一起读", speaks("当前电池温度 33.6 摄氏度，放电中"))
        for (text in listOf("电池温度", "386", "128", "2,632")) assertTrue("应显示 $text", shows(text))
        shot("电池温度")
        reportBattery(412, BatteryManager.BATTERY_STATUS_CHARGING, 2_860_000, plugged = BatteryManager.BATTERY_PLUGGED_AC)
        letBatteryRead()
        assertTrue("应跟着变", speaks("当前电池温度 41.2 摄氏度，充电中") && shows("2,860"))
        assertTrue("比走势里的都热时要说明", nodes().any { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("走势截至") } == true })
        session.ui.select(Tab.Timeline)
        settle()
        session.ui.select(Tab.System)
        letBatteryRead()
        assertEquals("时间线和系统页共用一次历史", 1, fake.asked.count { it == Query.History })
    }

    @Test
    fun batterySaysWhenTheChargerIsNotEnough() {
        reportBattery(350, BatteryManager.BATTERY_STATUS_DISCHARGING, 400_000)
        open(OUTER)
        feed()
        session.ui.select(Tab.System)
        val settings = RuntimeEnvironment.getApplication().getSharedPreferences(SETTINGS, android.content.Context.MODE_PRIVATE)
        repeat(3) { letBatteryRead() }
        assertEquals("记住放电时的正负号", 1, settings.getInt("currentOutflow", 0))
        reportBattery(354, BatteryManager.BATTERY_STATUS_CHARGING, 135_000, plugged = BatteryManager.BATTERY_PLUGGED_USB)
        repeat(3) { letBatteryRead() }
        assertTrue("接着电源仍在掉电", speaks("当前电池温度 35.4 摄氏度，充电中，仍在掉电") && shows("135"))
        shot("电池温度-仍在掉电")
        reportBattery(354, BatteryManager.BATTERY_STATUS_CHARGING, -302_000, plugged = BatteryManager.BATTERY_PLUGGED_USB)
        repeat(2) { letBatteryRead() }
        assertTrue("充得进去就只写充电中", speaks("摄氏度，充电中") && !speaks("仍在掉电"))
        reportBattery(354, BatteryManager.BATTERY_STATUS_CHARGING, 135_000, plugged = BatteryManager.BATTERY_PLUGGED_USB)
        val reopened = BatteryReader(RuntimeEnvironment.getApplication())
        assertEquals("重开应用还认得方向", listOf(false, true), List(2) { reopened.read()!!.draining })
    }

    @Test
    fun batteryRestsWhenItsCardIsOutOfSight() {
        reportBattery(300, BatteryManager.BATTERY_STATUS_DISCHARGING, -300_000)
        open(OUTER)
        feed()
        fun unread(what: String, tenths: Int, hide: () -> Unit, back: () -> Unit) {
            session.ui.select(Tab.System)
            letBatteryRead()
            val before = session.battery!!.celsius
            hide()
            letBatteryRead()
            reportBattery(tenths, BatteryManager.BATTERY_STATUS_FULL, 0)
            letBatteryRead()
            assertEquals("$what 时不读", before, session.battery!!.celsius)
            back()
            letBatteryRead()
            assertEquals("$what 回来就读", tenths / 10f, session.battery!!.celsius)
        }
        unread("切到别的页", 310, { session.ui.select(Tab.Overview) }, { session.ui.select(Tab.System) })
        assertTrue("没在充放时不显示电流", shows("电压") && !shows("电流"))
        unread("单栏打开说明", 320, { session.ui.open(Page.Help) }, { session.ui.pages = emptyList() })
        unread("退到后台", 330, { controller.pause().stop() }, { controller.start().resume() })
    }

    @Test
    fun batteryKeepsUpBesideAnOpenPage() {
        reportBattery(300, BatteryManager.BATTERY_STATUS_DISCHARGING, -300_000)
        open(INNER)
        feed()
        session.ui.select(Tab.System)
        letBatteryRead()
        session.ui.open(Page.Help)
        letBatteryRead()
        reportBattery(455, BatteryManager.BATTERY_STATUS_CHARGING, 900_000, plugged = BatteryManager.BATTERY_PLUGGED_USB)
        letBatteryRead()
        assertTrue("双栏打开说明时，旁边的温度照样更新", speaks("当前电池温度 45.5 摄氏度，充电中"))
        shot("电池温度-双栏")
    }

    @Test
    fun themesAndNight() {
        open(OUTER.replace("notnight", "night"))
        feed()
        shot("深色-概览")
        session.ui.accent = Accent.Iris
        settle()
        assertEquals("Iris", activity.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("accent", null))
        shot("深色-鸢尾")
        controller.pause().stop().destroy()
        open(OUTER)
        assertEquals("重新打开还是上次选的颜色", Accent.Iris, session.ui.accent)
    }

    @Test
    fun foldingKeepsPageAndBackWorks() = foldRounds(1..4)

    @Test
    fun foldingStaysStable() = foldRounds(5..8)

    @Test
    fun overviewAndAppsLookFreshAfterFoldingAndRotation() = looksFresh(Tab.Overview, Tab.Apps)

    @Test
    fun timelineAndSystemLookFreshAfterFoldingAndRotation() = looksFresh(Tab.Timeline, Tab.System)

    /** 展开、旋转、折回以后，画面要和重新打开这一页时一样，不能有没画出来的部分。 */
    private fun looksFresh(vararg tabs: Tab) {
        open(OUTER)
        feed()
        val app = Page.Detail(session.report!!.apps.first { "com.tencent.mm" in it.packages && !it.unattributed }.key)
        fun show(tab: Tab) {
            session.ui.select(tab)
            if (tab == Tab.Apps) session.ui.show(app)
        }
        for (tab in tabs) {
            show(tab)
            settle()
            for ((name, size) in listOf("展开" to INNER, "竖过来" to INNER_UPRIGHT, "横回去" to INNER, "折回" to OUTER)) {
                fold(size)
                val after = shot("$tab-$name")
                show(if (tab == Tab.Overview) Tab.System else Tab.Overview)
                settle()
                show(tab)
                val fresh = shot("$tab-$name-重开")
                val changed = (0 until after.height).sumOf { y -> (0 until after.width).count { x -> differs(after.getPixel(x, y), fresh.getPixel(x, y)) } }
                assertTrue("$tab $name：有 $changed 个像素和重新打开时不一样", changed < 400)
            }
        }
    }

    private fun differs(a: Int, b: Int) = listOf(0, 8, 16).any { abs((a shr it and 255) - (b shr it and 255)) > 24 }

    private fun foldRounds(rounds: IntRange) {
        open(OUTER)
        feed()
        val before = session
        session.ui.tab = Tab.Apps
        settle()
        for (round in rounds) {
            session.ui.show(Page.Detail(session.report!!.apps.first { "com.tencent.mm" in it.packages && !it.unattributed }.key))
            settle(100)
            fold(INNER)
            assertTrue(before === session)
            assertNotNull("展开后还在看同一个应用", session.ui.pages.lastOrNull())
            if (round == 1) shot("内屏-应用和详情")
            if (round % 2 == 0) fold(OUTER)
            if (round == 2) { shot("外屏-详情"); assertFalse(WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars) }
            activity.onBackPressedDispatcher.onBackPressed()
            settle(150)
            fold(OUTER)
            assertFalse("返回不该退出应用", activity.isFinishing)
        }
    }

    private fun fold(qualifiers: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        controller.configurationChange()
        settle(300)
    }

    @Test
    fun packageAsksOnlyForWhatItNeeds() {
        open(OUTER)
        val info = activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS)
        assertEquals(
            listOf("FOREGROUND_SERVICE", "INTERNET", "POST_NOTIFICATIONS", "QUERY_ALL_PACKAGES").map { "android.permission.$it" } + "moe.shizuku.manager.permission.API_V23",
            info.requestedPermissions!!.sorted(),
        )
        assertEquals("android.permission.INTERACT_ACROSS_USERS_FULL", info.providers!!.single().readPermission)
    }

    /** 模拟环境里的管道是假的，收发用独立进程测。电脑上的 am 也是假的，只把收到的参数印出来；没有 app_process，后台服务拉不起来时要回答空的，不能让界面干等。 */
    @Test
    fun rootProcessAnswersByName() {
        val java = ProcessHandle.current().info().command().get()
        val process = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), CommandProcess::class.java.name).start()
        process.outputStream.write("Buckets\npm uninstall x\nBuckets\nstart\n".toByteArray())
        process.outputStream.flush()
        val results = DataInputStream(process.inputStream)
        val answers = List(4) { results.readUTF() to String(ByteArray(results.readInt()).also(results::readFully)) }
        val done = "am get-standby-bucket\n\n\u0004DONE"
        assertEquals(listOf("Buckets" to done, "Buckets" to done, "pm uninstall x" to "", "start" to ""), answers.sortedBy { it.first })
        process.outputStream.close()
        assertTrue("界面退出后它也要退出", process.waitFor(10, TimeUnit.SECONDS))
    }

    /** 在独立进程里起一个后台服务，[code] 当作它的安装包。返回进程和它报出的端口、密钥。 */
    private fun startResident(code: File): Pair<Process, String> {
        val java = ProcessHandle.current().info().command().get()
        val process = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), Resident::class.java.name).apply { environment()["CLASSPATH"] = code.path }.start()
        return process to process.inputStream.bufferedReader().readLine()
    }

    @Test
    fun residentServesOnlyThisApp() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        for (bad in listOf("", "1 00", "0 ${"00".repeat(32)}", "70000 ${"00".repeat(32)}")) assertTrue("看不懂的不存：$bad", !ResidentContact(app).save(bad))
        val (process, line) = startResident(File.createTempFile("base", ".apk"))
        try {
            assertTrue(ResidentContact(app).save(line))
            val answer = listOf("am get-standby-bucket", "")
            val reader = WirelessReader(app, Identity.create())
            assertEquals("没有无线调试也读得到", answer, reader.read(listOf(Query.Buckets))[Query.Buckets])
            assertTrue(reader.resident)
            reader.close()
            assertEquals("断开后再读，直接接上", answer, reader.read(listOf(Query.Buckets))[Query.Buckets])
            assertEquals("重开应用也找得到", answer, WirelessReader(app, Identity.create()).read(listOf(Query.Buckets))[Query.Buckets])
            val port = line.substringBefore(' ').toInt()
            java.net.Socket("127.0.0.1", port).use { stranger ->
                stranger.getOutputStream().write("Buckets\n".repeat(20).toByteArray())
                stranger.soTimeout = 10_000
                val from = stranger.getInputStream()
                assertEquals("不认识的只拿得到一个随机数", 32, from.readNBytes(32).size)
                val after = runCatching { from.read() }
                assertTrue("然后就被断开，不是干等到超时：$after", after.getOrNull() == -1 || after.exceptionOrNull() is java.net.SocketException)
            }
            // 电脑上改名不能盖掉已有的文件，换地址前要先删。
            val file = PrivateFile(app, "reader")
            file.delete()
            val other = ResidentContact(app).apply { save("$port ${"00".repeat(32)}") }
            assertNull("密钥不对连不上", other.dial())
            file.delete()
            ResidentContact(app).save(line)
            val last = WirelessReader(app, Identity.create())
            last.read(listOf(Query.Buckets))
            assertTrue("确认停了才算", last.stop())
            assertTrue("叫停就退出", process.waitFor(10, TimeUnit.SECONDS))
            assertTrue(!last.resident)
            val refused = runCatching { last.read(listOf(Query.Buckets)) }.exceptionOrNull()
            assertEquals("停了以后翻页不能又去连", "后台服务已经停了", refused?.message)
            assertNull("停了以后不再去找", ResidentContact(app).dial())
        } finally {
            process.destroyForcibly()
        }
        Unit
    }

    /** 占着端口却不回话的，不能说成已经停了；对方给的长度不对，也只能算读取失败，不能崩。 */
    @Test
    fun residentStopIsConfirmedAndSizesAreChecked() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val contact = ResidentContact(app)
        java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress()).use { silent ->
            assertTrue(contact.save("${silent.localPort} ${"00".repeat(32)}"))
            assertTrue("没有回应时说没停下来", !contact.stop())
        }
        assertTrue("端口关了就是不在了", contact.stop())
        assertTrue("没有地址也算停了", contact.stop())
        for (size in listOf(-1, Int.MAX_VALUE)) {
            val reply = java.io.ByteArrayOutputStream().also { java.io.DataOutputStream(it).run { writeUTF("Buckets"); writeInt(size) } }.toByteArray()
            val failure = runCatching { Conversation(reply.inputStream(), java.io.ByteArrayOutputStream()) {}.ask(listOf(Query.Buckets)) }.exceptionOrNull()
            assertTrue("$size：$failure", failure is java.io.IOException)
        }
    }

    /** 冒充后台服务，用样例回答，记下每次问了什么。应用这边走的全是真的代码。 */
    private inner class FakeResident : AutoCloseable {
        private val socket = java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress())
        private val key = "11".repeat(32)
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        val reads get() = asked.count { it == Query.Usage.name }

        /** 问到这一条时先不回话。 */
        @Volatile var hold: Query? = null

        /** 像刚清零时那样，没有耗电记录。 */
        @Volatile var blank = false

        init {
            val app = RuntimeEnvironment.getApplication()
            KeyStore(app).save(Identity.create())
            assertTrue(ResidentContact(app).save("${socket.localPort} $key"))
            app.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putString(WAY, Way.Wireless.name).commit()
            kotlin.concurrent.thread(isDaemon = true) { runCatching { while (true) socket.accept().let { kotlin.concurrent.thread(isDaemon = true) { runCatching { it.use(::talk) } } } } }
        }

        private fun talk(guest: java.net.Socket) {
            if (!local.powerexempt.adb.greet(guest.getInputStream(), guest.getOutputStream(), key.hexToByteArray(), client = false)) return
            val out = java.io.DataOutputStream(guest.getOutputStream().buffered())
            guest.getInputStream().bufferedReader().forEachLine { name ->
                asked += name
                while (hold?.name == name) Thread.sleep(50)
                val text = if (blank && name == Query.Usage.name) "nothing" else File(phone, "$name.txt").readText().trimEnd('\n')
                val bytes = "$text\n\u0004DONE".toByteArray()
                out.writeUTF(name)
                out.writeInt(bytes.size)
                out.write(bytes)
                out.flush()
            }
        }

        override fun close() = socket.close()
    }

    /** 假装这份数据是 [ms] 之前读的。 */
    private fun age(ms: Long) = Session::class.java.getDeclaredMethod("setReadAt", java.lang.Long::class.java).apply { isAccessible = true }.invoke(session, session.readAt!! - ms)

    private fun leave() {
        controller.pause().stop()
        settle()
    }

    private fun comeBack() {
        controller.restart().resume()
        settle(100)
    }

    /** 每次打开都刷新，刚读过的除外；换上新数据时，正看着的那一页不能闪成空的。 */
    @Test
    fun refreshesWheneverItIsOpened() = FakeResident().use { service ->
        open(OUTER)
        waitFor("第一次读完") { session.report != null && session.busy == null }
        assertEquals(1, service.reads)
        assertFalse("在概览时不读慢的几条", service.asked.contains(Query.History.name))
        session.ui.select(Tab.Timeline)
        waitFor("时间线") { session.timeline != null }
        leave()
        comeBack()
        assertEquals("刚读过，不用再读", 1, service.reads)
        leave()
        age(60_000)
        val before = session.report
        service.asked.clear()
        comeBack()
        assertNotNull("旧的先留着", session.timeline)
        waitFor("自动刷新") {
            assertNotNull("换数据时时间线不能变空", session.timeline)
            session.report !== before && session.busy == null
        }
        assertEquals(1, service.reads)
        assertEquals("时间线跟着一起读，只读一次", 1, service.asked.count { it == Query.History.name })
        assertTrue(System.currentTimeMillis() - session.readAt!! < 30_000)
        assertNull(session.problem)
        session.ui.open(Page.Help)
        settle()
        age(60_000)
        leave()
        comeBack()
        val covered = session.report
        waitFor("盖着说明页时也刷新") { session.report !== covered && session.busy == null }
        assertNotNull("底下的时间线不能变空，不然滚到哪了就丢了", session.timeline)
    }

    /** 离开时换了系统语言：刚读过也要重读，标签和原因是读的时候按语言定下的。 */
    @Test
    fun rereadsWhenLanguageChanged() = FakeResident().use { service ->
        Lang.pinned = null
        open("zh-rCN-$OUTER")
        waitFor("第一次读完") { session.report != null && session.busy == null }
        assertTrue(shows("已用电量"))
        val before = activity
        // 换语言没有声明由自己处理，系统会重建界面；只换文字不重建的话，没重画的地方会留着旧的。
        fold("en-rUS-$OUTER")
        assertTrue("换语言会重建界面", before !== activity)
        controller.visible() // 模拟环境重建后不会自己把窗口挂上
        waitFor("按英文重读") { service.reads == 2 && session.busy == null }
        settle()
        assertTrue("换成英文界面", shows("Battery used") && shows("Overview"))
        assertFalse("不留中文", shows("已用电量") || shows("概览"))
    }

    /** 英文比中文长：页签、侧栏都要显示完整，页签还得点得动。 */
    @Test
    fun englishTabsAreComplete() {
        Lang.pinned = true
        open("w360dp-h800dp-port-notnight-mdpi")
        feed()
        fun pick(text: String) {
            val root = activity.window.decorView.composeRoot()!!
            val tab = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).single {
                it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == text } == true && it.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Tab
            }
            assertTrue(tab.config[SemanticsActions.OnClick].action!!())
            settle()
        }
        pick("Apps")
        assertEquals(Tab.Apps, session.ui.tab)
        for (text in listOf("Total", "Screen off", "Wakeups", "Background")) {
            completeText(text)
            pick(text)
            completeText(text)
        }
        assertEquals(local.powerexempt.ui.Sort.Background, session.ui.sort)
        shot("英文-360dp应用")
        session.ui.open(Page.Help)
        settle()
        for (text in listOf("Power saving", "About the data", "Settings")) completeText(text)
        pick("Settings")
        assertEquals(2, session.ui.helpTab)
        shot("英文-360dp设置")
        session.ui.back()
        fold(INNER)
        for (text in listOf("Overview", "Timeline", "System")) completeText(text, margin = 9)
        // 左栏窄，四个页签也要全放得下。放不下时会横滑，最右边的字就贴到胶囊边上（胶囊从 88 到 393 dp）。
        val gaps = (completeText("Total").left - 88f) to (392.9f - completeText("Wakeups").right)
        assertTrue("排序条左右两边的空隙应该差不多 $gaps", gaps.second >= 6 && abs(gaps.first - gaps.second) < 5)
        shot("英文-内屏")
    }

    /** 桌面上的名字：界面是中文的系统，繁体也算，名字都用中文，其余用英文。 */
    @Test
    fun namesFollowSystemLanguage() {
        val app = RuntimeEnvironment.getApplication()
        for ((language, name) in listOf("en-rUS" to "Battery Lens", "ja-rJP" to "Battery Lens", "zh-rCN" to "耗电透视", "zh-rTW" to "耗电透视", "zh-rHK" to "耗电透视", "b+zh+Hant+HK" to "耗电透视")) {
            RuntimeEnvironment.setQualifiers(language)
            assertEquals(language, name, app.getString(app.applicationInfo.labelRes))
            Lang.pinned = null
            assertEquals("$language 的界面语言", name == "Battery Lens", Lang.english)
        }
        // 系统按空白切开配对名，只显示第一截。
        for (english in listOf(true, false)) {
            Lang.pinned = english
            assertFalse(PAIR_NAME.any { it.isWhitespace() || it == '\u00A0' })
        }
    }

    /** 后台读到了更新的，还没换上就回到前台，又没刷新成：要用后台那一份，并写明没刷新成。 */
    @Test
    fun backgroundDataIsNotLostWhenRefreshFails() {
        val service = FakeResident()
        open(OUTER)
        waitFor("第一次读完") { session.report != null && session.busy == null }
        session.ui.select(Tab.Timeline)
        waitFor("时间线") { session.timeline != null }
        waitFor("第一次读的存好") { Snapshots.read(activity) != null }
        leave()
        age(3_600_000)
        val old = session.readAt!!
        PrivateFile(activity, "last").delete()
        assertTrue(runJob())
        assertEquals("看着时间线时先不换", old, session.readAt)
        service.close()
        session.ui.select(Tab.Overview)
        comeBack()
        waitFor("没刷新成") { session.problem != null }
        assertEquals("没有找到无线调试", session.problem!!.title)
        assertTrue("换成后台那一份", session.readAt!! > old + 3_000_000)
    }

    /** 应用被系统回收以后再打开，先显示存下的；没刷新成要写明，不弹页面也不清掉数据。 */
    @Test
    fun opensWithTheLastDataAndSaysWhenItIsOld() {
        val app = RuntimeEnvironment.getApplication()
        val output = Basics.associateWith { File(phone, "${it.name}.txt").readLines() }
        app.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putString(WAY, Way.Shizuku.name).commit()
        val at = System.currentTimeMillis() - 3_600_000
        Snapshots.save(app, Snapshot(at, output))
        open(OUTER)
        waitFor("没刷新成") { session.problem != null }
        assertEquals("没有安装 Shizuku", session.problem!!.title)
        assertEquals(at, session.readAt)
        assertEquals("QQ", session.report!!.apps.first { QQ in it.packages && !it.unattributed }.label)
        settle()
        assertTrue(shows("重试"))
        fun top(text: String) = nodes().first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }.boundsInRoot.top
        assertTrue("写在看得见的地方，不能藏在标题栏后面", top("没能刷新，下面还是旧数据") in 50f..top("已用电量"))
        shot("没刷新成")
        session.ui.select(Tab.Timeline)
        settle()
        assertNull("旧数据没有时间线，也不能去读", session.timeline)
        controller.pause().stop().destroy()
        PrivateFile(app, "last").delete()
        Snapshots.save(app, Snapshot(System.currentTimeMillis() - 25 * 3_600_000L, output))
        open(OUTER)
        waitFor("提示") { session.problem != null }
        assertNull("隔了一天的不拿出来", session.report)
    }

    @Test
    fun savedDataComesBackExactly() {
        val app = RuntimeEnvironment.getApplication()
        assertNull("没存过", Snapshots.read(app))
        val output = mapOf(Query.Usage to listOf("a", "", "电池", ""), Query.Lru to emptyList(), Query.RunAny to listOf(""), Query.History to listOf("不存"))
        val at = System.currentTimeMillis() - 60_000
        assertTrue(Snapshots.save(app, Snapshot(at, output)))
        val back = Snapshots.read(app)!!
        assertEquals(at, back.at)
        assertEquals(output - Query.History, back.output)
        assertTrue(Snapshots.save(app, Snapshot(back.at - 1, emptyMap())))
        assertEquals("先开始的后读完，不能盖掉更新的", back.output, Snapshots.read(app)!!.output)
        val good = PrivateFile(app, "last").read()
        fun put(bytes: ByteArray) = PrivateFile(app, "last").run { delete(); write(bytes) }
        val bad = mapOf(
            "少一半" to good.copyOf(good.size / 2), "只有个头" to good.copyOf(5), "末尾的校验和不对" to good.copyOf().also { it[it.size - 6]++ },
            "别的格式" to good.copyOf().also { it[3] = 9 }, "空的" to ByteArray(0),
        )
        for ((what, bytes) in bad) {
            put(bytes)
            assertNull("$what：当没有", Snapshots.read(app))
        }
        put(good)
        assertNotNull(Snapshots.read(app))
    }

    private fun runJob(): Boolean {
        val job = Robolectric.buildService(RefreshJob::class.java).create().get()
        val params = org.robolectric.shadow.api.Shadow.newInstanceOf(android.app.job.JobParameters::class.java)
        val before = RefreshJob.last(job)
        if (!job.onStartJob(params)) return false
        waitFor("后台任务结束") { shadowOf(job).isJobFinished }
        assertTrue("要留下结果", RefreshJob.last(job)!!.at > (before?.at ?: 0))
        return true
    }

    /** 后台任务：看着的时候不读；不在屏幕上时读好就换上；后台服务不在时跳过，绝不去连无线调试。 */
    @Test
    fun backgroundRefreshStaysQuiet() {
        val app = RuntimeEnvironment.getApplication()
        val service = FakeResident()
        service.use {
            open(OUTER)
            waitFor("第一次读完") { session.report != null && session.busy == null }
            assertFalse("正看着，不读", runJob())
            assertEquals(1, service.reads)
            leave()
            age(3_600_000)
            val before = session.report
            waitFor("第一次读的存好") { Snapshots.read(app) != null }
            // 电脑上改名不能盖掉已有的文件。
            PrivateFile(app, "last").delete()
            assertTrue(runJob())
            assertEquals(2, service.reads)
            assertNotNull("存下来，应用被回收了也有", Snapshots.read(app))
            waitFor("没关掉的界面直接换上") { session.report !== before }
            assertTrue(System.currentTimeMillis() - session.readAt!! < 30_000)
            assertNull(RefreshJob.last(app)!!.failure)
            val adopted = session.report
            comeBack()
            session.ui.select(Tab.Timeline)
            waitFor("马上回来也要再读，不然时间线读不出来") { session.timeline != null && session.report !== adopted && session.busy == null }
            assertEquals(3, service.reads)
            session.ui.select(Tab.Overview)
            leave()
            assertEquals(0, Session.shown)
            val saved = Snapshots.read(app)!!.at
            service.blank = true
            assertTrue(runJob())
            assertEquals("还没有耗电数据", RefreshJob.last(app)!!.failure)
            assertEquals("空的不能冲掉还能看的", saved, Snapshots.read(app)!!.at)
        }
        val kept = session.report
        assertTrue(runJob())
        assertEquals("不能说成没找到无线调试，那说明去连了", "后台服务不在", RefreshJob.last(app)!!.failure)
        assertTrue("没读成时什么都不动", session.report === kept && session.problem == null)
        session.refresh()
        waitFor("点了刷新就离开") { session.busy == null }
        assertNull("人走了就不去连，也不弹提示", org.robolectric.shadows.ShadowToast.getLatestToast())
        age(60_000)
        comeBack()
        waitFor("回来再读") { session.problem != null }
        assertEquals("没有找到无线调试", session.problem!!.title)
    }

    /** 系统叫停以后，不能再记结果，也不能再报做完。 */
    @Test
    fun stoppedBackgroundRefreshSaysNothing() {
        val app = RuntimeEnvironment.getApplication()
        val service = FakeResident().apply { hold = Query.Packages }
        val job = Robolectric.buildService(RefreshJob::class.java).create().get()
        val params = org.robolectric.shadow.api.Shadow.newInstanceOf(android.app.job.JobParameters::class.java)
        assertTrue(job.onStartJob(params))
        waitFor("问过去") { service.asked.isNotEmpty() }
        assertFalse("这次不补，等下个周期", job.onStopJob(params))
        service.hold = null
        repeat(20) {
            Thread.sleep(50)
            settle(50)
        }
        assertFalse(shadowOf(job).isJobFinished)
        assertNull(RefreshJob.last(app))
        assertNull(Snapshots.read(app))
        service.close()
    }

    /** 双栏时没点选应用，旁边也开着第一个应用的详情。它的进程页刷新时也不能变空。 */
    @Test
    fun processesBesideTheListRefreshTogether() = FakeResident().use { service ->
        open(INNER)
        waitFor("第一次读完") { session.report != null && session.busy == null }
        session.ui.select(Tab.Apps)
        session.ui.detailTab = 3
        waitFor("进程") { session.processLog != null }
        val before = session.report
        service.asked.clear()
        service.hold = Query.Memory
        age(60_000)
        leave()
        comeBack()
        waitFor("内存也问过去") { service.asked.contains(Query.Memory.name) }
        assertTrue("没到齐就先不换，也不能变空", session.report === before && session.processLog != null)
        service.hold = null
        waitFor("刷新") {
            assertNotNull("换数据时不能变空", session.processLog)
            session.report !== before && session.busy == null
        }
        assertEquals(1, service.asked.count { it == Query.Memory.name })
        assertFalse("没看时间线就不读", service.asked.contains(Query.History.name))
    }

    @Test
    fun backgroundRefreshFollowsTheChoice() = FakeResident().use {
        val jobs = RuntimeEnvironment.getApplication().getSystemService(android.app.job.JobScheduler::class.java)
        open(OUTER)
        waitFor("第一次读完") { session.report != null && session.busy == null }
        fun minutes() = jobs.allPendingJobs.map { it.intervalMillis / 60_000 }
        assertEquals("默认半小时", listOf(30L), minutes())
        assertFalse("不申请开机启动", jobs.allPendingJobs.single().isPersisted)
        session.ui.open(Page.Help)
        session.ui.helpTab = 2
        settle()
        nodes().first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "1 小时" } == true }.config[SemanticsActions.OnClick].action!!()
        settle()
        assertEquals(listOf(60L), minutes())
        shot("设置")
        fun choose(way: Way) {
            activity.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putString(WAY, way.name).commit()
            RefreshJob.schedule(activity)
        }
        choose(Way.Root)
        assertEquals("root 不在后台读", emptyList<Long>(), minutes())
        choose(Way.Wireless)
        assertEquals(listOf(60L), minutes())
        session.refreshEvery(local.powerexempt.ui.Every.Off)
        assertEquals(emptyList<Long>(), minutes())
        session.refresh()
        waitFor("再读一次") { session.busy == null }
        assertEquals("关了以后刷新不会又打开", emptyList<Long>(), minutes())
    }

    /** robo.sh 给名字里带 Root 的测试备了一个假的 su。它每被叫一次就记一行，有 deny 这个文件时拒绝。 */
    private val su = System.getenv("SU_DIR")?.let(::File)
    private val suAsked get() = File(su, "asked").let { if (it.exists()) it.readLines().size else 0 }

    /** root 读成过一次以后，再打开不用点，直接显示上次的并自动去读。 */
    @Test
    fun openingWithRootNeedsNoTap() {
        val app = RuntimeEnvironment.getApplication()
        open(OUTER)
        waitFor("提示") { session.problem != null }
        assertEquals("还差一次授权", session.problem!!.title)
        assertEquals("没点过就不请求 root", 0, suAsked)
        session.use(Way.Root)
        waitFor("用 root 读完") { session.report != null && session.busy == null }
        assertEquals(Way.Root, session.way)
        waitFor("存好") { Snapshots.read(app) != null }
        val saved = session.readAt!!
        assertTrue("root 不在后台读", app.getSystemService(android.app.job.JobScheduler::class.java).allPendingJobs.isEmpty())
        controller.pause().stop().destroy()
        open(OUTER)
        waitFor("再打开，自动读到新的") {
            assertNull("不能再让用户选", session.problem)
            session.report != null && session.busy == null && session.readAt!! > saved
        }
        assertEquals(Way.Root, session.way)
        assertEquals(2, suAsked)
        leave()
        age(60_000)
        val before = session.report
        comeBack()
        waitFor("回到前台也自动读") { session.report !== before && session.busy == null }
        assertEquals("进程还在就不用再请求", 2, suAsked)
    }

    /** 以前放行过、现在被拒绝：打开时试一次，之后要用户点了才再请求，不能每次回来都弹授权。 */
    @Test
    fun refusedRootIsNotAskedAgainUntilTapped() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putString(WAY, Way.Root.name).commit()
        val deny = File(su, "deny").apply { writeText("") }
        open(OUTER)
        waitFor("提示") { session.problem != null }
        assertEquals("没有取得 root 权限", session.problem!!.title)
        assertEquals("还能换别的读法", listOf(Way.Wireless, Way.Shizuku), session.problem!!.others)
        assertEquals(1, suAsked)
        leave()
        Session::class.java.getDeclaredField("triedAt").apply { isAccessible = true }.setLong(session, 0)
        comeBack()
        settle(3_000)
        assertEquals("回来时不自己请求", 1, suAsked)
        assertNotNull(session.problem)
        deny.delete()
        session.refresh()
        waitFor("点了重试，这次放行") { session.report != null && session.busy == null }
        assertEquals(2, suAsked)
    }

    /** Shizuku 来晚了会自动接着读；读到一半离开、没读成的，回来也自动再读。都不用点。 */
    @Test
    fun lateShizukuNeedsNoTap() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putString(WAY, Way.Shizuku.name).commit()
        install(ShizukuReader.MANAGER, "Shizuku", Color.BLUE)
        open(OUTER)
        waitFor("等不到 Shizuku") { session.problem != null }
        assertEquals("Shizuku 未运行", session.problem!!.title)
        val shizuku = FakeShizuku()
        shizuku.connect()
        waitFor("来了就去读") { shizuku.asked == 1 }
        assertNull(session.problem)
        leave()
        settle(16_000)
        assertEquals("Shizuku 没有响应", session.problem!!.title)
        comeBack()
        waitFor("回来再读") { shizuku.asked == 2 }
    }

    @Test
    fun residentLeavesWithItsPackage() {
        val app = RuntimeEnvironment.getApplication()
        val code = File.createTempFile("base", ".apk")
        val (process, line) = startResident(code)
        try {
            val contact = ResidentContact(app).apply { save(line) }
            contact.dial()!!.close()
            assertTrue(process.isAlive)
            code.delete()
            assertNull("应用更新或卸载后，旧的服务不再回应", contact.dial())
            assertTrue("并且退出", process.waitFor(10, TimeUnit.SECONDS))
        } finally {
            process.destroyForcibly()
        }
    }

    @Test
    fun serviceRunsOnlyNamedQueries() {
        val service = QueryService()
        fun ask(token: String, text: String) = runCatching {
            val data = Parcel.obtain().apply { writeInterfaceToken(token); writeString(text) }
            Parcel.obtain().also { service.transact(IBinder.FIRST_CALL_TRANSACTION, data, it, 0) }.readException()
        }
        assertTrue(ask("local.powerexempt.QueryService", "Lru").isSuccess)
        assertTrue(ask("local.powerexempt.QueryService", "pm uninstall x").exceptionOrNull() is IllegalArgumentException)
        assertTrue(ask("other", "Lru").exceptionOrNull() is SecurityException)
    }

    @Test
    fun shizukuTroubleIsShownNotThrown() {
        fun titleOf(e: Throwable) = (runCatching { callShizuku { throw e } }.exceptionOrNull() as? ReadFailure)?.message
        for (e in listOf(android.os.DeadObjectException(), IllegalStateException("binder haven't been received"), SecurityException(), IOException())) assertEquals("Shizuku 断开了", titleOf(e))
        assertEquals("没有响应", titleOf(ReadFailure("没有响应", "")))
        assertNull("关掉界面不算断开", titleOf(CancellationException()))
    }

    /** 假的 Shizuku：和真的一样，标签相同的服务共用一个，移除后不再送来。[launch] 才让等着的服务启动。 */
    private class FakeShizuku {
        private val waiting = linkedMapOf<String, IShizukuServiceConnection>()
        var stuck = false

        /** 让它启动过几次读取服务。 */
        var asked = 0

        private fun key(args: Bundle) = args.getString(ShizukuApiConstants.USER_SERVICE_ARG_TAG)
            ?: args.getParcelable(ShizukuApiConstants.USER_SERVICE_ARG_COMPONENT, android.content.ComponentName::class.java)!!.className

        private val server = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(IShizukuService::class.java)) { _, method, args ->
            when (method.name) {
                "addUserService" -> 0.also { asked++; waiting.putIfAbsent(key(args[1] as Bundle), args[0] as IShizukuServiceConnection) }
                "removeUserService" -> 0.also { waiting.remove(key(args[1] as Bundle)) }
                "getVersion", "getUid", "checkPermission" -> 13
                "asBinder" -> binder
                "checkSelfPermission", "shouldShowRequestPermissionRationale", "isHidden" -> true
                else -> null
            }
        } as IShizukuService
        private val binder: Binder = object : Binder() {
            /** 应用收到接口后先来登记，登记好了才算能用。别的调用都走 [server]。 */
            override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean {
                if (code != 18) return super.onTransact(code, data, reply, flags)
                data.enforceInterface("moe.shizuku.server.IShizukuService")
                val granted = Bundle().apply {
                    putInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_VERSION, 13)
                    putBoolean(ShizukuApiConstants.BIND_APPLICATION_PERMISSION_GRANTED, true)
                }
                IShizukuApplication.Stub.asInterface(data.readStrongBinder()).bindApplication(granted)
                reply!!.writeNoException()
                return true
            }
        }.apply { attachInterface(server, "moe.shizuku.server.IShizukuService") }

        fun connect() = Shizuku.onBinderReceived(binder, "local.powerexempt.hyper")

        fun launch() {
            if (!stuck) waiting.values.forEach { it.connected(Binder()) }
        }
    }

    private fun ShizukuReader.start(): () -> Result<Output>? {
        var result: Result<Output>? = null
        MainScope().launch { result = runCatching { read(emptyList()) } }
        settle(100)
        return { result }
    }

    @Test
    fun closingOldScreenKeepsNewReader() {
        val shizuku = FakeShizuku().apply { connect() }
        val app = RuntimeEnvironment.getApplication()
        val old = ShizukuReader(app)
        old.start()
        val fresh = ShizukuReader(app)
        val result = fresh.start()
        old.close()
        shizuku.launch()
        waitFor("新界面的读取服务") { result() != null }
        assertTrue("旧界面销毁时不能关掉新界面的服务：${result()}", result()!!.isSuccess)
    }

    @Test
    fun retryStartsAnotherService() {
        val shizuku = FakeShizuku().apply { connect(); stuck = true }
        val reader = ShizukuReader(RuntimeEnvironment.getApplication(), patienceMs = 300)
        val first = reader.start()
        waitFor("超时") { first() != null }
        assertEquals("Shizuku 没有响应", (first()!!.exceptionOrNull() as ReadFailure).message)
        shizuku.stuck = false
        val second = reader.start()
        shizuku.launch()
        waitFor("重试") { second() != null }
        assertTrue("${second()}", second()!!.isSuccess)
    }

    /** 展开再折回之后，底栏要和原来画得一样。 */
    @Test
    fun barLooksTheSameAfterFolding() {
        open(OUTER)
        feed()
        session.ui.tab = Tab.Apps
        session.ui.show(Page.Detail(session.report!!.apps.first { "com.tencent.mm" in it.packages && !it.unattributed }.key))
        shot("底栏-折叠前")
        fold(INNER)
        shot("底栏-展开")
        fold(OUTER)
        shot("底栏-折叠后")
        val (before, after) = listOf("底栏-折叠前", "底栏-折叠后").map { BitmapFactory.decodeFile(File(System.getProperty("shots")!!, "$it.png").path) }
        val rows = before.height - 70 until before.height - 8
        val changed = rows.sumOf { y -> (0 until before.width).count { x -> before.getPixel(x, y) != after.getPixel(x, y) } }
        assertTrue("底栏有 $changed 个像素变了", changed < 40)
    }
}

/** 代替安装包里的 [CommandProcess]，直接拿样例回答。 */
object FakeRoot {
    @JvmStatic
    fun main(args: Array<String>) = answer(System.`in`, java.io.FileOutputStream(java.io.FileDescriptor.out)) { name ->
        "${File(args[0], "$name.txt").readText().trimEnd('\n')}\n\u0004DONE".toByteArray()
    }
}

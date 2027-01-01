package local.powerexempt.app

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import local.powerexempt.data.AppUsage
import local.powerexempt.data.Battery
import local.powerexempt.data.Lang
import local.powerexempt.data.ProcessLog
import local.powerexempt.data.Query
import local.powerexempt.data.Report
import local.powerexempt.data.Timeline
import local.powerexempt.data.parseProcesses
import local.powerexempt.data.parseTimeline
import local.powerexempt.data.tr
import local.powerexempt.ui.Accent
import local.powerexempt.ui.Every
import local.powerexempt.ui.Extra
import local.powerexempt.ui.Fix
import local.powerexempt.ui.Page
import local.powerexempt.ui.PairStep
import local.powerexempt.ui.Problem
import local.powerexempt.ui.Source
import local.powerexempt.ui.Tab
import local.powerexempt.ui.UiState
import local.powerexempt.ui.Way
import rikka.shizuku.Shizuku

/** 界面设置，[WAY] 是上次用的读法。 */
const val SETTINGS = "settings"
const val WAY = "way"

/** 电池卡片在屏幕上时，隔多久读一次。 */
private const val BATTERY_MS = 3_000L

/** 刚读过的不用再读，免得来回切一下应用也刷新。 */
private const val FRESH_MS = 15_000L

/** 手机上的数据来源：连无线调试、Shizuku 或 root，跑命令、解析、取应用名和图标。跟着界面活，折叠和旋转不会重来。 */
class Session(private val app: Application) : AndroidViewModel(app), Source {
    override var report by mutableStateOf<Report?>(null)
        private set
    override var readAt by mutableStateOf<Long?>(null)
        private set
    override var icons by mutableStateOf(emptyMap<String, ImageBitmap>())
        private set
    override var busy by mutableStateOf<String?>(null)
        private set
    override var problem by mutableStateOf<Problem?>(null)
        private set
    override var timeline by mutableStateOf<Timeline?>(null)
        private set
    override var processLog by mutableStateOf<ProcessLog?>(null)
        private set
    override var loading by mutableStateOf(emptySet<Extra>())
        private set
    override var battery by mutableStateOf<Battery?>(null)
        private set
    override var way by mutableStateOf<Way?>(null)
        private set
    override var pairing by mutableStateOf(PairingService.step.value)
        private set
    override var noticeBlocked by mutableStateOf(false)
        private set
    override var every by mutableStateOf(RefreshJob.every(app))
        private set
    override var lastBackground by mutableStateOf(RefreshJob.last(app))
        private set

    private val settings = app.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
    val ui = UiState(accent = Accent.entries.firstOrNull { it.name == settings.getString("accent", null) } ?: Accent.Ocean)

    private val packages = app.packageManager
    private val iconSize = (54 * app.resources.displayMetrics.density).toInt()

    private val shizuku = ShizukuReader(app)
    private val batteryReader = BatteryReader(app)

    @Volatile private var root: RootReader? = null
    private var wireless by mutableStateOf<WirelessReader?>(null)

    /** 按需读取沿用当前报告的来源。报告是存下来的旧数据时为空，等新的读来再说。 */
    private var reportReader: Reader? = null

    /** 手上的报告是按哪种语言整理的。原因、名称这些文字在整理时就定了，换了系统语言要重读一次。 */
    private var reportEnglish = Lang.english

    /** 接下来用哪条路，空着就看 Shizuku 在不在。读成过的会记下，下次打开直接用。 */
    private var chosen = Way.entries.firstOrNull { it.name == settings.getString(WAY, null) }

    /** 用 root 读成过，不用等用户点就能请求。刚被拒绝的不算，不然关掉授权弹窗又会弹出来。 */
    private var rooted = chosen == Way.Root

    /** 界面看得见时才去读，免得读到一半进程被系统冻住。 */
    private var visible by mutableStateOf(false)

    /** 打开过又离开了。刚启动、界面还没出来时不算。 */
    @Volatile private var left = false
    private var justPaired = false

    /** 看不见的时候没读成，多半是进程被冻住、连接断了，回来时自动再读一次。 */
    private var missed = false

    /** 请求通知权限只能由界面发起，界面收到后代办，再调 [beginPairing]。 */
    val pairingAsked = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val reading = Mutex()
    private var job: Job? = null

    /** 正在进行的自动刷新是什么时候开始的，用户点的不算。 */
    private var autoSince: Long? = null

    /** 最近一次去读是什么时候，不管读没读成。 */
    private var triedAt = 0L

    /** 后台读来的最新一份。没来得及换上就回到前台、又没刷新成的话，还用得着。 */
    private var kept: Snapshot? = null
    private var iconJob: Job? = null

    /** 已经为当前报告读过的附加数据。 */
    private val loaded = hashSetOf<Extra>()

    /** 看不见的时候该重读的附加数据，回到前台再读，免得在后台又去连手机。 */
    private val owed = hashSetOf<Extra>()

    private var answer: CompletableDeferred<Boolean>? = null
    private val onArrived = Shizuku.OnBinderReceivedListener {
        // 用户去打开了 Shizuku 再回来，不用再点重试。选了别的读法或正在配对时不插手。
        if (problem != null && (chosen == null || chosen == Way.Shizuku) && Page.Pair !in ui.pages) {
            chosen = Way.Shizuku
            start(ask = false)
        }
    }
    private val onDead = Shizuku.OnBinderDeadListener {
        shizuku.forget()
        answer?.complete(false)
    }
    private val onAnswer = Shizuku.OnRequestPermissionResultListener { _, result -> answer?.complete(result == PackageManager.PERMISSION_GRANTED) }

    init {
        Shizuku.addBinderReceivedListenerSticky(onArrived)
        Shizuku.addBinderDeadListener(onDead)
        Shizuku.addRequestPermissionResultListener(onAnswer)
        viewModelScope.launch { snapshotFlow { ui.accent }.drop(1).collect { settings.edit { putString("accent", it.name) } } }
        viewModelScope.launch {
            PairingService.step.collect {
                pairing = it
                if (it == PairStep.Done) {
                    justPaired = true
                    if (visible) resume()
                }
            }
        }
        viewModelScope.launch {
            // 应用还没关、只是不在屏幕上：直接换成后台刚读到的。正看着时间线这类页面时不换，存的数据里没有它们要的。
            Snapshots.fresh.collect {
                kept = it
                if (visible || job?.isActive == true || ui.extras.isNotEmpty()) return@collect
                // 当作一次早就开始的刷新：还没换好就回到前台的话，直接改去读新的，不会反过来盖掉新的。
                autoSince = 0
                job = launch { showSaved(it) }
            }
        }
        start(ask = false)
    }

    /** 界面回到前台，自动刷新一次。从设置里回来时直接接着读，不用再点重试。 */
    fun onShow() {
        if (!visible) shown++
        visible = true
        left = false
        resume()
    }

    private fun resume() {
        lastBackground = RefreshJob.last(app)
        // 重启或者强行停止以后，排好的任务就没了。
        RefreshJob.schedule(app)
        followTheme()
        if (battery == null) viewModelScope.launch { readBattery() }
        if (noticeBlocked && PairingService.canNotify(app)) noticeBlocked = false
        val again = missed || problem?.fix == Fix.OpenDebugging
        missed = false
        if (justPaired) {
            justPaired = false
            PairingService.clear(app)
            ui.pages -= Page.Pair
            job?.cancel()
            chosen = Way.Wireless
            wireless?.close()
            wireless = null
            start(ask = false)
        } else if (job?.isActive == true) {
            // 离开时读到一半，进程可能被冻了很久，读到的已经不新了。
            if (autoSince?.let(::old) == true) {
                job?.cancel()
                // 读到一半的进程不能接着用。
                if (chosen == Way.Root) root?.close()
                start(ask = false)
            }
        } else if (due(again) && (chosen != Way.Root || rooted || root?.alive == true)) {
            start(ask = false)
        }
        if (job?.isActive != true) loadOwed()
    }

    /** 回到前台时该不该读。手上是存下来的数据时一定要读，时间线那些得靠新的读取器。还没选好读法，或者正在配对时不插手。 */
    private fun due(again: Boolean) = when {
        report == null && again -> true
        Page.Pair in ui.pages -> false
        report == null -> chosen != null && old(triedAt)
        else -> reportReader == null || old(readAt ?: 0) || reportEnglish != Lang.english
    }

    private fun loadOwed() = owed.toList().also { owed.clear() }.forEach(::load)

    private fun old(at: Long) = System.currentTimeMillis() - at !in 0..FRESH_MS

    fun onHide() {
        if (visible) shown--
        visible = false
        left = true
        rest()
    }

    /** 卡片在屏幕上时由它调用，退到后台就停，回来马上接着读。 */
    override suspend fun watchBattery() = snapshotFlow { visible }.collectLatest {
        while (it) {
            readBattery()
            delay(BATTERY_MS)
        }
    }

    private suspend fun readBattery() {
        battery = withContext(Dispatchers.IO) { batteryReader.read() }
    }

    /** 直接用无线调试读的时候，系统会一直挂一条“已连接到无线调试”的通知。离开了应用，或者改用了别的读法，读完就断开，再读时会重连。 */
    private fun rest() {
        if (job?.isActive != true && loading.isEmpty() && (!visible || way != Way.Wireless)) wireless?.close()
    }

    override fun onCleared() {
        Shizuku.removeBinderReceivedListener(onArrived)
        Shizuku.removeBinderDeadListener(onDead)
        Shizuku.removeRequestPermissionResultListener(onAnswer)
        shizuku.close()
        root?.close()
        wireless?.close()
    }

    override fun refresh() = start(ask = true)

    override fun use(way: Way) {
        if (job?.isActive == true) return toast(tr("正在读取，读完再换", "Still reading. Switch once it's done"))
        if (way == Way.Wireless && KeyStore(app).saved == null) return ui.open(Page.Pair)
        chosen = way
        start(ask = true)
    }

    override val resident get() = wireless?.resident == true

    override fun stopResident() {
        if (job?.isActive == true || loading.isNotEmpty()) return toast(tr("正在读取，读完再停", "Still reading. Stop it once that's done"))
        viewModelScope.launch {
            toast(if (wireless?.stop() == false) tr("没能停下来，请再点一次", "Couldn't stop it. Tap again") else tr("后台服务已停止，下次刷新或打开应用时会重新连接", "Background service stopped. It will reconnect the next time you refresh or open the app"))
        }
    }

    override fun refreshEvery(every: Every) {
        this.every = every
        RefreshJob.set(app, every)
        RefreshJob.schedule(app)
    }

    override fun startPairing() {
        pairingAsked.tryEmit(Unit)
    }

    fun beginPairing() {
        if (PairingService.canNotify(app)) pairInSplit() else noticeBlocked = true
    }

    override fun pairInSplit() {
        PairingService.start(app)
        openDebugging()
    }

    override fun openNoticeSettings() = app.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    override fun pair(code: String) = PairingService.submit(app, code)

    /** 打开开发者选项，并让系统标出“无线调试”那一行。 */
    override fun openDebugging() {
        val row = "toggle_adb_wireless"
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(":settings:fragment_args_key", row).putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", row) })
        try {
            app.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(tr("没有找到开发者选项，请先在“关于手机”里连续点按版本号 7 次", "Developer options not found. First tap the build number 7 times in About phone"))
        }
    }

    /** [ask] 为真时可以弹出授权请求，只有用户点了按钮才这样；为假是自动刷新，没读成也不打断。 */
    private fun start(ask: Boolean) {
        if (job?.isActive == true) return
        triedAt = System.currentTimeMillis()
        autoSince = if (ask) null else triedAt
        val fresh = viewModelScope.launch {
            busy = tr("正在准备…", "Getting ready…")
            if (report == null) problem = null
            val failure = try {
                if (report == null) withContext(Dispatchers.IO) { Snapshots.read(app) }?.let { showSaved(it) }
                load(connect(ask))
                way = chosen
                rooted = way == Way.Root
                remember()
                RefreshJob.schedule(app)
                // 改用别的读法以后，就不该再留着它。附加数据可能还在用它读，等读完再停。
                if (way != Way.Wireless) reading.withLock { wireless?.stop() }
                null
            } catch (e: ReadFailure) {
                // 已经不要这一次了，就别去改新的那次的状态。
                ensureActive()
                e
            }
            busy = null
            if (failure == null) return@launch
            if (chosen == Way.Root && root?.answered == false) rooted = false
            val shown = failure.problem(chosen)
            if (report == null) {
                problem = shown
                missed = !visible
                return@launch
            }
            // 已经有数据时留着旧的，概览里会写明没刷新成。换读法没换成，刷新时还用原来的。
            if (ui.extras.isEmpty()) kept?.let { showSaved(it) }
            if (chosen == way && visible) problem = shown
            if (ask) {
                toast(failure.text)
                if (chosen == Way.Wireless && shown.fix == Fix.Pair) ui.open(Page.Pair)
            } else if (visible && (ui.tab != Tab.Overview || ui.pages.isNotEmpty())) {
                toast(tr("没能自动刷新：${shown.title}", "Couldn't refresh automatically: ${shown.title}"))
            }
            chosen = way
            // 刚配对成功时已经记成了无线调试，没读成就要改回来，免得后台和界面各用各的。
            remember()
        }
        job = fresh
        fresh.invokeOnCompletion {
            rest()
            if (visible && job?.isActive != true) loadOwed()
        }
    }

    /** 记下现在的读法，下次打开和后台都用它。 */
    private fun remember() = settings.edit { putString(WAY, way?.name) }

    /** 用户点了以后马上离开的，等到要请求授权时就算了，不在后台弹出来。 */
    private fun stillHere() {
        if (left) throw ReadFailure(tr("还没有授权", "Not authorized yet"), tr("刚才离开了应用，请再点一次。", "You left the app just now. Please tap again."))
    }

    private suspend fun connect(ask: Boolean): Reader {
        if (chosen == null) {
            if (!shizukuRuns()) {
                throw ReadFailure(tr("还差一次授权", "One-time access needed"), tr("普通应用读不到耗电统计。用手机自带的无线调试配对一次就行，不用电脑，也不用装别的应用。", "Ordinary apps can't read battery stats. Pairing once with the phone's built-in wireless debugging is all it takes. No computer or extra app needed."), tr("开始配对", "Start pairing"), Fix.Pair)
            }
            chosen = Way.Shizuku
        }
        return when (chosen!!) {
            Way.Wireless -> connectWireless()
            Way.Shizuku -> callShizuku { connectShizuku(ask) }
            Way.Root -> {
                busy = tr("正在请求 root 权限…", "Requesting root access…")
                connectRoot(ask)
            }
        }
    }

    private suspend fun connectWireless(): Reader {
        busy = tr("正在连接无线调试…", "Connecting to wireless debugging…")
        val reader = wireless?.takeIf { !it.stopped } ?: WirelessReader(app, KeyStore(app).saved ?: throw ReadFailure(tr("需要重新配对", "Pairing needed again"), tr("没有找到这部手机的配对记录。", "No pairing record found for this phone."), tr("重新配对", "Pair again"), Fix.Pair)) { left }
        wireless = reader
        reader.connect()
        return reader
    }

    private suspend fun connectRoot(ask: Boolean): Reader {
        root?.let { if (it.alive) return it }
        if (!ask && !rooted) throw ReadFailure(tr("root 进程断开了", "Root process disconnected"), tr("点刷新会重新请求 root。", "Tap refresh to request root again."))
        stillHere()
        // 进程一建出来就要记下，否则这时关掉界面，就没人结束它了。
        return withContext(NonCancellable + Dispatchers.IO) {
            RootReader(app).also {
                root = it
                if (!viewModelScope.isActive) it.close()
            }
        }
    }

    private suspend fun connectShizuku(ask: Boolean): Reader {
        busy = tr("正在连接 Shizuku…", "Connecting to Shizuku…")
        if (!shizukuRuns()) {
            if (installed(ShizukuReader.MANAGER)) throw ReadFailure(tr("Shizuku 未运行", "Shizuku isn't running"), tr("耗电透视通过 Shizuku 读取系统的耗电统计。请先在 Shizuku 中启动服务，再返回重试。", "Battery Lens reads the system's battery stats through Shizuku. Start the service in Shizuku, then come back and try again."))
            throw ReadFailure(tr("没有安装 Shizuku", "Shizuku isn't installed"), tr("耗电透视通过 Shizuku 读取系统的耗电统计。请先安装并启动它，或者改用别的方式。", "Battery Lens reads the system's battery stats through Shizuku. Install and start it first, or use another method."))
        }
        if (Shizuku.isPreV11()) throw ReadFailure(tr("Shizuku 版本太旧", "Shizuku is too old"), tr("请更新 Shizuku 至新版本后再试。", "Update Shizuku to a newer version, then try again."))
        if (ShizukuReader.allowed) return shizuku
        if (ask && !Shizuku.shouldShowRequestPermissionRationale()) {
            stillHere()
            busy = tr("等待 Shizuku 授权…", "Waiting for Shizuku permission…")
            val asked = CompletableDeferred<Boolean>().also { answer = it }
            Shizuku.requestPermission(1)
            // 授权页面意外关掉时不会有回音，不能一直等。
            if (withTimeoutOrNull(60_000) { asked.await() } ?: ShizukuReader.allowed) return shizuku
            if (!Shizuku.pingBinder()) throw disconnected()
        }
        if (Shizuku.shouldShowRequestPermissionRationale()) {
            throw ReadFailure(tr("Shizuku 没有授权", "Shizuku permission not granted"), tr("请在 Shizuku“已授权应用”中开启耗电透视后重试。", "Turn on Battery Lens under “Authorized apps” in Shizuku, then try again."))
        }
        throw ReadFailure(tr("需要 Shizuku 授权", "Shizuku permission needed"), tr("授权后即可读取系统的耗电统计。只执行固定的只读命令，不改动任何设置。", "Once granted, the app can read the system's battery stats. It only runs fixed, read-only commands and changes no settings."), tr("去授权", "Grant"))
    }

    private suspend fun load(reader: Reader) {
        busy = tr("正在读取耗电统计…", "Reading battery stats…")
        val extras = ui.extras
        // 记开始的时间：读完以后进程可能被冻住，过很久才轮到下一行。
        var at = 0L
        val output = reading.withLock {
            at = System.currentTimeMillis()
            reader.read(Basics + extras.flatMap { it.queries.asList() })
        }.complete()
        busy = tr("正在整理…", "Processing…")
        val fresh = output.report(::labelOf)
        show(fresh, at, reader, extras.mapNotNull { extra -> prepare(extra, fresh, output)?.let { extra to it } })
        viewModelScope.launch(Dispatchers.IO) { Snapshots.save(app, Snapshot(at, output)) }
    }

    /** 先用存下来的数据顶上，新的读来就换掉。比手上的旧，或者看不懂，就不用。 */
    private suspend fun showSaved(saved: Snapshot) {
        if (chosen == null || chosen == Way.Root && !rooted) return
        if (saved.at <= (readAt ?: 0)) return
        val old = try {
            saved.output.report(::labelOf)
        } catch (e: ReadFailure) {
            return
        }
        if (way == null) way = chosen
        show(old, saved.at, reader = null)
    }

    /** 换上新报告。[extras] 是跟着一起读来的附加数据，同时放上去，那一块就不会闪一下。 */
    private suspend fun show(fresh: Report, at: Long, reader: Reader?, extras: List<Pair<Extra, () -> Unit>> = emptyList()) {
        // 先取首屏要用的图标，其余的随后补上，不耽误显示。
        val ranked = fresh.apps.sortedByDescending { it.totalMah }
        val first = loadIcons(ranked.take(16))
        iconJob?.cancel()
        icons = icons + first
        loaded.clear()
        // 刷新后不能让新报告沿用旧曲线或进程数据，即使新的附加查询失败也一样。
        timeline = null
        processLog = null
        kept = null
        reportReader = reader
        reportEnglish = Lang.english
        report = fresh
        readAt = at
        problem = null
        for ((extra, place) in extras) {
            place()
            loaded += extra
        }
        iconJob = viewModelScope.launch { icons = first + loadIcons(ranked.drop(16)) }
    }

    /** 整理附加数据，返回怎么放上去。没有读完整时为空。 */
    private suspend fun prepare(extra: Extra, report: Report, output: Output): (() -> Unit)? {
        val parts = extra.queries.map { output[it] ?: return null }
        return withContext(Dispatchers.Default) {
            when (extra) {
                Extra.Timeline -> runCatching { parseTimeline(parts[0]) }.getOrNull().let { { timeline = it } }
                Extra.Processes -> runCatching { parseProcesses(report, parts[0], parts[1]) }.getOrNull().let { { processLog = it } }
            }
        }
    }

    override fun load(extra: Extra) {
        val current = report ?: return
        val reader = reportReader ?: return
        if (extra in loading || extra in loaded) return
        loading = loading + extra
        viewModelScope.launch {
            try {
                // root 进程没了就报错，不能趁用户翻页时自己再去请求。
                val output = reading.withLock { reader.read(extra.queries.asList()) }
                val place = prepare(extra, current, output) ?: throw ReadFailure(tr("没有读完整", "Read incomplete"), tr("请刷新再试。", "Refresh and try again."))
                if (report === current) {
                    place()
                    loaded += extra
                }
            } catch (e: ReadFailure) {
                toast(e.text)
                // 读到一半离开了应用，回来再补。
                if (!visible) owed += extra
            }
            loading = loading - extra
            rest()
            // 读的时候刷新过，读到的是上一份报告的，要重来。
            if (report !== current) if (visible) load(extra) else owed += extra
        }
    }

    /** 用户在系统里换了主题再回来时，图标要跟着换。系统没有通知，只能重新取一遍来比。 */
    fun followTheme() {
        val apps = report?.apps ?: return
        iconJob?.cancel()
        iconJob = viewModelScope.launch {
            val fresh = loadIcons(apps)
            val shown = icons
            val changed = withContext(Dispatchers.Default) { fresh.any { (key, icon) -> shown[key]?.asAndroidBitmap()?.sameAs(icon.asAndroidBitmap()) != true } }
            if (changed) icons = fresh
        }
    }

    /** 用系统接口取图标，拿到的就是当前主题里的样子。 */
    private suspend fun loadIcons(apps: List<AppUsage>): Map<String, ImageBitmap> = withContext(Dispatchers.IO) {
        buildMap {
            for (item in apps) {
                ensureActive()
                val info = item.packages.firstOrNull()?.takeIf { !item.unattributed }?.let(::infoOf) ?: continue
                runCatching { put(item.key, info.loadIcon(packages).toBitmap(iconSize, iconSize).asImageBitmap()) }
            }
        }
    }

    private fun infoOf(name: String) = runCatching { packages.getApplicationInfo(name, PackageManager.MATCH_UNINSTALLED_PACKAGES) }.getOrNull()

    private fun installed(name: String) = runCatching { packages.getApplicationInfo(name, 0) }.isSuccess

    private fun labelOf(name: String): String = infoOf(name)?.loadLabel(packages)?.toString() ?: name

    override fun copy(text: String) {
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        runCatching { clipboard.setPrimaryClip(ClipData.newPlainText(tr("耗电透视", "Battery Lens"), text)) }.onFailure { toast(tr("内容太长，复制失败", "Too long to copy")) }
    }

    /** 离开了应用就不弹。 */
    private fun toast(text: String) {
        if (visible) Toast.makeText(app, text, Toast.LENGTH_LONG).show()
    }

    companion object {
        /** 有几个界面在屏幕上，后台任务据此决定要不要读。只在主线程上改。 */
        var shown = 0
            private set
    }
}

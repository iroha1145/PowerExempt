package local.powerexempt.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TreeMap

private val PackageLine = Regex("""^package:(\S+) uid:([\d,]+)""")
private val PackageName = Regex("""^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$""")
private val DurationPart = Regex("""(\d+)(ms|d|h|m|s)""")
// 应用的隔离进程（网页沙盒等）写成 u0a280i8，隐私计算核心（安卓 17 起）的进程写成 u0a154p154，前半段就是所属应用。
private val UserUid = Regex("""^u(\d+)(ai|[aisp])(\d+)(?:[ip]-?\d+)?$""")

private val Capacity = Regex("""Capacity: ([\d.]+), Computed drain: ([\d.]+)""")
// 厂商自己加的部件用大写，比如 Pixel 的 GPU 和 TPU。
private val GlobalLine = Regex("""^\s+([A-Za-z_]\w*): ([\d.]+)(?: \[[^]]*])? apps: ([\d.]+)""")
// 旧系统会另列各进程状态的，如“cpu(fg)”，已经算在总数里。
private val GlobalByState = Regex("""^\s+[A-Za-z_]\w*\(\w+\): """)
private val UidLine = Regex("""^\s+UID (\S+): ([\d.]+)(.*)$""")

/** 有没有哪个应用用过电。刚清零时没有，这时的输出不值得留。 */
fun hasUsage(usage: List<String>) = usage.any { line -> UidLine.find(line)?.let { it.groupValues[2].toDouble() > 0 } == true }

private val StateTotal = Regex("""\b(fg|bg|fgs|cached): ([\d.]+)(?: \(([^)]*)\))?""")
private val ComponentTotal = Regex("""(?<![:\w])([A-Za-z_]\w*)=([\d.]+)(?: \(([^)]*)\))?""")
private val ComponentByState = Regex("""([A-Za-z_]\w*):(fg|bg|fgs|cached)=([\d.]+)""")
private val ProcessCpu = Regex("^9,(\\d+),l,pr,\"(.*)\",(\\d+),(\\d+),")
private val ResetLine = Regex("""^\s*(\d\d-\d\d \d\d:\d\d):\d\d\.\d+ (?:\(\s*\d+\) )?(\d{1,3}) (.*)$""")

/** 安卓 13 到 15 的写法，没有钟点可对。 */
private val ResetElapsed = Regex("""^\s*(?:0|\+\S+) \(\d+\) (\d{1,3}) (.*)$""")
private val IdleSetting = Regex("""^\s+(\w+)=\+([0-9hms]+)$""")

private val SmartPowerEntry = Regex("""^\s+(\S+?)(?:\(u:\d+(?:, p:\d+)?\))?\s+\{([^}]*)\}\s+\{([^}]*)\}""")
private val Receiver = Regex("""^\s*([A-Za-z0-9_.]+)/(\S+)""")

private val ScanCount = Regex("""^\s+(\S+) \((\d+)\)\s*$""")
private val ProxyScan = Regex("""^(\S+?)registerPiAndStartScan (\S+)""")
private val GreezeLine = Regex("""^(\d{4}-\d{2}-\d{2}T[\d:.]+) - (.*)$""")
private val Freeze = Regex("""^FZ uid = (\d+) .*?reason : (.+?) caller""")
private val Thaw = Regex("""^THAW uid = (\d+) .*?reason : (.+?) caller""")
private val SceneFreeze = Regex("""^(LM|IM \w+) FZ \[\d+\] uid = \[([\d ]*)\]""")
private val SceneThaw = Regex("""^(LM|IM)( \w+)? THAW uid = \[([\d ]*)\]""")
private val Died = Regex("""^Died uid = (\d+)""")
private val Number = Regex("""\d+""")
// 优先级偏移不足 10 时，加号和数字之间有空格。加号前面，小米留着空格（cch  + 5），原生安卓的 cch 和 vis 紧挨着（cch+ 5）。
private val LruLine = Regex("""#\s*\d+:\s+\S+?(?:\s*\+\s*\d+)?\s+(\S+)\s+\S+\s+(\d+):([^/\s]+)/(\S+)""")
private val ServiceLine = Regex("""\* ServiceRecord\{\w+ u(\d+) ([^/\s]+)/(\S+?)(?: c:(\S+))?\}""")
private val ServiceProcess = Regex("""^    app=ProcessRecord\{\w+ \d+:[^/\s]+/(\S+)\}""")
private val ServiceForeground = Regex("""isForeground=true.*?types=0x([0-9a-fA-F]+)""")
private val ServiceCaller = Regex("""recentCallingPackage=(\S+)""")
private val ServiceClient = Regex("""Client AppBindRecord\{\w+ ProcessRecord\{\w+ \d+:([^/\s]+)/""")
private val PushChannelLine = Regex("""mId='mipush\|([^|']+)\|([^']*)', mName=([^,]*),.*?mImportance=(-?\d+)""")
private val AppSettings = Regex("""AppSettings: (\S+) \((\d+)\) importance=(\w+)""")

/** 下面几张带译名的表每次现取，换了语言就跟着换。 */
private val FreezeReasons get() = listOf(
    "repeat" to tr("再次冻结", "Frozen again"), "from system" to tr("系统冻结", "Frozen by the system"), "tobg" to tr("退到后台", "Moved to the background"), "packet" to tr("网络包处理完", "Network packet handled"),
    "screen_off" to tr("熄屏", "Screen off"), "screen_on" to tr("亮屏", "Screen on"), "check binder" to tr("进程间调用处理完", "Binder call handled"), "quick freeze" to tr("快速冻结", "Quick freeze"), "new process" to tr("新启动的进程", "Newly started process"),
)
private val ThawReasons get() = listOf(
    "binder" to tr("跨进程调用", "Binder call"), "screen_on" to tr("亮屏", "Screen on"), "network" to tr("网络", "Network"), "net " to tr("网络", "Network"), "packet" to tr("网络", "Network"),
    "alarm" to tr("闹钟", "Alarm"), "activity" to tr("打开界面", "Opening a screen"), "broadcast" to tr("广播", "Broadcast"), "provider" to tr("数据接口访问", "Content provider access"),
    "service" to tr("服务", "Service"), "signal" to tr("信号", "Signal"), "ui_bar" to tr("通知与状态栏", "Notifications & status bar"), "sleep exit" to tr("退出休眠", "Leaving sleep"), "process_start" to tr("启动进程", "Process start"), "pending_notify" to tr("待处理通知", "Pending notification"),
)
private val ServiceTypes get() = listOf(
    tr("数据同步", "data sync"), tr("媒体播放", "media playback"), tr("通话", "phone call"), tr("定位", "location"), tr("连接设备", "connected device"), tr("投屏录屏", "media projection"), tr("相机", "camera"), tr("麦克风", "microphone"), tr("健康", "health"), tr("消息", "remote messaging"), tr("系统豁免", "system exempted"),
    tr("短时任务", "short service"), tr("文件管理", "file management"), tr("媒体处理", "media processing"),
)
private const val SPECIAL_USE = 1 shl 30

private val SystemUids get() = mapOf(
    0 to tr("内核与 root", "Kernel & root"), 1000 to tr("系统（system）", "System (system)"), 1001 to tr("通信（radio）", "Telephony (radio)"), 1002 to tr("蓝牙（bluetooth）", "Bluetooth (bluetooth)"), 1010 to tr("WLAN（wifi）", "Wi-Fi (wifi)"),
    1013 to tr("媒体（media）", "Media (media)"), 1021 to tr("GPS（gps）", "GPS (gps)"), 1027 to tr("NFC（nfc）", "NFC (nfc)"), 1036 to tr("日志（logd）", "Logging (logd)"), 1041 to tr("音频（audioserver）", "Audio (audioserver)"),
    1047 to tr("相机（cameraserver）", "Camera (cameraserver)"), 1066 to tr("统计（statsd）", "Stats (statsd)"), 1073 to tr("网络栈（network_stack）", "Network stack (network_stack)"), 2000 to "shell",
)

/** 新版系统不再单独记这几种硬件的使用时长，只写在耗电估算里。 */
private val HardwareNames get() = mapOf("audio" to tr("播放声音", "Audio playback"), "video" to tr("播放视频", "Video playback"), "camera" to tr("相机", "Camera"), "flashlight" to tr("手电筒", "Flashlight"), "gnss" to "GPS")

private const val MIN_MAH = 0.0005

/** 插着充电器时的明细，后面还分亮屏和熄屏。 */
private const val CHARGING = "(not on battery"

/** 每个用户占这么多 UID。应用双开是 999 号用户。 */
internal const val USER_UIDS = 100_000
private const val CLONE_USER = 999
/** 这几类状态只查了主用户的，不能套到双开的应用上。 */
private val MainUserOnly = setOf(TagGroup.Bucket, TagGroup.AutoStart, TagGroup.Background)

internal fun parseDuration(text: String) = DurationPart.findAll(text).sumOf { m ->
    m.groupValues[1].toLong() * when (m.groupValues[2]) {
        "d" -> 86_400_000L
        "h" -> 3_600_000L
        "m" -> 60_000L
        "s" -> 1_000L
        else -> 1L
    }
}

private const val FIRST_PCC = 30_000

/** 隐私计算核心的 UID 和应用的 UID 一一对应，差 20000。不是的话为空。 */
private fun pccOwner(uid: Int) = (uid - 20_000).takeIf { uid % USER_UIDS in FIRST_PCC until FIRST_PCC + 10_000 }

internal fun parseUid(text: String): Int {
    val m = UserUid.find(text) ?: return text.toIntOrNull() ?: -1
    val base = when (m.groupValues[2]) {
        "a" -> 10_000
        "i" -> 99_000
        "ai" -> 90_000
        "p" -> FIRST_PCC
        else -> 0
    }
    return m.groupValues[1].toInt() * USER_UIDS + base + m.groupValues[3].toInt()
}

/** 进程名对应的包：同名、冒号前相同，或以“包名.”开头时取最长的那个。 */
private fun packageOf(process: String, packages: Collection<String>): String? {
    if (process == "system") return "android".takeIf { it in packages }
    if (process in packages) return process
    val main = process.substringBefore(':')
    if (main != process && main in packages) return main
    return packages.filter { '.' in it && process.startsWith("$it.") }.maxByOrNull { it.length }
}

private fun <K> MutableMap<K, Double>.add(key: K, value: Double) = merge(key, value, Double::plus)

/** 减去一部分。系统只给三位有效数字，减完剩下的零头不算。 */
private fun <K> MutableMap<K, Double>.take(key: K, value: Double) {
    val left = (this[key] ?: return) - value
    if (left > MIN_MAH) this[key] = left else remove(key)
}

private fun <K> MutableMap<K, Int>.bump(key: K, value: Int = 1) = merge(key, value, Int::plus)

/** 解析按需读取的三条命令。[report] 用来把进程名对应到应用。 */
fun parseTimeline(lines: List<String>) = parseHistory(lines)

fun parseProcesses(report: Report, events: List<String>, memory: List<String>): ProcessLog {
    val uids = report.apps.filter { !it.unattributed }.flatMap { app -> app.packages.map { it to app.uid } }.toMap()
    return parseProcessLog(events, memory) { process -> packageOf(process, uids.keys)?.let(uids::get) }
}

/** 把 [Query] 各条命令的输出解析成一份 [Report]。[labelOf] 用包名查应用名。 */
class Parser(private val output: Map<Query, List<String>>, private val labelOf: (String) -> String) {
    private val report = Report()
    private val system = report.system

    private val packageUids = hashMapOf<String, Int>()
    private val packagesByUid = TreeMap<Int, MutableList<String>>()
    private val removedByUid = TreeMap<Int, MutableList<String>>()
    private val thirdParty = hashSetOf<String>()
    private val buckets = linkedMapOf<String, Int>()
    private val usage = linkedMapOf<Int, AppUsage>()
    private val processCpu = hashMapOf<Int, MutableMap<String, Long>>()
    private val hitsByPackage = hashMapOf<String, MutableList<TagHit>>()
    private val hitsByUid = hashMapOf<Int, MutableList<TagHit>>()

    private fun lines(query: Query) = output[query].orEmpty()
    private fun packageNames(query: Query) = lines(query).map { it.trim() }.filter { PackageName.matches(it) }

    fun parse(): Report {
        val missing = Query.entries.filter { !it.onDemand && it !in output }
        if (missing.isNotEmpty()) report.warnings += tr("这几条命令没有跑完，相关内容会缺：${missing.joinToString("、") { it.command.substringBefore(" |") }}", "These commands didn't finish, so related data will be missing: ${missing.joinToString(", ") { it.command.substringBefore(" |") }}")
        readPackages()
        lines(Query.Checkin).forEach { readCheckin(it.trim()) }
        readUsage()
        detectSharedBluetooth()
        system.wakeReasons.sortByDescending { it.count }
        system.kernelWakelocks.sortByDescending { it.timeMs }
        for (stats in report.uidStats.values) {
            stats.wakelocks.sortByDescending { it.timeMs }
            stats.jobs.sortByDescending { it.timeMs }
        }
        readReset()
        for (line in lines(Query.IdleSettings)) {
            IdleSetting.find(line)?.let { system.idleSettings[it.groupValues[1]] = parseDuration(it.groupValues[2]) }
        }
        readTags()
        readGreezer()
        val processes = readProcesses()
        val services = readServices()
        val alarms = parseAlarms(lines(Query.Alarms))
        val alarmUids = alarms.keys.mapNotNull { uidIn(it.user, it.pkg) }
        buildApps(processes.map { it.uid } + services.map { it.uid } + alarmUids)
        val byUid = report.apps.groupBy { it.uid }
        for (process in processes) {
            val candidates = byUid[process.uid] ?: continue
            pick(packageOf(process.name, candidates.flatMap { it.packages }), candidates).processes += process
        }
        for (service in services) pick(service.pkg, byUid[service.uid] ?: continue).services += service
        for (app in report.apps) {
            if (!app.unattributed) app.packages.forEach { app.alarms += alarms[Installed(app.uid / USER_UIDS, it)].orEmpty() }
            app.alarms.sortByDescending { it.served }
        }
        readBluetoothScans()
        readNotifications()
        return report
    }

    private fun readPackages() {
        for (line in lines(Query.Packages)) {
            val (name, uids) = PackageLine.find(line.trim())?.destructured ?: continue
            // 装在几个用户里的应用有几个 UID，第一个是主用户的。
            val each = uids.split(',').mapNotNull { it.toIntOrNull() }
            packageUids[name] = each.minOrNull() ?: continue
            each.forEach { packagesByUid.getOrPut(it) { mutableListOf() } += name }
        }
        for (line in lines(Query.AllPackages)) {
            val (name, uids) = PackageLine.find(line.trim())?.destructured ?: continue
            for (uid in uids.split(',').mapNotNull { it.toIntOrNull() }) {
                if (name !in packagesByUid[uid].orEmpty()) removedByUid.getOrPut(uid) { mutableListOf() } += name
            }
        }
        packagesByUid.values.forEach { it.sort() }
        removedByUid.values.forEach { it.sort() }
        lines(Query.ThirdParty).filter { it.startsWith("package:") }.mapTo(thirdParty) { it.removePrefix("package:").trim() }
        for (line in lines(Query.Buckets)) {
            buckets[line.substringBeforeLast(':', "").trim().ifEmpty { continue }] =
                line.substringAfterLast(':').trim().toIntOrNull() ?: continue
        }
        if (packagesByUid.isEmpty()) report.warnings += tr("包列表为空", "The package list is empty")
    }

    /** 历史开头那一行写着清零时的电量和充电状态。时间对得上、又正好拔着充电器，才当作这次统计的起点。 */
    private fun readReset() {
        lines(Query.Reset).firstNotNullOfOrNull { ResetElapsed.find(it) }?.destructured?.let { (level, state) ->
            if ("plug=none" in state) report.startLevel = level.toInt()
            return
        }
        val (time, level, state) = lines(Query.Reset).firstNotNullOfOrNull { ResetLine.find(it) }?.destructured ?: return
        val format = SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)
        val near = (-1..1).any { format.format(Date(report.startedAt + it * 60_000L)) == time }
        if (near && "plug=none" in state) report.startLevel = level.toInt()
    }

    /** 总数里含插着充电器时用掉的，那部分不是电池出的，按“not on battery”的明细扣掉，才能和放电量放在一起比。 */
    private fun readUsage() {
        var inGlobal = false
        var detail = ""
        // 判断系统给得全不全时，两边都用没扣过插电部分的数。
        var appsTotal = 0.0
        var allTotal = 0.0
        var current: AppUsage? = null
        val raw = StringBuilder()
        val hardwareMs = linkedMapOf<String, Long>()
        fun close() {
            current?.raw = raw.toString().trim()
            raw.clear()
            current?.stats?.hardware?.let { known ->
                for ((name, ms) in hardwareMs) if (ms > 0 && known.none { it.name == name }) known += Hardware(name, ms, null)
            }
            hardwareMs.clear()
        }
        fun addComponents(app: AppUsage, text: String) {
            for (m in ComponentTotal.findAll(text)) {
                app.components.add(m.groupValues[1], m.groupValues[2].toDouble())
                HardwareNames[m.groupValues[1]]?.let { hardwareMs[it] = parseDuration(m.groupValues[3]) }
            }
            for (m in ComponentByState.findAll(text)) {
                app.stateComponents.getOrPut(m.groupValues[2]) { linkedMapOf() }.add(m.groupValues[1], m.groupValues[3].toDouble())
            }
        }
        for (line in lines(Query.Usage)) {
            if (line.trim() == "Global") {
                inGlobal = true
                continue
            }
            if (inGlobal) {
                if (line.trim().startsWith("(")) {
                    detail = line.trim()
                    continue
                }
                val m = GlobalLine.find(line)
                if (m != null) {
                    val (name, value, apps) = m.destructured
                    if (detail.isEmpty()) {
                        system.components[name] = value.toDouble()
                        appsTotal += apps.toDouble()
                        allTotal += value.toDouble()
                    } else if (detail.startsWith(CHARGING)) {
                        system.components.take(name, value.toDouble())
                    }
                    continue
                }
                if (GlobalByState.containsMatchIn(line)) continue
                inGlobal = false
            }
            val capacity = Capacity.find(line)
            if (capacity != null) {
                report.capacityMah = capacity.groupValues[1].toDouble()
                // 这里的总数会减去充进去的，一插上充电器就越来越小，所以有实测的放电量时用实测的。
                report.drainMah = capacity.groupValues[2].toDouble().coerceAtLeast(system.dischargeMah)
                continue
            }
            val header = UidLine.find(line)
            if (header != null) {
                close()
                val uid = parseUid(header.groupValues[1])
                current = if (uid < 0) null else usage.getOrPut(uid) { AppUsage(uid, report.statsOf(uid)) }
                val app = current ?: continue
                app.totalMah = header.groupValues[2].toDouble()
                // 安卓 13 到 15 初版把各部件接在同一行，写成“ ( cpu=… ) ”，后来才换行写。
                val (states, components) = header.groupValues[3].let { it.substringBefore(" ( ") to it.substringAfter(" ( ", "") }
                for (m in StateTotal.findAll(states)) {
                    app.stateMah[m.groupValues[1]] = m.groupValues[2].toDouble()
                    if (m.groupValues[3].isNotEmpty()) app.stateMs[m.groupValues[1]] = parseDuration(m.groupValues[3])
                }
                addComponents(app, components)
                raw.appendLine(line.trim())
                continue
            }
            val app = current ?: continue
            val text = line.trim().ifEmpty { continue }
            raw.appendLine(text)
            if ("on battery, screen" in text) system.hasScreenSplit = true
            if (text.startsWith("(on battery, screen off")) {
                ComponentTotal.findAll(text).forEach {
                    val value = it.groupValues[2].toDouble()
                    app.screenOffMah += value
                    if (it.groupValues[1] == "cpu") app.screenOffCpuMah += value
                }
            } else if (text.startsWith(CHARGING)) {
                for (m in ComponentTotal.findAll(text)) {
                    val value = m.groupValues[2].toDouble()
                    app.totalMah = (app.totalMah - value).coerceAtLeast(0.0)
                    app.components.take(m.groupValues[1], value)
                    HardwareNames[m.groupValues[1]]?.let { name -> hardwareMs.computeIfPresent(name) { _, ms -> ms - parseDuration(m.groupValues[3]) } }
                }
                for (m in ComponentByState.findAll(text)) {
                    val value = m.groupValues[3].toDouble()
                    app.stateMah.take(m.groupValues[2], value)
                    app.stateComponents[m.groupValues[2]]?.take(m.groupValues[1], value)
                }
            } else if (!text.startsWith("(")) {
                addComponents(app, text)
            }
        }
        close()
        if (system.components.isNotEmpty() && "cpu" !in system.components) addCpu()
        if (system.components.isNotEmpty()) system.unallocated = (report.drainMah - system.components.values.sum()).coerceAtLeast(0.0)
        if (usage.isEmpty()) report.warnings += tr("没有解析到耗电数据", "No battery usage data could be parsed")
        val broken = system.components.filterValues { it > report.drainMah }.keys
        if (broken.isNotEmpty()) report.warnings += tr("${broken.joinToString("、") { componentName(it) }}的估算比总耗电还大，这次的数值不可信", "The estimate for ${broken.joinToString(", ") { componentName(it) }} is larger than the total drain, so this round's numbers can't be trusted")
        if (appsTotal >= 10 && allTotal < appsTotal / 2) report.warnings += tr("系统这次给出的耗电估算不完整，稍后刷新再看", "The system's battery estimates are incomplete this time. Refresh again later")
    }

    /** 补上系统没给的 CPU 耗电。各项加起来不能超过实测的放电量，超了就按比例压下来。 */
    private fun addCpu() {
        val shares = estimateCpu(lines(Query.PowerProfile), lines(Query.Checkin)).filterValues { it.total > MIN_MAH }
        val all = shares.values.sumOf { it.total }
        val scale = ((report.drainMah - system.components.values.sum()) / all).coerceAtMost(1.0)
        if (shares.isEmpty() || scale <= 0) return
        val timed = usage.values.any { it.stateMs.isNotEmpty() }
        for ((uid, share) in shares) {
            val app = usage.getOrPut(uid) { AppUsage(uid, report.statsOf(uid)) }
            val total = share.total * scale
            app.totalMah += total
            app.components.add("cpu", total)
            app.screenOffCpuMah = share.screenOff * scale
            app.raw = (app.raw + tr("\n应用估算 cpu=${mah(total)}（其中熄屏 ${mah(app.screenOffCpuMah)}）", "\nEstimated by this app: cpu=${mah(total)} (${mah(app.screenOffCpuMah)} with the screen off)")).trim()
            app.screenOffMah += app.screenOffCpuMah
            // 没有前后台之分。熄屏时一定不在前台；亮屏时的，只有从没到过前台的应用才能肯定是后台，其余的留在不分前后台里。
            // 旧系统不给前台时长，都当作到过前台。
            val background = if (!timed || (app.stateMs["fg"] ?: 0) > 0) app.screenOffCpuMah else total
            app.screenOnCpuMah = total - background
            if (background <= 0) continue
            app.stateMah.add("bg", background)
            app.stateComponents.getOrPut("bg") { linkedMapOf() }.add("cpu", background)
        }
        system.components["cpu"] = all * scale
        system.cpuEstimated = true
    }

    private fun detectSharedBluetooth() {
        val values = usage.values.mapNotNull { app -> app.components["bluetooth"]?.takeIf { it >= 1.0 } }
        if (values.size < 3 || (values.max() - values.min()) / values.max() >= 0.02) return
        system.bluetoothShared = true
        system.bluetoothSharedCount = values.size
        system.bluetoothSharedMah = values.average()
    }

    private fun readCheckin(line: String) {
        val process = ProcessCpu.find(line)
        if (process != null) {
            val (uid, name, user, kernel) = process.destructured
            processCpu.getOrPut(uid.toInt()) { linkedMapOf() }.merge(name, user.toLong() + kernel.toLong(), Long::plus)
            return
        }
        val f = line.split(",")
        try {
            val uid = f[1].toInt()
            when (f[3]) {
                "bt" -> {
                    report.batteryMs = f[5].toLong()
                    report.startedAt = f[9].toLong()
                    report.screenOffMs = f[10].toLong()
                    report.fullMah = f.getOrNull(14)?.toDoubleOrNull()?.div(1000)?.takeIf { it > 0 && it != f[12].toDoubleOrNull() }
                }
                "dc" -> {
                    system.dischargePercent = f[5].toInt()
                    system.dischargeMah = f[8].toDouble()
                    system.screenOffMah = f[9].toDouble()
                    system.screenDozeMah = f[11].toDouble()
                    system.lightDozeMah = f[12].toDouble()
                    system.deepDozeMah = f[13].toDouble()
                }
                "m" -> {
                    system.wakelockMs = f[7].toLong()
                    system.traffic.radioMs = f[8].toLong()
                    system.traffic.radioCount = f[17].toInt()
                    system.powerSaveMs = f[11].toLong()
                    system.deepIdleMs = f[13].toLong()
                    system.deepIdleCount = f[14].toInt()
                    system.lightIdleMs = f[19].toLong()
                }
                "wr" -> readWake(f, 0).let { if (it.timeMs > 0 || it.count > 0) system.wakeReasons += Wake(it.name.ifBlank { tr("(未命名)", "(unnamed)") }, it.timeMs, it.count) }
                "kwl" -> readWake(f, 2).let { if (it.timeMs > 0 || it.count > 0) system.kernelWakelocks += Wake(it.name.ifBlank { tr("(未命名)", "(unnamed)") }, it.timeMs, it.count) }
                "wua" -> {
                    val times = f.last().toInt()
                    val stats = report.statsOf(uid)
                    stats.wakeups += times
                    if (times > 0) stats.alarms.bump(quoted(f, f.size - 1).replace("*walarm*:", ""), times)
                }
                "br" -> system.brightnessMs = f.subList(4, 9).map { it.toLong() }
                "sgt" -> system.signalMs = f.subList(4, 9).map { it.toLong() }
                "wsgt" -> system.wifiSignalMs = f.subList(4, 9).map { it.toLong() }
                "gn" -> system.traffic.readBytes(f)
                "nt" -> report.statsOf(uid).traffic.run {
                    readBytes(f)
                    radioMs = f[12].toLong() / 1000
                    radioCount = f[13].toInt()
                    mobileWakeups = f[16].toInt()
                    wifiWakeups = f[17].toInt()
                    mobileBgBytes = f[18].toLong() + f[19].toLong()
                    wifiBgBytes = f[20].toLong() + f[21].toLong()
                }
                "awl" -> report.statsOf(uid).run {
                    wakelockMs = f[4].toLong()
                    wakelockBgMs = f[5].toLong()
                }
                // 名称里可能有逗号，后面固定有 24 个字段，只取“部分唤醒锁”那一段。
                "wl" -> if (f[f.size - 17] == "p") {
                    val lock = Wake(quoted(f, f.size - 24), f[f.size - 13].toLong(), f[f.size - 16].toInt())
                    if (lock.timeMs > 0) report.statsOf(uid).wakelocks += lock
                }
                "jb" -> {
                    val job = Wake(quoted(f, f.size - 4), f[f.size - 4].toLong(), f[f.size - 3].toInt())
                    if (job.count > 0) report.statsOf(uid).jobs += job
                }
                // 传感器编号 -10000 是 GPS，其余编号各机型不同，认不出来。第 5 项是几个应用同时用时分摊过的，第 8 项才是实际时长。
                "sr" -> if (f[4] == "-10000") use(uid, "GPS", f[8].toLong(), f[6].toInt())
                "cam" -> use(uid, tr("相机", "Camera"), f[4].toLong(), f[5].toInt())
                "aud" -> use(uid, tr("播放声音", "Audio playback"), f[4].toLong())
                "vid" -> use(uid, tr("播放视频", "Video playback"), f[4].toLong())
                "fla" -> use(uid, tr("手电筒", "Flashlight"), f[4].toLong())
                "wfl" -> use(uid, tr("扫描 Wi-Fi", "Wi-Fi scanning"), f[12].toLong(), f[7].toInt())
                "blem" -> report.statsOf(uid).run {
                    scanCount = f[5].toInt()
                    scanMs = f[7].toLong()
                    scanBgMs = f[8].toLong()
                    scanResults = f[9].toInt()
                }
            }
        } catch (_: IllegalArgumentException) {
            // 各版本的字段数不完全一致，单行读不出来就跳过。数字读不出来、名称那一段短得取不出来，都算在这一类里。
        } catch (_: IndexOutOfBoundsException) {
        }
    }

    private fun Traffic.readBytes(f: List<String>) {
        mobileBytes = f[4].toLong() + f[5].toLong()
        wifiBytes = f[6].toLong() + f[7].toLong()
        mobilePackets = f[8].toLong() + f[9].toLong()
    }

    private fun use(uid: Int, name: String, ms: Long, count: Int? = null) {
        if (ms > 0 || (count ?: 0) > 0) report.statsOf(uid).hardware += Hardware(name, ms, count)
    }

    /** 名称里可能有逗号，所以时长和次数从行尾数起；[trailing] 是它们后面还有几个字段。 */
    private fun readWake(f: List<String>, trailing: Int): Wake {
        val end = f.size - trailing
        return Wake(quoted(f, end - 2), f[end - 2].toLong(), f[end - 1].toInt())
    }

    private fun quoted(f: List<String>, end: Int) = f.subList(4, end).joinToString(",").removeSurrounding("\"")

    private fun hit(tag: Tag, pkg: String, entry: String) {
        if (pkg in packageUids) hitsByPackage.getOrPut(pkg) { mutableListOf() } += TagHit(tag, pkg, entry)
    }

    private fun readTags() {
        val idle = lines(Query.IdleWhitelist).map { it.trim() to it.trim().split(",") }.filter { it.second.size >= 2 }
        val system = idle.filter { it.second[0] == "system" }.map { it.second[1] }.toSet()
        for ((line, f) in idle) {
            when (f[0]) {
                "system" -> hit(Tag.DozeSystem, f[1], line)
                "system-excidle" -> if (f[1] !in system) hit(Tag.PowerSaveExempt, f[1], line)
                "user" -> hit(Tag.DozeUser, f[1], line)
            }
        }
        packageNames(Query.IdleRemoved).forEach { hit(Tag.DozeRemoved, it, it) }
        for ((pkg, bucket) in buckets) {
            if (bucket == 5) hit(Tag.BucketExempt, pkg, "bucket=5")
            if (bucket == 45) hit(Tag.BucketRestricted, pkg, "bucket=45")
        }
        packageNames(Query.AutoStart).forEach { hit(Tag.AutoStart, it, "10008 allow") }
        packageNames(Query.RunAny).forEach { hit(Tag.BackgroundRestricted, it, "RUN_ANY_IN_BACKGROUND ignore") }
        readSmartPower()
        readImmobulus()
        for (pkg in lines(Query.LocationBypass).joinToString("").split(",").map { it.trim() }) hit(Tag.LocationExempt, pkg, pkg)
        val hasMiPushService = "com.xiaomi.xmsf" in packageUids || lines(Query.Notifications).any { "mId='mipush|" in it && "mDeleted=true" !in it }
        if (hasMiPushService) {
            val seen = hashSetOf<String>()
            for (line in lines(Query.MiPush)) {
                val (pkg, receiver) = Receiver.find(line)?.destructured ?: continue
                if (seen.add(pkg)) hit(Tag.MiPush, pkg, tr("接收器 $receiver", "receiver $receiver"))
            }
        }
        readUidTags(Tag.DataExempt, Query.DataAllowed)
        readUidTags(Tag.DataRestricted, Query.DataDenied)
    }

    private fun readUidTags(tag: Tag, query: Query) {
        for (line in lines(query).filter { ':' in it }) {
            for (uid in line.substringAfter(':').trim().split(Regex("""\s+""")).mapNotNull { it.toIntOrNull() }) {
                hitsByUid.getOrPut(uid) { mutableListOf() } += TagHit(tag, "uid $uid", "uid $uid")
            }
        }
    }

    private fun readSmartPower() {
        val packageTags = listOf(
            "hibernation" to Tag.SleepExempt, "screenon" to Tag.SleepScreenOn, "alarm" to Tag.SleepAlarm,
            "service" to Tag.SleepService, "provider" to Tag.SleepProvider,
        )
        val all = packageUids.keys
        var section = ""
        val response = output[Query.SmartPower] ?: return
        // 其他 ROM 没有此服务时不报告读取失败，超时、拒绝访问和未知格式仍需提示。
        if (response.any { it.contains("Can't find service: smartpower", ignoreCase = true) }) return
        for (line in response) {
            if (!line.startsWith(" ")) {
                section = line.trim()
                if (section.startsWith("PackageWhiteList:")) system.hasSmartPower = true
                continue
            }
            val text = line.trim()
            if (section.startsWith("BroadcastProcessWhiteList")) {
                broadcastOwner(text, all)?.let { hit(Tag.SleepBroadcast, it, text) }
                continue
            }
            val m = SmartPowerEntry.find(line) ?: continue
            val name = m.groupValues[1]
            val source = tr("来源：", "Source: ") + m.groupValues[2].trim().trimEnd(',', ' ')
            val kinds = m.groupValues[3].split(",").map { it.trim() }
            when {
                section.startsWith("PackageWhiteList") -> packageTags.forEach { (kind, tag) -> if (kind in kinds) hit(tag, name, source) }
                section.startsWith("ProcessWhiteList") -> packageOf(name, all)?.let { hit(Tag.SleepProcess, it, tr("$name（$source）", "$name ($source)")) }
                section.startsWith("UidWhiteList") || section.startsWith("PidWhiteList") ->
                    packageOf(name, all)?.let { hit(Tag.SleepTemporary, it, text) }
            }
        }
        if (!system.hasSmartPower) report.warnings += tr("没有读到小米 SmartPower 名单，当前系统可能不提供该服务", "Couldn't read Xiaomi's SmartPower lists. This system may not provide the service")
    }

    /** 条目是“进程名 + 广播动作”直接拼接，没有分隔符，只能靠动作的常见前缀来断开。 */
    private fun broadcastOwner(entry: String, packages: Collection<String>) = packages.filter { pkg ->
        val rest = entry.removePrefix(pkg)
        rest != entry && rest.isNotEmpty() &&
            (rest.startsWith(":") || rest.startsWith("android.") || rest.startsWith("com.") || rest.startsWith(pkg))
    }.maxByOrNull { it.length }

    private fun readImmobulus() {
        var tag: Tag? = null
        for (part in lines(Query.Immobulus).joinToString("").trim().split("_")) {
            when (part) {
                "allowlist" -> tag = Tag.FreezeExempt
                "wakeuplist" -> tag = Tag.FreezeWakeable
                else -> tag?.let { hit(it, part, if (it == Tag.FreezeExempt) "allowlist" else "wakeuplist") }
            }
        }
    }

    /** [active] 是有进程、服务或闹钟的 UID，没有耗电记录也要列出来：有的手机不给 CPU 耗电，只在后台跑的应用就没有记录。 */
    private fun buildApps(active: List<Int>) {
        val uids = LinkedHashSet(usage.keys)
        hitsByPackage.keys.mapTo(uids) { packageUids.getValue(it) }
        uids += hitsByUid.keys
        active.filterTo(uids) { it in packagesByUid }
        for (uid in uids) {
            val packages = packagesByUid[uid].orEmpty()
            if (packages.size >= 2) splitShared(uid, packages) else report.apps += single(uid, packages)
        }
        report.apps.forEach { app -> app.hits.sortBy { it.tag } }
        for ((uid, packages) in packagesByUid) {
            report.uidNames[uid] = SystemUids[uid] ?: (packages[0] + if (packages.size > 1) tr(" 等 ${packages.size} 个包", " and ${packages.size - 1} more") else "")
        }
        report.apps.filter { it.sharedBy <= 1 }.forEach { report.uidNames[it.uid] = it.label }
    }

    private fun single(uid: Int, packages: List<String>): AppUsage {
        val app = usage[uid] ?: AppUsage(uid, report.statsOf(uid))
        val removed = removedByUid[uid]
        val owner = pccOwner(uid)?.let { packagesByUid[it] }?.firstOrNull()
        app.hits += hitsByUid[uid].orEmpty()
        packages.forEach { attach(app, it) }
        app.packages += packages.ifEmpty { removed.orEmpty() }
        app.label = SystemUids[uid] ?: when {
            packages.isNotEmpty() -> labelOf(packages[0]) + userSuffix(uid)
            owner != null -> labelOf(owner) + tr("（隐私计算）", " (private compute)") + userSuffix(uid)
            removed != null -> labelOf(removed[0]) + (if (removed.size > 1) tr(" 等 ${removed.size} 个包", " and ${removed.size - 1} more") else "") + tr("（已卸载）", " (uninstalled)")
            uid % 100_000 in 10_000 until 20_000 -> tr("已卸载的应用（uid $uid）", "Uninstalled app (uid $uid)")
            else -> tr("系统进程（uid $uid）", "System process (uid $uid)")
        }
        return app
    }

    private fun userSuffix(uid: Int) = when (val user = uid / USER_UIDS) {
        0 -> ""
        CLONE_USER -> tr("（双开）", " (dual app)")
        else -> tr("（用户 $user）", " (user $user)")
    }

    private fun attach(app: AppUsage, pkg: String) {
        if (pkg in thirdParty) app.thirdParty = true
        val main = app.uid < USER_UIDS
        if (main) buckets[pkg]?.let { app.buckets[pkg] = it }
        app.hits += hitsByPackage[pkg].orEmpty().filter { main || it.tag.group !in MainUserOnly }
    }

    /** 几个包共用一个 UID：按各包进程的 CPU 时间分摊 CPU 耗电，分不到包的部分单独成一项。 */
    private fun splitShared(uid: Int, packages: List<String>) {
        val whole = usage[uid]
        val uidHits = hitsByUid[uid].orEmpty()
        val owned = hashMapOf<String, MutableMap<String, Long>>()
        val orphan = linkedMapOf<String, Long>()
        for ((process, ms) in processCpu[uid].orEmpty()) {
            val pkg = packageOf(process, packages)
            if (pkg == null) orphan[process] = ms else owned.getOrPut(pkg) { linkedMapOf() }[process] = ms
        }
        val uidCpuMs = processCpu[uid].orEmpty().values.sum()
        // 有一部分耗电会被系统改记到别的应用头上，这时 CPU 一项可能比总数还大，分出去的不能超过总数。
        val cpuMah = (whole?.components?.get("cpu") ?: 0.0).coerceAtMost(whole?.totalMah ?: 0.0)
        // 熄屏部分同样只分摊 CPU，其余留给“未归属到包”。
        val screenOffCpuMah = whole?.let { it.screenOffCpuMah.coerceAtMost(it.screenOffMah) } ?: 0.0
        val states = ProcessStates.map { it.first }
        val stateCpu = states.associateWith { (whole?.stateComponents?.get(it)?.get("cpu") ?: 0.0).coerceAtMost(whole?.state(it) ?: 0.0) }
        val parts = mutableListOf<AppUsage>()

        for (pkg in packages) {
            if (whole == null && uidHits.isEmpty() && hitsByPackage[pkg].isNullOrEmpty()) continue
            val part = AppUsage(uid, report.statsOf(uid))
            part.packages += pkg
            part.sharedBy = packages.size
            part.whole = whole
            part.setCpu(owned[pkg].orEmpty(), uidCpuMs)
            val ratio = if (uidCpuMs > 0) part.cpuMs.toDouble() / uidCpuMs else 0.0
            part.totalMah = cpuMah * ratio
            part.screenOffMah = screenOffCpuMah * ratio
            part.screenOnCpuMah = (whole?.screenOnCpuMah ?: 0.0) * ratio
            if (part.totalMah > 0) part.components["cpu"] = part.totalMah
            for (state in states) {
                val value = stateCpu.getValue(state) * ratio
                part.stateMah[state] = value
                if (value > 0) part.stateComponents[state] = linkedMapOf("cpu" to value)
            }
            part.hits += uidHits
            attach(part, pkg)
            part.label = labelOf(pkg) + userSuffix(uid)
            parts += part
        }
        report.apps += parts
        if (whole == null) return

        val rest = AppUsage(uid, report.statsOf(uid))
        rest.unattributed = true
        rest.sharedBy = packages.size
        rest.whole = whole
        rest.setCpu(orphan, uidCpuMs)
        rest.totalMah = (whole.totalMah - parts.sumOf { it.totalMah }).coerceAtLeast(0.0)
        rest.screenOffMah = (whole.screenOffMah - parts.sumOf { it.screenOffMah }).coerceAtLeast(0.0)
        rest.screenOnCpuMah = (whole.screenOnCpuMah - parts.sumOf { it.screenOnCpuMah }).coerceAtLeast(0.0)
        for ((name, value) in whole.components) {
            val left = if (name == "cpu" && uidCpuMs > 0) value * rest.cpuMs / uidCpuMs else value
            if (left > 0) rest.components[name] = left
        }
        for (state in states) {
            val given = parts.sumOf { it.state(state) }
            rest.stateMah[state] = (whole.state(state) - given).coerceAtLeast(0.0)
            val components = LinkedHashMap(whole.stateComponents[state].orEmpty())
            components.computeIfPresent("cpu") { _, value -> (value - given).coerceAtLeast(0.0) }
            if (components.isNotEmpty()) rest.stateComponents[state] = components
        }
        rest.stateMs += whole.stateMs
        rest.hits += uidHits
        rest.label = (SystemUids[uid] ?: "uid $uid") + tr(" · 未归属到包", " · unattributed")
        if (rest.totalMah > MIN_MAH) report.apps += rest
    }

    private fun AppUsage.setCpu(processes: Map<String, Long>, total: Long) {
        processes.entries.sortedByDescending { it.value }.forEach { processCpuMs[it.key] = it.value }
        cpuMs = processes.values.sum()
        uidCpuMs = total
    }

    private fun readBluetoothScans() {
        var inCounts = false
        for (line in lines(Query.BluetoothScan)) {
            if ("CallingPackage(Count)" in line) {
                inCounts = true
                continue
            }
            val proxy = ProxyScan.find(line.trim())
            if (proxy != null) {
                packageUids[proxy.groupValues[2]]?.let { report.statsOf(it).proxyScans += shortTime(proxy.groupValues[1]) }
            } else if (inCounts) {
                val m = ScanCount.find(line) ?: continue
                packageUids[m.groupValues[1]]?.let { report.statsOf(it).managedScans += m.groupValues[2].toInt() }
            }
        }
    }

    private val frozenPids = hashSetOf<Int>()

    private fun readGreezer() {
        for (line in lines(Query.Greezer)) {
            if (line.startsWith("Frozen processes")) {
                Number.findAll(line).mapTo(frozenPids) { it.value.toInt() }
                system.frozenNow = frozenPids.size
                continue
            }
            val m = GreezeLine.find(line) ?: continue
            val time = shortTime(m.groupValues[1])
            if (system.freezeLogFrom.isEmpty()) system.freezeLogFrom = time
            system.freezeLogTo = time
            readGreezeEvent(m.groupValues[2].trim(), time)
        }
    }

    private fun readGreezeEvent(event: String, time: String) {
        fun uids(text: String) = Number.findAll(text).map { it.value.toInt() }
        Freeze.find(event)?.let { return freeze(it.groupValues[1].toInt(), reason(it.groupValues[2], FreezeReasons), time) }
        Thaw.find(event)?.let { return thaw(it.groupValues[1].toInt(), reason(it.groupValues[2], ThawReasons), time) }
        SceneFreeze.find(event)?.let { m ->
            val scene = m.groupValues[1]
            val text = if (scene == "LM") tr("启动应用时冻结", "Frozen during app launch") else tr("场景冻结（${scene.substring(3)}）", "Scene freeze (${scene.substring(3)})")
            return uids(m.groupValues[2]).forEach { freeze(it, text, time) }
        }
        SceneThaw.find(event)?.let { m ->
            val text = if (m.groupValues[1] == "LM") tr("启动结束", "Launch finished") else tr("场景结束", "Scene ended")
            return uids(m.groupValues[3]).forEach { thaw(it, text, time) }
        }
        Died.find(event)?.let { report.statsOf(it.groupValues[1].toInt()).died++ }
    }

    private fun reason(text: String, names: List<Pair<String, String>>): String {
        val raw = text.trim()
        val name = names.firstOrNull { it.first in raw.lowercase(Locale.ROOT) }?.second ?: return raw
        return tr("$name（$raw）", "$name ($raw)")
    }

    private fun freeze(uid: Int, reason: String, time: String) = report.statsOf(uid).run {
        frozen++
        freezeReasons.bump(reason)
        log(tr("$time 冻结：$reason", "$time Frozen: $reason"))
    }

    private fun thaw(uid: Int, reason: String, time: String) = report.statsOf(uid).run {
        thawed++
        thawReasons.bump(reason)
        system.thawReasons.bump(reason)
        log(tr("$time 解冻：$reason", "$time Unfrozen: $reason"))
    }

    private fun readProcesses() = lines(Query.Lru).mapNotNull { line ->
        val (state, pid, name, uid) = LruLine.find(line)?.destructured ?: return@mapNotNull null
        Process(pid.toInt(), parseUid(uid), name, state, pid.toInt() in frozenPids)
    }

    private fun uidIn(user: Int, pkg: String) = packageUids[pkg]?.let { user * USER_UIDS + it % USER_UIDS }

    private fun readServices(): List<Service> {
        val services = mutableListOf<Service>()
        for (line in lines(Query.Services)) {
            val header = ServiceLine.find(line)
            if (header != null) {
                val (user, pkg, cls, caller) = header.destructured
                services += Service(pkg, cls, uidIn(user.toInt(), pkg) ?: -1, caller = caller)
                continue
            }
            val service = services.lastOrNull() ?: continue
            val process = ServiceProcess.find(line)
            val foreground = ServiceForeground.find(line)
            val caller = ServiceCaller.find(line)
            when {
                process != null -> service.uid = parseUid(process.groupValues[1])
                foreground != null -> {
                    val types = foreground.groupValues[1].toUInt(16).toInt()
                    service.foreground = true
                    service.types = (ServiceTypes.filterIndexed { i, _ -> types and (1 shl i) != 0 } +
                        listOfNotNull(tr("特殊用途", "special use").takeIf { types and SPECIAL_USE != 0 })).joinToString(tr("、", ", "))
                }
                caller != null -> if (service.caller.isEmpty()) service.caller = caller.groupValues[1]
                else -> ServiceClient.find(line)?.let { if (it.groupValues[1] !in service.clients) service.clients += it.groupValues[1] }
            }
        }
        return services
    }

    private fun pick(pkg: String?, candidates: List<AppUsage>) =
        candidates.firstOrNull { !it.unattributed && pkg in it.packages } ?: candidates.firstOrNull { it.unattributed } ?: candidates[0]

    private fun readNotifications() {
        val channels = hashMapOf<String, MutableMap<String, PushChannel>>()
        val off = hashSetOf<Pair<Int, String>>()
        for (line in lines(Query.Notifications)) {
            val m = PushChannelLine.find(line)
            if (m == null) {
                AppSettings.find(line)?.let { if (it.groupValues[3] == "NONE") off += it.groupValues[2].toInt() to it.groupValues[1] }
            } else if ("mDeleted=true" !in line) {
                val (pkg, id, name, importance) = m.destructured
                channels.getOrPut(pkg) { linkedMapOf() }
                    .putIfAbsent(id, PushChannel(id, name.trim().replace("...", "…"), importance.toInt()))
            }
        }
        for (app in report.apps.filter { !it.unattributed }) {
            app.packages.forEach { app.pushChannels += channels[it]?.values.orEmpty() }
            app.notificationsOff = app.packages.size == 1 && (app.uid to app.packages[0]) in off
        }
    }

    private fun shortTime(text: String) = if (text.length < 19) text else text.substring(5, 10) + " " + text.substring(11, 19)
}

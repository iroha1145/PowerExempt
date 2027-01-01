package local.powerexempt.data

/** 应用被系统记录到的一个进程。 */
class Process(val pid: Int, val uid: Int, val name: String, val state: String, val frozen: Boolean)

class Service(
    val pkg: String,
    val cls: String,
    var uid: Int = -1,
    var types: String = "",
    var caller: String = "",
    var foreground: Boolean = false,
    val clients: MutableList<String> = mutableListOf(),
)

/** 小米推送建立的通知渠道。[importance] 为 0 表示已关。 */
class PushChannel(val id: String, val name: String, val importance: Int)

/** 有名称、时长和次数的一项：唤醒原因、唤醒锁、后台任务。 */
class Wake(val name: String, val timeMs: Long, val count: Int)

/** 一类闹钟。[next] 到 [window] 是还在排队的，[served] 和 [lastAgo] 是开机以来已经响过的。 */
class Alarm(val name: String, val wakes: Boolean) {
    var pending = 0
    var next: Long? = null
    var repeat = 0L
    var window = 0L
    var served = 0
    var lastAgo: Long? = null
}

/** 一份流量。单位是字节，[radioMs] 是移动网络保持活跃的时长。 */
class Traffic {
    var mobileBytes = 0L
    var wifiBytes = 0L
    var mobileBgBytes = 0L
    var wifiBgBytes = 0L
    var mobilePackets = 0L
    var radioMs = 0L
    var radioCount = 0
    var mobileWakeups = 0
    var wifiWakeups = 0

    val bytes get() = mobileBytes + wifiBytes
    val wakeups get() = mobileWakeups + wifiWakeups
}

/** 用过的一种硬件。 */
class Hardware(val name: String, val timeMs: Long, val count: Int?)

/** 按 UID 统计的活动，共用 UID 的包看到的是同一份。 */
class UidStats {
    var wakeups = 0
    val alarms = linkedMapOf<String, Int>()

    var scanCount = 0
    var scanMs = 0L
    var scanBgMs = 0L
    var scanResults = 0
    val proxyScans = mutableListOf<String>()
    var managedScans = 0

    val traffic = Traffic()
    val hardware = mutableListOf<Hardware>()

    /** 持有唤醒锁的时长，几个锁同时持有只算一次；[wakelocks] 是分开的明细。 */
    var wakelockMs = 0L
    var wakelockBgMs = 0L
    val wakelocks = mutableListOf<Wake>()
    val jobs = mutableListOf<Wake>()

    var frozen = 0
    var thawed = 0
    var died = 0
    val freezeReasons = linkedMapOf<String, Int>()
    val thawReasons = linkedMapOf<String, Int>()
    val recent = ArrayDeque<String>()

    fun log(line: String) {
        recent.addFirst(line)
        if (recent.size > 10) recent.removeLast()
    }
}

class SystemStats {
    var dischargeMah = 0.0
    var screenOffMah = 0.0
    var screenDozeMah = 0.0
    var lightDozeMah = 0.0
    var deepDozeMah = 0.0
    var dischargePercent = 0
    var deepIdleMs = 0L
    var deepIdleCount = 0
    var lightIdleMs = 0L
    var powerSaveMs = 0L
    var wakelockMs = 0L
    val traffic = Traffic()

    /** 五档时长，从低到高：屏幕亮度、移动信号、Wi-Fi 信号。没有这项数据时为空。 */
    var brightnessMs = emptyList<Long>()
    var signalMs = emptyList<Long>()
    var wifiSignalMs = emptyList<Long>()

    val components = linkedMapOf<String, Double>()
    var unallocated = 0.0
    /** 系统没给 CPU 耗电，[components] 里的 CPU 是应用自己按功耗表算的。 */
    var cpuEstimated = false
    /** 系统没有给出估算的主要部件，耗电都落在 [unallocated] 里。有的手机连 CPU 都不给。 */
    val missingComponents get() = if (components.isEmpty() || unallocated < 0.5) emptyList() else listOf("cpu", "mobile_radio", "wifi").filter { it !in components }

    /** 各应用的耗电分不分亮屏和熄屏。安卓 15 初版及更早的系统不分，这时 [AppUsage.screenOffMah] 没有意义。 */
    var hasScreenSplit = false
    val wakeReasons = mutableListOf<Wake>()
    val kernelWakelocks = mutableListOf<Wake>()

    /** 系统把蓝牙耗电近乎平均地分给了各应用，这时单个应用的蓝牙数值没有意义。 */
    var bluetoothShared = false
    var bluetoothSharedCount = 0
    var bluetoothSharedMah = 0.0

    var hasSmartPower = false
    var freezeLogFrom = ""
    var freezeLogTo = ""
    // 只有确实读到进程名单才能判断「当前冻结 0 个」。其他系统可能没有小米的服务。
    var frozenNow: Int? = null
    val hasFreezeData get() = frozenNow != null || freezeLogFrom.isNotEmpty()
    val thawReasons = linkedMapOf<String, Int>()
    val idleSettings = linkedMapOf<String, Long>()
}

enum class RunState(private val zh: String, private val en: String) {
    Stopped("未运行", "Not running"), Foreground("前台", "Foreground"), ForegroundService("前台服务", "Foreground service"), Frozen("已冻结", "Frozen"), Background("后台运行", "Background"), Cached("缓存", "Cached");

    val label get() = tr(zh, en)
}

/** 列表里的一项：一个 UID，或共用 UID 时的一个包。 */
class AppUsage(val uid: Int, val stats: UidStats) {
    val packages = mutableListOf<String>()
    var label = ""
    var thirdParty = false

    var totalMah = 0.0
    var screenOffMah = 0.0
    var screenOffCpuMah = 0.0
    /** 估算的 CPU 里分不出前后台的部分，都是亮屏时用的。 */
    var screenOnCpuMah = 0.0
    val components = linkedMapOf<String, Double>()
    val stateMah = hashMapOf<String, Double>()
    val stateComponents = linkedMapOf<String, MutableMap<String, Double>>()
    val stateMs = linkedMapOf<String, Long>()
    var raw = ""

    val hits = mutableListOf<TagHit>()
    val buckets = linkedMapOf<String, Int>()

    /** 共用这个 UID 的包数。大于 1 时耗电按进程 CPU 时间估算，[whole] 是整个 UID 的数据。 */
    var sharedBy = 0
    var whole: AppUsage? = null
    var unattributed = false
    val processCpuMs = linkedMapOf<String, Long>()
    var cpuMs = 0L
    var uidCpuMs = 0L
    val alarms = mutableListOf<Alarm>()

    val processes = mutableListOf<Process>()
    val services = mutableListOf<Service>()
    val pushChannels = mutableListOf<PushChannel>()
    var notificationsOff = false

    val key get() = "$uid/" + if (unattributed) "*" else packages.firstOrNull().orEmpty()
    val estimated get() = whole != null
    val ownsUidStats get() = sharedBy <= 1 || unattributed
    val wakeups get() = if (ownsUidStats) stats.wakeups else 0
    val foregroundMah get() = state("fg")
    val backgroundMah get() = state("bg") + state("fgs") + state("cached")

    /** 总数减去前后台。系统只给三位有效数字，差额不到总数的 1% 时多半是舍入的零头，只认确实没分前后台的部件（屏幕）那么多。 */
    val otherMah: Double
        get() {
            val left = (totalMah - foregroundMah - backgroundMah).coerceAtLeast(0.0)
            if (left >= totalMah * 0.01) return left
            return minOf(left, components.filterKeys { name -> stateComponents.values.none { name in it } }.values.sum())
        }

    /** [otherMah] 是什么：通常只有屏幕；含估算的亮屏 CPU 时叫“亮屏”；系统没说清楚的不猜。 */
    val otherLabel: String
        get() {
            val screen = components["screen"] ?: 0.0
            return when {
                otherMah <= 0 -> tr("屏幕", "Screen")
                otherMah - screen - screenOnCpuMah > totalMah * 0.01 -> if (screen > 0) tr("屏幕等", "Screen etc.") else tr("未拆分", "Not split")
                screenOnCpuMah > 0 -> tr("亮屏", "Screen on")
                screen > 0 -> tr("屏幕", "Screen")
                else -> tr("未拆分", "Not split")
            }
        }

    val foregroundServices get() = services.count { it.foreground }
    val tags get() = hits.map { it.tag }.distinct()
    val exemption: TagLevel?
        get() = listOf(TagLevel.Strong, TagLevel.Partial).firstOrNull { level -> hits.any { it.tag.level == level } }
    val exempt get() = exemption != null
    val bluetoothMah get() = components["bluetooth"] ?: 0.0
    val backgroundComponents: Map<String, Double>
        get() = linkedMapOf<String, Double>().also { sum ->
            for (state in listOf("bg", "fgs", "cached")) stateComponents[state]?.forEach { (name, mah) -> sum.merge(name, mah, Double::plus) }
        }

    fun state(name: String) = stateMah[name] ?: 0.0

    val runState: RunState
        get() = when {
            processes.isEmpty() -> RunState.Stopped
            processes.any { it.state == "TOP" || it.state == "TPSL" } -> RunState.Foreground
            foregroundServices > 0 -> RunState.ForegroundService
            processes.all { it.frozen } -> RunState.Frozen
            processes.any { it.state !in CachedStates } -> RunState.Background
            else -> RunState.Cached
        }

    private companion object {
        val CachedStates = setOf("CAC", "CACC", "CRE", "CEM")
    }
}

class Report {
    val apps = mutableListOf<AppUsage>()
    val system = SystemStats()
    val uidStats = hashMapOf<Int, UidStats>()
    val uidNames = hashMapOf<Int, String>()
    var capacityMah = 0.0
    /** 电量计学到的满充容量。没给就是空；和系统的估算容量一毫安不差时，分不清是真学到的还是照抄的，也当没有。 */
    var fullMah: Double? = null
    var drainMah = 0.0
    var batteryMs = 0L
    var screenOffMs = 0L
    /** 统计从什么时候开始。[startLevel] 是那时的电量，不确定时为空。 */
    var startedAt = 0L
    var startLevel: Int? = null
    /** 是不是拔下充电器时清零的。门槛因系统而异：小米 18 Fold 实测 80%（25 次清零都在 80% 以上，77% 以下拔线都没清），Pixel 10 Pro 也是 80%，安卓源码默认 90%。更低就是手动或别的工具清的。 */
    val sinceUnplugged get() = (startLevel ?: 0) >= 80
    val warnings = mutableListOf<String>()

    val share get() = if (capacityMah > 0) drainMah / capacityMah else 0.0
    val backgroundMah get() = apps.sumOf { it.backgroundMah }
    val exemptCount get() = apps.count { it.exempt }

    fun statsOf(uid: Int) = uidStats.getOrPut(uid) { UidStats() }
    fun nameOf(uid: Int) = uidNames[uid] ?: uidText(uid)
}

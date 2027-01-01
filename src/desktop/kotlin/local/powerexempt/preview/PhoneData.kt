package local.powerexempt.preview

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File
import local.powerexempt.data.Battery
import local.powerexempt.data.Lang
import local.powerexempt.data.Parser
import local.powerexempt.data.Query
import local.powerexempt.data.count
import local.powerexempt.data.duration
import local.powerexempt.data.mah
import local.powerexempt.data.parseProcesses
import local.powerexempt.data.parseTimeline
import local.powerexempt.ui.Extra
import local.powerexempt.ui.Problem
import local.powerexempt.ui.Source
import local.powerexempt.ui.Way

/** 从手机拉下来的命令输出，一条命令一个文件。没有应用名和图标，用包名代替。 */
class PhoneData(folder: File) : Source {
    private val output = Query.entries.associateWith { query -> File(folder, "${query.name}.txt").takeIf { it.exists() }?.readLines().orEmpty() }
    override val report = Parser(output) { it }.parse()
    override val icons = emptyMap<String, ImageBitmap>()
    override val busy: String? = null
    override val problem: Problem? = null
    override val timeline = parseTimeline(output.getValue(Query.History))
    override val processLog = parseProcesses(report, output.getValue(Query.ProcessLog), output.getValue(Query.Memory))
    override val battery = lastBattery(File(folder, "../原始/电池历史.txt"))
    override val loading = emptySet<Extra>()
    override fun refresh() = Unit
    override fun use(way: Way) = Unit
    override fun load(extra: Extra) = Unit
    override fun copy(text: String) = Unit
}

/** 历史里最后一次写下的温度、电压等，当作拉数据那一刻的读数。实时电流和循环次数历史里没有。 */
private fun lastBattery(history: File): Battery? {
    if (!history.exists()) return null
    val last = hashMapOf<String, String>()
    val token = Regex("""(?:^| )(temp|volt|charge|status|plug|health)=(\S+)""")
    history.forEachLine { line -> if (" 0" in line || " 1" in line) token.findAll(line.replace(Regex("\"[^\"]*\""), "")).forEach { last[it.groupValues[1]] = it.groupValues[2] } }
    return Battery(
        (last["temp"] ?: return null).toInt() / 10f, last["volt"]?.let { it.toInt() / 1000f }, last["charge"]?.toDouble(),
        status = last["status"].orEmpty(), plug = last["plug"] ?: "none", health = last["health"] ?: "good",
    )
}

/** 打印真机数据解析出了什么，用来发现格式对不上的地方。用法：java … PhoneDataKt <输出目录> */
fun main(args: Array<String>) {
    Lang.pinned = false
    val data = PhoneData(File(args[0]))
    val report = data.report
    val system = report.system
    println("警告 ${report.warnings}")
    println("容量 ${mah(report.capacityMah)} 已用 ${mah(report.drainMah)}，拔电电量 ${report.startLevel}，时长 ${duration(report.batteryMs)}，熄屏 ${duration(report.screenOffMs)}")
    println("应用 ${report.apps.size}，合计 ${mah(report.apps.sumOf { it.totalMah })}，后台 ${mah(report.apps.sumOf { it.backgroundMah })}，熄屏 ${mah(report.apps.sumOf { it.screenOffMah })}")
    println("部件 ${system.components.mapValues { mah(it.value) }}")
    println("休眠 浅 ${duration(system.lightIdleMs)} 深 ${duration(system.deepIdleMs)}；熄屏放电 ${mah(system.screenOffMah)}；唤醒原因 ${system.wakeReasons.size}；内核锁 ${system.kernelWakelocks.size}；Doze 设置 ${system.idleSettings.size}")
    println("标签 ${report.apps.flatMap { it.tags }.groupingBy { it.name }.eachCount()}")
    println("进程中的应用 ${report.apps.count { it.processes.isNotEmpty() }}，有服务 ${report.apps.count { it.services.isNotEmpty() }}，有闹钟 ${report.apps.count { it.alarms.isNotEmpty() }}，冻结过 ${report.uidStats.values.count { it.frozen > 0 }}")
    for (app in report.apps.sortedByDescending { it.totalMah }.take(12)) {
        println("  ${app.label} uid=${app.uid} 总 ${mah(app.totalMah)} 前 ${mah(app.foregroundMah)} 其他 ${mah(app.otherMah)} 后 ${mah(app.backgroundMah)} 熄屏 ${mah(app.screenOffMah)} 唤醒 ${count(app.wakeups)} 标签 ${app.tags.map { it.name }}")
    }
    data.timeline.let { t -> println("时间线 " + if (t == null) "无" else "${duration(t.range.ms)} 电量点 ${t.levels.size} 亮屏 ${t.screen.size} 熄屏醒着 ${t.awakeOff.size} 插电 ${t.plugged.size} 唤醒 ${t.wakes.size} 长锁 ${t.wakelocks.size}") }
    println("进程日志 应用 ${data.processLog.byUid.size}，事件 ${data.processLog.byUid.values.sumOf { it.size }}，内存 ${data.processLog.memoryKb.size}；原因 " + data.processLog.byUid.values.flatten().groupingBy { (if (it.started) "启:" else "止:") + it.reason }.eachCount().entries.sortedByDescending { it.value }.take(25).joinToString { "${it.key}=${it.value}" })
}

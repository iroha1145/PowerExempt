package local.powerexempt.data

/** 进程的一次启动或结束。[reason] 是译好的启动方式或结束原因，[detail] 是被启动的组件。 */
class ProcessEvent(val time: Long, val process: String, val started: Boolean, val reason: String, val detail: String = "")

/** 系统事件日志里的进程启停，加上此刻各进程占的内存。日志是循环覆盖的，[from] 是还留着的最早一条。 */
class ProcessLog(val from: Long, val byUid: Map<Int, List<ProcessEvent>>, val memoryKb: Map<Int, Long>)

private val EventLine = Regex("""^\s*(\d+)\.(\d{3})\s+\d+\s+\d+\s+\w\s+(\w+)\s*:\s*\[(.*)\]\s*$""")
private val FirstTime = Regex("""^\s*(\d+)\.(\d{3})\s""")

private val StartReasons = mapOf(
    "activity" to "打开界面", "top-activity" to "打开界面", "next-top-activity" to "打开界面", "prestart-top-activity" to "提前准备界面",
    "bound-service" to "服务被绑定", "started-service" to "服务被启动", "service" to "服务被启动", "broadcast" to "收到广播",
    "content provider" to "数据接口被读取", "backup" to "备份", "restart" to "被系统重启", "fastrestart" to "快速重启", "preloaded" to "预加载",
)
private val EndReasons = listOf(
    "swipeupclean" to "上滑清理", "lockscreenclean" to "锁屏清理", "autoidlekill" to "空闲清理", "optimizationclean" to "系统优化清理",
    "killduetopackageupdate" to "应用更新", "sync transaction while" to "冻结期同步调用", "nirvana" to "缓存回收", "cch-empty" to "空缓存回收",
    "isolated not needed" to "隔离进程用完", "empty #" to "空进程太多", "cached #" to "缓存进程太多", "too many background" to "后台进程太多",
    "from process" to "被其他进程结束", "from pid" to "被其他进程结束", "umms" to "系统内存管理", "lowmemory" to "内存不足回收",
    "excessive cpu" to "后台占用 CPU 过多", "remove task" to "任务被移除", "depends on provider" to "依赖的进程结束了",
    "user request" to "用户结束", "anr" to "无响应", "crash" to "崩溃",
)

/** 原因里常带着包名，“anr”“crash”这种短词要整词才算，免得把 com.tianrun 认成无响应。 */
internal fun endReason(text: String): String {
    val raw = text.lowercase()
    val words = raw.split(Regex("\\s+")).filter { '.' !in it }.flatMap { it.split(Regex("[^a-z]+")) }
    return EndReasons.firstOrNull { (key, _) -> if (key == "anr" || key == "crash") key in words else key in raw }?.second ?: text
}

/** 解析事件日志和 dumpsys meminfo -c。结束记录里没有 UID，按进程号找它的启动记录，找不到再按进程名问 [uidOf]（主用户的 UID）。 */
internal fun parseProcessLog(events: List<String>, memory: List<String>, uidOf: (String) -> Int?): ProcessLog {
    val byUid = hashMapOf<Int, MutableList<ProcessEvent>>()
    val uids = hashMapOf<String, Int>()
    // 被系统结束时先有 am_kill（带原因），紧接着是 am_proc_died。
    val killed = hashMapOf<String, String>()
    var from = 0L
    for (line in events) {
        if (from == 0L) FirstTime.find(line)?.let { from = it.groupValues[1].toLong() * 1000 + it.groupValues[2].toLong() }
        val m = EventLine.find(line) ?: continue
        val time = m.groupValues[1].toLong() * 1000 + m.groupValues[2].toLong()
        val f = m.groupValues[4].split(",")
        if (f.size < 4) continue
        when (m.groupValues[3]) {
            "am_proc_start" -> {
                val uid = f[2].toIntOrNull() ?: continue
                uids[f[1]] = uid
                val type = f.getOrElse(4) { "" }
                val component = f.drop(5).joinToString(",").removeSurrounding("{", "}")
                byUid.getOrPut(uid) { mutableListOf() } += ProcessEvent(time, f[3], true, StartReasons[type.lowercase().removePrefix("next-")] ?: type, component)
            }
            "am_kill" -> killed[f[1]] = f.drop(4).let { if (it.size > 1 && it.last().toLongOrNull() != null) it.dropLast(1) else it }.joinToString(",")
            "am_proc_died" -> {
                val uid = uids.remove(f[1]) ?: uidOf(f[2])?.let { it + (f[0].toIntOrNull() ?: 0) * USER_UIDS } ?: continue
                byUid.getOrPut(uid) { mutableListOf() } += ProcessEvent(time, f[2], false, killed.remove(f[1])?.let(::endReason) ?: "没有记录原因")
            }
        }
    }
    val memoryKb = hashMapOf<Int, Long>()
    for (line in memory) {
        val f = line.split(",")
        if (f[0] == "proc" && f.size >= 5) memoryKb[f[3].toIntOrNull() ?: continue] = f[4].toLongOrNull() ?: continue
    }
    return ProcessLog(from, byUid.mapValues { it.value.sortedByDescending { event -> event.time } }, memoryKb)
}

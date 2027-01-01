package local.powerexempt.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun mah(value: Double): String = when {
    value == 0.0 -> "0"
    value >= 1000 -> String.format(Locale.ROOT, "%,.0f", value)
    value >= 100 -> String.format(Locale.ROOT, "%.0f", value)
    value >= 1 -> String.format(Locale.ROOT, "%.1f", value)
    else -> String.format(Locale.ROOT, "%.2f", value)
}

fun percent(part: Double, whole: Double): String {
    if (whole <= 0 || part <= 0) return "0%"
    val value = part * 100 / whole
    return String.format(Locale.ROOT, if (value >= 10) "%.0f%%" else "%.1f%%", value)
}

fun count(value: Int): String = String.format(Locale.ROOT, "%,d", value)

/** 平均电流，单位 mA。不满 10 分钟时，电量计的误差可能比用掉的还多，不给数字。 */
fun averageMa(used: Double, ms: Long) = if (ms >= 10 * 60_000L) mah(used.coerceAtLeast(0.0) / (ms / 3_600_000.0)) else NONE

/** 没有数字可给。 */
const val NONE = "—"

fun duration(ms: Long): String {
    if (ms in 1..999) return tr("< 1 秒", "< 1 sec")
    val minutes = ms / 60_000
    return when {
        minutes < 1 -> tr("${ms / 1000} 秒", "${ms / 1000} sec")
        minutes < 60 -> tr("$minutes 分钟", "$minutes min")
        minutes % 60 == 0L -> tr("${minutes / 60} 小时", "${minutes / 60} hr")
        else -> tr("${minutes / 60} 小时 ${minutes % 60} 分", "${minutes / 60} hr ${minutes % 60} min")
    }
}

/** 一小时以内保留一位小数，用在 CPU 时间、扫描时长这类短时长上。 */
fun fineDuration(ms: Long): String = when {
    ms <= 0 -> tr("0 秒", "0 sec")
    ms < 100 -> tr("< 0.1 秒", "< 0.1 sec")
    ms >= 3_600_000 -> duration(ms)
    ms >= 60_000 -> String.format(Locale.ROOT, tr("%.1f 分钟", "%.1f min"), ms / 60_000.0)
    else -> String.format(Locale.ROOT, tr("%.1f 秒", "%.1f sec"), ms / 1000.0)
}

fun uidText(uid: Int) = if (uid in 10_000 until 20_000) "u0a${uid - 10_000}" else "uid $uid"

fun bucketName(bucket: Int) = when (bucket) {
    5 -> tr("豁免", "Exempt")
    10 -> tr("活跃", "Active")
    20 -> tr("工作集", "Working set")
    30 -> tr("常用", "Frequent")
    40 -> tr("极少使用", "Rare")
    45 -> tr("受限", "Restricted")
    50 -> tr("从不", "Never")
    else -> bucket.toString()
}

fun componentName(name: String) = when (name) {
    "screen" -> tr("屏幕", "Screen")
    "cpu" -> "CPU"
    "mobile_radio" -> tr("移动网络", "Mobile network")
    "bluetooth" -> tr("蓝牙", "Bluetooth")
    "wifi" -> "Wi-Fi"
    "gnss" -> "GPS"
    "camera" -> tr("相机", "Camera")
    "flashlight" -> tr("手电筒", "Flashlight")
    "system_services" -> tr("系统服务", "System services")
    "audio" -> tr("音频", "Audio")
    "video" -> tr("视频", "Video")
    "wakelock" -> tr("唤醒锁", "Wakelocks")
    "sensors" -> tr("传感器", "Sensors")
    "ambient_display" -> tr("熄屏显示", "Always-on display")
    "phone" -> tr("语音通话", "Phone calls")
    "idle" -> tr("待机", "Idle")
    "memory" -> tr("内存", "Memory")
    else -> name
}

fun processStateName(state: String) = when (state) {
    "CAC", "CACC", "CRE", "CEM" -> tr("缓存", "Cached")
    "FGS" -> tr("前台服务", "Foreground service")
    "HVY" -> tr("重量级", "Heavyweight")
    "PER", "PERU" -> tr("系统常驻", "Persistent")
    "SVC" -> tr("后台服务", "Background service")
    "TOP" -> tr("前台界面", "Foreground app")
    "BFGS" -> tr("被前台服务绑定", "Bound to a foreground service")
    "BKUP" -> tr("备份中", "Backing up")
    "BTOP" -> tr("被前台应用绑定", "Bound to the foreground app")
    "HOME" -> tr("桌面", "Home screen")
    "IMPB" -> tr("重要后台", "Important background")
    "IMPF" -> tr("重要前台", "Important foreground")
    "LAST" -> tr("上一个应用", "Previous app")
    "RCVR" -> tr("处理广播", "Handling a broadcast")
    "TPSL" -> tr("前台（熄屏）", "Foreground (screen off)")
    "TRNB" -> tr("临时后台", "Transient background")
    else -> state
}

/** 每次现取，换了语言就跟着换。 */
val ProcessStates get() = listOf("fg" to tr("前台", "Foreground"), "fgs" to tr("前台服务", "Foreground service"), "bg" to tr("后台", "Background"), "cached" to tr("缓存", "Cached"))

fun bytes(value: Long): String = when {
    value >= 1L shl 30 -> String.format(Locale.ROOT, "%.2f GB", value / 1073741824.0)
    value >= 10L shl 20 -> String.format(Locale.ROOT, "%.0f MB", value / 1048576.0)
    value >= 1L shl 20 -> String.format(Locale.ROOT, "%.1f MB", value / 1048576.0)
    value > 0 -> String.format(Locale.ROOT, "%,d KB", (value / 1024).coerceAtLeast(1))
    else -> "0"
}

/** 跨度超过一天时写上日期，免得分不清是哪天的钟点。 */
fun clockIn(time: Long, span: Span): String = if (span.ms > DAY_MS) SimpleDateFormat(tr("d 日 HH:mm", "MMM d, HH:mm"), dateLocale()).format(Date(time)) else clock(time)

private const val DAY_MS = 86_400_000L

/** 英文的月份要按英文来写，ROOT 在有的系统上只给 M01 这样的代号。中文的写法里没有月份名，照旧。 */
private fun dateLocale() = if (Lang.english) Locale.ENGLISH else Locale.ROOT

/** 今天的只写钟点，别的日子带上日期。 */
fun clockSince(time: Long, now: Long = System.currentTimeMillis()): String {
    val day = SimpleDateFormat(tr("M 月 d 日", "MMM d"), dateLocale())
    return if (day.format(Date(time)) == day.format(Date(now))) clock(time) else tr("${day.format(Date(time))} ${clock(time)}", "${day.format(Date(time))}, ${clock(time)}")
}

fun clock(time: Long): String = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(time))

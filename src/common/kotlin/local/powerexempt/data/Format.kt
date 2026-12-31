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
    if (ms in 1..999) return "< 1 秒"
    val minutes = ms / 60_000
    return when {
        minutes < 1 -> "${ms / 1000} 秒"
        minutes < 60 -> "$minutes 分钟"
        minutes % 60 == 0L -> "${minutes / 60} 小时"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分"
    }
}

/** 一小时以内保留一位小数，用在 CPU 时间、扫描时长这类短时长上。 */
fun fineDuration(ms: Long): String = when {
    ms <= 0 -> "0 秒"
    ms < 100 -> "< 0.1 秒"
    ms >= 3_600_000 -> duration(ms)
    ms >= 60_000 -> String.format(Locale.ROOT, "%.1f 分钟", ms / 60_000.0)
    else -> String.format(Locale.ROOT, "%.1f 秒", ms / 1000.0)
}

fun uidText(uid: Int) = if (uid in 10_000 until 20_000) "u0a${uid - 10_000}" else "uid $uid"

fun bucketName(bucket: Int) = when (bucket) {
    5 -> "豁免"
    10 -> "活跃"
    20 -> "工作集"
    30 -> "常用"
    40 -> "极少使用"
    45 -> "受限"
    50 -> "从不"
    else -> bucket.toString()
}

fun componentName(name: String) = when (name) {
    "screen" -> "屏幕"
    "cpu" -> "CPU"
    "mobile_radio" -> "移动网络"
    "bluetooth" -> "蓝牙"
    "wifi" -> "Wi-Fi"
    "gnss" -> "GPS"
    "camera" -> "相机"
    "flashlight" -> "手电筒"
    "system_services" -> "系统服务"
    "audio" -> "音频"
    "video" -> "视频"
    "wakelock" -> "唤醒锁"
    "sensors" -> "传感器"
    "ambient_display" -> "熄屏显示"
    "phone" -> "语音通话"
    "idle" -> "待机"
    "memory" -> "内存"
    else -> name
}

fun processStateName(state: String) = when (state) {
    "CAC", "CACC", "CRE", "CEM" -> "缓存"
    "FGS" -> "前台服务"
    "HVY" -> "重量级"
    "PER", "PERU" -> "系统常驻"
    "SVC" -> "后台服务"
    "TOP" -> "前台界面"
    "BFGS" -> "被前台服务绑定"
    "BKUP" -> "备份中"
    "BTOP" -> "被前台应用绑定"
    "HOME" -> "桌面"
    "IMPB" -> "重要后台"
    "IMPF" -> "重要前台"
    "LAST" -> "上一个应用"
    "RCVR" -> "处理广播"
    "TPSL" -> "前台（熄屏）"
    "TRNB" -> "临时后台"
    else -> state
}

val ProcessStates = listOf("fg" to "前台", "fgs" to "前台服务", "bg" to "后台", "cached" to "缓存")

fun bytes(value: Long): String = when {
    value >= 1L shl 30 -> String.format(Locale.ROOT, "%.2f GB", value / 1073741824.0)
    value >= 10L shl 20 -> String.format(Locale.ROOT, "%.0f MB", value / 1048576.0)
    value >= 1L shl 20 -> String.format(Locale.ROOT, "%.1f MB", value / 1048576.0)
    value > 0 -> String.format(Locale.ROOT, "%,d KB", (value / 1024).coerceAtLeast(1))
    else -> "0"
}

/** 跨度超过一天时写上日期，免得分不清是哪天的钟点。 */
fun clockIn(time: Long, span: Span): String = if (span.ms > DAY_MS) SimpleDateFormat("d 日 HH:mm", Locale.ROOT).format(Date(time)) else clock(time)

private const val DAY_MS = 86_400_000L

/** 今天的只写钟点，别的日子带上日期。 */
fun clockSince(time: Long, now: Long = System.currentTimeMillis()): String {
    val day = SimpleDateFormat("M 月 d 日", Locale.ROOT)
    return if (day.format(Date(time)) == day.format(Date(now))) clock(time) else "${day.format(Date(time))} ${clock(time)}"
}

fun clock(time: Long): String = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(time))

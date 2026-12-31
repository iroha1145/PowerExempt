package local.powerexempt.data

/** 详情页补充提示：左边标签，右边精简事实，不重复顶部已有读数。 */
class Reading(val aspect: String, val text: String)

private val BatchThaw = setOf("启动结束", "场景结束")

/** 冻结的场景结束时整批解冻，不是应用自己引起的。 */
fun hasBatchThaw(reasons: Map<String, Int>) = reasons.keys.any { it in BatchThaw }

/** 最常见的解冻原因：同一类的几种写法合起来算，批量解冻不算，并列第一时不挑。 */
fun mainThawReason(reasons: Map<String, Int>): String? {
    val counts = reasons.entries.filter { it.key !in BatchThaw }
        .groupingBy { it.key.substringBefore("（") }.fold(0) { sum, entry -> sum + entry.value }
    val most = counts.values.maxOrNull() ?: return null
    return counts.entries.filter { it.value == most }.singleOrNull()?.key
}

fun readings(app: AppUsage, report: Report): List<Reading> = buildList {
    val stats = app.stats
    val shared = if (app.ownsUidStats) "" else "${uidText(app.uid)} 共计："
    if (stats.wakeups > 0) {
        val every = if (report.batteryMs > 0 && stats.wakeups >= 2) {
            val gap = report.batteryMs / stats.wakeups
            if (gap < 1_000) " · 平均不到 1 秒一次" else " · 平均每 ${duration(gap)}一次"
        } else {
            ""
        }
        val all = report.uidStats.values.sumOf { it.wakeups }
        add(Reading("唤醒", "${shared}唤醒闹钟 ${count(stats.wakeups)} 次$every · 占全机 ${percent(stats.wakeups.toDouble(), all.toDouble())}"))
    }
    if (stats.thawed > 0) {
        val main = mainThawReason(stats.thawReasons)
        val why = if (main == null) "" else " · " + spaced((if (hasBatchThaw(stats.thawReasons)) "除批量解冻外，" else "") + "最多因为$main")
        add(Reading("冻结", "${shared}解冻 ${count(stats.thawed)} 次$why"))
    }
    val rules = app.tags.mapNotNull {
        when (it) {
            Tag.DozeSystem, Tag.DozeUser -> "Doze 白名单（熄屏不断网）"
            Tag.BackgroundRestricted -> "已限制后台运行"
            Tag.BucketRestricted -> "待机分组受限"
            Tag.DataRestricted -> "禁后台移动数据"
            else -> null
        }
    }.distinct()
    if (rules.isNotEmpty()) add(Reading("策略", rules.joinToString(" · ")))
    if (report.system.bluetoothShared && app.bluetoothMah > 0 && app.totalMah > 0 && app.bluetoothMah >= app.totalMah * 0.2) {
        val rest = app.totalMah - app.bluetoothMah
        add(Reading("蓝牙", if (rest > 0) "含系统均摊 ${mah(app.bluetoothMah)} mAh，扣除后 ${mah(rest)} mAh" else "系统均摊了 ${mah(app.bluetoothMah)} mAh，不少于总耗电，扣不出实际用量"))
    }
}

/** 按豁免程度把应用分成三组，各组后台用掉多少。均摊的蓝牙不是实际用量，要扣掉。 */
class ExemptGroup(val level: TagLevel?, val apps: Int, val backgroundMah: Double)

fun exemptGroups(report: Report): List<ExemptGroup> = listOf(TagLevel.Strong, TagLevel.Partial, null).map { level ->
    val apps = report.apps.filter { !it.unattributed && it.exemption == level && it.backgroundMah > 0 }
    ExemptGroup(level, apps.size, apps.sumOf { app -> app.backgroundMah - if (report.system.bluetoothShared) app.backgroundComponents["bluetooth"] ?: 0.0 else 0.0 })
}

private val Seams = Regex("(?<=\\p{IsHan})(?=[A-Za-z0-9])|(?<=[A-Za-z0-9])(?=\\p{IsHan})")

/** 汉字和字母数字之间补一个空格。 */
fun spaced(text: String) = text.replace(Seams, " ")

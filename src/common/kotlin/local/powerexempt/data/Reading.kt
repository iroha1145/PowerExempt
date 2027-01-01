package local.powerexempt.data

/** 详情页补充提示：左边标签，右边精简事实，不重复顶部已有读数。 */
class Reading(val aspect: String, val text: String)

/** 和 Parser 里写的一致，两种语言的都认：报告里的原因是按解析那一刻的语言写的。 */
private val BatchThaw = setOf("启动结束", "场景结束", "Launch finished", "Scene ended")

/** 冻结的场景结束时整批解冻，不是应用自己引起的。 */
fun hasBatchThaw(reasons: Map<String, Int>) = reasons.keys.any { it in BatchThaw }

/** 最常见的解冻原因：同一类的几种写法合起来算，批量解冻不算，并列第一时不挑。 */
fun mainThawReason(reasons: Map<String, Int>): String? {
    val counts = reasons.entries.filter { it.key !in BatchThaw }
        .groupingBy { it.key.substringBefore(tr("（", " (")) }.fold(0) { sum, entry -> sum + entry.value }
    val most = counts.values.maxOrNull() ?: return null
    return counts.entries.filter { it.value == most }.singleOrNull()?.key
}

fun readings(app: AppUsage, report: Report): List<Reading> = buildList {
    val stats = app.stats
    val shared = if (app.ownsUidStats) "" else tr("${uidText(app.uid)} 共计：", "${uidText(app.uid)} total: ")
    if (stats.wakeups > 0) {
        val every = if (report.batteryMs > 0 && stats.wakeups >= 2) {
            val gap = report.batteryMs / stats.wakeups
            if (gap < 1_000) tr(" · 平均不到 1 秒一次", " · more than once a second on average") else tr(" · 平均每 ${duration(gap)}一次", " · about every ${duration(gap)}")
        } else {
            ""
        }
        val all = report.uidStats.values.sumOf { it.wakeups }
        add(Reading(tr("唤醒", "Wakeups"), tr("${shared}唤醒闹钟 ${count(stats.wakeups)} 次$every · 占全机 ${percent(stats.wakeups.toDouble(), all.toDouble())}", "${shared}${count(stats.wakeups)} wakeup ${plural(stats.wakeups, "alarm")}$every · ${percent(stats.wakeups.toDouble(), all.toDouble())} of the whole device")))
    }
    if (stats.thawed > 0) {
        val main = mainThawReason(stats.thawReasons)
        val why = if (main == null) "" else " · " + spaced(tr((if (hasBatchThaw(stats.thawReasons)) "除批量解冻外，" else "") + "最多因为$main", (if (hasBatchThaw(stats.thawReasons)) "top reason besides batch unfreezes: " else "top reason: ") + main))
        add(Reading(tr("冻结", "Freezing"), tr("${shared}解冻 ${count(stats.thawed)} 次$why", "${shared}unfrozen ${count(stats.thawed)} ${plural(stats.thawed, "time")}$why")))
    }
    val rules = app.tags.mapNotNull {
        when (it) {
            Tag.DozeSystem, Tag.DozeUser -> tr("Doze 白名单（熄屏不断网）", "On the Doze allowlist (stays online with the screen off)")
            Tag.BackgroundRestricted -> tr("已限制后台运行", "Background activity restricted")
            Tag.BucketRestricted -> tr("待机分组受限", "Restricted standby bucket")
            Tag.DataRestricted -> tr("禁后台移动数据", "No background mobile data")
            else -> null
        }
    }.distinct()
    if (rules.isNotEmpty()) add(Reading(tr("策略", "Policy"), rules.joinToString(" · ")))
    if (report.system.bluetoothShared && app.bluetoothMah > 0 && app.totalMah > 0 && app.bluetoothMah >= app.totalMah * 0.2) {
        val rest = app.totalMah - app.bluetoothMah
        add(Reading(tr("蓝牙", "Bluetooth"), if (rest > 0) tr("含系统均摊 ${mah(app.bluetoothMah)} mAh，扣除后 ${mah(rest)} mAh", "Includes ${mah(app.bluetoothMah)} mAh that the system split evenly across apps; ${mah(rest)} mAh without it") else tr("系统均摊了 ${mah(app.bluetoothMah)} mAh，不少于总耗电，扣不出实际用量", "The system split ${mah(app.bluetoothMah)} mAh evenly across apps. That is no less than this app's total, so its real use can't be worked out")))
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

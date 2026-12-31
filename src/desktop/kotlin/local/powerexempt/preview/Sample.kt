package local.powerexempt.preview

import java.util.Locale
import local.powerexempt.data.Query

/**
 * 示例数据。按真机 dumpsys 的格式写成文本，再走和手机上一样的解析，所以截图里的数字都经过真正的计算。
 * 应用名称和数值是编的。
 */
object Sample {
    internal class App(
        val pkg: String, val label: String, val uid: Int, val fg: Double, val fgs: Double, val bg: Double, val cached: Double,
        val screen: Double, val screenOff: Double, val alarms: Int, val state: String?, val third: Boolean = true, val bucket: Int = 10,
        val freeze: Int = 0,
    )

    internal val apps = listOf(
        App("com.tencent.mm", "微信", 10231, 212.4, 38.1, 164.2, 12.6, 231.0, 148.3, 214, "FGS", freeze = 96),
        App("com.ss.android.ugc.aweme", "抖音", 10245, 268.0, 4.2, 31.5, 9.8, 312.6, 22.4, 38, "CAC", bucket = 20, freeze = 41),
        App("tv.danmaku.bili", "哔哩哔哩", 10252, 143.7, 21.0, 18.4, 3.1, 187.2, 26.8, 22, "CAC", bucket = 20, freeze = 28),
        App("com.google.android.gms", "Google Play 服务", 10112, 0.8, 9.2, 141.7, 0.0, 0.0, 96.4, 642, "BFGS", third = false, bucket = 5),
        App("com.amap.android.gd", "高德地图", 10266, 61.2, 74.5, 6.3, 1.9, 83.0, 18.2, 12, "CAC", bucket = 20, freeze = 9),
        App("com.tencent.mobileqq", "QQ", 10233, 42.6, 11.4, 88.9, 7.3, 51.3, 74.5, 187, "SVC", bucket = 20, freeze = 73),
        App("com.miui.home", "系统桌面", 10087, 71.3, 0.0, 5.1, 0.0, 64.2, 1.4, 0, "HOME", third = false, bucket = 5),
        App("com.android.systemui", "系统界面", 10080, 48.8, 0.0, 26.4, 0.0, 0.0, 20.6, 31, "PER", third = false, bucket = 5),
        App("com.eg.android.AlipayGphone", "支付宝", 10238, 22.9, 0.0, 17.7, 2.4, 24.8, 11.9, 26, "CAC", bucket = 30, freeze = 34),
        App("com.xiaomi.wearable", "小米运动健康", 10271, 6.1, 37.8, 12.4, 0.0, 5.9, 33.7, 118, "FGS"),
        App("com.xiaomi.xmsf", "小米推送服务", 10065, 0.0, 4.4, 31.6, 0.0, 0.0, 24.1, 96, "BFGS", third = false, bucket = 5),
        App("com.netease.cloudmusic", "网易云音乐", 10259, 11.8, 44.6, 2.1, 1.0, 13.4, 31.2, 6, "CAC", bucket = 30, freeze = 12),
        App("com.taobao.taobao", "淘宝", 10242, 24.5, 0.0, 11.2, 4.1, 29.6, 7.7, 19, "CAC", bucket = 30, freeze = 22),
        App("com.android.chrome", "Chrome", 10098, 33.2, 0.0, 3.4, 0.9, 41.8, 2.2, 3, "CAC", bucket = 20, freeze = 5),
        App("com.miui.securitycenter", "手机管家", 10072, 4.3, 0.0, 14.9, 0.0, 3.8, 9.5, 44, "SVC", third = false, bucket = 5),
        App("com.xingin.xhs", "小红书", 10248, 38.4, 0.0, 9.7, 3.8, 46.9, 6.0, 17, "CAC", bucket = 20, freeze = 19),
        App("com.dianping.v1", "大众点评", 10277, 0.0, 0.0, 3.6, 0.4, 0.0, 2.9, 8, null, bucket = 45, freeze = 6),
    )

    private val shared = listOf("android", "com.android.settings", "com.miui.powerkeeper", "com.android.providers.settings")

    val labels = apps.associate { it.pkg to it.label } + mapOf(
        "android" to "Android 系统", "com.android.settings" to "设置", "com.miui.powerkeeper" to "电量和性能", "com.android.providers.settings" to "设置存储",
    )

    private fun n(value: Double) = String.format(Locale.ROOT, "%.2f", value)

    /** 各状态的时长，合计不超过已用的 14 小时 24 分。 */
    private fun hours(state: String, mah: Double): String {
        val minutes = when (state) {
            "fg" -> mah * 0.5
            "bg" -> minOf(mah * 1.6, 300.0)
            "fgs" -> minOf(mah * 6, 240.0)
            else -> minOf(mah * 9, 120.0)
        }.toInt() + 1
        return "${minutes / 60}h ${minutes % 60}m"
    }

    private fun usage() = buildString {
        appendLine("  Estimated power use (mAh):")
        appendLine("    Capacity: 6000, Computed drain: 3842, actual drain: 3700-3900")
        appendLine("    Global")
        listOf(
            "screen" to 1284.0, "cpu" to 1196.0, "mobile_radio" to 446.0, "bluetooth" to 96.0, "camera" to 58.0, "gnss" to 74.0,
            "audio" to 61.0, "video" to 83.0, "sensors" to 22.0, "wakelock" to 47.0,
        ).forEach { (k, v) -> appendLine("      $k: ${n(v)} apps: ${n(v)}") }
        for (app in apps) {
            val states = listOf("fg" to app.fg, "bg" to app.bg, "fgs" to app.fgs, "cached" to app.cached)
            val total = states.sumOf { it.second } + app.screen
            append("    UID u0a${app.uid - 10000}: ${n(total)}")
            states.filter { it.second > 0 }.forEach { (k, v) -> append(" $k: ${n(v)} (${hours(k, v)})") }
            appendLine()
            val cpu = states.sumOf { it.second } * 0.72
            val radio = states.sumOf { it.second } * 0.28 - 5.6
            append("      ")
            if (app.screen > 0) append("screen=${n(app.screen)} ")
            append("cpu=${n(cpu)} mobile_radio=${n(radio.coerceAtLeast(0.0))} bluetooth=${if (app.uid % 3 == 0) "5.64" else "5.58"} ")
            states.filter { it.second > 0 }.forEach { (k, v) -> append("cpu:$k=${n(v * 0.72)} mobile_radio:$k=${n(v * 0.28)} ") }
            appendLine()
            appendLine("      (on battery, screen off/doze) cpu=${n(app.screenOff * 0.7)} mobile_radio=${n(app.screenOff * 0.3)}")
        }
        appendLine("    UID 1000: 318.60 fg: 0 bg: 296.40 fgs: 11.20 cached: 0")
        appendLine("      cpu=284.10 bluetooth=5.61 sensors=22.00 cpu:bg=272.90 cpu:fgs=11.20")
        appendLine("      (on battery, screen off/doze) cpu=121.40 sensors=9.10")
        appendLine("    UID 0: 187.30 fg: 0 bg: 187.30 fgs: 0 cached: 0")
        appendLine("      cpu=187.30 cpu:bg=187.30")
        appendLine("      (on battery, screen off/doze) cpu=88.20")
    }

    private fun checkin() = buildString {
        appendLine("9,0,l,bt,0,51840000,40200000,51840000,40200000,1798326720000,33120000,21400000,6000,5870000,5870000,0")
        appendLine("9,0,l,dc,62,64,21,42,3768,1096,3,38,301,204")
        appendLine("9,0,l,m,18720000,0,0,4100000,2600000,2600000,18720000,5400000,31,15480000,14,16200000,18,412,0,9840000,22,1000,0,0")
        // 次数从电池历史里数出来，两处才一致。
        Regex("wake_reason=0:\"([^\"]+)\"").findAll(SampleActivity.history(apps)).groupingBy { it.groupValues[1] }.eachCount().forEach { (name, count) ->
            appendLine("9,0,l,wr,\"$name\",${if (name.startsWith("Abort")) 0 else count * 2050L},$count")
        }
        listOf(
            Triple("PowerManagerService.WakeLocks", 6840000, 9120), Triple("wlan_rx_wake", 3010000, 5210), Triple("IPA_WS", 1520000, 8840),
            Triple("qcom_rx_wakelock", 990000, 2100), Triple("NETLINK", 420000, 15230),
        ).forEach { (name, time, count) -> appendLine("9,0,l,kwl,\"$name\",$time,$count,0,0") }
        for (app in apps) {
            if (app.alarms > 0) {
                appendLine("9,${app.uid},l,wua,*walarm*:${app.pkg}/.push.HeartBeat,${app.alarms * 2 / 3}")
                appendLine("9,${app.uid},l,wua,*walarm*:com.xiaomi.push.PING_TIMER,${app.alarms - app.alarms * 2 / 3}")
            }
        }
        apps.flatMap(SampleActivity::traffic).forEach { appendLine(it) }
        SampleActivity.system().forEach { appendLine(it) }
        appendLine("9,1000,l,wua,*walarm*:android.appwidget.action.APPWIDGET_UPDATE,88")
        appendLine("9,10271,l,blem,2460000,412,390,1830000,1712000,2210,2100,0,0")
        appendLine("9,10112,l,blem,900000,120,118,460000,455000,310,300,0,0")
        listOf("system" to 1840000, "com.miui.powerkeeper" to 412000, "com.android.settings" to 38000, "com.android.providers.settings" to 9000, "surfaceflinger" to 920000, "vendor.sensors" to 260000)
            .forEach { (name, ms) -> appendLine("9,1000,l,pr,\"$name\",${ms * 2 / 3},${ms / 3},0,12") }
    }

    private fun greezer() = buildString {
        appendLine("Frozen processes: 11245 11252 11238 11266 11248 11242")
        val frozen = apps.filter { it.freeze > 0 }
        val reasons = listOf("binder sync", "packet 443", "alarm", "broadcast", "service", "activity resume")
        var minute = 0
        for (round in 0 until 96) {
            for (app in frozen) {
                if (round >= app.freeze) continue
                val time = String.format(Locale.ROOT, "2026-12-27T%02d:%02d:%02d.120", 9 + minute / 3600 % 14, minute / 60 % 60, minute % 60)
                minute += 41
                val reason = reasons[(round * 7 + app.uid) % reasons.size]
                appendLine("$time - FZ uid = ${app.uid} pid = 1 reason : ${if (round % 3 == 0) "tobg" else "repeat"} caller 1000")
                appendLine("$time - THAW uid = ${app.uid} pid = 1 reason : $reason caller 1000")
            }
        }
        appendLine("2026-12-27T22:31:05.120 - Died uid = 10277 pid = 3")
    }

    private fun lru() = buildString {
        apps.filter { it.state != null }.forEachIndexed { i, app ->
            appendLine("  #${i + 1}: fg     ${app.state} ---N ${app.uid + 1000}:${app.pkg}/u0a${app.uid - 10000} act:recents")
            if (app.pkg == "com.tencent.mm") {
                appendLine("  #40: bg     SVC ---N 21900:com.tencent.mm:push/u0a231")
                appendLine("  #41: cch    CAC ---N 21901:com.tencent.mm:appbrand0/u0a231")
            }
        }
        appendLine("  #50: sys    PER ---N 1890:system/1000")
        appendLine("  #51: svc    SVC ---N 3120:com.miui.powerkeeper/1000")
    }

    private fun services() = """
  * ServiceRecord{a1 u0 com.tencent.mm/.booter.CoreService c:com.tencent.mm}
    app=ProcessRecord{b1 21900:com.tencent.mm:push/u0a231}
  * ServiceRecord{a2 u0 com.tencent.mm/.plugin.audio.VoipForegroundService c:com.tencent.mm}
    app=ProcessRecord{b2 11231:com.tencent.mm/u0a231}
    isForeground=true foregroundId=43 types=0x00000084
  * ServiceRecord{a3 u0 com.xiaomi.wearable/.core.WearableService c:com.xiaomi.wearable}
    app=ProcessRecord{b3 11271:com.xiaomi.wearable/u0a271}
    isForeground=true foregroundId=9 types=0x00000010
    Client AppBindRecord{c1 ProcessRecord{b9 1890:system/1000}}
  * ServiceRecord{a4 u0 com.tencent.mobileqq/.msf.service.MsfService c:com.tencent.mobileqq}
    app=ProcessRecord{b4 11233:com.tencent.mobileqq/u0a233}
"""

    private fun packages(filter: (App) -> Boolean = { true }, uid: Boolean = true) = buildString {
        apps.filter(filter).forEach { appendLine("package:${it.pkg}" + if (uid) " uid:${it.uid}" else "") }
        if (uid) shared.forEach { appendLine("package:$it uid:1000") }
    }

    fun output(): Map<Query, List<String>> = mapOf(
        Query.Packages to packages(),
        Query.AllPackages to packages(),
        Query.ThirdParty to packages({ it.third }, uid = false),
        Query.Buckets to apps.joinToString("\n") { "${it.pkg}: ${it.bucket}" } + "\ncom.miui.powerkeeper: 5\ncom.android.settings: 5",
        Query.Usage to usage(),
        Query.Checkin to checkin(),
        Query.PowerProfile to """
    cpu.core_power.policy0=[20.0, 60.0, 180.0]
    cpu.core_power.policy4=[90.0, 420.0]
    cpu.core_speeds.policy0=[614400.0, 1324800.0, 2265600.0]
    cpu.core_speeds.policy4=[1017600.0, 3187200.0]""",
        Query.IdleSettings to """
  Settings:
    light_after_inactive_to=+4m0s0ms
    light_idle_to=+5m0s0ms
    light_max_idle_to=+15m0s0ms
    inactive_to=+30m0s0ms
    sensing_to=+4m0s0ms
    locating_to=+30s0ms
    idle_after_inactive_to=+30m0s0ms
    idle_to=+1h0m0s0ms
    max_idle_to=+6h0m0s0ms
""",
        Query.IdleWhitelist to "system-excidle,com.miui.home,10087\nsystem,com.google.android.gms,10112\nsystem,com.xiaomi.xmsf,10065\nsystem,com.miui.powerkeeper,1000\nuser,com.tencent.mm,10231\nuser,com.xiaomi.wearable,10271",
        Query.AutoStart to "com.tencent.mm\ncom.xiaomi.wearable\ncom.google.android.gms\ncom.xiaomi.xmsf\ncom.tencent.mobileqq\ncom.miui.securitycenter",
        Query.RunAny to "com.dianping.v1\ncom.taobao.taobao",
        Query.DataAllowed to "Restrict background whitelisted UIDs: 10065 10112",
        Query.DataDenied to "Restrict background blacklisted UIDs: 10245",
        Query.SmartPower to """PackageWhiteList:
    com.google.android.gms {default, cloud control,} {hibernation, alarm, service, provider}
    com.xiaomi.xmsf {default,} {hibernation}
    com.xiaomi.wearable {cloud control,} {hibernation}
    com.netease.cloudmusic {cloud control,} {screenon}
    com.tencent.mm {cloud control,} {alarm, service}
ProcessWhiteList:
    com.tencent.mm:push {cloud control,} {hibernation}
    com.tencent.mobileqq:MSF {cloud control,} {hibernation}
UidWhiteList:
    com.netease.cloudmusic(u:10259) {external audio focus policy,} {hibernation}
BroadcastProcessWhiteList:
    com.tencent.mmandroid.intent.action.SCREEN_OFF""",
        Query.Immobulus to "enable_24_allowlist_com.tencent.mm_com.xiaomi.xmsf_wakeuplist_com.tencent.mm_com.google.android.gms",
        Query.MiPush to "  com.taobao.taobao/.push.MiReceiver\n  com.xingin.xhs/.push.MiReceiver\n  tv.danmaku.bili/.push.MiReceiver\n  com.dianping.v1/.push.MiReceiver\n  com.eg.android.AlipayGphone/.push.MiReceiver",
        Query.Reset to SampleActivity.reset,
        Query.Alarms to SampleActivity.alarms(apps),
        Query.History to SampleActivity.history(apps),
        Query.ProcessLog to SampleActivity.events(apps),
        Query.Memory to SampleActivity.memory(apps),
        Query.Lru to lru(),
        Query.Services to services(),
        Query.Greezer to greezer(),
        Query.Notifications to """
  NotificationChannel{mId='mipush|com.taobao.taobao|high', mName=订单与物..., mDescription=, mImportance=4, mDeleted=false}
  NotificationChannel{mId='mipush|com.taobao.taobao|promo', mName=活动推荐, mDescription=, mImportance=0, mDeleted=false}
  NotificationChannel{mId='mipush|com.xingin.xhs|msg', mName=互动消息, mDescription=, mImportance=3, mDeleted=false}
  NotificationChannel{mId='mipush|tv.danmaku.bili|up', mName=UP 主更..., mDescription=, mImportance=3, mDeleted=false}
  AppSettings: com.dianping.v1 (10277) importance=NONE userSet=true""",
    ).mapValues { it.value.lines() } + mapOf(
        // 成功读取了空名单，与命令中途断开、没有回传结果分开。
        Query.IdleRemoved to emptyList(), Query.LocationBypass to emptyList(), Query.BluetoothScan to emptyList(),
    )
}

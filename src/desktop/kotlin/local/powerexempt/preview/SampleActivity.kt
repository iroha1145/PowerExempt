package local.powerexempt.preview

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** 示例数据的另一半：闹钟、电池历史、进程日志和内存。总量和 [Sample] 里的统计对得上，过程是按固定种子编的。 */
internal object SampleActivity {
    const val START = 1798326720000L
    private const val MINUTE = 60_000L
    private const val ON_MINUTES = 312.0
    private const val OFF_MINUTES = 552.0
    private const val CHARGE = 5880.0

    /** 亮屏和熄屏各放电多少，和 checkin 的 dc 行一致。 */
    private const val ON_MAH = 2672.0
    private const val OFF_MAH = 1096.0

    private fun stamp(time: Long, pattern: String) = DateTimeFormatter.ofPattern(pattern, Locale.ROOT).format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))

    val reset get() = "    ${stamp(START, "MM-dd HH:mm:ss.SSS")} 099 c0100020 status=discharging health=good plug=none temp=268 volt=4412 charge=${CHARGE.toInt()}"

    fun traffic(app: Sample.App): List<String> = buildList {
        val radio = (app.fg + app.fgs + app.bg + app.cached) * 0.28
        if (radio < 2) return@buildList
        val back = (app.fgs + app.bg + app.cached) / (app.fg + app.fgs + app.bg + app.cached)
        val mobile = (radio * 2.1 * 1048576).toLong()
        val wifi = (radio * 6.4 * 1048576).toLong()
        val radioUs = (radio * 4200).toLong() * 1000
        fun part(value: Long, share: Double) = (value * share).toLong()
        add(
            listOf(
                "9", app.uid, "l", "nt", part(mobile, 0.86), part(mobile, 0.14), part(wifi, 0.9), part(wifi, 0.1), part(mobile, 0.86) / 1100, part(mobile, 0.14) / 300,
                part(wifi, 0.9) / 1200, part(wifi, 0.1) / 300, radioUs, (radio * 3).toInt(), 0, 0, app.alarms / 6 + app.freeze / 2, app.alarms / 9 + app.freeze,
                part(mobile, 0.86 * back), part(mobile, 0.14 * back), part(wifi, 0.9 * back * 0.5), part(wifi, 0.1 * back * 0.5),
            ).joinToString(","),
        )
        val held = (app.bg * 3600 + app.fgs * 2400).toLong()
        add("9,${app.uid},l,awl,${held * 5 / 4},$held")
        fun lock(name: String, ms: Long, count: Int) = "9,${app.uid},l,wl,$name,0,f,0,0,0,0,$ms,p,$count,0,${ms / 6},$ms,$ms,bp,$count,0,${ms / 6},$ms,0,w,0,0,0,0"
        add(lock("*alarm*", held * 3 / 5, app.alarms + 12))
        add(lock("*job*r/${app.pkg}/androidx.work.impl.background.systemjob.SystemJobService", held * 2 / 5, 38 + app.alarms / 5))
        if (app.fgs > 30) add(lock("AudioMix", held / 6, 9))
        add("9,${app.uid},l,jb,${app.pkg}/androidx.work.impl.background.systemjob.SystemJobService,${held * 2 / 5},${38 + app.alarms / 5},${held / 4},30")
        if (app.alarms > 30) add("9,${app.uid},l,jb,${app.pkg}/.sync.PeriodicSyncJob,${held / 9},14,${held / 9},14")
        if (app.screen > 60) {
            add("9,${app.uid},l,aud,${(app.screen * 9000).toLong()},12")
            add("9,${app.uid},l,vid,${(app.screen * 7000).toLong()},21")
        }
        if (app.pkg == "com.tencent.mm") add("9,${app.uid},l,cam,214000,9")
        if (app.fgs > 30) add("9,${app.uid},l,sr,-10000,${(app.fgs * 16000).toLong()},31,20,${(app.fgs * 24000).toLong()},${(app.fgs * 9000).toLong()}")
        if (app.alarms > 100) add("9,${app.uid},l,wfl,0,0,0,18,0,0,0,0,96000,0")
    }

    fun system() = listOf(
        "9,0,l,br,900000,5400000,8200000,3600000,620000", "9,0,l,sgt,310000,4200000,13200000,19800000,14330000",
        "9,0,l,wsgt,0,900000,5200000,14800000,9700000", "9,0,l,gn,1010827264,164626432,3121610752,346030080,918933,548754,2601342,1153433,0,0",
    )

    fun alarms(apps: List<Sample.App>) = buildString {
        appendLine("  nowRTC=${START + 51840000}=2026-12-27 22:36:00.000 nowELAPSED=402840000")
        appendLine("  ${apps.count { it.alarms > 0 } * 3} pending alarms:")
        for (app in apps.filter { it.alarms > 0 }) {
            appendLine("    ELAPSED_WAKEUP #9: Alarm{a1 type 2 origWhen 402900000 whenElapsed 402900000 ${app.pkg}}")
            appendLine("      tag=*walarm*:${app.pkg}/.push.HeartBeat")
            appendLine("      type=ELAPSED_WAKEUP origWhen=+4m59s0ms window=+3m45s0ms exactAllowReason=N/A repeatInterval=300000 count=0 flags=0x0")
            appendLine("      whenElapsed=+${app.uid % 5}m12s400ms maxWhenElapsed=+4m57s0ms")
            appendLine("    RTC_WAKEUP #8: Alarm{a2 type 0 origWhen 1798380000000 whenElapsed 402960000 ${app.pkg}}")
            appendLine("      tag=*walarm*:com.xiaomi.push.PING_TIMER")
            appendLine("      type=RTC_WAKEUP origWhen=2026-12-27 22:47:02.000 window=0 exactAllowReason=permission repeatInterval=0 count=0 flags=0x9")
            appendLine("      whenElapsed=+11m2s0ms maxWhenElapsed=+11m2s0ms")
            appendLine("    RTC #7: Alarm{a3 type 1 origWhen 1798390000000 whenElapsed 409000000 ${app.pkg}}")
            appendLine("      tag=*alarm*:${app.pkg}.action.DAILY_REPORT")
            appendLine("      type=RTC origWhen=2026-12-28 00:00:00.000 window=+45m0s0ms exactAllowReason=N/A repeatInterval=86400000 count=0 flags=0x0")
            appendLine("      whenElapsed=+1h24m0s0ms maxWhenElapsed=+2h9m0s0ms")
        }
        appendLine("  Alarm Stats:")
        for (app in apps.filter { it.alarms > 0 }) {
            appendLine("  u0a${app.uid - 10000}:${app.pkg} +6m23s41ms running, ${app.alarms * 6} wakeups:")
            appendLine("    +4m2s10ms ${app.alarms * 4} wakes ${app.alarms * 4} alarms, last -3m48s12ms:")
            appendLine("      *walarm*:${app.pkg}/.push.HeartBeat")
            appendLine("    +2m21s31ms ${app.alarms * 2} wakes ${app.alarms * 2} alarms, last -8m57s0ms:")
            appendLine("      *walarm*:com.xiaomi.push.PING_TIMER")
        }
    }

    private val reasons = listOf(
        "214 glink-edge:qcom,glink-wlan" to 38, "alarmtimer" to 25, "Abort: Pending Wakeup Sources: PowerManagerService.WakeLocks" to 18, "187 pmic_rtc" to 8,
        "302 modem-sleep" to 8, "96 ipcrtr" to 3,
    )

    private fun <T> Random.pick(items: List<Pair<T, Int>>): T {
        var left = nextInt(items.sumOf { it.second })
        return items.first { (_, weight) -> (left < weight).also { left -= weight } }.first
    }

    fun history(apps: List<Sample.App>) = buildString {
        val random = Random(18)
        val long = listOf(131, 96, 74, 52, 43, 31, 26, 18, 14, 12).map { it.toDouble() }
        val short = List(30) { 0.6 + random.nextDouble() * 2.4 }.let { list -> list.map { it * (OFF_MINUTES - long.sum()) / list.sum() } }
        // 长的熄屏隔开放：上班、午休、下午各有几段。
        val offs = buildList {
            val rest = ArrayDeque(short)
            for (gap in listOf(18, 74, 43, 131, 26, 52, 14, 96, 31, 12)) {
                repeat(3) { add(rest.removeFirst()) }
                add(gap.toDouble())
            }
        }
        val ons = List(offs.size + 1) { 0.5 + random.nextDouble() * random.nextDouble() * 9 }.let { list -> list.map { it * ON_MINUTES / list.sum() } }
        val weights = apps.filter { it.alarms > 0 }.map { it to it.alarms }
        val wakes = listOf("android.policy:POWER" to 9, "android.policy:FINGERPRINT_WAKEUP" to 16, "com.android.systemui:NOTIFICATION" to 4, "android.server.power:UNFOLD_DEVICE" to 7)
        var charge = CHARGE
        var shown = CHARGE.toInt()
        var time = START.toDouble()
        var heat = 26.8
        var warmed = 26.8
        var heatedAt = time
        fun line(at: Double, tokens: String) {
            val level = (99 - (CHARGE - charge) / (ON_MAH + OFF_MAH) * 63).roundToInt()
            appendLine("    ${stamp(at.toLong(), "MM-dd HH:mm:ss.SSS")} ${String.format(Locale.ROOT, "%03d", level)} $tokens")
        }
        // 亮屏时往上升，熄屏后慢慢凉下来，变化满 1 度写一笔。
        fun warm(at: Double, target: Double) {
            heat += (target - heat) * (1 - exp((heatedAt - at) / (16 * MINUTE)))
            heatedAt = at
            if (abs(heat - warmed) >= 1) {
                warmed = heat
                line(at, "temp=${(heat * 10).roundToInt()}")
            }
        }
        fun drain(at: Double, mah: Double) {
            charge -= mah
            if (shown - charge >= 9) {
                shown = charge.toInt()
                line(at, "charge=$shown")
            }
        }
        appendLine("    ${stamp(START, "MM-dd HH:mm:ss.SSS")} RESET:TIME: ${stamp(START, "yyyy-MM-dd-HH-mm-ss")}")
        appendLine("$reset +running +wake_lock=1000:\"ScreenOn\" +screen")
        for ((i, on) in ons.withIndex()) {
            if (i > 0) line(time, "+running wake_reason=0:\"188 fp_irq\" +screen screenwake=1000:\"${random.pick(wakes)}\"")
            val steps = maxOf(1, (on / 0.8).toInt())
            repeat(steps) {
                time += on * MINUTE / steps
                drain(time, ON_MAH * on / ON_MINUTES / steps)
                warm(time, 37 + 4.5 * sin((time - START) / (95 * MINUTE)))
            }
            val off = offs.getOrNull(i) ?: break
            line(time, "-screen")
            val end = time + off * MINUTE
            line(time + 2400, "-running")
            var at = time + 2400
            val drainPerMs = OFF_MAH / OFF_MINUTES / MINUTE
            var next = at + 26 * MINUTE
            while (true) {
                val sleep = (if (off > 40) 15.0 else 11.0) * 1000 * (0.35 + random.nextDouble() * 1.5)
                // 隔一阵有一次维护窗口，应用趁机跑任务，拿着锁超过一分钟。
                val maintenance = at + sleep > next
                val held = if (maintenance) 64_000 + random.nextDouble() * 50_000 else 900 + random.nextDouble() * 2300
                if (at + sleep + held >= end - 1000) break
                drain(at + sleep, (sleep + held) * drainPerMs)
                warm(at + sleep, 27.5)
                at += sleep
                val app = random.pick(weights)
                val alarm = if (random.nextInt(100) < 72) " wakeupap=u0a${app.uid - 10000}:\"\"" else ""
                line(at, "+running wake_reason=0:\"${random.pick(reasons)}\"$alarm")
                if (maintenance) {
                    next = at + 38 * MINUTE
                    val name = "*job*r/${app.pkg}/androidx.work.impl.background.systemjob.SystemJobService"
                    line(at + 60_500, "+longwake=u0a${app.uid - 10000}:\"$name\"")
                    line(at + held - 100, "-longwake=u0a${app.uid - 10000}:\"$name\"")
                }
                at += held
                line(at, "-running")
            }
            drain(end, (end - at) * drainPerMs)
            warm(end, 27.5)
            time = end
        }
        line(START + 51840000.0, "-screen")
    }

    fun events(apps: List<Sample.App>) = buildString {
        val from = START + 38_000_000
        fun line(time: Long, body: String) = appendLine("  ${time / 1000}.${String.format(Locale.ROOT, "%03d", time % 1000)}  1890  1931 I $body")
        appendLine("--------- beginning of events")
        line(from, "sysui_multi_action: [757,803,799,overview_trigger_nav_btn]")
        val starts = listOf(
            "service,{%s/.booter.CoreService}" to 5, "broadcast,{%s/.push.MiReceiver}" to 4, "content provider,{%s/.provider.ShareProvider}" to 2, "activity,{%s/.ui.LauncherUI}" to 2,
        )
        val kills = listOf("SwipeUpClean" to 2, "LockScreenClean" to 4, "empty #17" to 2, "AutoIdleKill" to 3, "isolated not needed" to 1)
        val random = Random(5)
        var time = from
        for (round in 0 until 130) {
            val app = apps[random.nextInt(apps.size)]
            val process = if (round % 3 == 0) "${app.pkg}:push" else if (round % 3 == 1) app.pkg else "${app.pkg}:sandboxed"
            time += 40_000 + random.nextLong(90_000)
            line(time, "am_proc_start: [0,${20000 + round},${app.uid},$process,${random.pick(starts).replace("%s", app.pkg)}]")
            val end = time + 20_000 + random.nextLong(19_000)
            if (round % 5 != 0) line(end, "am_kill : [0,${20000 + round},$process,905,${random.pick(kills)},182340]")
            line(end + 40, "am_proc_died: [0,${20000 + round},$process,905,19]")
        }
    }

    fun memory(apps: List<Sample.App>) = buildString {
        appendLine("time,402840000,403100000")
        apps.filter { it.state != null }.forEach { appendLine("proc,cached,${it.pkg},${it.uid + 1000},${(90_000 + (it.fg + it.screen) * 700).toInt()},N/A,e") }
        appendLine("proc,service,com.tencent.mm:push,21900,68400,N/A,e")
        appendLine("proc,cached,com.tencent.mm:appbrand0,21901,143900,N/A,e")
        appendLine("oom,native,1820000,N/A")
    }
}

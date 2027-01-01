package local.powerexempt.data

private val Elapsed = Regex("""nowELAPSED=(\d+)""")
// OPPO 在后面接着写 uid 和组件，组件里还有一对花括号，所以包名取第一个右括号前面的。
private val PendingLine = Regex("""^\s+\w+ #\d+: Alarm\{[^}]* ([^\s}]+)\}(?: uid (\d+))?""")
private val TagLine = Regex("""^\s+(?:tag=)?\*(w?)alarm\*:(.*)$""")
private val Window = Regex("""window=([+-]?\w+)""")
private val Repeat = Regex("""repeatInterval=(\d+)""")
private val When = Regex("""^\s+whenElapsed=(\S+)""")
// 闹钟正在派发的那一瞬间，系统在行首加“*ACTIVE* ”；累计时长不足 1 毫秒时只写一个 0，前面没有加号。
private val StatsPackage = Regex("""^\s+(?:\*ACTIVE\* )?(\S+?):(\S+) (?:\+\S+|0) running, \d+ wakeups:""")
private val StatsLine = Regex("""^\s+(?:\*ACTIVE\* )?(?:\+\S+|0) \d+ wakes (\d+) alarms, last (\S+):""")

private fun signed(text: String) = parseDuration(text).let { if (text.startsWith("-")) -it else it }

/** 一个包可以装在几个用户里（双开），各用户的闹钟分开算。 */
internal data class Installed(val user: Int, val pkg: String)

/** 解析 dumpsys alarm：每个包有哪些闹钟在排队，开机以来各响过多少次。排队的那段没写 uid 时当作主用户的。 */
internal fun parseAlarms(lines: List<String>): Map<Installed, List<Alarm>> {
    val result = linkedMapOf<Installed, LinkedHashMap<Pair<String, Boolean>, Alarm>>()
    var pending = false
    var stats = false
    var owner: Installed? = null
    var alarm: Alarm? = null
    var served: Pair<Int, Long>? = null
    fun alarmOf(tag: MatchResult): Alarm? {
        val wakes = tag.groupValues[1].isNotEmpty()
        return result.getOrPut(owner ?: return null) { linkedMapOf() }.getOrPut(tag.groupValues[2] to wakes) { Alarm(tag.groupValues[2], wakes) }
    }
    for (line in lines) {
        when {
            Elapsed.containsMatchIn(line) -> continue
            "pending alarms:" in line -> {
                pending = true
                stats = false
            }
            line.startsWith("  Alarm Stats:") -> {
                stats = true
                pending = false
                owner = null
            }
            line.startsWith("  ") && !line.startsWith("   ") && !(stats && StatsPackage.containsMatchIn(line)) -> {
                pending = false
                stats = false
            }
            pending -> {
                val head = PendingLine.find(line)
                val tag = TagLine.find(line)
                val time = When.find(line)
                when {
                    head != null -> {
                        owner = Installed((head.groupValues[2].toIntOrNull() ?: 0) / USER_UIDS, head.groupValues[1])
                        alarm = null
                    }
                    tag != null -> alarm = alarmOf(tag)?.also { it.pending++ }
                    time != null -> alarm?.run {
                        val at = signed(time.groupValues[1])
                        next = minOf(next ?: at, at)
                    }
                    else -> alarm?.run {
                        Repeat.find(line)?.let { repeat = maxOf(repeat, it.groupValues[1].toLong()) }
                        Window.find(line)?.let { window = maxOf(window, signed(it.groupValues[1])) }
                    }
                }
            }
            stats -> {
                val head = StatsPackage.find(line)
                val row = StatsLine.find(line)
                val tag = TagLine.find(line)
                when {
                    head != null -> owner = Installed(parseUid(head.groupValues[1]).coerceAtLeast(0) / USER_UIDS, head.groupValues[2])
                    row != null -> served = row.groupValues[1].toInt() to -signed(row.groupValues[2])
                    tag != null -> served?.let { (count, ago) ->
                        alarmOf(tag)?.run {
                            this.served += count
                            lastAgo = minOf(lastAgo ?: ago, ago)
                        }
                        served = null
                    }
                }
            }
        }
    }
    return result.mapValues { it.value.values.toList() }
}

package local.powerexempt.data

/** 一个 UID 的 CPU 耗电，按亮屏和熄屏分开，单位 mAh。 */
internal class CpuShare(val screenOn: Double, val screenOff: Double) {
    val total get() = screenOn + screenOff
}

private val CoreTable = Regex("""^\s*cpu\.core_(speeds|power)\.(?:cluster|policy)(\d+)=\[?([\d., ]+)""")

/**
 * 有的手机（如 OPPO）不给 CPU 耗电，但给了算它要用的两样东西：功耗表（每组核心在每档频率上的电流），
 * 和每个 UID 在每档频率上跑了多久。安卓自己也是这么算的：电流 × 时间，逐档相加。
 * 时间只记用电池的时候，不用再扣插电的部分。两边的频率表对不上就不算，算错比没有更糟。
 */
internal fun estimateCpu(profile: List<String>, checkin: List<String>): Map<Int, CpuShare> {
    val tables = hashMapOf<String, MutableMap<Int, List<Double>>>()
    for (line in profile) {
        val (kind, cluster, values) = CoreTable.find(line)?.destructured ?: continue
        tables.getOrPut(kind) { sortedMapOf() }[cluster.toInt()] = values.split(',').mapNotNull { it.trim().toDoubleOrNull() }
    }
    val speeds = tables["speeds"].orEmpty()
    val power = tables["power"].orEmpty()
    if (speeds.isEmpty() || speeds.mapValues { it.value.size } != power.mapValues { it.value.size }) return emptyMap()
    val currents = power.values.flatten()
    fun rows(kind: String) = checkin.asSequence().map { it.trim() }.filter { ",l,$kind," in it }.map { it.split(',') }.filter { it[3] == kind }
    val known = rows("gcf").firstOrNull()?.drop(4)?.mapNotNull { it.toDoubleOrNull() }
    if (known != speeds.values.flatten()) return emptyMap()

    val result = linkedMapOf<Int, CpuShare>()
    for (row in rows("ctf")) {
        // 各档频率的总时长，后面接着其中熄屏时的。只要不分进程状态的那一行（A）。
        val times = row.drop(6).mapNotNull { it.toLongOrNull() }
        if (row[4] != "A" || times.size != currents.size * 2) continue
        fun mah(from: Int) = currents.indices.sumOf { currents[it] * times[from + it] } / 3_600_000
        val off = mah(currents.size)
        result[row[1].toIntOrNull() ?: continue] = CpuShare((mah(0) - off).coerceAtLeast(0.0), off)
    }
    return result
}

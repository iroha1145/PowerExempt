package local.powerexempt.preview

import java.io.File
import java.util.Properties
import local.powerexempt.data.Query

/** 只在 build 下生成测试输入。显式选用本地回放时，仅生成预期命令清单。 */
object Fixtures {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 2 && args[0] in setOf("robo", "shrunk") && args[1] in setOf("sample", "replay"))
        val out = File("build/${args[0]}/fixtures")
        out.mkdirs()
        // Robolectric 通过 Properties.load(InputStream) 读取。用对应的 store 将中文路径转义。
        val config = Properties().apply {
            setProperty("android_merged_manifest", out.parentFile.resolve("AndroidManifest.xml").absoluteFile.invariantSeparatorsPath)
            setProperty("android_resource_apk", File("build/android/resources.apk").absoluteFile.invariantSeparatorsPath)
            setProperty("android_custom_package", "local.powerexempt.hyper")
        }
        val props = out.parentFile.resolve("classes/com/android/tools/test_config.properties")
        props.parentFile.mkdirs()
        props.outputStream().use { config.store(it, null) }
        // fake 收到的是管道的第一条命令，且已移除 dumpsys 的超时参数。
        val commands = Query.entries.map { it.command.substringBefore(" |").removePrefixTimeout() }
        check(commands.size == 28 && commands.distinct().size == 26) { "查询集有变化，请核对压缩测试的调用次数" }
        out.resolve("expected-commands.txt").writeText(commands.joinToString("\n", postfix = "\n"))
        out.resolve("usage-command.txt").writeText(Query.Usage.command)
        if (args[1] == "replay") return

        val sample = Sample.output()
        fun text(query: Query) = sample.getValue(query).joinToString("\n").trimEnd('\n') + "\n"
        val output = out.resolve("输出").apply { mkdirs() }
        for (query in Query.entries) output.resolve("${query.name}.txt").writeText(text(query))

        // 这几项还要经过真实的 grep、sed、awk 管道。两次 history、两次 deviceidle 各共用一份输入。
        val raw = out.resolve("原始").apply { mkdirs() }
        for ((file, query) in mapOf(
            "电池checkin" to Query.Checkin, "电池历史" to Query.History, "闹钟" to Query.Alarms,
            "greezer" to Query.Greezer, "通知" to Query.Notifications, "蓝牙" to Query.BluetoothScan,
            "事件日志" to Query.ProcessLog,
        )) raw.resolve("$file.txt").writeText(text(query))
        raw.resolve("deviceidle.txt").writeText(text(Query.IdleSettings) + "  Idling history\n" + text(Query.IdleRemoved))
    }

    private fun String.removePrefixTimeout() = replaceFirst("dumpsys -t 30 ", "dumpsys ")
}

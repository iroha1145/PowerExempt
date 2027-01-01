package local.powerexempt.app

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.RemoteException
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import local.powerexempt.data.Parser
import local.powerexempt.data.Query
import local.powerexempt.data.Report
import local.powerexempt.data.tr
import local.powerexempt.ui.Fix
import local.powerexempt.ui.Problem
import local.powerexempt.ui.Way
import rikka.shizuku.Shizuku

typealias Output = Map<Query, List<String>>

/** 读不到数据，写的话直接给用户看。[canSwitch] 为真时换一条路可能有用，会列出别的读法。 */
class ReadFailure(private val title: String, private val hint: String, private val action: String = tr("重试", "Retry"), private val fix: Fix = Fix.Retry, private val canSwitch: Boolean = true) : Exception(title) {
    val text = if (hint.isEmpty()) title else tr("$title。$hint", "$title. $hint")

    /** [tried] 是刚才没走通的那条路。 */
    fun problem(tried: Way?) = Problem(title, hint, action, fix, if (canSwitch) Way.entries.filter { it != tried && (fix != Fix.Pair || it != Way.Wireless) } else emptyList())
}

/**
 * 调用 Shizuku 和它启动的服务。对方中途没了时，抛出来的可能是 RemoteException、IOException 或各种 RuntimeException，
 * 都当作断开。取消协程用的 CancellationException 也是 RuntimeException，要放过去。
 */
inline fun <T> callShizuku(block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: ReadFailure) {
    throw e
} catch (e: RemoteException) {
    throw disconnected()
} catch (e: IOException) {
    throw disconnected()
} catch (e: RuntimeException) {
    throw disconnected()
}

fun disconnected() = ReadFailure(tr("Shizuku 断开了", "Shizuku disconnected"), tr("请确认 Shizuku 服务仍在运行后重试。", "Make sure the Shizuku service is still running, then try again."))

/** 首屏要用的查询，其余的打开对应页面才读。 */
val Basics = Query.entries.filter { !it.onDemand }

/** 缺了哪一条，主要的数字都会错，不能当成零。 */
private val Essential = listOf(Query.Packages, Query.Usage, Query.Checkin)

fun Output.complete(): Output = if (Essential.all { it in this }) this else throw ReadFailure(tr("没有读完整", "Read incomplete"), tr("几项关键数据没有读完，数字会不准，所以没有显示。请重试。", "Some key data didn't finish reading, so the numbers would be off and nothing is shown. Please try again."))

/** 整理成报告。看不懂，或者里面还没有耗电记录时抛出 [ReadFailure]。 */
suspend fun Output.report(label: (String) -> String): Report {
    val labels = HashMap<String, String>()
    val report = withContext(Dispatchers.Default) { runCatching { Parser(this@report) { labels.getOrPut(it) { label(it) } }.parse() } }.getOrElse {
        throw ReadFailure(tr("看不懂系统给的数据", "Can't make sense of the system's data"), tr("系统输出格式不兼容：$it", "The system's output is in an unsupported format: $it"), canSwitch = false)
    }
    if (report.apps.none { it.totalMah > 0 }) {
        val said = this[Query.Usage].orEmpty().firstOrNull { it.isNotBlank() }?.trim()
        val hint = tr("刚拔电或刚重启时统计尚为空，请使用一段时间后再看。", "The stats are still empty right after unplugging or restarting. Use the phone for a while, then check again.") + if (said == null) "" else tr("\n系统返回：${said.take(120)}", "\nSystem said: ${said.take(120)}")
        throw ReadFailure(tr("还没有耗电数据", "No battery usage data yet"), hint, canSwitch = false)
    }
    return report
}

/** Shizuku 在应用启动后才把接口送过来，最多等 [waitMs]。以它的通知为准：接口刚到、还没登记好时，查授权会出错。 */
suspend fun shizukuRuns(waitMs: Long = 2_000): Boolean {
    val arrived = CompletableDeferred<Unit>()
    val listener = Shizuku.OnBinderReceivedListener { arrived.complete(Unit) }
    Shizuku.addBinderReceivedListenerSticky(listener)
    return try {
        withTimeoutOrNull(waitMs) { arrived.await() } != null && Shizuku.pingBinder()
    } finally {
        Shizuku.removeBinderReceivedListener(listener)
    }
}

interface Reader {
    /** 没有跑完的命令不在结果里。 */
    suspend fun read(queries: List<Query>): Output
}

/**
 * 通过 Shizuku 启动的 [QueryService] 读取。
 * Shizuku 按标签区分服务，标签相同就共用一个。旧界面常常在新界面打开之后才销毁，共用的话会把新界面的服务也关掉，所以每次都用新标签。
 */
class ShizukuReader(private val context: Context, private val patienceMs: Long = 15_000) : Reader {
    private var args = newArgs()
    private var service = CompletableDeferred<IBinder>()
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service.complete(binder)
        }

        override fun onServiceDisconnected(name: ComponentName) = forget()
    }

    private fun newArgs() = Shizuku.UserServiceArgs(ComponentName(context.packageName, QueryService::class.java.name)).tag(UUID.randomUUID().toString())
        .daemon(false).processNameSuffix("query").version(context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt())

    /** Shizuku 停了，或者服务进程没了：正在等的马上失败，下次重新绑定。 */
    fun forget() {
        service.completeExceptionally(disconnected())
        service = CompletableDeferred()
    }

    override suspend fun read(queries: List<Query>): Output = callShizuku {
        if (service.isCompleted && !service.await().pingBinder()) forget()
        val starting = service
        if (!starting.isCompleted) {
            bound = true
            Shizuku.bindUserService(args, connection)
        }
        val binder = withTimeoutOrNull(patienceMs) { starting.await() }
        if (binder == null) {
            // 不放弃这一个的话，重试时 Shizuku 还是让我们接着等它。
            close()
            args = newArgs()
            throw ReadFailure(tr("Shizuku 没有响应", "Shizuku isn't responding"), tr("读取服务启动超时（15 秒），请重试或重启 Shizuku。", "The read service took too long to start (15 sec). Try again or restart Shizuku."))
        }
        withContext(Dispatchers.IO.limitedParallelism(PARALLEL)) {
            queries.map { query -> async { query to QueryService.read(binder, query) } }.awaitAll().finished()
        }
    }

    /** 界面关了就让服务进程退出。还在启动的也要解绑，否则它起来以后没人管。 */
    fun close() {
        if (!bound) return
        bound = false
        try {
            callShizuku { Shizuku.unbindUserService(args, connection, true) }
        } catch (_: ReadFailure) {
            // Shizuku 已经停了，没有什么要解绑的。
        }
    }

    companion object {
        const val MANAGER = "moe.shizuku.privileged.api"

        val allowed get() = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }
}

private val NO_ROOT get() = tr("请在 root 管理器中授予耗电透视权限（KernelSU 需先在管理器内手动放行）。", "Grant Battery Lens access in your root manager (with KernelSU, allow it in the manager by hand first).")

/** 一批命令最多等这么久，包括用户在 root 管理器里点允许的时间。 */
private const val LIMIT_MS = 120_000L

private fun List<Pair<Query, List<String>?>>.finished(): Output = buildMap { for ((query, lines) in this@finished) if (lines != null) put(query, lines) }

/** 启动 [CommandProcess] 的命令。以 shell 或 root 身份执行，安装包本身就是它的代码。 */
fun commandLine(context: Context) = "CLASSPATH='${context.applicationInfo.sourceDir}' exec app_process /system/bin ${CommandProcess::class.java.name} 2>/dev/null"

/** 一条命令的输出不会超过这么多，三台手机上最多不到它的十分之一。 */
const val MAX_BYTES = 64 shl 20

/** 等了 [LIMIT_MS] 还没读完。 */
class TooSlow : IOException()

/** 和 [CommandProcess] 对话：写过去命令的名字，收回“名字、长度、内容”。断开时抛出 [IOException]。 */
class Conversation(input: InputStream, output: OutputStream, private val end: () -> Unit) {
    private val names = output.writer()
    private val results = DataInputStream(input.buffered())

    suspend fun ask(queries: List<Query>): Output =
        exchange(queries.map { it.name }) { it.inputStream().readOutput() }.map { (name, lines) -> Query.valueOf(name) to lines }.finished()

    /** 说一句 [special]，返回对方的回答。 */
    suspend fun say(special: String) = exchange(listOf(special)) { String(it) }.single().second

    /** 收到一段就用 [decode] 整理一段，都不在主线程上。 */
    private suspend fun <T> exchange(lines: List<String>, decode: (ByteArray) -> T): List<Pair<String, T>> = withContext(Dispatchers.IO) {
        // 读管道时停不下来。超时或者不等了，都只能断开，让它读到末尾。
        val finished = AtomicBoolean()
        var late = false
        val guard = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                delay(LIMIT_MS)
                late = true
            } finally {
                if (!finished.get()) end()
            }
        }
        try {
            lines.forEach { names.write("$it\n") }
            names.flush()
            List(lines.size) {
                val name = results.readUTF()
                val size = results.readInt()
                if (name !in lines || size !in 0..MAX_BYTES) throw IOException("输出了别的内容")
                name to decode(ByteArray(size).also(results::readFully))
            }
        } catch (e: IOException) {
            throw if (late) TooSlow() else e
        } finally {
            finished.set(true)
            guard.cancel()
        }
    }
}

/** 用 su 启动 [CommandProcess] 读取。建出来就会请求 root，所以只在用户点了按钮，或者以前读成过时才建。 */
class RootReader(context: Context) : Reader {
    private val process = try {
        ProcessBuilder("su", "-c", commandLine(context)).start()
    } catch (e: IOException) {
        throw ReadFailure(tr("没有取得 root 权限", "Root access not granted"), NO_ROOT)
    }
    private val talk = Conversation(process.inputStream, process.outputStream, ::close)
    @Volatile private var closed = false

    /** 读成过，说明 root 放行了。 */
    var answered = false
        private set

    val alive get() = !closed && process.isAlive

    override suspend fun read(queries: List<Query>): Output = try {
        talk.ask(queries).also { answered = true }
    } catch (e: IOException) {
        close()
        throw if (answered) ReadFailure(tr("root 进程断开了", "Root process disconnected"), tr("点刷新会重新请求 root。", "Tap refresh to request root again.")) else ReadFailure(tr("没有取得 root 权限", "Root access not granted"), NO_ROOT)
    }

    fun close() {
        closed = true
        process.destroy()
    }
}

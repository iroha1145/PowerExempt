package local.powerexempt.app

import android.content.Context
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import local.powerexempt.adb.greet
import local.powerexempt.adb.randomBytes

/** 让服务退出。和命令的名字走同一条路，所以不能和它们重名。 */
private const val STOP = "stop"

/** 隔这么久看一眼自己还该不该留着。 */
private const val CHECK_MS = 30 * 60_000

/** 起来以后应用会马上来连。这么久没来，就是应用已经不在了，不留着。 */
private const val CLAIM_MS = 60_000

/** 这么久没人用就退出。 */
private const val IDLE_MS = 7 * 86_400_000L
private const val GREETING_MS = 5_000
private const val START_MS = 8_000L
private const val MAX_GUESTS = 16
private const val PROCESS = "powerexempt_reader"

/**
 * 留在后台的读取服务。由无线调试拉起来，之后不再依赖那条连接，读数据不用重连，系统也就不会再弹“已连接到无线调试”。
 * 身份和无线调试一样是 shell。只监听本机，只认拿着密钥的应用，只跑 [answer] 认识的那些命令。
 * 应用卸载或更新、很久没人用、调试全关掉或者重启手机，它就没了。
 */
object Resident {
    /** 应用最近一次连上来的时间。 */
    @Volatile private var used: Long? = null

    @JvmStatic
    fun main(args: Array<String>) {
        // 无线调试断开时，系统会结束同一会话里的全部进程，要先离开。离不开就留不住，不如直接用无线调试读。
        if (runCatching { Os.setsid() }.exceptionOrNull() is ErrnoException) return
        val listener = ServerSocket(0, MAX_GUESTS, InetAddress.getLoopbackAddress())
        val key = randomBytes()
        FileOutputStream(FileDescriptor.out).write("${listener.localPort} ${key.toHexString()}\n".toByteArray())
        // 每次安装，安装包的路径都会变。原来的不在了，就是卸载了或者有了新版。
        val code = System.getenv("CLASSPATH")?.let(::File)
        val seats = Semaphore(MAX_GUESTS)
        while (true) {
            listener.soTimeout = if (used == null) CLAIM_MS else CHECK_MS
            val guest = try {
                listener.accept()
            } catch (e: SocketTimeoutException) {
                null
            }
            if (code?.exists() == false || used?.let { System.currentTimeMillis() - it > IDLE_MS } ?: (guest == null)) exitProcess(0)
            if (guest == null) continue
            if (seats.tryAcquire()) thread {
                try {
                    guest.use { serve(it, key) }
                } catch (_: IOException) {
                    // 对方走了。
                } finally {
                    seats.release()
                }
            } else {
                guest.close()
            }
        }
    }

    private fun serve(guest: Socket, key: ByteArray) {
        guest.tcpNoDelay = true
        guest.soTimeout = GREETING_MS
        if (!greet(guest.getInputStream(), guest.getOutputStream(), key, client = false)) return
        used = System.currentTimeMillis()
        guest.soTimeout = 0
        answer(guest.getInputStream(), guest.getOutputStream()) { if (it == STOP) exitProcess(0) else null }
    }

    /** 只留一个。应用联系不上、已经找不到地址的旧服务，也在这里收掉。 */
    private fun clear() = File("/proc").listFiles().orEmpty().forEach { entry ->
        val pid = entry.name.toIntOrNull() ?: return@forEach
        if (runCatching { File(entry, "cmdline").readText().substringBefore('\u0000') }.getOrNull() == PROCESS) Process.killProcess(pid)
    }

    /** 由 [CommandProcess] 调用，启动服务，返回它报出的端口和密钥。起不来时为空。 */
    fun launch(): String? {
        clear()
        val nothing = File("/dev/null")
        val process = try {
            ProcessBuilder("app_process", "/system/bin", "--nice-name=$PROCESS", Resident::class.java.name).redirectInput(nothing).redirectError(nothing).start()
        } catch (e: IOException) {
            return null
        }
        val line = CompletableFuture.supplyAsync { process.inputStream.bufferedReader().readLine() }
        return runCatching { line.get(START_MS, TimeUnit.MILLISECONDS) }.getOrNull() ?: null.also { process.destroy() }
    }
}

/** 应用这一边，记着服务在哪个端口、密钥是什么。每次都从文件里取，开了两个窗口也用同一个服务。 */
class ResidentContact(context: Context) {
    private class Address(val port: Int, val key: ByteArray)

    private val file = PrivateFile(context, "reader")
    private val address get() = runCatching { parse(String(file.read())) }.getOrNull()

    /** [line] 是 [Resident.launch] 给的。看不懂或者存不下时为假，那个服务等不到人来会自己退出。 */
    fun save(line: String) = runCatching {
        parse(line)
        file.write(line.toByteArray())
    }.isSuccess

    private fun parse(line: String): Address {
        val (port, key) = line.split(' ')
        return Address(port.toInt(), key.hexToByteArray()).also { require(it.port in 1..65535 && it.key.size == 32) }
    }

    /** 连上服务。没有启动过，或者已经没了时为空。 */
    fun dial(): Socket? {
        val to = address ?: return null
        val socket = dial(to.port) ?: return null
        val known = try {
            greet(socket.getInputStream(), socket.getOutputStream(), to.key, client = true)
        } catch (e: IOException) {
            false
        }
        if (!known) {
            socket.close()
            return null
        }
        // 接下来有的命令要跑几十秒，这期间没有数据是正常的，改由 Conversation 管时间。
        socket.soTimeout = 0
        return socket
    }

    /** 让服务退出，返回它是不是确实不在了。拿不准时留着地址，好再试一次。 */
    fun stop(): Boolean {
        val to = address ?: return true
        val gone = dial(to.port)?.use { service ->
            var known = false
            try {
                known = greet(service.getInputStream(), service.getOutputStream(), to.key, client = true)
                if (known) service.getOutputStream().write("$STOP\n".toByteArray())
                known && service.getInputStream().read() < 0
            } catch (e: SocketTimeoutException) {
                false
            } catch (e: IOException) {
                // 它一退出，连接就断了，不一定断得干净。
                known
            }
        } ?: true
        if (gone) file.delete()
        return gone
    }
}

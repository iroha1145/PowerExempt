package local.powerexempt.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.ssl.SSLSockets
import android.os.Build
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import local.powerexempt.adb.AdbStream
import local.powerexempt.adb.EXPORT_LABEL
import local.powerexempt.adb.EXPORT_SIZE
import local.powerexempt.adb.Identity
import local.powerexempt.adb.NotPaired
import local.powerexempt.adb.pair
import local.powerexempt.data.Query
import local.powerexempt.data.tr
import local.powerexempt.ui.Fix

/** 系统在局域网里广播的两种服务：弹着配对码时的配对端口，和无线调试本身的端口。端口号每次都变。 */
const val PAIRING_SERVICE = "_adb-tls-pairing._tcp"
private const val CONNECT_SERVICE = "_adb-tls-connect._tcp"

/** 打开着的话，一般一秒内就能找到。 */
private const val FIND_MS = 6_000L
private const val RESOLVE_MS = 2_000L
private const val DIAL_MS = 2_000

/** 握手时每一步最多等这么久。 */
private const val HANDSHAKE_MS = 10_000

/** 本机这种服务的端口，服务撤下时给空。同一个网络里别的手机也会广播，只认地址属于本机的。查找起不来时直接结束。 */
fun Context.localPorts(service: String): Flow<Int?> = callbackFlow {
    val manager = getSystemService(NsdManager::class.java)
    // 出现和撤下排一条队，按先后处理。旧系统一次只能解析一个，刚撤下的也不能又被当成还在。
    val events = Channel<Pair<NsdServiceInfo, Boolean>>(Channel.UNLIMITED)
    val listener = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(info: NsdServiceInfo) {
            events.trySend(info to true)
        }

        override fun onServiceLost(info: NsdServiceInfo) {
            events.trySend(info to false)
        }

        override fun onStartDiscoveryFailed(type: String, error: Int) {
            close()
        }

        override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
    }
    try {
        manager.discoverServices(service, NsdManager.PROTOCOL_DNS_SD, listener)
    } catch (e: RuntimeException) {
        // 用户收回了本地网络权限，或者同时查找的太多。当作没找到。
        close()
    }
    launch {
        var mine: String? = null
        for ((info, there) in events) {
            if (there) {
                val resolved = withTimeoutOrNull(RESOLVE_MS) { manager.resolve(info) } ?: continue
                if (!resolved.isLocal()) continue
                mine = info.serviceName
                send(resolved.port)
            } else if (info.serviceName == mine) {
                mine = null
                send(null)
            }
        }
    }
    awaitClose {
        events.close()
        runCatching { manager.stopServiceDiscovery(listener) }
    }
}.flowOn(Dispatchers.IO)

@Suppress("DEPRECATION")
private suspend fun NsdManager.resolve(info: NsdServiceInfo) = suspendCancellableCoroutine { next ->
    val listener = object : NsdManager.ResolveListener {
        override fun onServiceResolved(resolved: NsdServiceInfo) = next.resume(resolved)
        override fun onResolveFailed(info: NsdServiceInfo, error: Int) = next.resume(null)
    }
    if (Build.VERSION.SDK_INT >= 34) next.invokeOnCancellation { runCatching { stopServiceResolution(listener) } }
    try {
        resolveService(info, listener)
    } catch (e: RuntimeException) {
        next.resume(null)
    }
}

@Suppress("DEPRECATION")
private fun NsdServiceInfo.isLocal(): Boolean {
    val addresses = if (Build.VERSION.SDK_INT >= 34) hostAddresses else listOfNotNull(host)
    // 正在换网络时，系统可能列不出网卡。
    return runCatching { NetworkInterface.getNetworkInterfaces().asSequence().any { network -> network.inetAddresses.asSequence().any { it in addresses } } }.getOrDefault(false)
}

/** 只连本机。端口已经关了时为空。 */
fun dial(port: Int): Socket? {
    val socket = Socket()
    return try {
        socket.soTimeout = HANDSHAKE_MS
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), DIAL_MS)
        socket
    } catch (e: IOException) {
        socket.close()
        null
    }
}

/** 放密钥的文件，在别的应用读不到、也不会备份走的地方。 */
class PrivateFile(context: Context, name: String) {
    private val file = AtomicFile(File(context.noBackupFilesDir, name))

    fun read(): ByteArray = file.readFully()

    /** 写到一半断了也不会弄坏原来的。 */
    fun write(bytes: ByteArray) {
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    fun delete() = file.delete()
}

/** 应用自己的调试密钥。 */
class KeyStore(context: Context) {
    private val file = PrivateFile(context, "adbkey")

    /** 配对过才算有。 */
    val saved: Identity? get() = runCatching { Identity(file.read()) }.getOrNull()

    fun save(identity: Identity) = file.write(identity.encoded)
}

/** “已配对的设备”里显示的名字。系统按空白切开，只显示第一截，所以英文名不能带空格，写成 Battery Lens 会只剩 Battery。 */
val PAIR_NAME get() = tr("耗电透视", "BatteryLens")

/** 和系统的配对弹窗配对。失败时抛出 [IOException]，码不对是其中的 WrongCode。 */
fun pairWith(port: Int, code: String, identity: Identity) {
    val socket = dial(port) ?: throw IOException("配对弹窗已经关了")
    socket.use { pair(it, code, identity, PAIR_NAME) { tls -> SSLSockets.exportKeyingMaterial(tls, EXPORT_LABEL, null, EXPORT_SIZE)!! } }
}

/**
 * 用无线调试读取。先找后台留着的 [Resident]；没有的话才连一次本机的无线调试，把它拉起来就断开，免得系统每次都弹提示。
 * 拉不起来时就用这条连接直接读。连接断了，下次读取时会重连。
 * [quiet] 为真时只找后台服务，它不在也不去连无线调试，因为一连系统就会弹提示。连之前才问，免得查找端口时用户已经离开了应用。
 */
class WirelessReader(private val context: Context, private val identity: Identity, private val quiet: () -> Boolean = { false }) : Reader {
    private class Link(val talk: Conversation, val resident: Boolean, val alive: () -> Boolean, private val socket: Closeable) {
        constructor(service: Socket) : this(Conversation(service.getInputStream(), service.getOutputStream(), service::close), true, { !service.isClosed }, service)
        constructor(stream: AdbStream) : this(Conversation(stream.input, stream.output, stream::close), false, stream::alive, stream)

        fun close() {
            runCatching { socket.close() }
        }
    }

    @Volatile private var link: Link? = null
    private val contact = ResidentContact(context)

    /** 最近一次读取用的是不是后台服务。 */
    var resident by mutableStateOf(false)
        private set

    /** 刷新和按需读取可能同时来，只连一次。 */
    private val connecting = Mutex()

    /** 叫停以后就不再读了，免得翻一页又把服务拉起来。要再读，得新建一个。 */
    @Volatile var stopped = false
        private set

    override suspend fun read(queries: List<Query>): Output {
        for (last in listOf(false, true)) {
            try {
                return linked().talk.ask(queries)
            } catch (e: TooSlow) {
                throw ReadFailure(tr("系统太久没有回应", "The system took too long to respond"), tr("手机可能正忙，请稍后再试。", "The phone may be busy. Try again later."))
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                close()
                // 闲着的时候连接可能已经断了，重连一次再读。
                if (last) throw ReadFailure(tr("无线调试断开了", "Wireless debugging disconnected"), tr("请确认无线调试还开着，再试一次。", "Make sure wireless debugging is still on, then try again."))
            }
        }
        error("上面一定会返回或抛出")
    }

    suspend fun connect() {
        linked()
    }

    private suspend fun linked(): Link = connecting.withLock {
        if (stopped) throw ReadFailure(tr("后台服务已经停了", "Background service has stopped"), tr("点刷新会重新连接无线调试。", "Tap refresh to reconnect over wireless debugging."))
        link?.takeIf { it.alive() } ?: withContext(Dispatchers.IO) {
            reach().also {
                link = it
                resident = it.resident
                // 连的时候已经不要了，就没有别人来关它。
                if (!isActive) close()
            }
        }
    }

    private suspend fun reach(): Link {
        contact.dial()?.let { return Link(it) }
        if (quiet()) throw away()
        val direct = Link(open(findPort()))
        val started = try {
            contact.save(direct.talk.say(CommandProcess.START))
        } catch (e: IOException) {
            direct.close()
            throw ReadFailure(tr("无线调试断开了", "Wireless debugging disconnected"), tr("请确认无线调试还开着，再试一次。", "Make sure wireless debugging is still on, then try again."))
        }
        val fresh = (if (started) contact.dial() else null) ?: return direct
        direct.close()
        return Link(fresh)
    }

    private fun away() = ReadFailure(tr("后台服务不在", "Background service isn't running"), tr("应用不在屏幕上时不会去连无线调试，请重试。", "The app doesn't connect to wireless debugging while it's off screen. Please try again."))

    private suspend fun findPort(): Int = withTimeoutOrNull(FIND_MS) { context.localPorts(CONNECT_SERVICE).filterNotNull().firstOrNull { dial(it)?.close() != null } }
        ?: throw ReadFailure(tr("没有找到无线调试", "Wireless debugging not found"), tr("请连上 Wi-Fi，在开发者选项里打开“无线调试”，再回到这里。重启手机或换 Wi-Fi 后，系统可能会关掉它。", "Connect to Wi-Fi, turn on Wireless debugging in Developer options, then come back here. The system may turn it off after a restart or a change of Wi-Fi network."), tr("去打开", "Turn on"), Fix.OpenDebugging)

    private suspend fun open(port: Int, retry: Boolean = true): AdbStream = try {
        val socket = dial(port) ?: throw IOException("端口关了")
        if (quiet()) {
            socket.close()
            throw away()
        }
        // 接下来有的命令要跑几十秒，这期间没有数据是正常的，改由 Conversation 管时间。
        AdbStream(socket, identity, commandLine(context)).also { socket.soTimeout = 0 }
    } catch (e: NotPaired) {
        if (!retry) throw ReadFailure(tr("需要重新配对", "Pairing needed again"), tr("系统不认耗电透视的配对记录了。可能是配对满了 7 天，系统自动清掉了，也可能是在“已配对的设备”里删了。", "The system no longer recognizes Battery Lens's pairing. It may have been cleared automatically after 7 days, or removed under “Paired devices”."), tr("重新配对", "Pair again"), Fix.Pair)
        // 刚配对完，系统可能还没把密钥存好。
        delay(1_000)
        open(port, retry = false)
    } catch (e: IOException) {
        throw ReadFailure(tr("连不上无线调试", "Can't connect to wireless debugging"), tr("请把“无线调试”关掉再打开，然后重试。", "Turn Wireless debugging off and on again, then retry."))
    }

    /** 可以在主线程上调用。 */
    fun close() {
        link?.close()
        link = null
    }

    /** 让后台服务退出，返回它是不是确实停了。 */
    suspend fun stop(): Boolean = connecting.withLock {
        stopped = true
        close()
        withContext(Dispatchers.IO) { contact.stop() }.also { resident = !it }
    }
}

package local.powerexempt.preview

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import local.powerexempt.adb.AdbStream
import local.powerexempt.adb.Identity
import local.powerexempt.adb.NotPaired
import local.powerexempt.adb.PairingCipher
import local.powerexempt.adb.Spake2
import local.powerexempt.adb.greet
import local.powerexempt.adb.randomBytes

/** 一次只收这么多，逼着对方把长内容拆开发。 */
private const val SMALL = 4096

private fun name(text: String) = ByteBuffer.wrap(text.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).getInt()

/** 假的 adbd，按系统源码里的先后顺序应答。 */
private class FakeAdbd(private var link: Socket, private val identity: Identity) {
    private var from = DataInputStream(link.getInputStream())
    lateinit var command: String

    fun send(type: String, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)) {
        val header = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(name(type)).putInt(arg0).putInt(arg1).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xff }).putInt(name(type).inv()).put(data)
        link.getOutputStream().write(header.array())
    }

    fun expect(type: String): ByteArray {
        val header = ByteBuffer.wrap(ByteArray(24).also(from::readFully)).order(ByteOrder.LITTLE_ENDIAN)
        val got = header.getInt(0)
        if (got != name(type)) throw IOException("等的是 $type，来的是 ${got.toString(16)}")
        return ByteArray(header.getInt(12)).also(from::readFully)
    }

    /** [trusted] 为假时，和真的一样在握手之后才断开。 */
    fun open(trusted: Boolean): Boolean {
        expect("CNXN")
        send("STLS", 0x01000000, 0)
        expect("STLS")
        val tls = identity.context().socketFactory.createSocket(link, null, link.port, true) as SSLSocket
        tls.useClientMode = false
        tls.needClientAuth = true
        tls.startHandshake()
        if (!trusted) return false.also { tls.close() }
        link = tls
        from = DataInputStream(tls.inputStream)
        send("CNXN", 0x01000001, SMALL, "device::".toByteArray())
        command = String(expect("OPEN"))
        send("OKAY", 7, 1)
        return true
    }
}

/** 起一个假的 adbd，等 [client] 那边做完，返回它的结果。 */
private fun <T> against(trusted: Boolean = true, serve: FakeAdbd.() -> Unit = {}, client: (Socket) -> T): Result<T> =
    ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { listener ->
        val server = thread {
            runCatching {
                listener.accept().use { socket ->
                    FakeAdbd(socket, Identity.create()).run { if (open(trusted)) serve() }
                }
            }
        }
        runCatching { Socket(listener.inetAddress, listener.localPort).use { it.soTimeout = 5_000; client(it) } }.also { server.join(5_000) }
    }

fun wirelessDebugging(check: (String, Boolean, String) -> Unit) {
    val code = "246810".toByteArray()
    val phone = Spake2(code, client = false)
    val app = Spake2(code)
    val key = app.key(phone.message)
    check("无线调试：配对码相同才换得出同一把密钥", key.contentEquals(phone.key(app.message)) && !key.contentEquals(Spake2("246811".toByteArray()).key(phone.message)), "")
    val secret = ByteArray(8192) { it.toByte() }
    val (one, other) = PairingCipher(key) to PairingCipher(key)
    check("无线调试：双方信息加解密对得上", List(2) { other.decrypt(one.encrypt(secret)) }.all(secret::contentEquals), "")

    val identity = Identity.create()
    val long = ByteArray(3 * SMALL + 5) { (it * 7).toByte() }
    val received = java.io.ByteArrayOutputStream()
    var asked = ""
    val answer = against(serve = {
        asked = command
        // 还没确认就先发过去一段，真的命令也会这样。
        while (received.size() < long.size) {
            received.write(expect("WRTE"))
            send("WRTE", 7, 1, "先到".toByteArray())
            send("OKAY", 7, 1)
            expect("OKAY")
        }
        send("WRTE", 7, 1, ByteArray(200_000) { 1 })
        send("CLSE", 7, 1)
        expect("OKAY")
    }) { socket ->
        AdbStream(socket, identity, "只读命令").use {
            it.output.write(long)
            it.input.readBytes() to it.alive
        }
    }
    check("无线调试：长内容拆开发，收发交错也不乱", received.toByteArray().contentEquals(long) && asked == "exec:只读命令\u0000", "$answer ${received.size()} $asked")
    check("无线调试：读到命令退出为止", answer.getOrNull()?.let { (bytes, alive) -> bytes.size == "先到".toByteArray().size * 4 + 200_000 && !alive } == true, "$answer")
    val refused = against(trusted = false) { AdbStream(it, identity, "x") }.exceptionOrNull()
    check("无线调试：系统不认密钥时，提示重新配对", refused is NotPaired, "$refused")
    val dropped = against(serve = { expect("WRTE") }) { socket -> AdbStream(socket, identity, "x").use { it.output.write(1) } }.exceptionOrNull()
    check("无线调试：中途断开时报错，不会一直等", dropped is IOException && dropped !is NotPaired, "$dropped")
    residentGreeting(check)
}

/** 让两头互相验明身份，返回应用那头、服务那头各自的结论，和路上出现过的全部字节。中途断开算没认出来。 */
private fun greeting(ours: ByteArray, theirs: ByteArray, otherIsClient: Boolean = false): Triple<Boolean, Boolean, ByteArray> {
    val seen = java.io.ByteArrayOutputStream()
    fun Socket.greeted(key: ByteArray, client: Boolean): Boolean {
        soTimeout = 2_000
        val out = getOutputStream()
        val tapped = object : java.io.OutputStream() {
            override fun write(byte: Int) = write(byteArrayOf(byte.toByte()))
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                synchronized(seen) { seen.write(bytes, offset, length) }
                out.write(bytes, offset, length)
            }
        }
        return use { runCatching { greet(getInputStream(), tapped, key, client) }.getOrDefault(false) }
    }
    return ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { listener ->
        var service = false
        val server = thread { service = listener.accept().greeted(theirs, otherIsClient) }
        val app = Socket(listener.inetAddress, listener.localPort).greeted(ours, true)
        server.join(5_000)
        Triple(app, service, seen.toByteArray())
    }
}

private fun residentGreeting(check: (String, Boolean, String) -> Unit) {
    val key = randomBytes()
    val (app, service, seen) = greeting(key, key)
    check("后台服务：密钥相同，两头都认", app && service, "$app $service")
    check("后台服务：密钥不在路上出现", String(key, Charsets.ISO_8859_1) !in String(seen, Charsets.ISO_8859_1) && seen.size == 4 * key.size, "${seen.size}")
    val wrong = greeting(key, randomBytes())
    check("后台服务：密钥不同，两头都不认，服务也不给回应", !wrong.first && !wrong.second && wrong.third.size == 3 * key.size, "$wrong ${wrong.third.size}")
    val mirrored = greeting(key, key, otherIsClient = true)
    check("后台服务：把应用自己的话照搬回来不算数", !mirrored.first, "$mirrored")
}

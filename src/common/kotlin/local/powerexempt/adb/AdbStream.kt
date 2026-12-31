package local.powerexempt.adb

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 系统不认这把密钥：没有配对过，或者用户在“已配对的设备”里删掉了。 */
class NotPaired : IOException()

private const val CNXN = 0x4e584e43
private const val STLS = 0x534c5453
private const val OPEN = 0x4e45504f
private const val OKAY = 0x59414b4f
private const val WRTE = 0x45545257
private const val CLSE = 0x45534c43

private const val ADB_VERSION = 0x01000001
private const val TLS_VERSION = 0x01000000
private const val MAX_DATA = 1 shl 20
private const val HEADER = 24
private const val LOCAL_ID = 1

/**
 * 连上本机的无线调试，以 shell 身份跑一条命令，[input] 和 [output] 接着它的标准输出和输入。
 * 一个连接只开一条命令，收发都在调用者的线程里做：写的时候等确认，顺便收下对方先发来的内容。
 */
class AdbStream(private val socket: Socket, identity: Identity, command: String) : Closeable {
    private var link = socket
    private var from = DataInputStream(socket.getInputStream().buffered())
    private var remoteId = 0
    private var maxData = 0
    private var acknowledged = false
    @Volatile private var ended = false
    private val arrived = ArrayDeque<ByteBuffer>()

    init {
        try {
            send(CNXN, ADB_VERSION, MAX_DATA, "host::".toByteArray())
            if (receive().command != STLS) throw IOException("对方不是无线调试")
            send(STLS, TLS_VERSION, 0)
            // 证书不被接受时，对方在握手之后才断开，所以读到第一条消息才算数。
            val hello = try {
                link = identity.secure(socket)
                from = DataInputStream(link.getInputStream().buffered())
                receive()
            } catch (e: SocketTimeoutException) {
                throw e
            } catch (e: IOException) {
                throw NotPaired().apply { initCause(e) }
            }
            if (hello.command != CNXN) throw IOException("没有等到连接确认")
            maxData = minOf(hello.arg1, MAX_DATA)
            send(OPEN, LOCAL_ID, 0, "exec:$command\u0000".toByteArray())
            while (!acknowledged && !ended) pump()
            if (ended) throw IOException("系统拒绝执行命令")
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    val alive get() = !ended && !socket.isClosed

    val input = object : InputStream() {
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (arrived.isEmpty()) {
                if (ended) return -1
                pump()
            }
            val first = arrived.first()
            val count = minOf(length, first.remaining())
            first.get(buffer, offset, count)
            if (!first.hasRemaining()) arrived.removeFirst()
            return count
        }
    }

    val output = object : OutputStream() {
        override fun write(byte: Int) = write(byteArrayOf(byte.toByte()))

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            for (start in offset until offset + length step maxData) {
                acknowledged = false
                send(WRTE, LOCAL_ID, remoteId, buffer.copyOfRange(start, minOf(start + maxData, offset + length)))
                while (!acknowledged && !ended) pump()
                if (ended) throw IOException("命令已经退出")
            }
        }
    }

    /** 收一条消息并处理。 */
    private fun pump() {
        val message = receive()
        if (message.arg1 != LOCAL_ID) return
        when (message.command) {
            OKAY -> {
                remoteId = message.arg0
                acknowledged = true
            }
            WRTE -> {
                arrived += ByteBuffer.wrap(message.data)
                send(OKAY, LOCAL_ID, remoteId)
            }
            CLSE -> ended = true
        }
    }

    private class Message(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private fun send(command: Int, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)) {
        val header = ByteBuffer.allocate(HEADER + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(arg0).putInt(arg1).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xff }).putInt(command.inv()).put(data)
        link.getOutputStream().run {
            write(header.array())
            flush()
        }
    }

    private fun receive(): Message {
        val header = ByteBuffer.wrap(ByteArray(HEADER).also(from::readFully)).order(ByteOrder.LITTLE_ENDIAN)
        val (command, arg0, arg1, size) = List(4) { header.getInt() }
        header.getInt()
        if (header.getInt() != command.inv() || size !in 0..MAX_DATA) throw IOException("收到的消息格式不对")
        return Message(command, arg0, arg1, ByteArray(size).also(from::readFully))
    }

    /**
     * 直接关底下的连接，读到一半的会马上报错。不能关加密的那一层：它要先发一条告别消息，
     * 安卓不许在主线程上发，按 Home 键时就会闪退。
     */
    override fun close() = socket.close()
}

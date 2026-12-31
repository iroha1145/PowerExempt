package local.powerexempt.adb

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket

/** 配对码不对，或者系统那边的配对窗口已经关了。 */
class WrongCode : IOException()

private const val VERSION = 1
private const val SPAKE2_MSG = 0
private const val PEER_INFO = 1
private const val PEER_INFO_SIZE = 8192
private const val MAX_SIZE = 2 * PEER_INFO_SIZE

/** 从加密连接里导出的一段密钥，和配对码拼在一起当口令，中间人就换不了连接。标签连结尾的零字节也算。 */
const val EXPORT_LABEL = "adb-label\u0000"
const val EXPORT_SIZE = 64

/** 换到共同密钥以后，双方的信息用它加密。两个方向各数各的。 */
class PairingCipher(material: ByteArray) {
    private val key = SecretKeySpec(hmac(hmac(ByteArray(32), material), "adb pairing_auth aes-128-gcm key".toByteArray() + 1).copyOf(16), "AES")
    private var sent = 0L
    private var received = 0L

    fun encrypt(data: ByteArray) = run(Cipher.ENCRYPT_MODE, sent++, data)

    fun decrypt(data: ByteArray) = run(Cipher.DECRYPT_MODE, received++, data)

    private fun run(mode: Int, count: Long, data: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(count).array()))
        doFinal(data)
    }

    private fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
    }
}

/**
 * 和系统的配对窗口配对，把 [identity] 登记成可信的调试设备，[name] 会显示在“已配对的设备”里。成功后正常返回。
 * [export] 从加密连接里按 [EXPORT_LABEL] 导出 [EXPORT_SIZE] 字节，这个接口各平台不一样。
 */
fun pair(socket: Socket, code: String, identity: Identity, name: String, export: (SSLSocket) -> ByteArray) = identity.secure(socket).use { tls ->
    val input = DataInputStream(tls.inputStream)
    val output = DataOutputStream(tls.outputStream.buffered())
    val exchange = Spake2(code.toByteArray() + export(tls))
    output.writePacket(SPAKE2_MSG, exchange.message)
    val cipher = PairingCipher(exchange.key(input.readPacket(SPAKE2_MSG)))
    // 第一个字节是类型，0 表示后面是公钥。
    val info = ByteArray(PEER_INFO_SIZE)
    identity.publicKey(name).copyInto(info, 1)
    output.writePacket(PEER_INFO, cipher.encrypt(info))
    // 码不对时，对方解不开就直接断开。
    val reply = try {
        input.readPacket(PEER_INFO)
    } catch (e: IOException) {
        throw WrongCode()
    }
    if (runCatching { cipher.decrypt(reply) }.isFailure) throw WrongCode()
}

fun DataOutputStream.writePacket(type: Int, data: ByteArray) {
    writeByte(VERSION)
    writeByte(type)
    writeInt(data.size)
    write(data)
    flush()
}

fun DataInputStream.readPacket(type: Int): ByteArray {
    if (readUnsignedByte() != VERSION || readUnsignedByte() != type) throw IOException("配对数据的格式不对")
    val size = readInt()
    if (size !in 1..MAX_SIZE) throw IOException("配对数据的长度不对")
    return ByteArray(size).also(::readFully)
}

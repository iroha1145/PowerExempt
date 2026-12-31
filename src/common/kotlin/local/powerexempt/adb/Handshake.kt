package local.powerexempt.adb

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** 常驻服务的密钥和随机数的长度，也是摘要的长度。 */
private const val SIZE = 32

fun randomBytes() = ByteArray(SIZE).also(SecureRandom()::nextBytes)

/**
 * 应用和常驻服务在本机端口上互相验明身份：双方各出一个随机数，用共同的 [key] 算出摘要给对方核对。
 * 密钥不在连接里出现。别的应用连上来，或者占了端口等我们去连，都过不了这一关，也骗不走密钥。
 */
fun greet(input: InputStream, output: OutputStream, key: ByteArray, client: Boolean): Boolean {
    val from = DataInputStream(input)
    fun send(bytes: ByteArray) = output.run {
        write(bytes)
        flush()
    }
    val mine = randomBytes()
    send(mine)
    val theirs = ByteArray(SIZE).also(from::readFully)
    val both = if (client) mine + theirs else theirs + mine
    fun proof(ofClient: Boolean) = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, algorithm))
        doFinal(byteArrayOf(if (ofClient) 1 else 0) + both)
    }
    // 应用先证明自己，服务核对过才回应。
    if (client) send(proof(true))
    if (!MessageDigest.isEqual(ByteArray(SIZE).also(from::readFully), proof(!client))) return false
    if (!client) send(proof(false))
    return true
}

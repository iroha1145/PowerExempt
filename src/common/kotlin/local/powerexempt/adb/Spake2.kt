package local.powerexempt.adb

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

private val P = BigInteger.ONE.shiftLeft(255) - BigInteger.valueOf(19)
private val ORDER = BigInteger.ONE.shiftLeft(252) + BigInteger("27742317777372353535851937790883648493")
private val D = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)
private val ROOT_OF_MINUS_ONE = BigInteger.TWO.modPow((P - BigInteger.ONE).shiftRight(2), P)

/** Ed25519 曲线上的点。只在配对时算几次，用最直白的写法就够快。 */
private class Point(val x: BigInteger, val y: BigInteger) {
    operator fun plus(other: Point): Point {
        val cross = (D * x * other.x * y * other.y).mod(P)
        return Point(
            ((x * other.y + y * other.x) * (BigInteger.ONE + cross).modInverse(P)).mod(P),
            ((y * other.y + x * other.x) * (BigInteger.ONE - cross).modInverse(P)).mod(P),
        )
    }

    operator fun minus(other: Point) = this + Point(P - other.x, other.y)

    operator fun times(scalar: BigInteger): Point {
        var sum = Point(BigInteger.ZERO, BigInteger.ONE)
        for (bit in scalar.bitLength() - 1 downTo 0) {
            sum += sum
            if (scalar.testBit(bit)) sum += this
        }
        return sum
    }

    fun encode() = (if (x.testBit(0)) y.setBit(255) else y).littleEndian(32)

    companion object {
        fun decode(bytes: ByteArray): Point {
            val number = bytes.toNumber()
            val y = number.clearBit(255)
            val yy = (y * y).mod(P)
            val xx = ((yy - BigInteger.ONE) * (D * yy + BigInteger.ONE).modInverse(P)).mod(P)
            val root = xx.modPow((P + BigInteger.valueOf(3)).shiftRight(3), P)
            val x = listOf(root, (root * ROOT_OF_MINUS_ONE).mod(P)).firstOrNull { (it * it).mod(P) == xx }
            requireNotNull(x) { "不在曲线上" }
            return Point(if (x.testBit(0) == number.testBit(255)) x else (P - x).mod(P), y)
        }
    }
}

internal fun BigInteger.littleEndian(size: Int) = ByteArray(size) { shiftRight(it * 8).toByte() }

private fun ByteArray.toNumber() = BigInteger(1, reversedArray())

@OptIn(ExperimentalStdlibApi::class)
private fun point(encoded: String) = Point.decode(encoded.hexToByteArray())

private val BASE = point("5866666666666666666666666666666666666666666666666666666666666666")
private val M = point("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e")
private val N = point("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778")

// 系统那边连结尾的零字节也算进名字里。
private val CLIENT = "adb pair client\u0000".toByteArray()
private val SERVER = "adb pair server\u0000".toByteArray()

/**
 * 用配对码换出一把共同的密钥（SPAKE2）。码不对时两边算出的密钥不同，也不会泄露码本身。
 * 照 BoringSSL 的 spake25519 写，要和系统里的 adbd 逐字节一致。[client] 为假的一方只在测试里用。
 */
class Spake2(password: ByteArray, private val client: Boolean = true) {
    private val hash = sha512(password)

    /** 加上几倍的阶，凑成 8 的倍数。BoringSSL 靠它补早年漏掉的一步。 */
    private val scalar = (0..2).fold(hash.toNumber().mod(ORDER)) { sum, bit -> if (sum.testBit(bit)) sum + ORDER.shiftLeft(bit) else sum }
    private val secret = BigInteger(1, ByteArray(64).also(SecureRandom()::nextBytes)).mod(ORDER).shiftLeft(3)

    /** 要发给对方的 32 字节。 */
    val message = (BASE * secret + (if (client) M else N) * scalar).encode()

    fun key(theirs: ByteArray): ByteArray {
        val shared = ((Point.decode(theirs) - (if (client) N else M) * scalar) * secret).encode()
        val transcript = ByteArrayOutputStream()
        for (part in listOf(CLIENT, SERVER, if (client) message else theirs, if (client) theirs else message, shared, hash)) {
            transcript.write(BigInteger.valueOf(part.size.toLong()).littleEndian(8))
            transcript.write(part)
        }
        return sha512(transcript.toByteArray())
    }
}

private fun sha512(bytes: ByteArray) = MessageDigest.getInstance("SHA-512").digest(bytes)

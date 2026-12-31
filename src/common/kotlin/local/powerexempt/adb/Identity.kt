package local.powerexempt.adb

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

private const val KEY_BITS = 2048

/** 应用自己的调试密钥。配对时把公钥登记到系统里，以后凭私钥连接。[encoded] 要存在别的应用读不到的地方。 */
class Identity(val encoded: ByteArray) {
    private val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(encoded)) as RSAPrivateCrtKey
    private val certificate = selfSigned(key)

    /** adb 自己的公钥格式，后面跟着显示在“已配对的设备”里的名字。 */
    fun publicKey(name: String): ByteArray {
        val word = BigInteger.ONE.shiftLeft(32)
        val struct = ByteBuffer.allocate(3 * 4 + 2 * KEY_BITS / 8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(KEY_BITS / 32)
            .putInt((word - key.modulus.modInverse(word)).toInt())
            .put(key.modulus.littleEndian(KEY_BITS / 8))
            .put(BigInteger.ONE.shiftLeft(2 * KEY_BITS).mod(key.modulus).littleEndian(KEY_BITS / 8))
            .putInt(key.publicExponent.toInt())
        return "${Base64.getEncoder().encodeToString(struct.array())} $name\u0000".toByteArray()
    }

    /** 在连好的 [socket] 上换成加密连接。对方是本机的系统服务，证书每次随机生成，没有什么可以核对的，adb 自己也不核对。 */
    fun secure(socket: Socket): SSLSocket =
        (context().socketFactory.createSocket(socket, "localhost", socket.port, true) as SSLSocket).apply {
            useClientMode = true
            enabledProtocols = arrayOf("TLSv1.3")
            startHandshake()
        }

    internal fun context(): SSLContext = SSLContext.getInstance("TLSv1.3").apply { init(arrayOf(keys), arrayOf(TrustAnyone), null) }

    private val keys = object : X509ExtendedKeyManager() {
        override fun chooseClientAlias(types: Array<String>?, issuers: Array<Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(types: Array<String>?, issuers: Array<Principal>?, engine: SSLEngine?) = ALIAS
        override fun getClientAliases(type: String?, issuers: Array<Principal>?) = arrayOf(ALIAS)
        override fun chooseServerAlias(type: String?, issuers: Array<Principal>?, socket: Socket?) = ALIAS
        override fun getServerAliases(type: String?, issuers: Array<Principal>?) = arrayOf(ALIAS)
        override fun getCertificateChain(alias: String?) = arrayOf(certificate)
        override fun getPrivateKey(alias: String?): PrivateKey = key
    }

    companion object {
        private const val ALIAS = "adb"

        fun create() = Identity(KeyPairGenerator.getInstance("RSA").apply { initialize(KEY_BITS) }.generateKeyPair().private.encoded)
    }
}

private object TrustAnyone : X509ExtendedTrustManager() {
    override fun checkClientTrusted(chain: Array<X509Certificate>?, type: String?) = Unit
    override fun checkClientTrusted(chain: Array<X509Certificate>?, type: String?, socket: Socket?) = Unit
    override fun checkClientTrusted(chain: Array<X509Certificate>?, type: String?, engine: SSLEngine?) = Unit
    override fun checkServerTrusted(chain: Array<X509Certificate>?, type: String?) = Unit
    override fun checkServerTrusted(chain: Array<X509Certificate>?, type: String?, socket: Socket?) = Unit
    override fun checkServerTrusted(chain: Array<X509Certificate>?, type: String?, engine: SSLEngine?) = Unit
    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
}

private fun der(tag: Int, vararg parts: ByteArray): ByteArray {
    val size = parts.sumOf { it.size }
    val length = if (size < 0x80) byteArrayOf(size.toByte()) else BigInteger.valueOf(size.toLong()).toByteArray().dropWhile { it == 0.toByte() }.toByteArray().let { byteArrayOf((0x80 or it.size).toByte()) + it }
    return parts.fold(byteArrayOf(tag.toByte()) + length) { sum, part -> sum + part }
}

private const val INTEGER = 0x02
private const val BIT_STRING = 0x03
private const val UTF8 = 0x0C
private const val UTC_TIME = 0x17
private const val SEQUENCE = 0x30
private const val SET = 0x31

@OptIn(ExperimentalStdlibApi::class)
private val Sha256WithRsa = der(SEQUENCE, "06092a864886f70d01010b0500".hexToByteArray())

@OptIn(ExperimentalStdlibApi::class)
private val CommonName = "0603550403".hexToByteArray()

/** 系统只看证书里的公钥，其余字段填满格式就行。Java 没有现成的办法签证书，只能自己拼。 */
private fun selfSigned(key: RSAPrivateCrtKey): X509Certificate {
    val public = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(key.modulus, key.publicExponent))
    val name = der(SEQUENCE, der(SET, der(SEQUENCE, CommonName, der(UTF8, "PowerExempt".toByteArray()))))
    val validity = der(SEQUENCE, der(UTC_TIME, "200101000000Z".toByteArray()), der(UTC_TIME, "491231235959Z".toByteArray()))
    val version = der(0xA0, der(INTEGER, byteArrayOf(2)))
    val body = der(SEQUENCE, version, der(INTEGER, byteArrayOf(1)), Sha256WithRsa, name, validity, name, public.encoded)
    val signature = Signature.getInstance("SHA256withRSA").run {
        initSign(key)
        update(body)
        sign()
    }
    val whole = der(SEQUENCE, body, Sha256WithRsa, der(BIT_STRING, byteArrayOf(0), signature))
    return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(whole)) as X509Certificate
}

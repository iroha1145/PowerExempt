package local.powerexempt.app

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import local.powerexempt.data.Query

/** 一条命令最多跑 40 秒，超时连同它的子进程一起结束；5 秒后还不退出就强制结束。 */
private val Limited = arrayOf("timeout", "-k", "5", "40", "sh", "-c")

/** timeout 在超时时返回 124；再往上是命令起不来，或者被信号结束。grep 没找到内容返回 1，不算失败。 */
private const val FIRST_FAILURE = 124

/** 命令完整跑完时写在末尾。管道看不出对方是写完了还是中途没了，要靠它分辨。 */
private const val DONE = "\u0004DONE"

/** 执行一条命令，把输出写进 [out]。只能是 [Query] 里写死的那些，没有别的入口。 */
private fun Query.run(out: OutputStream) {
    val process = ProcessBuilder(*Limited, command).redirectErrorStream(true).start()
    process.outputStream.close()
    process.inputStream.use { it.copyTo(out) }
    if (process.waitFor() < FIRST_FAILURE) out.write("\n$DONE".toByteArray())
}

/** 输出的各行。没有跑完时为空。 */
fun InputStream.readOutput(): List<String>? = bufferedReader().use { it.readLines() }.let { if (it.lastOrNull() == DONE) it.dropLast(1) else null }

/** 由 Shizuku 启动的服务。界面只能传命令的名字，不认识的名字会抛异常。 */
class QueryService : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        when (code) {
            RUN -> {
                data.enforceInterface(DESCRIPTOR)
                val query = Query.valueOf(data.readString()!!)
                val (read, write) = ParcelFileDescriptor.createPipe()
                thread { ParcelFileDescriptor.AutoCloseOutputStream(write).use { runCatching { query.run(it) } } }
                reply!!.writeNoException()
                reply.writeTypedObject(read, Parcelable.PARCELABLE_WRITE_RETURN_VALUE)
            }
            DESTROY -> exitProcess(0)
            else -> return super.onTransact(code, data, reply, flags)
        }
        return true
    }

    companion object {
        private const val DESCRIPTOR = "local.powerexempt.QueryService"
        private const val RUN = IBinder.FIRST_CALL_TRANSACTION

        /** Shizuku 规定的编号，解除绑定时用它让服务退出。 */
        private const val DESTROY = 16777115

        /** 在界面进程里调用，返回输出的各行，没有跑完时为空。 */
        fun read(service: IBinder, query: Query): List<String>? {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR)
                data.writeString(query.name)
                service.transact(RUN, data, reply, 0)
                reply.readException()
                val pipe = reply.readTypedObject(ParcelFileDescriptor.CREATOR)!!
                return ParcelFileDescriptor.AutoCloseInputStream(pipe).readOutput()
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }
}

/**
 * 从 [input] 逐行读命令的名字，按“名字、长度、内容”写到 [output]，直到 [input] 关闭。
 * [special] 处理命令以外的几句话，不归它管的返回空。
 */
fun answer(input: InputStream, output: OutputStream, special: (String) -> ByteArray? = { null }) {
    val out = DataOutputStream(output.buffered())
    val pool = Executors.newFixedThreadPool(PARALLEL)
    try {
        input.bufferedReader().forEachLine { name ->
            pool.execute {
                val bytes = special(name) ?: ByteArrayOutputStream().also { buffer -> runCatching { Query.valueOf(name).run(buffer) } }.toByteArray()
                try {
                    synchronized(out) {
                        out.writeUTF(name)
                        out.writeInt(bytes.size)
                        out.write(bytes)
                        out.flush()
                    }
                } catch (_: IOException) {
                    // 对方已经走了。
                }
            }
        }
    } finally {
        pool.shutdownNow()
    }
}

/** 用 su 或无线调试单独启动的进程。从标准输入读命令的名字，写回标准输出；输入关闭就退出。 */
object CommandProcess {
    /** 让它把 [Resident] 拉起来，回答是端口和密钥。只有走无线调试时才会问。 */
    const val START = "start"

    @JvmStatic
    fun main(args: Array<String>) {
        answer(System.`in`, FileOutputStream(FileDescriptor.out)) { if (it == START) Resident.launch().orEmpty().toByteArray() else null }
        exitProcess(0)
    }
}

/** 同时跑几条命令。 */
const val PARALLEL = 5

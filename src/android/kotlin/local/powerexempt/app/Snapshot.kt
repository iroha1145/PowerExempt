package local.powerexempt.app

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.flow.MutableSharedFlow
import local.powerexempt.data.Query

/** 某一刻读到的系统输出。[at] 是开始读的时间。 */
class Snapshot(val at: Long, val output: Output)

/** 存下的数据超过这么久就作废，和现在差得太远。 */
private const val KEPT_MS = 24 * 3_600_000L

/** 格式变了就换一个数，旧的直接作废。 */
private const val FORMAT = 1
private const val HEAD = Int.SIZE_BYTES + Long.SIZE_BYTES

/** 最近一次读到的数据，下次打开时先拿出来显示，不用对着空白等。打开页面才读的那几项不存。 */
object Snapshots {
    /** 后台刚存好的，应用没关的话可以直接换上。 */
    val fresh = MutableSharedFlow<Snapshot>(extraBufferCapacity = 1)

    private fun file(context: Context) = PrivateFile(context, "last")

    /** 界面和后台任务可能同时在读，先开始的后读完时，不能盖掉更新的那一份。返回有没有存下来。 */
    @Synchronized
    fun save(context: Context, snapshot: Snapshot): Boolean {
        val file = file(context)
        val there = runCatching { ByteBuffer.wrap(file.read()).run { if (getInt() == FORMAT) getLong() else null } }.getOrNull()
        if (there != null && there in snapshot.at..System.currentTimeMillis()) return true
        val bytes = ByteArrayOutputStream()
        bytes.write(ByteBuffer.allocate(HEAD).putInt(FORMAT).putLong(snapshot.at).array())
        DataOutputStream(GZIPOutputStream(bytes)).use { out ->
            val kept = snapshot.output.filterKeys { !it.onDemand }
            out.writeInt(kept.size)
            for ((query, lines) in kept) {
                val text = lines.joinToString("\n").toByteArray()
                out.writeUTF(query.name)
                // 没有输出和只有一个空行，拼起来是一样的，要分开记。
                out.writeInt(if (lines.isEmpty()) -1 else text.size)
                out.write(text)
            }
        }
        return runCatching { file.write(bytes.toByteArray()) }.isSuccess
    }

    /** 没存过、存坏了、看不懂，或者过期了时为空。 */
    @Synchronized
    fun read(context: Context): Snapshot? {
        val file = file(context)
        val bytes = runCatching { file.read() }.getOrNull() ?: return null
        val saved = try {
            decode(bytes)
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        }
        return saved?.takeIf { System.currentTimeMillis() - it.at in 0..KEPT_MS } ?: null.also { file.delete() }
    }

    private fun decode(bytes: ByteArray): Snapshot? {
        val head = ByteBuffer.wrap(bytes)
        if (head.getInt() != FORMAT) return null
        val at = head.getLong()
        return DataInputStream(GZIPInputStream(bytes.inputStream(HEAD, bytes.size - HEAD)).buffered()).use { input ->
            val output = buildMap {
                repeat(input.readInt()) {
                    val query = Query.valueOf(input.readUTF())
                    val size = input.readInt()
                    if (size !in -1..MAX_BYTES) throw IOException("长度不对")
                    put(query, if (size < 0) emptyList() else String(ByteArray(size).also(input::readFully)).split('\n'))
                }
            }
            // 读到末尾，解压时才会核对校验和。
            if (input.read() >= 0) throw IOException("后面还有东西")
            Snapshot(at, output)
        }
    }
}

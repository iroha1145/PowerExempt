package local.powerexempt.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.powerexempt.data.Query
import local.powerexempt.data.hasUsage
import local.powerexempt.data.tr
import local.powerexempt.ui.BackgroundRun
import local.powerexempt.ui.Every
import local.powerexempt.ui.Way

private const val EVERY = "every"
private const val LAST_AT = "backgroundAt"
private const val LAST_FAILURE = "backgroundFailure"

/** 进程刚被后台任务拉起来时，Shizuku 送接口过来会慢一些。 */
private const val BINDER_MS = 10_000L

/**
 * 应用不在屏幕上时，由系统定时叫起来读一次，存好就结束。
 * 只走已经放行的路，不弹提示也不请求授权：无线调试只找后台留着的服务，不重新连接；root 管理器每次都可能弹提示，所以不读。
 */
class RefreshJob : JobService() {
    private val scope = MainScope()

    override fun onStartJob(params: JobParameters): Boolean {
        // 正看着的时候数字自己跳，反而打断。
        if (Session.shown > 0) return false
        scope.launch {
            val failure = try {
                refresh()
                null
            } catch (e: ReadFailure) {
                // 系统已经叫停的，不再记结果，也不用再说一声做完了。
                ensureActive()
                e.message
            }
            settings(this@RefreshJob).edit { putLong(LAST_AT, System.currentTimeMillis()).putString(LAST_FAILURE, failure) }
            jobFinished(params, false)
        }
        return true
    }

    /** 系统要收回时间，这次就不读了，等下一次。 */
    override fun onStopJob(params: JobParameters): Boolean {
        scope.coroutineContext.cancelChildren()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun refresh() {
        val at = System.currentTimeMillis()
        val output = when (Way.entries.firstOrNull { it.name == settings(this).getString(WAY, null) }) {
            Way.Wireless -> {
                val identity = KeyStore(this).saved ?: throw ReadFailure(tr("需要重新配对", "Pairing needed again"), "")
                val reader = WirelessReader(this, identity, quiet = { true })
                try {
                    reader.read(Basics)
                } finally {
                    reader.close()
                }
            }
            Way.Shizuku -> callShizuku {
                if (!shizukuRuns(BINDER_MS)) throw ReadFailure(tr("没等到 Shizuku", "Shizuku didn't show up"), "")
                if (!ShizukuReader.allowed) throw ReadFailure(tr("Shizuku 没有授权", "Shizuku permission not granted"), "")
                val reader = ShizukuReader(this)
                try {
                    reader.read(Basics)
                } finally {
                    reader.close()
                }
            }
            else -> throw ReadFailure(tr("还没有选好读取方式", "No access method chosen yet"), "")
        }.complete()
        // 刚清零时是空的，存了会冲掉还能看的那一份。只看一眼，不整理，省些电。
        if (!hasUsage(output.getValue(Query.Usage))) throw ReadFailure(tr("还没有耗电数据", "No battery usage data yet"), "")
        val snapshot = Snapshot(at, output)
        if (!withContext(Dispatchers.IO) { Snapshots.save(this@RefreshJob, snapshot) }) throw ReadFailure(tr("没能存下来", "Couldn't save the data"), "")
        Snapshots.fresh.tryEmit(snapshot)
    }

    companion object {
        private const val ID = 1

        private fun settings(context: Context): SharedPreferences = context.getSharedPreferences(SETTINGS, MODE_PRIVATE)

        fun every(context: Context) = Every.entries.firstOrNull { it.name == settings(context).getString(EVERY, null) } ?: Every.Half

        /** 上次在后台读的结果。 */
        fun last(context: Context) = settings(context).run {
            getLong(LAST_AT, 0).takeIf { it > 0 }?.let { BackgroundRun(it, getString(LAST_FAILURE, null)) }
        }

        fun set(context: Context, every: Every) = settings(context).edit { putString(EVERY, every.name) }

        /** 按设置排上定时任务，还没读成过，或者正在用 root 时不排。已经排好的不动，不然每打开一次应用，周期就从头算。 */
        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            val every = every(context)
            val way = settings(context).getString(WAY, null)
            if (every == Every.Off || way == null || way == Way.Root.name) return jobs.cancel(ID)
            val period = TimeUnit.MINUTES.toMillis(every.minutes.toLong())
            if (jobs.getPendingJob(ID)?.intervalMillis == period) return
            // 只在每个周期的后三分之一里跑，免得两次挨在一起。
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(context, RefreshJob::class.java)).setPeriodic(period, period / 3).setRequiresBatteryNotLow(true).build(),
            )
        }
    }
}

package local.powerexempt.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.IBinder
import androidx.core.content.edit
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.powerexempt.adb.Identity
import local.powerexempt.data.tr
import local.powerexempt.hyper.R
import local.powerexempt.ui.CODE_LENGTH
import local.powerexempt.ui.PairStep
import local.powerexempt.ui.Way

private const val CHANNEL = "pairing"
private const val NOTIFICATION = 1
private const val CODE = "code"

/** 系统的短时服务最多三分钟，安卓 13 没有这个限制，所以自己先停。 */
private const val LIMIT_MS = 170_000L

/**
 * 等配对码的这几分钟里留在后台：配对码只在系统的弹窗里显示，用户要离开应用去看，再从通知里填回来。
 * 最多三分钟，到点就停。
 */
class PairingService : Service() {
    private val scope = MainScope()
    private var watching: Job? = null
    private var deadline: Job? = null
    private var attempt: Job? = null
    private var port: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getStringExtra(CODE) ?: intent?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(CODE)?.toString()
        if (code == null) {
            listen()
        } else if (watching?.isActive != true) {
            // 服务已经停了，这个码是迟到的。
            stopSelf()
        } else {
            submit(code.filter { it in '0'..'9' })
        }
        return START_NOT_STICKY
    }

    /** 每次从应用里点过来，都重新算三分钟。 */
    private fun listen() {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, tr("无线调试配对", "Wireless debugging pairing"), NotificationManager.IMPORTANCE_HIGH))
        if (step.value != PairStep.Working) step.value = if (port == null) PairStep.Waiting else PairStep.Ready
        startForeground(NOTIFICATION, notification(step.value))
        if (watching?.isActive != true) watching = scope.launch {
            localPorts(PAIRING_SERVICE).collect(::onPort)
            // 正常情况下会一直找下去，走到这里就是没找起来。
            finish(PairStep.Failed)
        }
        deadline?.cancel()
        deadline = scope.launch {
            delay(LIMIT_MS)
            // 刚好在配对的话，等它出结果。
            attempt?.join()
            finish(PairStep.TimedOut)
        }
    }

    private fun onPort(found: Int?) {
        port = found
        if (step.value == PairStep.Working) return
        // 码填错后弹窗会自己关掉，提示要留到下一个弹窗出来。
        if (found != null) show(PairStep.Ready) else if (step.value != PairStep.Wrong) show(PairStep.Waiting)
    }

    private fun submit(code: String) {
        val target = port
        if (step.value == PairStep.Working) return
        if (target == null) return show(PairStep.Wrong)
        // 弹窗还开着，改对就行。
        if (code.length != CODE_LENGTH) return show(PairStep.Ready, tr("刚才填的不是 $CODE_LENGTH 位数字", "That wasn't a $CODE_LENGTH-digit number"))
        show(PairStep.Working)
        attempt = scope.launch {
            val result = withContext(Dispatchers.IO) { pairAndSave(target, code) }
            if (result.over) finish(result) else show(result)
        }
    }

    private fun pairAndSave(port: Int, code: String): PairStep {
        val keys = KeyStore(this)
        val identity = keys.saved ?: Identity.create()
        try {
            pairWith(port, code, identity)
        } catch (e: Exception) {
            // 多半是码不对。弹窗关了、对方回了看不懂的东西，也都只能再来一次。
            return PairStep.Wrong
        }
        return try {
            keys.save(identity)
            // 应用可能在后台被回收，下次打开要知道该走这条路。
            getSharedPreferences(SETTINGS, MODE_PRIVATE).edit { putString(WAY, Way.Wireless.name) }
            PairStep.Done
        } catch (e: IOException) {
            PairStep.Unsaved
        }
    }

    private fun show(next: PairStep, title: String? = null) {
        step.value = next
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(next, title))
    }

    /** 结果留在通知栏里，服务自己退出。 */
    private fun finish(result: PairStep) {
        deadline?.cancel()
        show(result)
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onTimeout(startId: Int) = finish(PairStep.TimedOut)

    override fun onDestroy() {
        scope.cancel()
        if (!step.value.over) step.value = PairStep.Idle
    }

    private fun notification(step: PairStep, note: String? = null): Notification {
        val (title, text) = when (step) {
            PairStep.Ready -> tr("填写 6 位配对码", "Enter the 6-digit pairing code") to tr("点“填写”，输入弹窗里的数字", "Tap “Enter code” and type the digits from the dialog")
            PairStep.Working -> tr("正在配对…", "Pairing…") to null
            PairStep.Wrong -> tr("配对码不对，或者弹窗已经关了", "Wrong code, or the dialog has closed") to tr("请再点一次“使用配对码配对设备”", "Tap “Pair device with pairing code” again")
            PairStep.Done -> tr("配对成功", "Paired") to tr("点这里回到耗电透视", "Tap to return to Battery Lens")
            PairStep.TimedOut -> tr("等得太久，已经停下", "Stopped after waiting too long") to tr("点这里回到耗电透视重新开始", "Tap to return to Battery Lens and start over")
            PairStep.Unsaved, PairStep.Failed -> tr("没能配对", "Pairing failed") to tr("点这里回到耗电透视看原因", "Tap to return to Battery Lens and see why")
            else -> tr("正在等配对码", "Waiting for the pairing code") to tr("在“无线调试”里点“使用配对码配对设备”", "In Wireless debugging, tap “Pair device with pairing code”")
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_monochrome).setContentTitle(note ?: title).setContentText(text)
            // 没配完时点通知不能跳走：一离开设置，系统的配对弹窗就关了。
            .setContentIntent(open.takeIf { step.over }).setOngoing(!step.over).setAutoCancel(step.over).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply { if (step == PairStep.Ready) addAction(reply()) }.build()
    }

    /** 系统要把填的内容写进这个意图，所以它得是可变的。 */
    private fun reply(): Notification.Action {
        val intent = PendingIntent.getService(this, 1, Intent(this, PairingService::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_monochrome), tr("填写", "Enter code"), intent)
            .addRemoteInput(RemoteInput.Builder(CODE).setLabel(tr("6 位配对码", "6-digit pairing code")).build()).build()
    }

    companion object {
        val step = MutableStateFlow(PairStep.Idle)

        /** 通知发出来用户看不看得到。 */
        fun canNotify(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

        fun start(context: Context) {
            context.startForegroundService(Intent(context, PairingService::class.java))
        }

        /** 界面已经接手，收起结果。 */
        fun clear(context: Context) {
            step.value = PairStep.Idle
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
        }

        fun submit(context: Context, code: String) {
            context.startService(Intent(context, PairingService::class.java).putExtra(CODE, code))
        }
    }
}

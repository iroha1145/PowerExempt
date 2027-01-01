package local.powerexempt.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import local.powerexempt.data.tr
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField

const val CODE_LENGTH = 6

/** 用手机自带的无线调试配对。配对码只在系统的弹窗里显示，离开弹窗它就作废，所以主要靠通知来填。 */
@Composable
fun PairPage(source: Source, ui: UiState) = SubPage(ui, Page.Pair.toString(), tr("用无线调试读取", "Read over wireless debugging"), ui::back) {
    item("steps") {
        Section(tr("三步配对", "Pair in three steps")) {
            Bullets(
                tr("手机连上 Wi-Fi，点下面的按钮，在开发者选项里打开“无线调试”。", "Connect the phone to Wi-Fi, tap the button below, then turn on Wireless debugging in Developer options."),
                tr("点进“无线调试”，再点“使用配对码配对设备”，会弹出 6 位配对码。", "Open Wireless debugging and tap “Pair device with pairing code”. A 6-digit code will appear."),
                tr("别关弹窗，下拉通知栏，把配对码填进耗电透视的通知里。", "Leave that dialog open, pull down the notification shade and enter the code in the Battery Lens notification."),
            )
            Gap(14.dp)
            TextButton(
                if (source.pairing == PairStep.Idle) tr("去打开无线调试", "Turn on Wireless debugging") else tr("再去一次设置", "Go to Settings again"), onClick = source::startPairing,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
    if (source.noticeBlocked) item("notice") {
        Section(tr("通知没有打开", "Notifications are off")) {
            Note(tr("配对码要从耗电透视的通知里填。不想打开通知的话，先把耗电透视和设置分屏，再填在这一页。", "The pairing code is entered in the Battery Lens notification. If you'd rather not turn notifications on, put Battery Lens and Settings side by side in split screen and enter the code on this page."))
            Gap(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(tr("打开通知", "Turn on"), onClick = source::openNoticeSettings, modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
                TextButton(tr("用分屏填", "Use split screen"), onClick = source::pairInSplit, modifier = Modifier.weight(1f))
            }
        }
    }
    if (source.pairing != PairStep.Idle) item("progress") { Progress(source) }
    item("notes") {
        Section(tr("遇到问题", "Troubleshooting")) {
            Layer(tr("没有开发者选项", "No Developer options?"), tr("在“关于手机”里连续点按版本号 7 次（小米点“OS 版本”），再回到设置里找“开发者选项”。", "In About phone, tap the build number 7 times (on Xiaomi, tap “OS version”), then go back to Settings and look for Developer options."), first = true)
            Layer(tr("通知里填不了", "Can't enter the code in the notification?"), tr("先把耗电透视和设置分屏，再点出配对码，就可以直接填在这一页。", "Put Battery Lens and Settings in split screen first, then bring up the pairing code. You can enter it right on this page."))
            Layer(tr("以后还要配对吗", "Will I need to pair again?"), tr("平时不用。重启手机或换了 Wi-Fi，系统可能会关掉无线调试，重新打开就能读。系统默认只把配对记录留 7 天，过了以后要重新连接时，得再配一次；在开发者选项里打开“停用 adb 授权超时功能”可以一直保留，对连过的电脑也有效。", "Not normally. After a restart or a change of Wi-Fi network, the system may turn Wireless debugging off. Turn it back on and reading works again. By default the system keeps a pairing for only 7 days, so reconnecting after that means pairing once more. Turning on “Disable adb authorization timeout” in Developer options keeps pairings for good, including those of computers you've connected."))
            Layer(tr("后台会留下什么", "What stays in the background?"), tr("连上一次后，会留一个只读的后台服务，之后刷新不用再连，也不会反复弹系统提示。它只听本机、只认耗电透视，一周没有读过会自己退出；在“说明与设置”的设置页里可以随时停止。", "After connecting once, a read-only background service stays running, so later refreshes don't need to reconnect and the system doesn't keep showing its prompt. It only listens on this device and only answers Battery Lens, and it quits by itself after a week without a read. You can stop it at any time on the Settings tab of Help & settings."))
            Layer(tr("应用能做什么", "What can the app do?"), tr("配对给的是系统的调试权限，应用只用它执行固定的只读查询，不改动任何设置。联网权限用来找到并连接本机的无线调试，数据不会传出手机。想收回时，先在那里停止后台服务，再到“无线调试”的已配对设备里删掉“耗电透视”。只删配对，已经在运行的服务不会停。", "Pairing grants the system's debugging permission. The app uses it only to run a fixed set of read-only queries and never changes any settings. The network permission is used to find and connect to wireless debugging on this device, and no data leaves the phone. To take access back, first stop the background service there, then remove “Battery Lens” under Paired devices in Wireless debugging. Removing the pairing alone doesn't stop a service that's already running."))
        }
    }
}

@Composable
private fun Progress(source: Source) = Section(tr("配对进度", "Pairing progress")) {
    Note(source.pairing.text)
    if (source.pairing != PairStep.Ready) return@Section
    val code = rememberTextFieldState()
    Gap(12.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            code, Modifier.weight(1f), label = tr("6 位配对码", "6-digit pairing code"), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            inputTransformation = { if (length > CODE_LENGTH || asCharSequence().any { it !in '0'..'9' }) revertAllChanges() }, lineLimits = TextFieldLineLimits.SingleLine,
        )
        TextButton(tr("配对", "Pair"), onClick = { source.pair(code.text.toString()) }, enabled = code.text.length == CODE_LENGTH, colors = ButtonDefaults.textButtonColorsPrimary())
    }
}

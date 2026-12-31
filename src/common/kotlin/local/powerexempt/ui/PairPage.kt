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
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField

const val CODE_LENGTH = 6

/** 用手机自带的无线调试配对。配对码只在系统的弹窗里显示，离开弹窗它就作废，所以主要靠通知来填。 */
@Composable
fun PairPage(source: Source, ui: UiState) = SubPage(ui, Page.Pair.toString(), "用无线调试读取", ui::back) {
    item("steps") {
        Section("三步配对") {
            Bullets(
                "手机连上 Wi-Fi，点下面的按钮，在开发者选项里打开“无线调试”。",
                "点进“无线调试”，再点“使用配对码配对设备”，会弹出 6 位配对码。",
                "别关弹窗，下拉通知栏，把配对码填进耗电透视的通知里。",
            )
            Gap(14.dp)
            TextButton(
                if (source.pairing == PairStep.Idle) "去打开无线调试" else "再去一次设置", onClick = source::startPairing,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
    if (source.noticeBlocked) item("notice") {
        Section("通知没有打开") {
            Note("配对码要从耗电透视的通知里填。不想打开通知的话，先把耗电透视和设置分屏，再填在这一页。")
            Gap(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton("打开通知", onClick = source::openNoticeSettings, modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
                TextButton("用分屏填", onClick = source::pairInSplit, modifier = Modifier.weight(1f))
            }
        }
    }
    if (source.pairing != PairStep.Idle) item("progress") { Progress(source) }
    item("notes") {
        Section("遇到问题") {
            Layer("没有开发者选项", "在“关于手机”里连续点按版本号 7 次（小米点“OS 版本”），再回到设置里找“开发者选项”。", first = true)
            Layer("通知里填不了", "先把耗电透视和设置分屏，再点出配对码，就可以直接填在这一页。")
            Layer("以后还要配对吗", "平时不用。重启手机或换了 Wi-Fi，系统可能会关掉无线调试，重新打开就能读。系统默认只把配对记录留 7 天，过了以后要重新连接时，得再配一次；在开发者选项里打开“停用 adb 授权超时功能”可以一直保留，对连过的电脑也有效。")
            Layer("后台会留下什么", "连上一次后，会留一个只读的后台服务，之后刷新不用再连，也不会反复弹系统提示。它只听本机、只认耗电透视，一周没有读过会自己退出；在“说明与设置”的设置页里可以随时停止。")
            Layer("应用能做什么", "配对给的是系统的调试权限，应用只用它执行固定的只读查询，不改动任何设置。联网权限用来找到并连接本机的无线调试，数据不会传出手机。想收回时，先在那里停止后台服务，再到“无线调试”的已配对设备里删掉“耗电透视”。只删配对，已经在运行的服务不会停。")
        }
    }
}

@Composable
private fun Progress(source: Source) = Section("配对进度") {
    Note(source.pairing.text)
    if (source.pairing != PairStep.Ready) return@Section
    val code = rememberTextFieldState()
    Gap(12.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            code, Modifier.weight(1f), label = "6 位配对码", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            inputTransformation = { if (length > CODE_LENGTH || asCharSequence().any { it !in '0'..'9' }) revertAllChanges() }, lineLimits = TextFieldLineLimits.SingleLine,
        )
        TextButton("配对", onClick = { source.pair(code.text.toString()) }, enabled = code.text.length == CODE_LENGTH, colors = ButtonDefaults.textButtonColorsPrimary())
    }
}

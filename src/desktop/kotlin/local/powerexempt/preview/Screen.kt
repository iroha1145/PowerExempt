package local.powerexempt.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import javax.swing.SwingUtilities
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skiko.MainUIDispatcher

/**
 * 一块不显示出来的屏幕。渲染、改状态和 Compose 自己的延时任务都在界面线程上，和手机一致；
 * 放在别的线程渲染会和它整理位置信息的任务撞车，偶尔崩溃。
 */
class Screen(width: Int, height: Int, density: Float, fontScale: Float = 1f, content: @Composable () -> Unit) {
    private var frame = 0L
    private val scene = onUi { ImageComposeScene(width, height, Density(density, fontScale), MainUIDispatcher) { content() } }

    /** 往后走 [frames] 帧，每帧之间让出线程，延时任务才有机会执行。 */
    fun advance(frames: Int) = repeat(frames) { onUi { scene.render(frame++ * 16_666_667L).close() } }

    fun resize(size: Constraints) = onUi { scene.constraints = size }

    fun scroll(steps: Int) = onUi {
        val at = Offset(420f, 1100f)
        repeat(steps) { scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(0f, 1f), timeMillis = 2000L + it) }
        scene.sendPointerEvent(PointerEventType.Exit, at, timeMillis = 2100L)
    }

    fun png(): ByteArray = onUi { scene.render(frame * 16_666_667L) }.encodeToData(EncodedImageFormat.PNG)!!.bytes

    fun close() = onUi { scene.close() }
}

fun <T> onUi(block: () -> T): T {
    var result: Result<T>? = null
    SwingUtilities.invokeAndWait { result = runCatching(block) }
    return result!!.getOrThrow()
}

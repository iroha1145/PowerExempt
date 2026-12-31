package local.powerexempt.app

import android.Manifest
import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.launch
import local.powerexempt.ui.App
import local.powerexempt.ui.AppTheme
import local.powerexempt.ui.Fold

class MainActivity : ComponentActivity() {
    private val session by viewModels<Session>()

    /** 不给通知权限也能配对：分屏后可以直接在应用里填配对码。 */
    private val askNotification = registerForActivityResult(RequestPermission()) { session.beginPairing() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { session.pairingAsked.collect { askNotification.launch(Manifest.permission.POST_NOTIFICATIONS) } }
        setContent {
            AppTheme(session.ui.accent, isSystemInDarkTheme()) {
                CompositionLocalProvider(LocalHapticFeedback provides haptics()) {
                    Box(clearOfCutout()) {
                        App(
                            session, session.ui, fold(), backHandler = { enabled, back -> BackHandler(enabled, back) },
                            onStatusBar = { lightIcons -> WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !lightIcons },
                        )
                    }
                }
            }
        }
    }

    /**
     * 横屏时系统按挖孔的宽度给整条侧边报边距，标题栏照着让开，标题、按钮和页签就偏到一边，和下面的卡片对不齐。
     * 挖孔没落在标题栏那一截就不用让：折叠屏内屏横过来，挖孔在状态栏那一行；直板机横过来，在侧边中间。
     */
    @Composable
    private fun clearOfCutout(): Modifier {
        val density = LocalDensity.current
        val sides = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
        val left = sides.getLeft(density, LayoutDirection.Ltr)
        val right = sides.getRight(density, LayoutDirection.Ltr)
        val bar = WindowInsets.statusBars.getTop(density)
        // 边距变了，说明转了屏或换了窗口，重新看挖孔在哪。
        val clear = remember(left, right, bar) {
            // 小米上这时 rootWindowInsets 里还没有挖孔，要从窗口测量信息取。
            val holes = windowManager.currentWindowMetrics.windowInsets.displayCutout?.boundingRects.orEmpty()
            // 圆孔的外框常比状态栏高出一点；标题栏连同页签约 120 dp。
            val from = bar + with(density) { 12.dp.roundToPx() }
            val to = bar + with(density) { 120.dp.roundToPx() }
            holes.isNotEmpty() && holes.none { it.bottom > from && it.top < to }
        }
        return if (clear) Modifier.consumeWindowInsets(sides) else Modifier
    }

    /** 马达普通的手机上，Compose 会把触感整个关掉。点按的这一种直接交给系统，震不震由系统的触感设置决定。 */
    @Composable
    private fun haptics(): HapticFeedback {
        val view = LocalView.current
        val usual = LocalHapticFeedback.current
        return remember(view, usual) {
            object : HapticFeedback {
                override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                    if (hapticFeedbackType == HapticFeedbackType.ContextClick) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) else usual.performHapticFeedback(hapticFeedbackType)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        session.onShow()
    }

    override fun onStop() {
        session.onHide()
        super.onStop()
    }

    /** 当前窗口里的折痕。坐标由系统按窗口给出，分屏和旋转时会重新给。 */
    @Composable
    private fun fold(): Fold? {
        val layout by remember { WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this) }.collectAsState(null)
        val feature = layout?.displayFeatures?.firstNotNullOfOrNull { it as? FoldingFeature } ?: return null
        val vertical = feature.orientation == FoldingFeature.Orientation.VERTICAL
        val bounds = feature.bounds
        return with(LocalDensity.current) {
            Fold(
                (if (vertical) bounds.left else bounds.top).toDp(), (if (vertical) bounds.right else bounds.bottom).toDp(), vertical,
                halfOpen = feature.state == FoldingFeature.State.HALF_OPENED, separating = feature.isSeparating,
            )
        }
    }
}

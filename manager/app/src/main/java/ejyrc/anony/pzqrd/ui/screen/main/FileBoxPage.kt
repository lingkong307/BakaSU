package ejyrc.anony.pzqrd.ui.screen.main

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.filebox.lite.FileBoxPanel
import ejyrc.anony.pzqrd.ui.util.LocalHandlePageChange
import ejyrc.anony.pzqrd.ui.util.LocalPagerPage
import ejyrc.anony.pzqrd.ui.util.LocalPagerState

/** 外部「打开方式 → 定位所在位置」送进来的路径中转：等「文件盒」那一页就绪再交出去。 */
/** 文件盒页是否正在前台：原生列表不在 Compose 的取景里，底栏模糊会糊成一块灰板，这一页改用实色。 */
object FileBoxPageState {
    var active by mutableStateOf(false)
}

object FileBoxLocate {
    var pendingPath by mutableStateOf<String?>(null)

    fun request(path: String?) {
        if (!path.isNullOrEmpty()) pendingPath = path
    }
}

/**
 * 「文件盒」页：把内置的双栏文件管理器直接铺进管理器的页面里，
 * 不跳 Activity，底栏一切换就是它。
 *
 * 宿主自己也有一条悬浮底栏，所以这里把文件盒底部那条玻璃操作栏整体抬高
 * [bottomPadding]，两块悬浮物上下错开，互不遮挡。
 */
@Composable
fun FileBoxPage(bottomPadding: Dp) {
    val pageIndex = LocalPagerPage.current ?: -1
    val pagerState = LocalPagerState.current
    val handlePageChange = LocalHandlePageChange.current
    val density = LocalDensity.current
    val liftPx = with(density) { bottomPadding.roundToPx() }
    val sysBars = WindowInsets.systemBars.asPaddingValues()
    val topPx = with(density) { sysBars.calculateTopPadding().roundToPx() }
    val navPx = with(density) { sysBars.calculateBottomPadding().roundToPx() }

    var panel by remember { mutableStateOf<FileBoxPanel?>(null) }
    val pendingPath = FileBoxLocate.pendingPath

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0E0F12))) {
        AndroidView(
            factory = { context ->
                FileBoxPanel(context).also {
                    it.setFlatChrome(true)
                    panel = it
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = {
                it.setHostInsets(topPx, navPx)
                it.setBottomLift(liftPx)
            },
        )
    }

    LaunchedEffect(topPx, navPx, liftPx, panel) {
        panel?.setHostInsets(topPx, navPx)
        panel?.setBottomLift(liftPx)
    }

    LaunchedEffect(pendingPath, panel) {
        val box = panel ?: return@LaunchedEffect
        val path = pendingPath ?: return@LaunchedEffect
        box.openIntent(Intent().putExtra("locate", path))
        FileBoxLocate.pendingPath = null
    }

    // 从终端/编辑器/别的页面回来后刷新两栏，别让列表停在旧状态
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, panel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> panel?.onShown()
                Lifecycle.Event.ON_PAUSE -> panel?.saveState()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            panel?.saveState()
        }
    }

    val active = pageIndex >= 0 && pagerState.currentPage == pageIndex

    LaunchedEffect(active) { FileBoxPageState.active = active }
    DisposableEffect(Unit) { onDispose { FileBoxPageState.active = false } }
    BackHandler(enabled = active) {
        val handled = panel?.handleBack() ?: false
        if (!handled) handlePageChange(0)
    }
}

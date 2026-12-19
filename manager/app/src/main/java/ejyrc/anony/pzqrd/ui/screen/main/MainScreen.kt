package ejyrc.anony.pzqrd.ui.screen.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ejyrc.anony.pzqrd.ui.activity.component.NavigationBar
import ejyrc.anony.pzqrd.ui.component.HorizontalPagerWithInteraction
import ejyrc.anony.pzqrd.ui.rememberMaterial3BlurBackdrop
import ejyrc.anony.pzqrd.ui.screen.BottomBarDestination
import ejyrc.anony.pzqrd.ui.theme.ThemeConfig
import ejyrc.anony.pzqrd.ui.theme.blurSource
import ejyrc.anony.pzqrd.ui.util.LocalBlurState
import ejyrc.anony.pzqrd.ui.util.LocalHandlePageChange
import ejyrc.anony.pzqrd.ui.util.LocalPagerState
import ejyrc.anony.pzqrd.ui.util.LocalPortraitState
import ejyrc.anony.pzqrd.ui.util.LocalSelectedPage
import ejyrc.anony.pzqrd.ui.util.LocalSnackbarHost
import ejyrc.anony.pzqrd.ui.viewmodel.HomeViewModel
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import top.yukonga.miuix.kmp.utils.PagerGestureNestedScrollConnection
import top.yukonga.miuix.kmp.utils.PagerInterceptionMode
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.pagerGestureOverride

@Composable
fun MainScreen(
    pagerInterceptionMode: Int = PagerInterceptionMode.CrossAxisInterceptor.ordinal,
) {
    val themeConfig: ThemeConfig = koinInject()
    val homeViewModel = koinViewModel<HomeViewModel>()
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val pages = remember(homeState.systemStatus.isFullFeatured) {
        BottomBarDestination.getPages(homeState.systemStatus.isFullFeatured)
    }

    val coroutineScope = rememberCoroutineScope()
    var uiSelectedPage by rememberSaveable { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(
        initialPage = uiSelectedPage,
        pageCount = { pages.size },
    )
    var userScrollEnabled by remember { mutableStateOf(true) }
    var animating by remember { mutableStateOf(false) }
    var animateJob by remember { mutableStateOf<Job?>(null) }
    var lastRequestedPage by remember { mutableIntStateOf(pagerState.currentPage) }

    val pagerMode = PagerInterceptionMode.entries.getOrElse(pagerInterceptionMode) {
        PagerInterceptionMode.Native
    }
    val interceptPagerGestures = pagerMode == PagerInterceptionMode.CrossAxisInterceptor

    val fileBoxIndex = remember(pages) { pages.indexOf(BottomBarDestination.FileBox) }

    val handlePageChange: (Int) -> Unit = remember(pagerState, coroutineScope, pages) {
        { page ->
            if (page !in pages.indices) return@remember
            uiSelectedPage = page

            if (page == pagerState.currentPage) {
                if (animateJob != null && lastRequestedPage != page) {
                    animateJob?.cancel()
                    animateJob = null
                    animating = false
                    userScrollEnabled = true
                }
                lastRequestedPage = page
            } else if (animateJob == null || lastRequestedPage != page) {
                animateJob?.cancel()
                animating = true
                userScrollEnabled = false
                lastRequestedPage = page
                animateJob = coroutineScope.launch {
                    try {
                        // A held pager gesture owns the scroll mutation at UserInput
                        // priority. Stop it explicitly so a navigation tap always wins.
                        pagerState.scroll(MutatePriority.PreventUserInput) { }
                        pagerState.animateScrollToPage(page)
                    } finally {
                        if (animateJob === this) {
                            animating = false
                            userScrollEnabled = true
                            animateJob = null
                            lastRequestedPage = pagerState.currentPage
                        }
                    }
                }
            }
        }
    }

    // 外部「打开方式」要求定位某个文件：直接切到文件盒那一页，不额外跳一次界面
    LaunchedEffect(fileBoxIndex, FileBoxLocate.pendingPath) {
        if (fileBoxIndex >= 0 && FileBoxLocate.pendingPath != null) {
            handlePageChange(fileBoxIndex)
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            if (!animating) uiSelectedPage = page
        }
    }

    BackHandler(pagerState.currentPage != 0) {
        handlePageChange(0)
    }

    CompositionLocalProvider(
        LocalPagerState provides pagerState,
        LocalHandlePageChange provides handlePageChange,
        LocalSelectedPage provides uiSelectedPage,
    ) {
        val content = @Composable { paddingBottom: Dp ->
            HorizontalPagerWithInteraction(
                enableGestureOverride = false,
                modifier = Modifier
                    .fillMaxSize()
                    .pagerGestureOverride(
                        pagerState = pagerState,
                        mode = pagerMode,
                        enabled = userScrollEnabled,
                    ),
                state = pagerState,
                userScrollEnabled = userScrollEnabled && !interceptPagerGestures &&
                    pages.getOrNull(pagerState.currentPage) != BottomBarDestination.FileBox,
                pageNestedScrollConnection = if (interceptPagerGestures) {
                    PagerGestureNestedScrollConnection
                } else {
                    PagerDefaults.pageNestedScrollConnection(
                        state = pagerState,
                        orientation = androidx.compose.foundation.gestures.Orientation.Horizontal,
                    )
                },
                flingBehavior = PagerDefaults.flingBehavior(
                    state = pagerState,
                    snapAnimationSpec = PagerNavigationSpringSpec,
                ),
            ) { pageIndex ->
                if (pages.isEmpty()) return@HorizontalPagerWithInteraction

                val snackBarHostState = remember { SnackbarHostState() }
                CompositionLocalProvider(
                    LocalSnackbarHost provides snackBarHostState,
                    LocalBlurState provides rememberMaterial3BlurBackdrop(
                        enableBlur = themeConfig.isEnableBlur,
                        pagerState = pagerState,
                        pagerPage = pageIndex,
                    ),
                ) {
                    val destination = pages[pageIndex]
                    destination.direction(paddingBottom)
                }
            }
        }

        Scaffold(
            // 定制包：横屏也强制走底部导航（悬浮底栏），不再切成侧边 NavigationRail
            contentWindowInsets = WindowInsets(),
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                NavigationBar(
                    destinations = pages,
                    isBottomBar = true,
                )
            },
            containerColor = Color.Transparent,
        ) { innerPadding ->
            Box(
                modifier = Modifier.blurSource(),
            ) {
                content(innerPadding.calculateBottomPadding())
            }
        }
    }
}

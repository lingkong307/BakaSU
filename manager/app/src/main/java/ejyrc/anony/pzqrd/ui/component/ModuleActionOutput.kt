package ejyrc.anony.pzqrd.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Close
import androidx.compose.material.icons.twotone.Save
import androidx.compose.material.icons.twotone.Send
import androidx.compose.material.icons.twotone.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ejyrc.anony.pzqrd.R
import ejyrc.anony.pzqrd.ui.component.settings.AppBackButton
import ejyrc.anony.pzqrd.ui.theme.CardConfig
import ejyrc.anony.pzqrd.ui.theme.ThemeConfig
import ejyrc.anony.pzqrd.ui.theme.blurEffect
import ejyrc.anony.pzqrd.ui.theme.blurSource
import ejyrc.anony.pzqrd.ui.theme.monospaceFontFamily
import ejyrc.anony.pzqrd.ui.util.LocalSnackbarHost
import ejyrc.anony.pzqrd.ui.util.adaptiveScaffoldWindowInsets
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModuleActionOutput(
    output: String,
    running: Boolean,
    title: String,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onSendInput: ((String) -> Unit)? = null,
    onStop: (() -> Unit)? = null,
    result: String? = null,
    resultColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val snackBarHost = LocalSnackbarHost.current
    val state = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    LaunchedEffect(Unit) {
        scrollBehavior.state.heightOffset = scrollBehavior.state.heightOffsetLimit
    }
    // 运行中也允许返回：离开页面会关掉会话，脚本随之结束
    BackHandler { onBack() }
    Scaffold(
        topBar = {
            TopBar(
                isActionRunning = running,
                title = title,
                onBack = onBack,
                onSave = onSave,
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            if (running) {
                onStop?.let { stop ->
                    ExtendedFloatingActionButton(
                        text = { Text(text = stringResource(R.string.stop)) },
                        icon = { Icon(Icons.TwoTone.Stop, contentDescription = null) },
                        onClick = stop,
                    )
                }
            } else {
                ExtendedFloatingActionButton(
                    text = { Text(text = stringResource(R.string.close)) },
                    icon = { Icon(Icons.TwoTone.Close, contentDescription = null) },
                    onClick = onBack,
                )
            }
        },
        bottomBar = {
            if (running) {
                onSendInput?.let { send -> InputBar(onSend = send) }
            }
        },
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = adaptiveScaffoldWindowInsets(),
        snackbarHost = { SwipeableSnackbarHost(hostState = snackBarHost) },
    ) { innerPadding ->
        KeyEventBlocker {
            it.key == Key.VolumeDown || it.key == Key.VolumeUp
        }
        LaunchedEffect(output) {
            state.animateScrollToItem(2) // Spacer(bottom)
        }
        LazyColumn(
            state = state,
            modifier = Modifier
                .fillMaxSize(1f)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .blurSource(),
        ) {
            item {
                Spacer(modifier = Modifier.height(innerPadding.calculateTopPadding() + 12.dp))
            }
            item {
                CatalogCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Text(
                        text = output,
                        fontSize = MaterialTheme.typography.bodySmall.fontSize,
                        fontFamily = monospaceFontFamily(),
                        lineHeight = MaterialTheme.typography.bodySmall.lineHeight,
                    )
                }
            }
            item {
                result?.let {
                    CatalogCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                it,
                                color = resultColor,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(innerPadding.calculateBottomPadding()))
            }
        }
    }
}

/** 运行中显示的输入条：脚本停在这里等输入时，直接把这一行写进它的 stdin。 */
@Composable
private fun InputBar(onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val submit = {
        if (text.isNotEmpty()) {
            onSend(text)
            text = ""
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f),
            singleLine = true,
            placeholder = { Text(text = "输入后发送给脚本") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = monospaceFontFamily()),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { submit() }),
        )
        Spacer(modifier = Modifier.width(8.dp))
        IconButton(onClick = submit) {
            Icon(imageVector = Icons.TwoTone.Send, contentDescription = null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TopBar(
    isActionRunning: Boolean,
    title: String,
    onBack: () -> Unit = {},
    onSave: () -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val themeConfig: ThemeConfig = koinInject()
    val cardConfig: CardConfig = koinInject()
    LargeFlexibleTopAppBar(
        modifier = Modifier.blurEffect(),
        title = { Text(title) },
        scrollBehavior = scrollBehavior,
        navigationIcon = {
            AppBackButton(
                onClick = onBack,
            )
        },
        actions = {
            IconButton(
                onClick = onSave,
                enabled = !isActionRunning,
            ) {
                Icon(
                    imageVector = Icons.TwoTone.Save,
                    contentDescription = stringResource(id = R.string.save_log),
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor =
                if (themeConfig.isEnableBlur) {
                    Color.Transparent
                } else {
                    MaterialTheme.colorScheme.surfaceContainer.copy(cardConfig.cardAlpha)
                },
            scrolledContainerColor =
                if (themeConfig.isEnableBlur) {
                    Color.Transparent
                } else {
                    MaterialTheme.colorScheme.surfaceContainer.copy(cardConfig.cardAlpha)
                },
        ),
        windowInsets = TopAppBarDefaults.windowInsets.add(WindowInsets(left = 12.dp)),
    )
}

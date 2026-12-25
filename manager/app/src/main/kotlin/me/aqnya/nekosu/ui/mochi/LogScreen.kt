package me.aqnya.nekosu.ui.mochi

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.LogSaveResult
import me.aqnya.nekosu.ui.viewmodel.LogScreenViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun LogScreen(
    title: String,
    text: String,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    running: Boolean = false,
    saveFileNamePrefix: String = "NekoSU_log",
    mimeType: String = "text/plain",
    extraActions: @Composable () -> Unit = {},
    showCloseOnFinish: Boolean = true,
    finishIsReboot: Boolean = false,
    trailingContent: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val viewModel = appViewModel<LogScreenViewModel> { LogScreenViewModel() }
    val scroll = rememberScrollState()

    KeepScreenOn(running)

    BackHandler(enabled = running) {}

    LaunchedEffect(Unit) {
        viewModel.results.collect { result ->
            val message =
                when (result) {
                    is LogSaveResult.Success -> {
                        context.getString(R.string.log_screen_saved, result.path)
                    }

                    is LogSaveResult.Failure -> {
                        context.getString(
                            R.string.log_screen_save_failed,
                            result.message ?: context.getString(R.string.log_screen_unknown_error),
                        )
                    }
                }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(text) {
        if (text.isNotEmpty()) {
            withFrameNanosCompat()
            scroll.animateScrollTo(scroll.maxValue)
        }
    }

    Box(modifier.fillMaxSize()) {
        MochiLazyCompactTitleScaffold(
            title = title,
            modifier = Modifier.fillMaxSize(),
            navigationIcon = { MochiBackButton(onClick = onExit) },
            actions = {
                MochiBarGroup(navId = "log.screen.actions") {
                    MochiBarGroupItem(
                        onClick = { viewModel.save(context, text, saveFileNamePrefix, mimeType) },
                        navId = "log.screen.save",
                        contentKey = "download",
                    ) { MochiIonicon("download-outline") }
                }
                extraActions()
            },
        ) {
            item(key = "console") {
                Console(
                    text = if (text.isBlank()) "…" else text,
                    scroll = scroll,
                    modifier = Modifier.fillParentMaxHeight(),
                )
            }
        }

        if (!running && showCloseOnFinish) {
            val closeLabel =
                stringResource(if (finishIsReboot) R.string.module_install_reboot else R.string.log_screen_close)
            MochiIconButton(
                onClick = onExit,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 28.dp)
                        .size(56.dp)
                        .semantics { contentDescription = closeLabel },
                style = MochiButtonStyle.Filled,
            ) {
                MochiIonicon(if (finishIsReboot) "power" else "close-circle", size = 26.dp)
            }
        }

        trailingContent()
    }
}

@Composable
private fun Console(
    text: String,
    scroll: ScrollState,
    modifier: Modifier = Modifier,
) {
    SelectionContainer {
        Text(
            text,
            style =
                MochiTheme.textStyles.footnote.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                ),
            color = MochiTheme.colorScheme.onSurface,
            modifier =
                modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

private suspend fun withFrameNanosCompat() {
    androidx.compose.runtime.withFrameNanos { }
}

package me.aqnya.nekosu.ui.miuix

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.LogSaveResult
import me.aqnya.nekosu.ui.viewmodel.LogScreenViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixLogScreen(
    title: String,
    text: String,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    running: Boolean = false,
    saveFileNamePrefix: String = "NekoSU_log",
    mimeType: String = "text/plain",
    footer: @Composable () -> Unit = {},
    showCloseOnFinish: Boolean = true,
    onReboot: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<LogScreenViewModel> { LogScreenViewModel() }
    val scroll = rememberScrollState()

    MiuixKeepScreenOn(running)
    BackHandler { if (!running) onExit() }

    LaunchedEffect(text) {
        if (text.isNotEmpty()) {
            androidx.compose.runtime.withFrameNanos { }
            scroll.scrollTo(scroll.maxValue)
        }
    }
    LaunchedEffect(viewModel, context) {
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

    MiuixPage(
        expandable = false,
        title = title,
        modifier = modifier,
        onBack = if (running) null else onExit,
        actions = {
            if (text.isNotBlank()) {
                MiuixBarButton(MiuixIcons.Symbol.Download.toImageVector(), stringResource(R.string.save_log)) {
                    viewModel.save(context, text, saveFileNamePrefix, mimeType)
                }
            }
        },
        bottomBar = {
            if (!running && showCloseOnFinish) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        footer()
                        TextButton(
                            text = stringResource(if (onReboot != null) R.string.module_install_reboot else R.string.log_screen_close),
                            onClick = onReboot ?: onExit,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                }
            }
        },
    ) {
        item(key = "console") {
            Card(modifier = Modifier.fillMaxWidth().fillParentMaxHeight()) {
                MiuixConsole(text = text.ifBlank { "…" }, scroll = scroll, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun MiuixConsole(
    text: String,
    scroll: ScrollState,
    modifier: Modifier = Modifier,
) {
    SelectionContainer {
        Text(
            text = text,
            style =
                MiuixTheme.textStyles.footnote1.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                ),
            color = MiuixTheme.colorScheme.onSurface,
            modifier =
                modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun MiuixKeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        val previous = view.keepScreenOn
        if (enabled) view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
}

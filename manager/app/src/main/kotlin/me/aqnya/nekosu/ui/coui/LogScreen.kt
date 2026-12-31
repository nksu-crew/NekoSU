package me.aqnya.nekosu.ui.coui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Close
import androidx.compose.material.icons.twotone.Download
import androidx.compose.material.icons.twotone.PowerSettingsNew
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
import io.github.suqi8.coui.kmp.basic.FloatingActionButton
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.LogSaveResult
import me.aqnya.nekosu.ui.viewmodel.LogScreenViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
fun CouiLogScreen(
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
            androidx.compose.runtime.withFrameNanos { }
            scroll.animateScrollTo(scroll.maxValue)
        }
    }

    val colors = COUITheme.colorScheme
    Box(modifier.fillMaxSize()) {
        CouiPageScaffold(
            title = title,
            modifier = Modifier.fillMaxSize(),
            onBack = onExit,
            actions = {
                IconButton(onClick = { viewModel.save(context, text, saveFileNamePrefix, mimeType) }) {
                    Icon(
                        imageVector = Icons.TwoTone.Download,
                        contentDescription = null,
                        tint = colors.labelPrimary,
                    )
                }
                extraActions()
            },
        ) { scope ->
            SelectionContainer {
                Text(
                    text = if (text.isBlank()) "…" else text,
                    style =
                        COUITheme.textStyles.bodyS.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        ),
                    color = colors.labelPrimary,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(scope.contentPadding)
                            .verticalScroll(scroll)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        if (!running && showCloseOnFinish) {
            val closeLabel =
                stringResource(if (finishIsReboot) R.string.module_install_reboot else R.string.log_screen_close)
            FloatingActionButton(
                onClick = onExit,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 28.dp)
                        .semantics { contentDescription = closeLabel },
            ) {
                Icon(
                    imageVector = if (finishIsReboot) Icons.TwoTone.PowerSettingsNew else Icons.TwoTone.Close,
                    contentDescription = null,
                )
            }
        }

        trailingContent()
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

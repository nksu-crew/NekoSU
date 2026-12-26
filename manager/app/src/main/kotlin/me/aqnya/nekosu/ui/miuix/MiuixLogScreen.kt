package me.aqnya.nekosu.ui.miuix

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.LogExport
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close2
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MiuixLogScreen(
    title: String,
    text: String,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    running: Boolean = false,
    saveFileNamePrefix: String = "NekoSU_log",
    mimeType: String = "text/plain",
    extraActions: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
    showCloseOnFinish: Boolean = true,
    finishIsReboot: Boolean = false,
    trailingContent: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()

    MiuixKeepScreenOn(running)
    BackHandler(enabled = running) {}

    LaunchedEffect(text) {
        if (text.isNotEmpty()) {
            androidx.compose.runtime.withFrameNanos { }
            scroll.animateScrollTo(scroll.maxValue)
        }
    }

    fun saveLog() {
        if (saving || text.isBlank()) return
        saving = true
        scope.launch {
            val name =
                saveFileNamePrefix + "_" +
                    SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.getDefault()).format(Date()) + ".log"
            val saved =
                runCatching {
                    val temp = File(context.cacheDir, name).apply { writeText(text) }
                    LogExport.save(context, temp, name, mimeType)
                }
            saving = false
            val message =
                saved.fold(
                    onSuccess = { context.getString(R.string.log_screen_saved, it) },
                    onFailure = {
                        context.getString(
                            R.string.log_screen_save_failed,
                            it.message ?: context.getString(R.string.log_screen_unknown_error),
                        )
                    },
                )
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    Box(modifier.fillMaxSize()) {
        MiuixPage(
            title = title,
            onBack = onExit,
            actions = {
                IconButton(onClick = { saveLog() }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Download.toImageVector(),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                }
                extraActions()
            },
        ) {
            item(key = "console") {
                MiuixConsole(
                    text = if (text.isBlank()) "…" else text,
                    scroll = scroll,
                    modifier = Modifier.fillParentMaxHeight(),
                )
            }
            item(key = "footer") { footer() }
        }
        if (!running && showCloseOnFinish) {
            val actionLabel =
                stringResource(if (finishIsReboot) R.string.module_install_reboot else R.string.log_screen_close)
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 28.dp)
                        .size(56.dp)
                        .semantics { contentDescription = actionLabel },
            ) {
                IconButton(
                    onClick = onExit,
                    modifier = Modifier.size(56.dp),
                    backgroundColor = MiuixTheme.colorScheme.primary,
                ) {
                    Icon(
                        imageVector =
                            if (finishIsReboot) {
                                MiuixIcons.Symbol.Refresh.toImageVector()
                            } else {
                                MiuixIcons.Symbol.Close2.toImageVector()
                            },
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
        trailingContent()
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
    DisposableEffect(enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

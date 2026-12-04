package me.aqnya.nekosu.ui.log

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.LogExport
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    footer: @Composable () -> Unit = {},
    trailingContent: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var saving by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()

    KeepScreenOn(running)

    BackHandler(enabled = running) {}

    LaunchedEffect(text) {
        if (text.isNotEmpty()) {
            withFrameNanosCompat()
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
        MochiLazyCompactTitleScaffold(
            title = title,
            modifier = Modifier.fillMaxSize(),
            navigationIcon = { MochiBackButton(onClick = onExit) },
            actions = {
                MochiBarGroup(navId = "log.screen.actions") {
                    MochiBarGroupItem(
                        onClick = { saveLog() },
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
            item(key = "footer") { footer() }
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

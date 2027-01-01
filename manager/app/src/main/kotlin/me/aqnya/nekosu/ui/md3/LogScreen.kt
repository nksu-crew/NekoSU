package me.aqnya.nekosu.ui.md3

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.LogSaveResult
import me.aqnya.nekosu.ui.viewmodel.LogScreenViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3LogScreen(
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
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Md3KeepScreenOn(running)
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
            withFrameNanos { }
            scroll.animateScrollTo(scroll.maxValue)
        }
    }

    Box(modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = { Text(title, fontWeight = FontWeight.SemiBold) },
                    navigationIcon = { Md3BackButton(onClick = onExit) },
                    actions = {
                        IconButton(onClick = { viewModel.save(context, text, saveFileNamePrefix, mimeType) }) {
                            Icon(Icons.TwoTone.Download, contentDescription = stringResource(R.string.save_log))
                        }
                        extraActions()
                    },
                    scrollBehavior = scrollBehavior,
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = cs.surfaceContainer,
                            scrolledContainerColor = cs.surfaceContainer,
                        ),
                )
            },
            containerColor = cs.surfaceContainer,
        ) { innerPadding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
            ) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    SelectionContainer {
                        Text(
                            text = if (text.isBlank()) "…" else text,
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                ),
                            color = cs.onSurface,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(scroll)
                                    .padding(8.dp),
                        )
                    }
                }
            }
        }

        if (!running && showCloseOnFinish) {
            FloatingActionButton(
                onClick = onExit,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 28.dp),
            ) {
                Icon(
                    imageVector = if (finishIsReboot) Icons.TwoTone.PowerSettingsNew else Icons.TwoTone.Close,
                    contentDescription = stringResource(if (finishIsReboot) R.string.module_install_reboot else R.string.log_screen_close),
                )
            }
        }

        trailingContent()
    }
}

@Composable
private fun Md3KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

package me.aqnya.nekosu.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.ModuleActionViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
fun MiuixModuleActionScreen(
    moduleId: String,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = appViewModel<ModuleActionViewModel> { ModuleActionViewModel() }
    val state by viewModel.state.collectAsState()
    LaunchedEffect(moduleId) { viewModel.ensureStarted(moduleId) }

    val text =
        state.text.ifBlank {
            if (state.running) "" else stringResource(R.string.module_action_empty)
        }

    MiuixLogScreen(
        title = stringResource(R.string.module_action_title, state.moduleName.ifBlank { moduleId }),
        text = text,
        running = state.running,
        onExit = {
            viewModel.cancel()
            viewModel.dismiss()
            onExit()
        },
        modifier = modifier,
        saveFileNamePrefix = "NekoSU_module_action_$moduleId",
    )
}

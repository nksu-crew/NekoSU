package me.aqnya.nekosu.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.MainActivity
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.InstallState
import me.aqnya.nekosu.ui.theme.findActivity
import me.aqnya.nekosu.ui.viewmodel.ModuleInstallViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
fun MiuixModuleInstallScreen(onExit: () -> Unit) {
    val viewModel = appViewModel<ModuleInstallViewModel> { ModuleInstallViewModel() }
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    DisposableEffect(context) {
        val activity = context.findActivity() as? MainActivity
        activity?.setConsumeVolumeKeys(true)
        onDispose { activity?.setConsumeVolumeKeys(false) }
    }

    fun leave() {
        if (state.running) return
        viewModel.dismiss()
        onExit()
    }

    MiuixLogScreen(
        title = miuixInstallTitle(state),
        text = state.text,
        running = state.running,
        onExit = { leave() },
        saveFileNamePrefix = "NekoSU_module_install",
        showCloseOnFinish = state.finished,
        onReboot = if (!state.failed && state.needsReboot) viewModel::reboot else null,
    )
}

@Composable
private fun miuixInstallTitle(state: InstallState): String =
    stringResource(
        when {
            state.running -> R.string.module_install_flashing
            state.failed -> R.string.module_install_failed_title
            state.started -> R.string.module_install_success_title
            else -> R.string.module_install_title
        },
    )

package me.aqnya.nekosu.ui.coui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Close
import androidx.compose.material.icons.twotone.PowerSettingsNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.FloatingActionButton
import io.github.suqi8.coui.kmp.basic.Icon
import me.aqnya.nekosu.MainActivity
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.InstallState
import me.aqnya.nekosu.ui.theme.findActivity
import me.aqnya.nekosu.ui.viewmodel.ModuleInstallViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
fun ModuleInstallScreen(
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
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

    CouiLogScreen(
        title = titleOf(state),
        text = state.text,
        running = state.running,
        onExit = { leave() },
        modifier = modifier,
        saveFileNamePrefix = "NekoSU_module_install",
        showCloseOnFinish = false,
        trailingContent = {
            if (state.finished) {
                val reboot = !state.failed && state.needsReboot
                val actionLabel =
                    stringResource(
                        if (reboot) R.string.module_install_reboot else R.string.module_install_close,
                    )
                FloatingActionButton(
                    onClick = {
                        if (reboot) viewModel.reboot() else leave()
                    },
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 28.dp)
                            .semantics { contentDescription = actionLabel },
                ) {
                    Icon(
                        imageVector = if (reboot) Icons.TwoTone.PowerSettingsNew else Icons.TwoTone.Close,
                        contentDescription = null,
                    )
                }
            }
        },
    )
}

@Composable
private fun titleOf(state: InstallState): String =
    stringResource(
        when {
            state.running -> R.string.module_install_flashing
            state.failed -> R.string.module_install_failed_title
            state.started -> R.string.module_install_success_title
            else -> R.string.module_install_title
        },
    )

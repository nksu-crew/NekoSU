package me.aqnya.nekosu.ui.module

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.InstallState
import me.aqnya.nekosu.data.ModuleInstallSession
import me.aqnya.nekosu.ui.log.LogScreen
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.icons.MochiIonicon

@Composable
fun ModuleInstallScreen(
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by ModuleInstallSession.state.collectAsState()

    fun leave() {
        if (state.running) return
        ModuleInstallSession.dismiss()
        onExit()
    }

    LogScreen(
        title = titleOf(state),
        text = state.text,
        running = state.running,
        onExit = { leave() },
        modifier = modifier,
        saveFileNamePrefix = "NekoSU_module_install",
        trailingContent = {
            if (state.finished && !state.failed) {
                val reboot = state.needsReboot
                val actionLabel =
                    stringResource(
                        if (reboot) R.string.module_install_reboot else R.string.module_install_close,
                    )
                MochiIconButton(
                    onClick = {
                        if (reboot) {
                            ModuleInstallSession.reboot()
                        } else {
                            leave()
                        }
                    },
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 28.dp)
                            .size(56.dp)
                            .semantics { contentDescription = actionLabel },
                    style = MochiButtonStyle.Filled,
                ) {
                    MochiIonicon(
                        if (reboot) "power" else "close-circle",
                        size = 26.dp,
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

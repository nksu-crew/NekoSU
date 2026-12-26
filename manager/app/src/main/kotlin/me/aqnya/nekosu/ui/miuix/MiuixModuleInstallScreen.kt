package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import me.aqnya.nekosu.MainActivity
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.InstallState
import me.aqnya.nekosu.ui.theme.findActivity
import me.aqnya.nekosu.ui.viewmodel.ModuleInstallViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close2
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
        showCloseOnFinish = false,
        trailingContent = {
            if (state.finished) {
                val reboot = !state.failed && state.needsReboot
                val actionLabel =
                    stringResource(
                        if (reboot) R.string.module_install_reboot else R.string.module_install_close,
                    )
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 28.dp)
                            .size(56.dp)
                            .semantics { contentDescription = actionLabel },
                ) {
                    IconButton(
                        onClick = {
                            if (reboot) {
                                viewModel.reboot()
                            } else {
                                leave()
                            }
                        },
                        modifier = Modifier.size(56.dp),
                        backgroundColor = MiuixTheme.colorScheme.primary,
                    ) {
                        Icon(
                            imageVector =
                                if (reboot) {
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
        },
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

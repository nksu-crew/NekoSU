package me.aqnya.nekosu.ui.miuix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.Reboot
import me.aqnya.nekosu.data.RebootTarget
import me.aqnya.nekosu.data.installer.InitBootInstallSession
import me.aqnya.nekosu.ui.viewmodel.InitBootInstallViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixInitBootInstallScreen(onBack: () -> Unit) {
    val installMethodNames =
        listOf(
            stringResource(R.string.install_method_auto),
            stringResource(R.string.install_method_manual),
        )
    val viewModel = appViewModel<InitBootInstallViewModel> { InitBootInstallViewModel(it) }
    val state by viewModel.state.collectAsState()
    val session = state.session
    val scope = rememberCoroutineScope()
    var showInstallConfirm by remember { mutableStateOf(false) }
    val pickImage =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) viewModel.setImage(uri)
        }
    val pickKo =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) viewModel.setLocalKo(uri)
        }

    fun leave() {
        if (session.running) return
        viewModel.dismissSession()
        onBack()
    }

    fun reboot() {
        if (session.running) return
        scope.launch { Reboot.perform(RebootTarget.SYSTEM) }
    }

    if (session.running || session.log.isNotEmpty()) {
        val finishIsReboot = session.success == true && state.selectedMethodIndex == 0
        MiuixLogScreen(
            title = miuixLogTitleOf(session),
            text = session.log,
            running = session.running,
            onExit = ::leave,
            saveFileNamePrefix = "NekoSU_init_boot",
            onReboot = if (finishIsReboot) ::reboot else null,
            footer = { MiuixInstallResult(session) },
        )
        return
    }

    val kmiNames = state.kmiNames
    val koName = state.selectedKoName
    val canPatch = state.canPatch
    val targetSlotNames =
        listOf(
            stringResource(R.string.installer_direct_current),
            stringResource(R.string.installer_direct_inactive),
        )

    MiuixPage(
        title = stringResource(R.string.installer_title),
        onBack = { leave() },
    ) {
        item(key = "module") {
            MiuixSection(title = stringResource(R.string.installer_section_module)) {
                if (state.hasRoot) {
                    MiuixDropdown(
                        title = stringResource(R.string.installer_method),
                        items = installMethodNames,
                        selectedIndex = state.selectedMethodIndex,
                        onSelectedIndexChange = viewModel::selectMethod,
                    )
                }
                if (state.canChooseTargetSlot) {
                    MiuixDropdown(
                        title = stringResource(R.string.installer_target_slot),
                        items = targetSlotNames,
                        selectedIndex = if (state.targetInactive) 1 else 0,
                        onSelectedIndexChange = { viewModel.selectTargetInactive(it == 1) },
                    )
                }
                ArrowPreference(
                    title = stringResource(R.string.installer_module),
                    summary = state.localKoName ?: koName ?: stringResource(R.string.installer_module_missing),
                    onClick = { pickKo.launch(arrayOf("*/*")) },
                )
                if (state.localKoUri == null && kmiNames.isNotEmpty()) {
                    MiuixDropdown(
                        title = stringResource(R.string.installer_kmi),
                        items = kmiNames,
                        selectedIndex = state.selectedKmiIndex,
                        onSelectedIndexChange = viewModel::selectKmi,
                    )
                }
            }
        }
        if (state.selectedMethodIndex != 0) {
            item(key = "image") {
                MiuixSection(title = stringResource(R.string.installer_section_image)) {
                    ArrowPreference(
                        title = stringResource(R.string.installer_image),
                        summary = state.imageName ?: stringResource(R.string.installer_image_none),
                        onClick = { pickImage.launch(arrayOf("*/*")) },
                    )
                }
            }
        }
        item(key = "patch") {
            TextButton(
                text =
                    stringResource(
                        if (state.selectedMethodIndex == 0) R.string.start_install else R.string.installer_generate,
                    ),
                onClick = {
                    if (state.selectedMethodIndex == 0) {
                        showInstallConfirm = true
                    } else {
                        viewModel.startPatch()
                    }
                },
                enabled = canPatch,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }

    if (showInstallConfirm) {
        val message = stringResource(R.string.installer_direct_confirm_message, state.targetPartitionName)
        MiuixConfirmDialog(
            visible = true,
            title = stringResource(R.string.installer_direct_confirm_title),
            message =
                if (state.targetInactive) {
                    "$message\n\n${stringResource(R.string.installer_direct_inactive_note)}"
                } else {
                    message
                },
            confirmText = stringResource(R.string.installer_direct_confirm),
            onConfirm = {
                showInstallConfirm = false
                viewModel.startPatch()
            },
            onDismissRequest = { showInstallConfirm = false },
        )
    }
}

@Composable
private fun miuixLogTitleOf(session: InitBootInstallSession.State): String =
    stringResource(
        when {
            session.running -> R.string.installer_running
            session.success == true -> R.string.installer_success_title
            session.done -> R.string.installer_failed
            else -> R.string.installer_title
        },
    )

@Composable
private fun MiuixInstallResult(session: InitBootInstallSession.State) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        session.result?.let { result ->
            Text(
                text = stringResource(R.string.installer_success, result),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.primary,
            )
        }
        if (session.done && session.success == false) {
            Text(
                text = stringResource(R.string.installer_failed),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.error,
            )
        }
    }
}

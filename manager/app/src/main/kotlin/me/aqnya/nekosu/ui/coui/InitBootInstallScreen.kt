package me.aqnya.nekosu.ui.coui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.ViewList
import androidx.compose.material.icons.twotone.AttachFile
import androidx.compose.material.icons.twotone.Image
import androidx.compose.material.icons.twotone.Memory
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
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Text
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.Reboot
import me.aqnya.nekosu.data.RebootTarget
import me.aqnya.nekosu.data.installer.InitBootInstallSession
import me.aqnya.nekosu.ui.common.InitBootInstallConfirmDialog
import me.aqnya.nekosu.ui.viewmodel.InitBootInstallViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
fun InitBootInstallScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val installMethodNames =
        listOf(
            stringResource(R.string.install_method_auto),
            stringResource(R.string.install_method_manual),
        )
    val viewModel = appViewModel<InitBootInstallViewModel> { InitBootInstallViewModel(it) }
    val state by viewModel.state.collectAsState()
    val session = state.session
    val pickImage =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) viewModel.setImage(uri)
        }
    val pickKo =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) viewModel.setLocalKo(uri)
        }
    val scope = rememberCoroutineScope()
    var showInstallConfirm by remember { mutableStateOf(false) }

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
        CouiLogScreen(
            title = logTitleOf(session),
            text = session.log,
            running = session.running,
            onExit = {
                if (session.success == true && state.selectedMethodIndex == 0) reboot() else leave()
            },
            modifier = modifier,
            saveFileNamePrefix = "NekoSU_init_boot",
            finishIsReboot = session.success == true && state.selectedMethodIndex == 0,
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

    CouiPage(
        title = stringResource(R.string.installer_title),
        modifier = modifier,
        onBack = { leave() },
    ) {
        item(key = "module") {
            CouiSection(header = stringResource(R.string.installer_section_module)) {
                if (state.hasRoot) {
                    item {
                        CouiPickerRow(
                            title = stringResource(R.string.installer_method),
                            options = installMethodNames,
                            selectedIndex = state.selectedMethodIndex,
                            onSelect = viewModel::selectMethod,
                            icon = Icons.AutoMirrored.TwoTone.ViewList,
                        )
                    }
                }
                if (state.canChooseTargetSlot) {
                    item {
                        CouiPickerRow(
                            title = stringResource(R.string.installer_target_slot),
                            options = targetSlotNames,
                            selectedIndex = if (state.targetInactive) 1 else 0,
                            onSelect = { viewModel.selectTargetInactive(it == 1) },
                            icon = Icons.AutoMirrored.TwoTone.ViewList,
                        )
                    }
                }
                item {
                    CouiArrowRow(
                        title = stringResource(R.string.installer_module),
                        value = state.localKoName ?: koName ?: stringResource(R.string.installer_module_missing),
                        icon = Icons.TwoTone.AttachFile,
                        onClick = { pickKo.launch(arrayOf("*/*")) },
                    )
                }
                if (state.localKoUri == null && kmiNames.isNotEmpty()) {
                    item {
                        CouiPickerRow(
                            title = stringResource(R.string.installer_kmi),
                            options = kmiNames,
                            selectedIndex = state.selectedKmiIndex,
                            onSelect = viewModel::selectKmi,
                            icon = Icons.TwoTone.Memory,
                        )
                    }
                }
            }
        }
        if (state.selectedMethodIndex != 0) {
            item(key = "image") {
                CouiSection(header = stringResource(R.string.installer_section_image)) {
                    item {
                        CouiArrowRow(
                            title = stringResource(R.string.installer_image),
                            value = state.imageName ?: stringResource(R.string.installer_image_none),
                            summary = stringResource(R.string.installer_fastboot),
                            icon = Icons.TwoTone.Image,
                            onClick = { pickImage.launch(arrayOf("*/*")) },
                        )
                    }
                }
            }
        }
        item(key = "patch") {
            Button(
                onClick = {
                    if (state.selectedMethodIndex == 0) {
                        showInstallConfirm = true
                    } else {
                        viewModel.startPatch()
                    }
                },
                enabled = canPatch,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            ) {
                Text(
                    stringResource(
                        if (state.selectedMethodIndex == 0) R.string.start_install else R.string.installer_generate,
                    ),
                )
            }
        }
    }

    if (showInstallConfirm) {
        InitBootInstallConfirmDialog(
            targetPartition = state.targetPartitionName,
            inactiveTarget = state.targetInactive,
            onConfirm = {
                showInstallConfirm = false
                viewModel.startPatch()
            },
            onDismiss = { showInstallConfirm = false },
        )
    }
}

@Composable
private fun logTitleOf(session: InitBootInstallSession.State): String =
    stringResource(
        when {
            session.running -> R.string.installer_running
            session.success == true -> R.string.installer_success_title
            session.done -> R.string.installer_failed
            else -> R.string.installer_title
        },
    )

package me.aqnya.nekosu.ui.mochi

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.Reboot
import me.aqnya.nekosu.data.RebootTarget
import me.aqnya.nekosu.data.installer.InitBootInstallSession
import me.aqnya.nekosu.ui.common.InitBootInstallConfirmDialog
import me.aqnya.nekosu.ui.viewmodel.InitBootInstallViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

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
        LogScreen(
            title = logTitleOf(session),
            text = session.log,
            running = session.running,
            onExit = {
                if (session.success == true && state.selectedMethodIndex == 0) {
                    reboot()
                } else {
                    leave()
                }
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
        persistentListOf(
            stringResource(R.string.installer_direct_current),
            stringResource(R.string.installer_direct_inactive),
        )

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.installer_title),
        modifier = modifier,
        navigationIcon = { MochiBackButton(onClick = { leave() }) },
    ) {
        item(key = "module") {
            MochiListSection(
                header = stringResource(R.string.installer_section_module),
            ) {
                if (state.hasRoot) {
                    MochiListPickerRow(
                        stringResource(R.string.installer_method),
                        options = installMethodNames.toPersistentList(),
                        selectedIndex = state.selectedMethodIndex,
                        onSelect = viewModel::selectMethod,
                    )
                }
                if (state.canChooseTargetSlot) {
                    MochiListPickerRow(
                        stringResource(R.string.installer_target_slot),
                        options = targetSlotNames,
                        selectedIndex = if (state.targetInactive) 1 else 0,
                        onSelect = { viewModel.selectTargetInactive(it == 1) },
                    )
                }
                MochiListRow(
                    stringResource(R.string.installer_module),
                    value = state.localKoName ?: koName ?: stringResource(R.string.installer_module_missing),
                    leading = { Tile("cube", TileColors.Indigo) },
                    chevron = true,
                    onClick = { pickKo.launch(arrayOf("*/*")) },
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
                if (state.localKoUri == null && kmiNames.isNotEmpty()) {
                    MochiListPickerRow(
                        stringResource(R.string.installer_kmi),
                        options = persistentListOf(*kmiNames.toTypedArray()),
                        selectedIndex = state.selectedKmiIndex,
                        onSelect = viewModel::selectKmi,
                        leading = { Tile("chevron-expand", TileColors.Teal) },
                        leadingStyle = MochiListLeadingStyle.Tile,
                    )
                }
            }
        }
        if (state.selectedMethodIndex != 0) {
            item(key = "image") {
                MochiListSection(header = stringResource(R.string.installer_section_image)) {
                    MochiListRow(
                        stringResource(R.string.installer_image),
                        value = state.imageName ?: stringResource(R.string.installer_image_none),
                        subtitle = stringResource(R.string.installer_fastboot),
                        leading = { Tile("document-attach", TileColors.Green) },
                        chevron = true,
                        onClick = { pickImage.launch(arrayOf("*/*")) },
                        leadingStyle = MochiListLeadingStyle.Tile,
                    )
                }
            }
        }
        item(key = "patch") {
            MochiButton(
                onClick = {
                    if (state.selectedMethodIndex == 0) {
                        showInstallConfirm = true
                    } else {
                        viewModel.startPatch()
                    }
                },
                enabled = canPatch,
                style = MochiButtonStyle.Filled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.selectedMethodIndex == 0) {
                    Text(stringResource(R.string.start_install))
                } else {
                    Text(stringResource(R.string.installer_generate))
                }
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

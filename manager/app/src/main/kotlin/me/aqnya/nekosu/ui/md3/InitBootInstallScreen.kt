package me.aqnya.nekosu.ui.md3

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.InsertDriveFile
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.Reboot
import me.aqnya.nekosu.data.RebootTarget
import me.aqnya.nekosu.data.installer.InitBootInstallSession
import me.aqnya.nekosu.ui.common.InitBootInstallConfirmDialog
import me.aqnya.nekosu.ui.viewmodel.InitBootInstallViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3InitBootInstallScreen(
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
        Md3LogScreen(
            title = md3LogTitleOf(session),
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
    var showKmiDialog by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.installer_title), fontWeight = FontWeight.SemiBold) },
                navigationIcon = { Md3BackButton(onClick = { leave() }) },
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
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "note") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = cs.secondaryContainer.copy(alpha = 0.6f),
                ) {
                    Text(
                        text = stringResource(R.string.installer_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            if (state.hasRoot) {
                item(key = "method") {
                    Md3SectionHeader(stringResource(R.string.installer_method))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        installMethodNames.forEachIndexed { index, name ->
                            SegmentedButton(
                                selected = state.selectedMethodIndex == index,
                                onClick = { viewModel.selectMethod(index) },
                                shape = SegmentedButtonDefaults.itemShape(index, installMethodNames.size),
                            ) {
                                Text(name)
                            }
                        }
                    }
                }
            }

            item(key = "module") {
                Md3SectionHeader(stringResource(R.string.installer_section_module))
                val showKmi = state.localKoUri == null && kmiNames.isNotEmpty()
                val total = if (showKmi) 2 else 1
                Md3GroupColumn {
                    Md3GroupItem(index = 0, count = total) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.installer_module),
                            value = state.localKoName ?: koName ?: stringResource(R.string.installer_module_missing),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Inventory,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            chevron = true,
                            onClick = { pickKo.launch(arrayOf("*/*")) },
                        )
                    }
                    if (showKmi) {
                        Md3GroupItem(index = 1, count = total) {
                            Md3PreferenceRow(
                                title = stringResource(R.string.installer_kmi),
                                value = kmiNames.getOrNull(state.selectedKmiIndex),
                                leading = {
                                    Icon(
                                        imageVector = Icons.TwoTone.Tune,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                chevron = true,
                                onClick = { showKmiDialog = true },
                            )
                        }
                    }
                }
            }

            if (state.canChooseTargetSlot) {
                item(key = "target-slot") {
                    Md3SectionHeader(stringResource(R.string.installer_target_slot))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        targetSlotNames.forEachIndexed { index, name ->
                            SegmentedButton(
                                selected = state.targetInactive == (index == 1),
                                onClick = { viewModel.selectTargetInactive(index == 1) },
                                shape = SegmentedButtonDefaults.itemShape(index, targetSlotNames.size),
                            ) {
                                Text(name)
                            }
                        }
                    }
                }
            }

            if (state.selectedMethodIndex != 0) {
                item(key = "image") {
                    Md3SectionHeader(stringResource(R.string.installer_section_image))
                    Md3GroupColumn {
                        Md3GroupItem(index = 0, count = 1) {
                            Md3PreferenceRow(
                                title = stringResource(R.string.installer_image),
                                value = state.imageName ?: stringResource(R.string.installer_image_none),
                                subtitle = stringResource(R.string.installer_fastboot),
                                leading = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.TwoTone.InsertDriveFile,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                chevron = true,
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
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp),
                ) {
                    Text(
                        stringResource(
                            if (state.selectedMethodIndex == 0) R.string.start_install else R.string.installer_generate,
                        ),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }
    }

    if (showKmiDialog) {
        Md3PickerDialog(
            title = stringResource(R.string.installer_kmi),
            options = kmiNames,
            selectedIndex = state.selectedKmiIndex,
            onSelect = viewModel::selectKmi,
            onDismiss = { showKmiDialog = false },
        )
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
private fun md3LogTitleOf(session: InitBootInstallSession.State): String =
    stringResource(
        when {
            session.running -> R.string.installer_running
            session.success == true -> R.string.installer_success_title
            session.done -> R.string.installer_failed
            else -> R.string.installer_title
        },
    )

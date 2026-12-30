package me.aqnya.nekosu.ui.miuix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.ModuleEntry
import me.aqnya.nekosu.data.ModuleRepository
import me.aqnya.nekosu.data.ModuleUpdateInfo
import me.aqnya.nekosu.data.StagedModule
import me.aqnya.nekosu.ui.viewmodel.ImportPhase
import me.aqnya.nekosu.ui.viewmodel.ModuleEvent
import me.aqnya.nekosu.ui.viewmodel.ModuleViewModel
import me.aqnya.nekosu.ui.viewmodel.UpdatePhase
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import me.aqnya.nekosu.ui.webui.WebUIActivity
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassFloatingActionButton
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.icon.symbol.Store
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.icon.symbol.UploadCloud
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixModuleScreen(
    onOpenRepo: () -> Unit = {},
    onOpenInstall: () -> Unit = {},
    onOpenAction: (String) -> Unit = {},
    reloadEvents: Channel<Unit>? = null,
    modifier: Modifier = Modifier,
    searchExpanded: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    loader: (suspend () -> List<ModuleEntry>?)? = null,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<ModuleViewModel>(key = "module") { ModuleViewModel(it, ModuleRepository(loader)) }
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                ModuleEvent.OpenInstall -> onOpenInstall()
                is ModuleEvent.OpenAction -> onOpenAction(event.moduleId)
            }
        }
    }
    LaunchedEffect(reloadEvents) {
        reloadEvents?.receiveAsFlow()?.collect { viewModel.reload() }
    }
    val pickZip =
        rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            viewModel.importUris(uris)
        }

    var uninstallId by rememberSaveable { mutableStateOf<String?>(null) }
    MiuixPage(
        title = stringResource(R.string.module),
        modifier = modifier,
        refreshing = state.loading && state.modules.isNotEmpty(),
        onRefresh = viewModel::reload,
        navigationIcon = {
            MiuixBarButton(MiuixIcons.Symbol.Download.toImageVector(), stringResource(R.string.repo_title), onClick = onOpenRepo)
        },
        searchExpanded = searchExpanded,
        searchLabel = stringResource(R.string.mochi_search_modules),
        floatingActionButton = {
            GlassFloatingActionButton(
                onClick = { pickZip.launch("application/zip") },
                backdrop = LocalMiuixBackdrop.current,
            ) {
                Icon(
                    Icons.Rounded.Add,
                    stringResource(R.string.module_install),
                    Modifier.size(28.dp),
                    tint = MiuixTheme.colorScheme.onPrimary,
                )
            }
        },
        actions = {
            MiuixMenuButton(
                icon = MiuixIcons.Symbol.Sort1.toImageVector(),
                contentDescription = stringResource(R.string.mochi_more),
            ) { dismiss ->
                GlassPopupItem(
                    text = stringResource(R.string.module_sort_action_first),
                    selected = state.actionFirst,
                    onClick = {
                        viewModel.toggleActionFirst()
                        dismiss()
                    },
                )
                GlassPopupItem(
                    text = stringResource(R.string.module_sort_enabled_first),
                    selected = state.enabledFirst,
                    onClick = {
                        viewModel.toggleEnabledFirst()
                        dismiss()
                    },
                )
            }
        },
    ) { query ->
        val visible = state.copy(query = query.orEmpty()).visible
        when {
            state.loading && state.modules.isEmpty() -> {
                item(key = "loading") { MiuixLoading() }
            }

            visible.isEmpty() -> {
                item(key = "empty") {
                    MiuixEmptyState(
                        title =
                            stringResource(
                                when {
                                    state.failed -> R.string.module_load_failed
                                    !query.isNullOrBlank() -> R.string.mochi_no_results
                                    else -> R.string.module_empty
                                },
                            ),
                        icon = MiuixIcons.Symbol.Store.toImageVector(),
                    )
                    if (state.failed) {
                        TextButton(
                            text = stringResource(R.string.repo_retry),
                            onClick = viewModel::reload,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            else -> {
                items(visible, key = { "module-${it.id}" }, contentType = { "module" }) { module ->
                    val update = state.updates[module.id]
                    MiuixModuleCard(
                        module = module,
                        updateAvailable = update != null,
                        onToggle = { viewModel.toggleEnabled(module) },
                        onOpenWebUi = { context.startActivity(WebUIActivity.intent(context, module.id)) },
                        onUpdate = { if (update != null) viewModel.confirmUpdate(module, update) },
                        onUninstall = { uninstallId = module.id },
                        onUndoUninstall = { viewModel.undoUninstall(module) },
                        onAction = { viewModel.runAction(module) },
                    )
                }
            }
        }
    }

    uninstallId?.let { id ->
        val module = state.modules.firstOrNull { it.id == id && !it.remove } ?: return@let
        MiuixConfirmDialog(
            visible = true,
            title = stringResource(R.string.uninstall),
            message = stringResource(R.string.miuix_uninstall_prompt, module.name),
            confirmText = stringResource(R.string.uninstall),
            onConfirm = {
                uninstallId = null
                viewModel.uninstall(module)
            },
            onDismissRequest = { uninstallId = null },
        )
    }
    MiuixImportDialogs(
        phase = state.importPhase,
        onDismiss = viewModel::dismissImport,
        onConfirm = viewModel::beginInstall,
    )
    MiuixUpdateDialogs(
        phase = state.updatePhase,
        onDismiss = viewModel::dismissUpdate,
        onConfirm = viewModel::downloadUpdate,
        onCancelBusy = viewModel::cancelUpdate,
    )
}

@Composable
private fun MiuixUpdateDialogs(
    phase: UpdatePhase,
    onDismiss: () -> Unit,
    onConfirm: (ModuleEntry, ModuleUpdateInfo) -> Unit,
    onCancelBusy: () -> Unit,
) {
    when (phase) {
        UpdatePhase.Idle -> {}

        is UpdatePhase.Confirm -> {
            MiuixConfirmDialog(
                visible = true,
                title = stringResource(R.string.module_update_confirm_title, phase.module.name),
                message = stringResource(R.string.module_update_confirm_message, phase.info.version),
                confirmText = stringResource(R.string.module_update_download),
                onConfirm = { onConfirm(phase.module, phase.info) },
                onDismissRequest = onDismiss,
            )
        }

        is UpdatePhase.Downloading -> {
            OverlayDialog(
                show = true,
                title = stringResource(R.string.repo_downloading, (phase.progress * 100).toInt()),
                summary = phase.module.name,
                onDismissRequest = onCancelBusy,
            ) { MiuixLoading() }
        }

        is UpdatePhase.Failed -> {
            MiuixConfirmDialog(
                visible = true,
                title = stringResource(R.string.module_update),
                message = phase.message,
                confirmText = stringResource(android.R.string.ok),
                onConfirm = onDismiss,
                onDismissRequest = onDismiss,
                dismissText = null,
            )
        }
    }
}

@Composable
private fun MiuixImportDialogs(
    phase: ImportPhase,
    onDismiss: () -> Unit,
    onConfirm: (List<StagedModule>) -> Unit,
) {
    when (phase) {
        ImportPhase.Idle -> {}

        is ImportPhase.Confirm -> {
            MiuixConfirmDialog(
                visible = true,
                title = stringResource(R.string.module_install_title),
                message =
                    stringResource(
                        R.string.module_install_prompt_with_name,
                        phase.items.mapIndexed { i, item -> "\n${i + 1}. ${item.displayName}" }.joinToString(""),
                    ),
                confirmText = stringResource(R.string.module_install_action),
                onConfirm = { onConfirm(phase.items) },
                onDismissRequest = onDismiss,
            )
        }

        is ImportPhase.Failed -> {
            MiuixConfirmDialog(
                visible = true,
                title = stringResource(R.string.module_install_result),
                message = phase.message,
                confirmText = stringResource(android.R.string.ok),
                onConfirm = onDismiss,
                onDismissRequest = onDismiss,
                dismissText = null,
            )
        }
    }
}

@Composable
private fun MiuixModuleCard(
    module: ModuleEntry,
    updateAvailable: Boolean,
    onToggle: () -> Unit,
    onOpenWebUi: () -> Unit,
    onUpdate: () -> Unit,
    onUninstall: () -> Unit,
    onUndoUninstall: () -> Unit,
    onAction: () -> Unit,
) {
    val cs = MiuixTheme.colorScheme
    var expanded by rememberSaveable(module.id) { mutableStateOf(false) }
    val decoration = if (module.remove) TextDecoration.LineThrough else null
    val hasUpdate = updateAvailable && !module.remove
    val usable = module.enabled && !module.remove
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        insideMargin = PaddingValues(16.dp),
        onClick = if (module.description.isNotBlank()) ({ expanded = !expanded }) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = module.name,
                        modifier = Modifier.weight(1f, fill = false),
                        fontSize = 17.sp,
                        fontWeight = FontWeight(550),
                        textDecoration = decoration,
                        color = cs.onSurface,
                    )
                    if (module.metaModule) MiuixChip("META", cs.tertiaryContainer, cs.onTertiaryContainer)
                }
                if (module.version.isNotBlank()) {
                    ModuleMetadata(stringResource(R.string.miuix_module_version, module.version), decoration)
                }
                if (module.author.isNotBlank()) {
                    ModuleMetadata(stringResource(R.string.repo_author_value, module.author), decoration)
                }
                if (module.onUpdate && !module.remove) {
                    MiuixChip(stringResource(R.string.module_pending_reboot), cs.secondaryContainerVariant, cs.onSecondaryContainerVariant)
                }
            }
            Switch(
                modifier = Modifier.semantics { contentDescription = module.name },
                checked = module.enabled,
                onCheckedChange = { if (it != module.enabled) onToggle() },
                enabled = !module.remove,
            )
        }
        if (module.description.isNotBlank()) {
            Text(
                text = module.description,
                modifier = Modifier.padding(top = 8.dp).animateContentSize(),
                fontSize = 14.sp,
                textDecoration = decoration,
                color = cs.onSurfaceVariantSummary,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            thickness = 0.5.dp,
            color = cs.outline.copy(alpha = 0.5f),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (usable && module.hasAction) {
                ModuleButton(Icons.Rounded.PlayArrow, R.string.action, onAction, showLabel = !module.hasWebUi && !hasUpdate)
            }
            if (usable && module.hasWebUi) {
                ModuleButton(Icons.Rounded.Code, R.string.open, onOpenWebUi, showLabel = !module.hasAction && !hasUpdate)
            }
            Spacer(Modifier.weight(1f))
            if (hasUpdate) {
                ModuleButton(MiuixIcons.Symbol.UploadCloud.toImageVector(), R.string.module_update, onUpdate, update = true)
            }
            if (module.remove) {
                ModuleButton(MiuixIcons.Symbol.Undo.toImageVector(), R.string.undo, onUndoUninstall)
            } else {
                ModuleButton(MiuixIcons.Symbol.Delete.toImageVector(), R.string.uninstall, onUninstall, showLabel = !hasUpdate)
            }
        }
    }
}

@Composable
private fun ModuleMetadata(
    text: String,
    decoration: TextDecoration?,
) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight(550),
        textDecoration = decoration,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

@Composable
private fun ModuleButton(
    icon: ImageVector,
    labelRes: Int,
    onClick: () -> Unit,
    showLabel: Boolean = true,
    update: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val tint = if (update) colors.onTertiaryContainer else colors.onSecondaryContainer
    val label = stringResource(labelRes)
    IconButton(
        onClick = onClick,
        minHeight = 35.dp,
        minWidth = 35.dp,
        backgroundColor = if (update) colors.tertiaryContainer else colors.secondaryContainer.copy(alpha = 0.8f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (showLabel) 10.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, if (showLabel) null else label, Modifier.size(22.dp), tint = tint)
            if (showLabel) Text(label, color = tint, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        }
    }
}

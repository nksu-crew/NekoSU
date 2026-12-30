package me.aqnya.nekosu.ui.miuix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.Store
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
    loader: (suspend () -> List<ModuleEntry>?)? = null,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<ModuleViewModel>(key = "module") { ModuleViewModel(it, ModuleRepository(loader)) }
    val state by viewModel.state.collectAsState()
    val visible = remember(state.modules, state.query, state.actionFirst, state.enabledFirst) { state.visible }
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

    MiuixPage(
        title = stringResource(R.string.module),
        modifier = modifier,
        refreshing = state.loading && state.modules.isNotEmpty(),
        onRefresh = viewModel::reload,
        actions = {
            MiuixBarButton(MiuixIcons.Symbol.Store.toImageVector(), stringResource(R.string.repo_title), onClick = onOpenRepo)
            MiuixBarButton(MiuixIcons.Symbol.Add.toImageVector(), stringResource(R.string.module_install)) {
                pickZip.launch("application/zip")
            }
            MiuixMenuButton(
                icon = MiuixIcons.Symbol.Filter.toImageVector(),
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
    ) {
        item(key = "search") {
            MiuixSearch(state.query, stringResource(R.string.mochi_search_modules), viewModel::setQuery)
        }
        when {
            state.loading && state.modules.isEmpty() -> item(key = "loading") { MiuixLoading() }
            visible.isEmpty() ->
                item(key = "empty") {
                    MiuixEmptyState(
                        title =
                            stringResource(
                                when {
                                    state.failed -> R.string.module_load_failed
                                    state.query.isNotBlank() -> R.string.mochi_no_results
                                    else -> R.string.module_empty
                                },
                            ),
                        icon = MiuixIcons.Symbol.Store.toImageVector(),
                    )
                    if (state.failed) {
                        TextButton(text = stringResource(R.string.repo_retry), onClick = viewModel::reload, modifier = Modifier.fillMaxWidth())
                    }
                }
            else ->
                items(visible, key = { "module-${it.id}" }, contentType = { "module" }) { module ->
                    val update = state.updates[module.id]
                    MiuixModuleCard(
                        module = module,
                        updateAvailable = update != null,
                        onToggle = { viewModel.toggleEnabled(module) },
                        onOpenWebUi = { context.startActivity(WebUIActivity.intent(context, module.id)) },
                        onUpdate = { if (update != null) viewModel.confirmUpdate(module, update) },
                        onUninstall = { viewModel.uninstall(module) },
                        onUndoUninstall = { viewModel.undoUninstall(module) },
                        onAction = { viewModel.runAction(module) },
                    )
                }
        }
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
    MiuixSection {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = module.name,
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.headline1,
                    color = if (module.remove) cs.onSurfaceVariantSummary else cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(12.dp))
                Switch(
                    modifier = Modifier.semantics { contentDescription = module.name },
                    checked = module.enabled,
                    onCheckedChange = { if (it != module.enabled) onToggle() },
                    enabled = !module.remove,
                )
            }
            FlowRow(
                modifier = Modifier.padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (module.remove) {
                    MiuixChip(stringResource(R.string.uninstall), cs.errorContainer, cs.onErrorContainer)
                } else if (module.onUpdate) {
                    MiuixChip(stringResource(R.string.module_pending_reboot), cs.secondaryContainerVariant, cs.onSecondaryContainerVariant)
                }
                if (module.metaModule) MiuixChip("META")
                if (module.version.isNotBlank()) MiuixChip(module.version)
                if (module.author.isNotBlank()) {
                    Text(module.author, style = MiuixTheme.textStyles.footnote1, color = cs.onSurfaceVariantSummary)
                }
            }
            if (module.description.isNotBlank()) {
                Text(
                    text = module.description,
                    modifier = Modifier.clickable { expanded = !expanded }.padding(top = 10.dp),
                    style = MiuixTheme.textStyles.body2.copy(textDecoration = if (module.remove) TextDecoration.LineThrough else null),
                    color = cs.onSurfaceVariantSummary,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val usable = module.enabled && !module.remove
                    if (usable && module.hasAction) {
                        TextButton(text = stringResource(R.string.action), onClick = onAction)
                    }
                    if (usable && module.hasWebUi) {
                        TextButton(text = stringResource(R.string.open), onClick = onOpenWebUi)
                    }
                    if (updateAvailable && !module.remove) {
                        TextButton(text = stringResource(R.string.module_update), onClick = onUpdate)
                    }
                    if (module.remove) {
                        TextButton(text = stringResource(R.string.undo), onClick = onUndoUninstall)
                    }
                }
                if (!module.remove) {
                    val trashLabel = stringResource(R.string.uninstall)
                    IconButton(
                        onClick = onUninstall,
                        modifier = Modifier.semantics { contentDescription = trashLabel },
                    ) {
                        Icon(MiuixIcons.Symbol.Delete.toImageVector(), contentDescription = null, tint = cs.error)
                    }
                }
            }
        }
    }
}

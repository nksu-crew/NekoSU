package me.aqnya.nekosu.ui.miuix

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.LocalModuleImport
import me.aqnya.nekosu.data.ModuleActionSession
import me.aqnya.nekosu.data.ModuleEntry
import me.aqnya.nekosu.data.ModuleInstallSession
import me.aqnya.nekosu.data.ModuleStore
import me.aqnya.nekosu.data.ModuleUpdate
import me.aqnya.nekosu.data.ModuleUpdateInfo
import me.aqnya.nekosu.data.ModuleUpdates
import me.aqnya.nekosu.data.StagedModule
import me.aqnya.nekosu.ui.webui.WebUIActivity
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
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
    reloadKey: Int = 0,
    modifier: Modifier = Modifier,
    loader: suspend () -> List<ModuleEntry>? = { ModuleStore.load() },
) {
    val scope = rememberCoroutineScope()
    val modules = remember { mutableStateListOf<ModuleEntry>() }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var actionFirst by rememberSaveable { mutableStateOf(false) }
    var enabledFirst by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val updates by ModuleUpdates.updates.collectAsState()
    var updatePhase by remember { mutableStateOf<MiuixUpdatePhase>(MiuixUpdatePhase.Idle) }
    var updateJob by remember { mutableStateOf<Job?>(null) }

    suspend fun loadModules() {
        loading = true
        val loaded = loader()
        failed = loaded == null
        modules.clear()
        modules.addAll(loaded.orEmpty().distinctBy { it.id })
        loading = false
        ModuleUpdates.refresh(modules.toList())
    }

    LaunchedEffect(refreshKey, reloadKey) { loadModules() }

    var importPhase by remember { mutableStateOf<MiuixImportPhase>(MiuixImportPhase.Idle) }

    fun beginInstall(items: List<StagedModule>) {
        ModuleInstallSession.start(items)
        importPhase = MiuixImportPhase.Idle
        onOpenInstall()
    }

    val pickZip =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
            val data = result.data ?: return@rememberLauncherForActivityResult
            val uris =
                buildList {
                    val clip = data.clipData
                    if (clip != null) {
                        for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let(::add)
                    } else {
                        data.data?.let(::add)
                    }
                }
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            scope.launch {
                val staged =
                    try {
                        LocalModuleImport.stageAll(context, uris)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        importPhase = MiuixImportPhase.Failed(e.message ?: context.getString(R.string.module_import_read_failed))
                        return@launch
                    }
                if (staged.size == 1) beginInstall(staged) else importPhase = MiuixImportPhase.Confirm(staged)
            }
        }

    fun beginUpdateConfirm(
        module: ModuleEntry,
        info: ModuleUpdateInfo,
    ) {
        if (updateJob?.isActive == true) return
        updatePhase = MiuixUpdatePhase.Confirm(module, info)
    }

    fun beginUpdateDownload(
        module: ModuleEntry,
        info: ModuleUpdateInfo,
    ) {
        updatePhase = MiuixUpdatePhase.Downloading(module, 0f)
        updateJob =
            scope.launch {
                try {
                    val staged =
                        ModuleUpdate.download(context, module, info) { progress ->
                            updatePhase = MiuixUpdatePhase.Downloading(module, progress)
                        }
                    updatePhase = MiuixUpdatePhase.Idle
                    ModuleInstallSession.start(listOf(staged))
                    onOpenInstall()
                } catch (e: CancellationException) {
                    updatePhase = MiuixUpdatePhase.Idle
                    throw e
                } catch (e: Throwable) {
                    updatePhase =
                        MiuixUpdatePhase.Failed(
                            context.getString(
                                R.string.module_update_download_failed,
                                e.message ?: context.getString(R.string.error_network),
                            ),
                        )
                }
            }
    }

    fun cancelUpdate() {
        updateJob?.cancel()
        updateJob = null
        updatePhase = MiuixUpdatePhase.Idle
    }

    val searching = query.isNotBlank()
    val visible =
        modules
            .filter {
                !searching ||
                    it.name.contains(query, ignoreCase = true) ||
                    it.id.contains(query, ignoreCase = true) ||
                    it.description.contains(query, ignoreCase = true)
            }.sortedWith(
                when {
                    actionFirst -> compareByDescending<ModuleEntry> { it.hasAction }.thenByDescending { it.id }
                    enabledFirst -> compareByDescending<ModuleEntry> { it.enabled && !it.remove }
                    else -> compareBy { it.id }
                },
            )

    MiuixPage(
        title = stringResource(R.string.module),
        modifier = modifier,
        actions = {
            IconButton(onClick = onOpenRepo) {
                Icon(MiuixIcons.Symbol.Store.toImageVector(), contentDescription = null, tint = MiuixTheme.colorScheme.onSurface)
            }
            IconButton(
                onClick = {
                    pickZip.launch(
                        Intent(Intent.ACTION_GET_CONTENT).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        },
                    )
                },
                modifier = Modifier.semantics { contentDescription = "" },
            ) {
                Icon(MiuixIcons.Symbol.Add.toImageVector(), contentDescription = null, tint = MiuixTheme.colorScheme.onSurface)
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(MiuixIcons.Symbol.Filter.toImageVector(), contentDescription = null, tint = MiuixTheme.colorScheme.onSurface)
                }
                MiuixOptionMenu(show = menu, onDismissRequest = { menu = false }) {
                    DropdownImpl(
                        text = stringResource(R.string.module_sort_action_first),
                        optionSize = 2,
                        isSelected = actionFirst,
                        index = 0,
                        onSelectedIndexChange = {
                            actionFirst = !actionFirst
                            menu = false
                        },
                    )
                    DropdownImpl(
                        text = stringResource(R.string.module_sort_enabled_first),
                        optionSize = 2,
                        isSelected = enabledFirst,
                        index = 1,
                        onSelectedIndexChange = {
                            enabledFirst = !enabledFirst
                            menu = false
                        },
                    )
                }
            }
        },
    ) {
        item(key = "search") {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                label = stringResource(R.string.mochi_search_modules),
                useLabelAsPlaceholder = true,
                singleLine = true,
            )
        }
        when {
            loading && modules.isEmpty() -> {
                item(key = "loading") { MiuixLoading() }
            }

            visible.isEmpty() -> {
                item(key = "empty") {
                    MiuixEmptyState(
                        title =
                            stringResource(
                                when {
                                    searching -> R.string.mochi_no_results
                                    failed -> R.string.module_load_failed
                                    else -> R.string.module_empty
                                },
                            ),
                        icon = MiuixIcons.Symbol.Store.toImageVector(),
                    )
                }
            }

            else -> {
                visible.forEach { module ->
                    item(key = module.id) {
                        MiuixModuleCard(
                            module = module,
                            updateAvailable = updates[module.id] != null,
                            onToggle = {
                                scope.launch {
                                    if (ModuleStore.setEnabled(module.id, !module.enabled)) refreshKey++
                                }
                            },
                            onOpenWebUi = {
                                context.startActivity(WebUIActivity.intent(context, module.id))
                            },
                            onUpdate = {
                                updates[module.id]?.let { beginUpdateConfirm(module, it) }
                            },
                            onUninstall = {
                                scope.launch {
                                    if (ModuleStore.uninstall(module.id)) refreshKey++
                                }
                            },
                            onUndoUninstall = {
                                scope.launch {
                                    if (ModuleStore.undoUninstall(module.id)) refreshKey++
                                }
                            },
                            onAction = {
                                ModuleActionSession.start(module.id, module.name)
                                onOpenAction(module.id)
                            },
                        )
                    }
                }
            }
        }
    }

    MiuixImportDialogs(
        phase = importPhase,
        onDismiss = { importPhase = MiuixImportPhase.Idle },
        onConfirm = { items -> beginInstall(items) },
    )
    MiuixUpdateDialogs(
        phase = updatePhase,
        onDismiss = { updatePhase = MiuixUpdatePhase.Idle },
        onConfirm = { module, info -> beginUpdateDownload(module, info) },
        onCancelBusy = ::cancelUpdate,
    )
}

private sealed interface MiuixUpdatePhase {
    data object Idle : MiuixUpdatePhase

    data class Confirm(
        val module: ModuleEntry,
        val info: ModuleUpdateInfo,
    ) : MiuixUpdatePhase

    data class Downloading(
        val module: ModuleEntry,
        val progress: Float,
    ) : MiuixUpdatePhase

    data class Failed(
        val message: String,
    ) : MiuixUpdatePhase
}

private sealed interface MiuixImportPhase {
    data object Idle : MiuixImportPhase

    data class Confirm(
        val items: List<StagedModule>,
    ) : MiuixImportPhase

    data class Failed(
        val message: String,
    ) : MiuixImportPhase
}

@Composable
private fun MiuixUpdateDialogs(
    phase: MiuixUpdatePhase,
    onDismiss: () -> Unit,
    onConfirm: (ModuleEntry, ModuleUpdateInfo) -> Unit,
    onCancelBusy: () -> Unit,
) {
    when (phase) {
        MiuixUpdatePhase.Idle -> {}
        is MiuixUpdatePhase.Confirm -> {
            MiuixConfirmDialog(
                visible = true,
                title = stringResource(R.string.module_update_confirm_title, phase.module.name),
                message = stringResource(R.string.module_update_confirm_message, phase.info.version),
                confirmText = stringResource(R.string.module_update_download),
                onConfirm = { onConfirm(phase.module, phase.info) },
                onDismissRequest = onDismiss,
            )
        }

        is MiuixUpdatePhase.Downloading -> {
            OverlayDialog(
                show = true,
                title = stringResource(R.string.repo_downloading, (phase.progress * 100).toInt()),
                summary = phase.module.name,
                onDismissRequest = onCancelBusy,
            ) { MiuixLoading() }
        }

        is MiuixUpdatePhase.Failed -> {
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
    phase: MiuixImportPhase,
    onDismiss: () -> Unit,
    onConfirm: (List<StagedModule>) -> Unit,
) {
    when (phase) {
        MiuixImportPhase.Idle -> {}
        is MiuixImportPhase.Confirm -> {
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

        is MiuixImportPhase.Failed -> {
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
    Card(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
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
                    checked = module.enabled,
                    onCheckedChange = { if (it != module.enabled) onToggle() },
                    enabled = !module.remove,
                )
            }
            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (module.remove) {
                    MiuixChip(stringResource(R.string.uninstall), cs.errorContainer, cs.onErrorContainer)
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
                    modifier =
                        Modifier.padding(top = 10.dp).clickable(remember { MutableInteractionSource() }, indication = null) {
                            expanded =
                                !expanded
                        },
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
                Spacer(Modifier.weight(1f))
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

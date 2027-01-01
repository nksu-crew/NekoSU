package me.aqnya.nekosu.ui.md3

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.ArrowBack
import androidx.compose.material.icons.automirrored.twotone.Undo
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.ModuleEntry
import me.aqnya.nekosu.data.ModuleRepository
import me.aqnya.nekosu.data.ModuleUpdateInfo
import me.aqnya.nekosu.data.StagedModule
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.viewmodel.ImportPhase
import me.aqnya.nekosu.ui.viewmodel.ModuleEvent
import me.aqnya.nekosu.ui.viewmodel.ModuleViewModel
import me.aqnya.nekosu.ui.viewmodel.UpdatePhase
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import me.aqnya.nekosu.ui.webui.WebUIActivity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3ModuleScreen(
    onOpenRepo: () -> Unit = {},
    onOpenInstall: () -> Unit = {},
    onOpenAction: (String) -> Unit = {},
    reloadEvents: Channel<Unit>? = null,
    modifier: Modifier = Modifier,
    loader: (suspend () -> List<ModuleEntry>?)? = null,
) {
    val context = LocalContext.current
    val viewModel =
        appViewModel<ModuleViewModel>(key = "module") {
            ModuleViewModel(it, ModuleRepository(loader))
        }
    val state by viewModel.state.collectAsState()
    var menuExpanded by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(state.query.isNotBlank()) }
    val scope = rememberCoroutineScope()
    val hideKeyboard = rememberHideKeyboard()

    LaunchedEffect(Unit) {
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
            viewModel.importUris(uris)
        }

    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val visible = state.visible
    val searching = state.query.isNotBlank()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    if (searchExpanded) {
                        Md3SearchField(
                            query = state.query,
                            onQueryChange = viewModel::setQuery,
                            placeholder = stringResource(R.string.mochi_search_modules),
                            onSearch = { hideKeyboard() },
                            requestFocus = true,
                        )
                    } else {
                        Text(stringResource(R.string.module), fontWeight = FontWeight.SemiBold)
                    }
                },
                navigationIcon = {
                    if (searchExpanded) {
                        IconButton(
                            onClick = {
                                viewModel.setQuery("")
                                searchExpanded = false
                                hideKeyboard()
                            },
                        ) {
                            Icon(Icons.AutoMirrored.TwoTone.ArrowBack, contentDescription = stringResource(R.string.mochi_search_modules))
                        }
                    }
                },
                actions = {
                    if (!searchExpanded) {
                        IconButton(onClick = { searchExpanded = true }) {
                            Icon(Icons.TwoTone.Search, contentDescription = stringResource(R.string.mochi_search_modules))
                        }
                        IconButton(onClick = onOpenRepo) {
                            Icon(Icons.TwoTone.Storefront, contentDescription = stringResource(R.string.repo_title))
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
                        ) {
                            Icon(Icons.TwoTone.Add, contentDescription = stringResource(R.string.module_install))
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.TwoTone.FilterList, contentDescription = stringResource(R.string.mochi_more))
                            }
                            Md3DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                Md3DropdownMenuItem(
                                    text = stringResource(R.string.module_sort_action_first),
                                    onClick = {
                                        menuExpanded = false
                                        viewModel.toggleActionFirst()
                                    },
                                    index = 0,
                                    count = 2,
                                    selected = state.actionFirst,
                                )
                                Md3DropdownMenuItem(
                                    text = stringResource(R.string.module_sort_enabled_first),
                                    onClick = {
                                        menuExpanded = false
                                        viewModel.toggleEnabledFirst()
                                    },
                                    index = 1,
                                    count = 2,
                                    selected = state.enabledFirst,
                                )
                            }
                        }
                    }
                },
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
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                scope.launch {
                    isRefreshing = true
                    md3RunRefresh { viewModel.reloadNow() }
                    isRefreshing = false
                }
            },
            modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding()),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = innerPadding.calculateBottomPadding() + 24.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    state.loading && state.modules.isEmpty() -> {
                        item(key = "loading") { Md3LoadingBox() }
                    }

                    visible.isEmpty() -> {
                        item(key = "empty") {
                            Md3EmptyState(
                                title =
                                    stringResource(
                                        when {
                                            searching -> R.string.mochi_no_results
                                            state.failed -> R.string.module_load_failed
                                            else -> R.string.module_empty
                                        },
                                    ),
                                icon =
                                    when {
                                        searching -> Icons.TwoTone.Search
                                        state.failed -> Icons.TwoTone.Error
                                        else -> Icons.TwoTone.Extension
                                    },
                            )
                        }
                    }

                    else -> {
                        items(visible, key = { it.id }) { module ->
                            Md3ModuleCard(
                                module = module,
                                updateAvailable = state.updates[module.id] != null,
                                onToggle = { viewModel.toggleEnabled(module) },
                                onAction = { viewModel.runAction(module) },
                                onOpenWebUi = {
                                    hideKeyboard()
                                    context.startActivity(WebUIActivity.intent(context, module.id))
                                },
                                onUpdate = {
                                    state.updates[module.id]?.let { viewModel.confirmUpdate(module, it) }
                                },
                                onUninstall = { viewModel.uninstall(module) },
                                onUndoUninstall = { viewModel.undoUninstall(module) },
                            )
                        }
                    }
                }
            }
        }
    }

    Md3ImportDialogs(
        phase = state.importPhase,
        onDismiss = viewModel::dismissImport,
        onConfirm = viewModel::beginInstall,
    )

    Md3UpdateDialogs(
        phase = state.updatePhase,
        onDismiss = viewModel::dismissUpdate,
        onConfirm = viewModel::downloadUpdate,
        onCancelBusy = viewModel::cancelUpdate,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Md3ModuleCard(
    module: ModuleEntry,
    updateAvailable: Boolean,
    onToggle: () -> Unit,
    onAction: () -> Unit,
    onOpenWebUi: () -> Unit,
    onUpdate: () -> Unit,
    onUninstall: () -> Unit,
    onUndoUninstall: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var expanded by rememberSaveable(module.id) { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = module.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (module.remove) cs.onSurfaceVariant else cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (module.author.isNotBlank()) {
                        Text(
                            text = module.author,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Switch(
                    checked = module.enabled,
                    onCheckedChange = { if (it != module.enabled) onToggle() },
                    enabled = !module.remove,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    module.remove -> {
                        Md3StatusChip(
                            label = stringResource(R.string.uninstall),
                            containerColor = cs.errorContainer,
                            contentColor = cs.onErrorContainer,
                        )
                    }

                    module.metaModule -> {
                        Md3StatusChip(
                            label = "META",
                            containerColor = cs.tertiaryContainer,
                            contentColor = cs.onTertiaryContainer,
                        )
                    }
                }
                if (module.onUpdate && !module.remove) {
                    Md3StatusChip(
                        label = stringResource(R.string.module_pending_reboot),
                        containerColor = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer,
                    )
                }
                if (module.version.isNotBlank()) {
                    Md3StatusChip(
                        label = module.version,
                        containerColor = cs.surfaceContainerHighest,
                        contentColor = cs.onSurfaceVariant,
                    )
                }
            }

            if (module.description.isNotBlank()) {
                Text(
                    text = module.description,
                    style =
                        MaterialTheme.typography.bodyMedium.copy(
                            textDecoration = if (module.remove) TextDecoration.LineThrough else null,
                        ),
                    color = cs.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { expanded = !expanded },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val usable = module.enabled && !module.remove
                    if (usable && module.hasAction) {
                        Md3ModuleActionButton(Icons.TwoTone.PlayArrow, stringResource(R.string.action), onAction)
                    }
                    if (usable && module.hasWebUi) {
                        Md3ModuleActionButton(Icons.TwoTone.Public, stringResource(R.string.open), onOpenWebUi)
                    }
                    if (updateAvailable && !module.remove) {
                        Md3ModuleActionButton(Icons.TwoTone.CloudDownload, stringResource(R.string.module_update), onUpdate)
                    }
                    if (module.remove) {
                        Md3ModuleActionButton(Icons.AutoMirrored.TwoTone.Undo, stringResource(R.string.undo), onUndoUninstall)
                    }
                }
                if (!module.remove) {
                    FilledTonalIconButton(onClick = onUninstall) {
                        Icon(
                            imageVector = Icons.TwoTone.Delete,
                            contentDescription = stringResource(R.string.uninstall),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Md3ModuleActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        modifier = Modifier.height(36.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(6.dp))
        Text(text = label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Md3UpdateDialogs(
    phase: UpdatePhase,
    onDismiss: () -> Unit,
    onConfirm: (ModuleEntry, ModuleUpdateInfo) -> Unit,
    onCancelBusy: () -> Unit,
) {
    when (phase) {
        UpdatePhase.Idle -> {}

        is UpdatePhase.Confirm -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = { Icon(Icons.TwoTone.CloudDownload, contentDescription = null) },
                title = { Text(stringResource(R.string.module_update_confirm_title, phase.module.name)) },
                text = { Text(stringResource(R.string.module_update_confirm_message, phase.info.version)) },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
                },
                confirmButton = {
                    TextButton(onClick = { onConfirm(phase.module, phase.info) }) {
                        Text(stringResource(R.string.module_update_download))
                    }
                },
            )
        }

        is UpdatePhase.Downloading -> {
            AlertDialog(
                onDismissRequest = onCancelBusy,
                icon = { Icon(Icons.TwoTone.CloudDownload, contentDescription = null) },
                title = { Text(stringResource(R.string.repo_downloading, (phase.progress * 100).toInt())) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(phase.module.name)
                        LinearProgressIndicator(
                            progress = { phase.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = onCancelBusy) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }

        is UpdatePhase.Failed -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = { Icon(Icons.TwoTone.Error, contentDescription = null) },
                title = { Text(stringResource(R.string.module_update)) },
                text = { Text(phase.message) },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
                },
            )
        }
    }
}

@Composable
private fun Md3ImportDialogs(
    phase: ImportPhase,
    onDismiss: () -> Unit,
    onConfirm: (List<StagedModule>) -> Unit,
) {
    when (phase) {
        ImportPhase.Idle -> {}

        is ImportPhase.Confirm -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = { Icon(Icons.TwoTone.Extension, contentDescription = null) },
                title = { Text(stringResource(R.string.module_install_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.module_install_prompt_with_name,
                            phase.items.mapIndexed { i, item -> "\n${i + 1}. ${item.displayName}" }.joinToString(""),
                        ),
                    )
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
                },
                confirmButton = {
                    TextButton(onClick = { onConfirm(phase.items) }) {
                        Text(stringResource(R.string.module_install_action))
                    }
                },
            )
        }

        is ImportPhase.Failed -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = { Icon(Icons.TwoTone.Error, contentDescription = null) },
                title = { Text(stringResource(R.string.module_install_result)) },
                text = { Text(phase.message) },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
                },
            )
        }
    }
}

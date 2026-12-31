package me.aqnya.nekosu.ui.coui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Add
import androidx.compose.material.icons.twotone.CloudDownload
import androidx.compose.material.icons.twotone.Delete
import androidx.compose.material.icons.twotone.Error
import androidx.compose.material.icons.twotone.Extension
import androidx.compose.material.icons.twotone.FilterList
import androidx.compose.material.icons.twotone.Layers
import androidx.compose.material.icons.twotone.PlayArrow
import androidx.compose.material.icons.twotone.Public
import androidx.compose.material.icons.twotone.Refresh
import androidx.compose.material.icons.twotone.Search
import androidx.compose.material.icons.twotone.Storefront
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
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

@Composable
fun ModuleScreen(
    onOpenRepo: () -> Unit,
    onOpenInstall: () -> Unit,
    onOpenAction: (String) -> Unit,
    reloadEvents: Channel<Unit>,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val viewModel =
        appViewModel<ModuleViewModel>(key = "module") {
            ModuleViewModel(it, ModuleRepository())
        }
    val state by viewModel.state.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(state.query.isNotBlank()) }
    var pendingRemove by remember { mutableStateOf<ModuleEntry?>(null) }
    val hideKeyboard = rememberHideKeyboard()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                ModuleEvent.OpenInstall -> onOpenInstall()
                is ModuleEvent.OpenAction -> onOpenAction(event.moduleId)
            }
        }
    }
    LaunchedEffect(reloadEvents) {
        reloadEvents.receiveAsFlow().collect { viewModel.reload() }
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

    val modules = state.modules
    val loading = state.loading
    val failed = state.failed
    val query = state.query
    val actionFirst = state.actionFirst
    val enabledFirst = state.enabledFirst
    val updates = state.updates
    val visible = state.visible
    val installLabel = stringResource(R.string.module_install)
    val colors = COUITheme.colorScheme

    CouiPage(
        title = stringResource(R.string.module),
        modifier = modifier,
        actions = {
            IconButton(onClick = onOpenRepo) {
                Icon(
                    imageVector = Icons.TwoTone.Storefront,
                    contentDescription = stringResource(R.string.repo_title),
                    tint = colors.labelPrimary,
                )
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
                Icon(
                    imageVector = Icons.TwoTone.Add,
                    contentDescription = installLabel,
                    tint = colors.labelPrimary,
                )
            }
            IconButton(onClick = { menu = true }) {
                Icon(
                    imageVector = Icons.TwoTone.FilterList,
                    contentDescription = stringResource(R.string.mochi_more),
                    tint = colors.labelPrimary,
                )
            }
            IconButton(onClick = { scope.launch { viewModel.reloadNow() } }) {
                Icon(
                    imageVector = Icons.TwoTone.Refresh,
                    contentDescription = stringResource(R.string.su_refresh),
                    tint = colors.labelPrimary,
                )
            }
        },
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = viewModel::setQuery,
                expanded = searching,
                onExpandedChange = { active ->
                    searching = active
                    if (!active) {
                        viewModel.setQuery("")
                        hideKeyboard()
                    }
                },
                cancelText = stringResource(android.R.string.cancel),
                onSearch = { hideKeyboard() },
                label = stringResource(R.string.mochi_search_modules),
            )
        },
        overlays = {
            SortDialog(
                show = menu,
                actionFirst = actionFirst,
                enabledFirst = enabledFirst,
                onToggleActionFirst = viewModel::toggleActionFirst,
                onToggleEnabledFirst = viewModel::toggleEnabledFirst,
                onDismiss = { menu = false },
            )

            pendingRemove?.let { module ->
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.uninstall),
                    message = module.name,
                    confirmText = stringResource(R.string.uninstall),
                    onConfirm = {
                        viewModel.uninstall(module)
                        pendingRemove = null
                    },
                    onDismiss = { pendingRemove = null },
                    destructive = true,
                )
            }

            ImportDialogs(
                phase = state.importPhase,
                onDismiss = viewModel::dismissImport,
                onConfirm = viewModel::beginInstall,
            )

            UpdateDialogs(
                phase = state.updatePhase,
                onDismiss = viewModel::dismissUpdate,
                onConfirm = viewModel::downloadUpdate,
                onCancelBusy = viewModel::cancelUpdate,
            )
        },
    ) {
        when {
            loading && modules.isEmpty() -> {
                item(key = "loading") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 60.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CouiSectionSpinner()
                    }
                }
            }

            visible.isEmpty() -> {
                item(key = "empty") {
                    ModuleEmptyState(searching = query.isNotBlank(), failed = failed)
                }
            }

            else -> {
                visible.forEach { module ->
                    item(key = module.id) {
                        ModuleCard(
                            module = module,
                            updateAvailable = updates[module.id] != null,
                            onToggle = { viewModel.toggleEnabled(module) },
                            onAction = { viewModel.runAction(module) },
                            onOpenWebUi = {
                                hideKeyboard()
                                context.startActivity(WebUIActivity.intent(context, module.id))
                            },
                            onUpdate = {
                                updates[module.id]?.let { viewModel.confirmUpdate(module, it) }
                            },
                            onUninstall = { pendingRemove = module },
                            onUndoUninstall = { viewModel.undoUninstall(module) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SortDialog(
    show: Boolean,
    actionFirst: Boolean,
    enabledFirst: Boolean,
    onToggleActionFirst: () -> Unit,
    onToggleEnabledFirst: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!show) return
    OverlayDialog(
        show = true,
        title = stringResource(R.string.mochi_more),
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            CouiSection {
                item {
                    CouiSwitchRow(
                        title = stringResource(R.string.module_sort_action_first),
                        checked = actionFirst,
                        onCheckedChange = {
                            onToggleActionFirst()
                            onDismiss()
                        },
                    )
                }
                item {
                    CouiSwitchRow(
                        title = stringResource(R.string.module_sort_enabled_first),
                        checked = enabledFirst,
                        onCheckedChange = {
                            onToggleEnabledFirst()
                            onDismiss()
                        },
                    )
                }
            }
            DialogButtonBar(
                negative = null,
                positive =
                    DialogButtonBarAction(
                        text = stringResource(android.R.string.ok),
                        recommended = true,
                        onClick = onDismiss,
                    ),
            )
        }
    }
}

@Composable
private fun ModuleEmptyState(
    searching: Boolean,
    failed: Boolean,
) {
    val colors = COUITheme.colorScheme
    val text =
        stringResource(
            when {
                searching -> R.string.mochi_no_results
                failed -> R.string.module_load_failed
                else -> R.string.module_empty
            },
        )
    val icon =
        when {
            searching -> Icons.TwoTone.Search
            failed -> Icons.TwoTone.Error
            else -> Icons.TwoTone.Extension
        }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.labelSecondary,
            modifier = Modifier.size(44.dp),
        )
        Text(
            text = text,
            style = COUITheme.textStyles.bodyM,
            color = colors.labelSecondary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleCard(
    module: ModuleEntry,
    updateAvailable: Boolean,
    onToggle: () -> Unit,
    onAction: () -> Unit,
    onOpenWebUi: () -> Unit,
    onUpdate: () -> Unit,
    onUninstall: () -> Unit,
    onUndoUninstall: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    var expanded by rememberSaveable(module.id) { mutableStateOf(false) }
    val actionLabel = stringResource(R.string.action)
    val openLabel = stringResource(R.string.open)
    val uninstallLabel = stringResource(R.string.uninstall)
    val moduleIcon =
        when {
            module.remove -> Icons.TwoTone.Delete
            module.metaModule -> Icons.TwoTone.Layers
            module.hasAction -> Icons.TwoTone.PlayArrow
            module.hasWebUi -> Icons.TwoTone.Public
            else -> Icons.TwoTone.Extension
        }
    val iconTint =
        when {
            module.remove -> colors.error
            !module.enabled -> colors.labelTertiary
            else -> colors.primary
        }

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CouiTile(icon = moduleIcon, tint = iconTint)
                Text(
                    text = module.name,
                    modifier = Modifier.weight(1f),
                    style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.SemiBold),
                    color =
                        if (module.remove) {
                            colors.labelTertiary
                        } else if (module.enabled) {
                            colors.labelPrimary
                        } else {
                            colors.labelSecondary
                        },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Switch(
                    checked = module.enabled,
                    onCheckedChange = { if (it != module.enabled) onToggle() },
                    enabled = !module.remove,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    module.remove -> {
                        MetaChip(
                            text = uninstallLabel,
                            containerColor = colors.error.copy(alpha = 0.12f),
                            contentColor = colors.error,
                        )
                    }

                    module.metaModule -> {
                        MetaChip(
                            text = "META",
                            containerColor = colors.additional.copy(alpha = 0.12f),
                            contentColor = colors.additional,
                        )
                    }
                }
                if (module.onUpdate && !module.remove) {
                    MetaChip(
                        text = stringResource(R.string.module_pending_reboot),
                        containerColor = colors.primary.copy(alpha = 0.12f),
                        contentColor = colors.primary,
                    )
                }
                if (module.version.isNotBlank()) {
                    MetaChip(
                        text = module.version,
                        containerColor = colors.container8,
                        contentColor = colors.labelSecondary,
                    )
                }
                if (module.author.isNotBlank()) {
                    Text(
                        text = module.author,
                        style = COUITheme.textStyles.bodyS,
                        color = colors.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (module.description.isNotBlank()) {
                Text(
                    text = module.description,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { expanded = !expanded },
                    style =
                        COUITheme.textStyles.bodyS.copy(
                            textDecoration = if (module.remove) TextDecoration.LineThrough else null,
                        ),
                    color = colors.labelSecondary,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val usable = module.enabled && !module.remove
                    if (usable && module.hasAction) {
                        ModuleActionButton(Icons.TwoTone.PlayArrow, actionLabel, onAction)
                    }
                    if (usable && module.hasWebUi) {
                        ModuleActionButton(Icons.TwoTone.Public, openLabel, onOpenWebUi)
                    }
                    if (updateAvailable && !module.remove) {
                        ModuleActionButton(
                            Icons.TwoTone.CloudDownload,
                            stringResource(R.string.module_update),
                            onUpdate,
                        )
                    }
                    if (module.remove) {
                        ModuleActionButton(Icons.TwoTone.Refresh, stringResource(R.string.undo), onUndoUninstall)
                    }
                }
                if (!module.remove) {
                    IconButton(
                        onClick = onUninstall,
                        minWidth = 32.dp,
                        minHeight = 32.dp,
                        cornerRadius = 16.dp,
                    ) {
                        Icon(
                            imageVector = Icons.TwoTone.Delete,
                            contentDescription = uninstallLabel,
                            tint = colors.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaChip(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(containerColor)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = COUITheme.textStyles.tag,
            color = contentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun ModuleActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    Button(
        onClick = onClick,
        cornerRadius = ButtonDefaults.CornerRadiusSmall,
        minWidth = 0.dp,
        minHeight = 32.dp,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(contentColor = colors.primaryText),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primaryText,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Medium),
            color = colors.primaryText,
            maxLines = 1,
        )
    }
}

@Composable
private fun UpdateDialogs(
    phase: UpdatePhase,
    onDismiss: () -> Unit,
    onConfirm: (ModuleEntry, ModuleUpdateInfo) -> Unit,
    onCancelBusy: () -> Unit,
) {
    when (phase) {
        UpdatePhase.Idle -> {}

        is UpdatePhase.Confirm -> {
            CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.module_update_confirm_title, phase.module.name),
                message = stringResource(R.string.module_update_confirm_message, phase.info.version),
                confirmText = stringResource(R.string.module_update_download),
                onConfirm = { onConfirm(phase.module, phase.info) },
                onDismiss = onDismiss,
            )
        }

        is UpdatePhase.Downloading -> {
            OverlayDialog(
                show = true,
                title = stringResource(R.string.repo_downloading, (phase.progress * 100).toInt()),
                summary = phase.module.name,
                onDismissRequest = onCancelBusy,
            ) {
                DialogButtonBar(
                    negative =
                        DialogButtonBarAction(
                            text = stringResource(android.R.string.cancel),
                            onClick = onCancelBusy,
                        ),
                    positive = null,
                )
            }
        }

        is UpdatePhase.Failed -> {
            CouiNoticeDialog(
                show = true,
                title = stringResource(R.string.module_update),
                message = phase.message,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun ImportDialogs(
    phase: ImportPhase,
    onDismiss: () -> Unit,
    onConfirm: (List<StagedModule>) -> Unit,
) {
    when (phase) {
        ImportPhase.Idle -> {}

        is ImportPhase.Confirm -> {
            CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.module_install_title),
                message =
                    stringResource(
                        R.string.module_install_prompt_with_name,
                        phase.items.mapIndexed { i, item -> "\n${i + 1}. ${item.displayName}" }.joinToString(""),
                    ),
                confirmText = stringResource(R.string.module_install_action),
                onConfirm = { onConfirm(phase.items) },
                onDismiss = onDismiss,
            )
        }

        is ImportPhase.Failed -> {
            CouiNoticeDialog(
                show = true,
                title = stringResource(R.string.module_install_result),
                message = phase.message,
                onDismiss = onDismiss,
            )
        }
    }
}

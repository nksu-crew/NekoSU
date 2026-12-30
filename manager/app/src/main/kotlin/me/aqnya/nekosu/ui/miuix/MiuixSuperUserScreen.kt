package me.aqnya.nekosu.ui.miuix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.AppListAccess
import me.aqnya.nekosu.data.AppSort
import me.aqnya.nekosu.data.InstalledAppsRepository
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.ui.viewmodel.SuperUserViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixSuperUserScreen(onOpenApp: (AppGroup) -> Unit) {
    val context = LocalContext.current
    val viewModel = appViewModel<SuperUserViewModel> { SuperUserViewModel(it) }
    val state by viewModel.state.collectAsState()
    var refreshKey by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshKey++
        }
    LaunchedEffect(refreshKey) {
        // A restricted app list must not cause stored profiles to be pruned.
        refreshing = true
        try {
            InstalledAppsRepository.refresh(context)
            viewModel.refreshProfiles()
        } finally {
            refreshing = false
        }
    }
    LaunchedEffect(viewModel) {
        if (viewModel.consumePermissionPrompt()) permissionLauncher.launch(AppListAccess.PERMISSION)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var firstResume = true
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (firstResume) firstResume = false else refreshKey++
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    MiuixPage(
        title = stringResource(R.string.superuser),
        refreshing = refreshing && state.apps != null,
        onRefresh = { refreshKey++ },
        actions = {
            MiuixMenuButton(
                icon = MiuixIcons.Symbol.Sort1.toImageVector(),
                contentDescription = stringResource(R.string.mochi_more),
            ) { dismiss ->
                AppSort.entries.forEach { sort ->
                    val label =
                        when (sort) {
                            AppSort.Name -> R.string.sort_by_name
                            AppSort.PackageName -> R.string.sort_by_package_name
                            AppSort.InstallTime -> R.string.sort_by_install_time
                        }
                    GlassPopupItem(
                        text = stringResource(label),
                        selected = state.sort == sort,
                        onClick = {
                            viewModel.setSort(sort)
                            dismiss()
                        },
                    )
                }
                GlassPopupItem(
                    text = stringResource(R.string.sort_reverse),
                    selected = state.reversed,
                    onClick = {
                        viewModel.toggleReversed()
                        dismiss()
                    },
                )
                GlassPopupItem(
                    text = stringResource(R.string.show_system_apps),
                    selected = state.showSystem,
                    onClick = {
                        viewModel.toggleShowSystem()
                        dismiss()
                    },
                )
                GlassPopupItem(
                    text = stringResource(R.string.su_refresh),
                    onClick = {
                        refreshKey++
                        dismiss()
                    },
                )
            }
        },
    ) {
        item(key = "search") {
            MiuixSearch(state.query, stringResource(R.string.mochi_search_apps), viewModel::setQuery)
        }
        when {
            state.apps == null -> item(key = "loading") { MiuixLoading() }
            state.restricted ->
                item(key = "permission") {
                    MiuixPermissionNotice(
                        miuiFamily = state.miuiFamily,
                        onOpen = { AppListAccess.openPermissionSettings(context) },
                        onRetry = { refreshKey++ },
                    )
                }
            state.filtered.isEmpty() ->
                item(key = "empty") {
                    MiuixEmptyState(
                        title = stringResource(R.string.mochi_no_results),
                        icon = MiuixIcons.Symbol.Search.toImageVector(),
                    )
                }
            state.query.isNotBlank() ->
                miuixGroup(state.filtered, key = { it.uid }) { group ->
                    MiuixAppRow(group, state.profiles[group.uid]) { onOpenApp(group) }
                }
            else -> {
                val sections = state.sections
                miuixGroup(sections.rooted, { it.uid }, R.string.mochi_su_section_root) { group ->
                    MiuixAppRow(group, state.profiles[group.uid], showRoot = false) { onOpenApp(group) }
                }
                miuixGroup(sections.custom, { it.uid }, R.string.mochi_su_section_custom) { group ->
                    MiuixAppRow(group) { onOpenApp(group) }
                }
                miuixGroup(sections.others, { it.uid }, R.string.mochi_su_section_others) { group ->
                    MiuixAppRow(group) { onOpenApp(group) }
                }
            }
        }
    }
}

@Composable
private fun MiuixAppRow(
    group: AppGroup,
    profile: SuProfile? = null,
    showRoot: Boolean = true,
    onClick: () -> Unit,
) {
    val app = group.primary
    val subtitle =
        when {
            group.matchedPackages.isNotEmpty() -> group.matchedPackages.joinToString(", ")
            group.shared -> stringResource(R.string.group_contains_apps, group.apps.size) + " · UID ${group.uid}"
            else -> app.packageName
        }
    BasicComponent(
        title = group.title,
        summary = subtitle,
        startAction = {
            Box(Modifier.padding(end = 12.dp)) { MiuixAppIcon(app.packageName, app.label, 40.dp) }
        },
        endActions = {
            Column(
                modifier = Modifier.padding(start = 8.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showRoot && profile?.allowSu == true) {
                    val colors = MiuixTheme.colorScheme
                    MiuixChip("ROOT", colors.secondaryContainerVariant, colors.onSecondaryContainerVariant)
                }
                if (profile?.isCustom == true) MiuixChip("CUSTOM")
                if (group.userId != 0) MiuixChip("USER ${group.userId}")
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun MiuixPermissionNotice(
    miuiFamily: Boolean,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
) {
    MiuixSection(title = stringResource(R.string.su_perm_section)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.su_perm_title),
                style = MiuixTheme.textStyles.title3,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text =
                    stringResource(
                        if (miuiFamily) R.string.su_perm_summary else R.string.su_perm_summary_generic,
                    ),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Start,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(text = stringResource(R.string.su_perm_open), onClick = onOpen)
                TextButton(text = stringResource(R.string.su_perm_retry), onClick = onRetry)
            }
        }
    }
}

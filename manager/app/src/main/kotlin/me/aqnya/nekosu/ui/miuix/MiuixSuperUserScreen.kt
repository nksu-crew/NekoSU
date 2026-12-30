package me.aqnya.nekosu.ui.miuix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.MoreCircle
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixSuperUserScreen(
    onOpenApp: (AppGroup) -> Unit,
    searchExpanded: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
) {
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
        searchExpanded = searchExpanded,
        searchLabel = stringResource(R.string.mochi_search_apps),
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
                HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                GlassPopupItem(
                    text = stringResource(R.string.sort_reverse),
                    selected = state.reversed,
                    onClick = {
                        viewModel.toggleReversed()
                        dismiss()
                    },
                )
            }
            MiuixMenuButton(
                icon = MiuixIcons.Symbol.MoreCircle.toImageVector(),
                contentDescription = stringResource(R.string.mochi_more),
            ) { dismiss ->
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
    ) { query ->
        val recent = query != null && query.isBlank()
        val groups =
            when {
                recent -> state.recent
                query.isNullOrBlank() -> state.filtered
                else -> state.filtered.mapNotNull { it.matchingGroup(query) }
            }
        when {
            state.apps == null -> {
                item(key = "loading") { MiuixLoading() }
            }

            state.restricted -> {
                item(key = "permission") {
                    MiuixPermissionNotice(
                        miuiFamily = state.miuiFamily,
                        onOpen = { AppListAccess.openPermissionSettings(context) },
                        onRetry = { refreshKey++ },
                    )
                }
            }

            groups.isEmpty() -> {
                item(key = "empty") {
                    MiuixEmptyState(
                        title = stringResource(R.string.mochi_no_results),
                        icon = MiuixIcons.Symbol.Search.toImageVector(),
                    )
                }
            }

            else -> {
                if (recent) {
                    item(key = "recent") { SmallTitle(text = stringResource(R.string.mochi_su_section_recent)) }
                }
                items(groups, key = { it.uid }) { group ->
                    MiuixAppRow(group, state.profiles[group.uid]) { onOpenApp(group) }
                }
            }
        }
    }
}

// A grant affects the whole UID, so keep all visible siblings of a matching package.
private fun AppGroup.matchingGroup(query: String): AppGroup? {
    val matches =
        apps.filter { it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
    if (matches.isEmpty() && !title.contains(query, ignoreCase = true)) return null
    return copy(matchedPackages = matches.mapTo(mutableSetOf()) { it.packageName })
}

@Composable
private fun MiuixAppRow(
    group: AppGroup,
    profile: SuProfile?,
    onClick: () -> Unit,
) {
    val app = group.primary
    val colors = MiuixTheme.colorScheme
    var expanded by rememberSaveable(group.uid, group.matchedPackages) { mutableStateOf(group.matchedPackages.isNotEmpty()) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        onClick = onClick,
        onLongPress = if (group.shared) ({ expanded = !expanded }) else null,
        showIndication = true,
        insideMargin = PaddingValues(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiuixAppIcon(app.packageName, app.label, 48.dp)
            AppLabel(
                title = group.title,
                summary = if (group.shared) stringResource(R.string.group_contains_apps, group.apps.size) else app.packageName,
                modifier = Modifier.weight(1f).padding(start = 10.dp),
            )
            Column(
                modifier = Modifier.padding(start = 16.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (profile?.allowSu == true) {
                    MiuixChip("ROOT", colors.tertiaryContainer.copy(alpha = 0.6f), colors.onTertiaryContainer.copy(alpha = 0.8f))
                }
                if (profile?.isCustom == true) MiuixChip("CUSTOM")
                if (group.userId != 0) MiuixChip("USER ${group.userId}")
            }
            Icon(
                MiuixIcons.Symbol.ChevronForward.toImageVector(),
                null,
                Modifier.padding(start = 8.dp).size(12.dp, 16.dp),
                tint = colors.onSurfaceVariantActions,
            )
        }
        AnimatedVisibility(visible = group.shared && expanded) {
            Column {
                group.apps.forEach { member ->
                    val matched = member.packageName in group.matchedPackages
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier.size(6.dp, 24.dp).background(
                                if (matched) colors.primary else colors.secondaryContainer,
                                RoundedCornerShape(3.dp),
                            ),
                        )
                        MiuixAppIcon(member.packageName, member.label, 40.dp)
                        AppLabel(member.label, member.packageName, Modifier.weight(1f), matched)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppLabel(
    title: String,
    summary: String,
    modifier: Modifier,
    highlighted: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    Column(modifier) {
        Text(
            text = title,
            modifier = Modifier.basicMarquee(),
            fontWeight = FontWeight(550),
            color = if (highlighted) colors.primary else colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = summary,
            modifier = Modifier.basicMarquee(),
            fontSize = 12.sp,
            fontWeight = FontWeight(550),
            color = colors.onSurfaceVariantSummary,
            maxLines = 1,
            softWrap = false,
        )
    }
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

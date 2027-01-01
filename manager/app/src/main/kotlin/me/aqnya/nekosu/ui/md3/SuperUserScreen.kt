package me.aqnya.nekosu.ui.md3

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.ArrowBack
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.AppListAccess
import me.aqnya.nekosu.data.AppSort
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.theme.LocalMd3SemanticColors
import me.aqnya.nekosu.ui.viewmodel.SuperUserViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private enum class Md3AppSortType(
    val labelRes: Int,
    val sort: AppSort,
) {
    NAME(R.string.sort_by_name, AppSort.Name),
    PACKAGE_NAME(R.string.sort_by_package_name, AppSort.PackageName),
    INSTALL_TIME(R.string.sort_by_install_time, AppSort.InstallTime),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3SuperUserScreen(
    onOpenApp: (AppGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<SuperUserViewModel> { SuperUserViewModel(it) }
    val state by viewModel.state.collectAsState()
    var searchFocused by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(state.query.isNotBlank()) }
    val scope = rememberCoroutineScope()
    val hideKeyboard = rememberHideKeyboard()

    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            viewModel.refresh()
        }
    LaunchedEffect(Unit) {
        viewModel.onEnter()
        if (viewModel.consumePermissionPrompt()) {
            permissionLauncher.launch(AppListAccess.PERMISSION)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var firstResume = true
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (firstResume) firstResume = false else viewModel.refresh()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val apps = state.apps
    val canSearch = !(apps != null && state.restricted)
    val profiles = state.profiles
    val query = state.query
    val searching = query.isNotBlank()
    val currentSort = Md3AppSortType.entries.firstOrNull { it.sort == state.sort } ?: Md3AppSortType.NAME
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    if (searchExpanded && canSearch) {
                        Md3SearchField(
                            query = query,
                            onQueryChange = viewModel::setQuery,
                            placeholder = stringResource(R.string.mochi_search_apps),
                            onSearch = { hideKeyboard() },
                            modifier = Modifier.onFocusChanged { searchFocused = it.hasFocus },
                            requestFocus = true,
                        )
                    } else {
                        Text(stringResource(R.string.superuser), fontWeight = FontWeight.SemiBold)
                    }
                },
                navigationIcon = {
                    if (searchExpanded && canSearch) {
                        IconButton(
                            onClick = {
                                viewModel.setQuery("")
                                searchExpanded = false
                                searchFocused = false
                                hideKeyboard()
                            },
                        ) {
                            Icon(Icons.AutoMirrored.TwoTone.ArrowBack, contentDescription = stringResource(R.string.mochi_search_apps))
                        }
                    }
                },
                actions = {
                    if (!searchExpanded) {
                        if (canSearch) {
                            IconButton(onClick = { searchExpanded = true }) {
                                Icon(Icons.TwoTone.Search, contentDescription = stringResource(R.string.mochi_search_apps))
                            }
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.TwoTone.FilterList,
                                    contentDescription = stringResource(R.string.mochi_more),
                                )
                            }
                            Md3DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                val itemCount = Md3AppSortType.entries.size + 2
                                Md3AppSortType.entries.forEachIndexed { index, type ->
                                    Md3DropdownMenuItem(
                                        text = stringResource(type.labelRes),
                                        onClick = {
                                            menuExpanded = false
                                            viewModel.setSort(type.sort)
                                        },
                                        index = index,
                                        count = itemCount,
                                        selected = currentSort == type,
                                    )
                                }
                                Md3DropdownMenuItem(
                                    text = stringResource(R.string.sort_reverse),
                                    onClick = {
                                        menuExpanded = false
                                        viewModel.toggleReversed()
                                    },
                                    index = Md3AppSortType.entries.size,
                                    count = itemCount,
                                    selected = state.reversed,
                                )
                                Md3DropdownMenuItem(
                                    text = stringResource(R.string.show_system_apps),
                                    onClick = {
                                        menuExpanded = false
                                        viewModel.toggleShowSystem()
                                    },
                                    index = Md3AppSortType.entries.size + 1,
                                    count = itemCount,
                                    selected = state.showSystem,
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
                    md3RunRefresh { viewModel.refreshNow() }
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
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                when {
                    apps == null -> {
                        item(key = "loading") { Md3LoadingBox() }
                    }

                    state.restricted -> {
                        item(key = "perm") {
                            Md3PermissionNotice(
                                miuiFamily = state.miuiFamily,
                                onOpen = { AppListAccess.openPermissionSettings(context) },
                                onRetry = { viewModel.refresh() },
                            )
                        }
                    }

                    state.filtered.isEmpty() -> {
                        item(key = "empty") {
                            Md3EmptyState(
                                title = stringResource(R.string.mochi_no_results),
                                icon = Icons.TwoTone.Search,
                            )
                        }
                    }

                    searching -> {
                        itemsIndexed(state.filtered, key = { _, it -> "s-${it.uid}" }) { index, group ->
                            Md3AppRow(
                                group = group,
                                profile = profiles[group.uid],
                                index = index,
                                count = state.filtered.size,
                                onClick = { onOpenApp(group) },
                            )
                        }
                    }

                    searchFocused && state.recent.isNotEmpty() -> {
                        item(key = "recent-header") {
                            Md3SectionHeader(stringResource(R.string.mochi_su_section_recent))
                        }
                        itemsIndexed(state.recent, key = { _, it -> "rec-${it.uid}" }) { index, group ->
                            Md3AppRow(
                                group = group,
                                profile = profiles[group.uid],
                                index = index,
                                count = state.recent.size,
                                onClick = { onOpenApp(group) },
                            )
                        }
                    }

                    else -> {
                        val custom = state.sections.custom
                        val customUids = custom.mapTo(HashSet()) { it.uid }
                        val merged = state.filtered.filter { it.uid !in customUids }
                        if (merged.isNotEmpty()) {
                            itemsIndexed(merged, key = { _, it -> "m-${it.uid}" }) { index, group ->
                                Md3AppRow(
                                    group = group,
                                    profile = profiles[group.uid],
                                    index = index,
                                    count = merged.size,
                                    onClick = { onOpenApp(group) },
                                )
                            }
                        }
                        if (custom.isNotEmpty()) {
                            item(key = "custom-header") {
                                Md3SectionHeader(stringResource(R.string.mochi_su_section_custom))
                            }
                            itemsIndexed(custom, key = { _, it -> "c-${it.uid}" }) { index, group ->
                                Md3AppRow(
                                    group = group,
                                    profile = profiles[group.uid],
                                    index = index,
                                    count = custom.size,
                                    showCustom = false,
                                    onClick = { onOpenApp(group) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Md3AppRow(
    group: AppGroup,
    profile: SuProfile?,
    index: Int,
    count: Int,
    showCustom: Boolean = true,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sem = LocalMd3SemanticColors.current
    val app = group.primary
    val root = profile?.allowSu == true && profile.isCustom != true
    val customTag = showCustom && profile?.isCustom == true
    val hasTags = root || customTag || group.userId != 0
    val accent = if (profile?.allowSu == true) sem.success else cs.primary
    val sharedSummary = stringResource(R.string.group_contains_apps, group.apps.size)
    val subtitle =
        when {
            group.matchedPackages.isNotEmpty() -> group.matchedPackages.joinToString(", ")
            group.shared -> "$sharedSummary · UID ${group.uid}"
            else -> app.packageName
        }

    Md3GroupItem(index = index, count = count, onClick = onClick) {
        Md3PreferenceRow(
            title = group.title,
            subtitle = subtitle,
            leading = { Md3AppIcon(app.packageName, app.label, accent, size = 40.dp) },
            trailing =
                if (hasTags) {
                    {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            maxItemsInEachRow = 2,
                        ) {
                            if (root) {
                                Md3StatusChip(
                                    label = "ROOT",
                                    containerColor = sem.successContainer,
                                    contentColor = sem.onSuccessContainer,
                                )
                            }
                            if (customTag) {
                                Md3StatusChip(
                                    label = "CUSTOM",
                                    containerColor = cs.tertiaryContainer,
                                    contentColor = cs.onTertiaryContainer,
                                )
                            }
                            if (group.userId != 0) {
                                Md3StatusChip(
                                    label = "USER ${group.userId}",
                                    containerColor = cs.surfaceContainerHighest,
                                    contentColor = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    null
                },
            chevron = true,
        )
    }
}

@Composable
private fun Md3PermissionNotice(
    miuiFamily: Boolean,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Md3SectionHeader(stringResource(R.string.su_perm_section))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = cs.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.TwoTone.Security,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.su_perm_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                    )
                }
                Text(
                    text =
                        stringResource(
                            if (miuiFamily) R.string.su_perm_summary else R.string.su_perm_summary_generic,
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onOpen) {
                        Text(stringResource(R.string.su_perm_open))
                    }
                    FilledTonalButton(onClick = onRetry) {
                        Text(stringResource(R.string.su_perm_retry))
                    }
                }
            }
        }
    }
}

@file:OptIn(ExperimentalScrollBarApi::class)

package me.aqnya.nekosu.ui.coui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.FilterList
import androidx.compose.material.icons.twotone.Security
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.PullToRefresh
import io.github.suqi8.coui.kmp.basic.TagView
import io.github.suqi8.coui.kmp.basic.TagViewColors
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.basic.rememberPullToRefreshState
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.menu.OverlayIconDropdownMenu
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.AppListAccess
import me.aqnya.nekosu.data.AppSort
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.mochi.TileColors
import me.aqnya.nekosu.ui.mochi.runRefresh
import me.aqnya.nekosu.ui.viewmodel.SuperUserViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private val AppIconSize = 36.dp

private enum class SortType(
    val labelRes: Int,
    val sort: AppSort,
) {
    NAME(R.string.sort_by_name, AppSort.Name),
    PACKAGE_NAME(R.string.sort_by_package_name, AppSort.PackageName),
    INSTALL_TIME(R.string.sort_by_install_time, AppSort.InstallTime),
}

@Composable
fun SuperUserScreen(
    onOpenApp: (AppGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<SuperUserViewModel> { SuperUserViewModel(it) }
    val state by viewModel.state.collectAsState()
    val hideKeyboard = rememberHideKeyboard()
    val refreshScope = rememberCoroutineScope()
    val pullToRefreshState = rememberPullToRefreshState()
    val listState = rememberLazyListState()
    var searchExpanded by remember { mutableStateOf(state.query.isNotBlank()) }
    var isRefreshing by remember { mutableStateOf(false) }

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
    val profiles = state.profiles
    val query = state.query
    val searching = query.isNotBlank()
    val canSearch = !(apps != null && state.restricted)
    val searchState = rememberTopAppBarSearchState(active = searchExpanded && canSearch)
    val currentSort = SortType.entries.firstOrNull { it.sort == state.sort } ?: SortType.NAME
    val customHeader = stringResource(R.string.mochi_su_section_custom)
    val recentHeader = stringResource(R.string.mochi_su_section_recent)
    val sortLabels = SortType.entries.map { stringResource(it.labelRes) }
    val reverseLabel = stringResource(R.string.sort_reverse)
    val systemLabel = stringResource(R.string.show_system_apps)
    val filterEntry =
        remember(state.sort, state.reversed, state.showSystem, sortLabels, reverseLabel, systemLabel) {
            val items =
                buildList {
                    SortType.entries.forEachIndexed { index, type ->
                        add(
                            DropdownItem(
                                text = sortLabels[index],
                                selected = currentSort == type,
                                onClick = { viewModel.setSort(type.sort) },
                            ),
                        )
                    }
                    add(DropdownItem(text = reverseLabel, selected = state.reversed, onClick = viewModel::toggleReversed))
                    add(DropdownItem(text = systemLabel, selected = state.showSystem, onClick = viewModel::toggleShowSystem))
                }
            DropdownEntry(items = items)
        }

    LaunchedEffect(canSearch) {
        if (!canSearch && searchExpanded) {
            searchExpanded = false
            viewModel.setQuery("")
        }
    }

    CouiPageScaffold(
        title = stringResource(R.string.superuser),
        modifier = modifier,
        actions = {
            OverlayIconDropdownMenu(
                entry = filterEntry,
                collapseOnSelection = true,
                content = {
                    Icon(
                        imageVector = Icons.TwoTone.FilterList,
                        contentDescription = stringResource(R.string.mochi_more),
                        tint = COUITheme.colorScheme.labelPrimary,
                    )
                },
            )
        },
        topBarBottomContent = {
            if (canSearch) {
                TopAppBarSearchBar(
                    query = query,
                    onQueryChange = viewModel::setQuery,
                    expanded = searchExpanded,
                    onExpandedChange = { expanded ->
                        searchExpanded = expanded
                        if (!expanded) hideKeyboard()
                    },
                    cancelText = stringResource(android.R.string.cancel),
                    onSearch = { hideKeyboard() },
                    label = stringResource(R.string.mochi_search_apps),
                )
            }
        },
        topBarSearchState = searchState,
    ) { page ->
        PullToRefresh(
            isRefreshing = isRefreshing,
            onRefresh = {
                if (!isRefreshing) {
                    isRefreshing = true
                    refreshScope.launch {
                        try {
                            runRefresh { viewModel.refreshNow() }
                        } finally {
                            isRefreshing = false
                        }
                    }
                }
            },
            pullToRefreshState = pullToRefreshState,
            contentPadding = page.contentPadding,
            topAppBarScrollBehavior = page.scrollBehavior,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.couiPageScroll(page),
                    contentPadding = page.contentPadding,
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (apps == null) {
                        item(key = "loading") {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CouiSectionSpinner()
                            }
                        }
                    } else if (state.restricted) {
                        item(key = "perm") {
                            PermissionNotice(
                                miuiFamily = state.miuiFamily,
                                onOpen = { AppListAccess.openPermissionSettings(context) },
                                onRetry = { viewModel.refresh() },
                            )
                        }
                    } else {
                        val filtered = state.filtered
                        val custom = state.sections.custom
                        val recent = state.recent
                        when {
                            filtered.isEmpty() -> {
                                item(key = "empty") {
                                    CouiEmptyState(stringResource(R.string.mochi_no_results))
                                }
                            }

                            searching -> {
                                item(key = "results") {
                                    CouiSection {
                                        filtered.forEach { group ->
                                            item(key = group.uid) {
                                                AppRow(group, profiles[group.uid], onClick = { onOpenApp(group) })
                                            }
                                        }
                                    }
                                }
                            }

                            searchExpanded && recent.isNotEmpty() -> {
                                item(key = "recent") {
                                    CouiSection(header = recentHeader) {
                                        recent.forEach { group ->
                                            item(key = group.uid) {
                                                AppRow(group, profiles[group.uid], onClick = { onOpenApp(group) })
                                            }
                                        }
                                    }
                                }
                            }

                            else -> {
                                val customUids = custom.mapTo(HashSet()) { it.uid }
                                val merged = filtered.filter { it.uid !in customUids }
                                if (merged.isNotEmpty()) {
                                    item(key = "merged") {
                                        CouiSection {
                                            merged.forEach { group ->
                                                item(key = group.uid) {
                                                    AppRow(group, profiles[group.uid], onClick = { onOpenApp(group) })
                                                }
                                            }
                                        }
                                    }
                                }
                                if (custom.isNotEmpty()) {
                                    item(key = "custom") {
                                        CouiSection(header = customHeader) {
                                            custom.forEach { group ->
                                                item(key = group.uid) {
                                                    AppRow(
                                                        group = group,
                                                        profile = profiles[group.uid],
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
                    item(key = "coui_page_tail") { Spacer(Modifier.height(32.dp)) }
                }
                VerticalScrollBar(
                    adapter = rememberScrollBarAdapter(listState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    trackPadding = page.contentPadding,
                )
            }
        }
    }
}

@Composable
private fun AppRow(
    group: AppGroup,
    profile: SuProfile?,
    showCustom: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    val app = group.primary
    val root = profile?.allowSu == true && profile.isCustom != true
    val customTag = showCustom && profile?.isCustom == true
    val hasTags = root || customTag || group.userId != 0
    val accent = if (profile?.allowSu == true) TileColors.Green else TileColors.Blue
    val sharedSummary = stringResource(R.string.group_contains_apps, group.apps.size)
    val subtitle =
        when {
            group.matchedPackages.isNotEmpty() -> group.matchedPackages.joinToString(", ")
            group.shared -> "$sharedSummary · UID ${group.uid}"
            else -> app.packageName
        }
    BasicComponent(
        title = group.title,
        summary = subtitle,
        startAction = { CouiAppIcon(app.packageName, app.label, accent, AppIconSize) },
        endActions =
            if (hasTags) {
                {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (root) {
                            TagView(
                                text = "ROOT",
                                colors =
                                    TagViewColors(
                                        containerColor = colors.containerGreen,
                                        contentColor = colors.green,
                                        strokeColor = Color.Transparent,
                                    ),
                            )
                        }
                        if (customTag) {
                            TagView(
                                text = "CUSTOM",
                                colors =
                                    TagViewColors(
                                        containerColor = colors.containerThemeHalftone,
                                        contentColor = colors.primaryText,
                                        strokeColor = Color.Transparent,
                                    ),
                            )
                        }
                        if (group.userId != 0) {
                            TagView(
                                text = "USER ${group.userId}",
                                colors =
                                    TagViewColors(
                                        containerColor = colors.container12,
                                        contentColor = colors.labelSecondary,
                                        strokeColor = Color.Transparent,
                                    ),
                            )
                        }
                    }
                }
            } else {
                null
            },
        onClick = onClick,
    )
}

@Composable
private fun PermissionNotice(
    miuiFamily: Boolean,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    CouiSection(header = stringResource(R.string.su_perm_section)) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.TwoTone.Security,
                        contentDescription = null,
                        tint = colors.primary,
                    )
                    Text(
                        stringResource(R.string.su_perm_title),
                        style = COUITheme.textStyles.headlineXS,
                        color = colors.labelPrimary,
                    )
                }
                Text(
                    stringResource(
                        if (miuiFamily) R.string.su_perm_summary else R.string.su_perm_summary_generic,
                    ),
                    style = COUITheme.textStyles.bodyS,
                    color = colors.labelSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpen, colors = ButtonDefaults.buttonColorsPrimary()) {
                        Text(stringResource(R.string.su_perm_open))
                    }
                    Button(onClick = onRetry) {
                        Text(stringResource(R.string.su_perm_retry))
                    }
                }
            }
        }
    }
}

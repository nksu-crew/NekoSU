package me.aqnya.nekosu.ui.superuser

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.AppListAccess
import me.aqnya.nekosu.data.InstalledApp
import me.aqnya.nekosu.data.InstalledAppsRepository
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.data.SuProfileStore
import me.aqnya.nekosu.data.groupApps
import me.aqnya.nekosu.ui.mochi.AppIcon
import me.aqnya.nekosu.ui.mochi.TileColors
import me.aqnya.nekosu.ui.rememberHideKeyboard
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupDropdownItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

private val AppIconSize = 36.dp

private enum class SortType(
    val labelRes: Int,
) {
    NAME(R.string.sort_by_name),
    PACKAGE_NAME(R.string.sort_by_package_name),
    INSTALL_TIME(R.string.sort_by_install_time),
}

@Composable
fun SuperUserScreen(
    onOpenApp: (AppGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var reloadKey by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortType by rememberSaveable { mutableStateOf(SortType.NAME) }
    var reversed by rememberSaveable { mutableStateOf(false) }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val hideKeyboard = rememberHideKeyboard()

    val loadMutex = remember { Mutex() }

    suspend fun loadApps(showLoading: Boolean) {
        if (showLoading) apps = null
        val loaded =
            try {
                loadMutex.withLock { InstalledAppsRepository.load(context) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                apps.orEmpty()
            }
        apps = loaded
    }

    LaunchedEffect(reloadKey) { loadApps(showLoading = apps == null) }
    LaunchedEffect(Unit) {
        SuProfileStore.refreshFromKernel(context)
    }
    val profiles by SuProfileStore.profiles.collectAsState()

    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            reloadKey++
        }
    LaunchedEffect(Unit) {
        if (AppListAccess.shouldAskOnce(context)) {
            permissionLauncher.launch(AppListAccess.PERMISSION)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var firstResume = true
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (firstResume) firstResume = false else reloadKey++
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val rootHeader = stringResource(R.string.mochi_su_section_root)
    val customHeader = stringResource(R.string.mochi_su_section_custom)
    val othersHeader = stringResource(R.string.mochi_su_section_others)
    val searching = query.isNotBlank()
    val sortLabels = SortType.entries.map { stringResource(it.labelRes) }
    val reverseLabel = stringResource(R.string.sort_reverse)
    val systemLabel = stringResource(R.string.show_system_apps)

    val filtered: List<AppGroup> =
        remember(apps, query, sortType, reversed, showSystem, profiles) {
            val collator = java.text.Collator.getInstance(java.util.Locale.CHINA)
            val matched: (InstalledApp) -> Boolean = {
                it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
            val base =
                apps
                    .orEmpty()
                    .filter { showSystem || !it.isSystem }
                    .filter { !searching || matched(it) }
            val rank: (InstalledApp) -> Int = { app ->
                val p = profiles[app.uid]
                when {
                    p?.allowSu == true -> 0
                    p?.isCustom == true -> 1
                    else -> 2
                }
            }
            val grouped = groupApps(base, rank)
            val sorted =
                when (sortType) {
                    SortType.NAME -> grouped.sortedWith { a, b -> collator.compare(a.title, b.title) }
                    SortType.PACKAGE_NAME -> grouped.sortedBy { it.primary.packageName }
                    SortType.INSTALL_TIME -> grouped.sortedByDescending { it.primary.installTime }
                }
            val oriented = if (reversed) sorted.reversed() else sorted
            if (searching) {
                oriented.map { group ->
                    group.copy(
                        matchedPackages =
                            group.apps
                                .filter(matched)
                                .map { it.packageName }
                                .toSet(),
                    )
                }
            } else {
                oriented
            }
        }

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.superuser),
        modifier = modifier,
        actions = {
            MochiBarGroup(navId = "su.actions") {
                val items =
                    buildList {
                        SortType.entries.forEachIndexed { index, type ->
                            add(MochiItem(sortLabels[index], icon = checkIcon(sortType == type)))
                        }
                        add(MochiItem(reverseLabel, icon = checkIcon(reversed)))
                        add(MochiItem(systemLabel, icon = checkIcon(showSystem)))
                    }.toImmutableList()
                MochiBarGroupDropdownItem(
                    expanded = menu,
                    onExpandedChange = { menu = it },
                    items = items,
                    onItemClick = { index ->
                        when {
                            index < SortType.entries.size -> sortType = SortType.entries[index]
                            index == SortType.entries.size -> reversed = !reversed
                            else -> showSystem = !showSystem
                        }
                    },
                    navId = "su.more",
                    contentKey = "filter",
                ) { MochiIonicon("filter") }
            }
        },
        searchBar =
            if (apps != null && AppListAccess.looksRestricted(apps.orEmpty())) {
                null
            } else {
                {
                    MochiSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        onSearch = { hideKeyboard() },
                        placeholder = stringResource(R.string.mochi_search_apps),
                        onCancel = {
                            query = ""
                            hideKeyboard()
                        },
                    )
                }
            },
        onRefresh = { runRefresh { loadApps(showLoading = false) } },
    ) {
        if (apps == null) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            }
        } else if (AppListAccess.looksRestricted(apps.orEmpty())) {
            item(key = "perm") {
                PermissionNotice(
                    onOpen = { AppListAccess.openPermissionSettings(context) },
                    onRetry = { reloadKey++ },
                )
            }
        } else {
            val rooted = filtered.filter { profiles[it.uid]?.allowSu == true }
            val custom =
                filtered.filter { group ->
                    profiles[group.uid]?.let { !it.allowSu && it.isCustom } == true
                }
            val rootedUids = rooted.mapTo(HashSet()) { it.uid }
            val customUids = custom.mapTo(HashSet()) { it.uid }
            val others = filtered.filter { it.uid !in rootedUids && it.uid !in customUids }
            when {
                filtered.isEmpty() -> {
                    item(key = "empty") {
                        MochiEmptyState(
                            stringResource(R.string.mochi_no_results),
                            icon = { MochiIonicon("search", size = 44.dp) },
                        )
                    }
                }

                searching -> {
                    mochiListSection(key = "results") {
                        rows(filtered, key = { it.uid }) { group ->
                            AppRow(group, profiles[group.uid], onClick = { onOpenApp(group) })
                        }
                    }
                }

                else -> {
                    if (rooted.isNotEmpty()) {
                        mochiListSection(key = "rooted", header = rootHeader) {
                            rows(rooted, key = { it.uid }) { group ->
                                AppRow(group, profiles[group.uid], showRoot = false, onClick = { onOpenApp(group) })
                            }
                        }
                    }
                    if (custom.isNotEmpty()) {
                        mochiListSection(key = "custom", header = customHeader) {
                            rows(custom, key = { it.uid }) { group ->
                                AppRow(group, profiles[group.uid], showCustom = false, onClick = { onOpenApp(group) })
                            }
                        }
                    }
                    if (others.isNotEmpty()) {
                        mochiListSection(key = "others", header = othersHeader) {
                            rows(others, key = { it.uid }) { group ->
                                AppRow(group, profiles[group.uid], onClick = { onOpenApp(group) })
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
private fun AppRow(
    group: AppGroup,
    profile: SuProfile?,
    showRoot: Boolean = true,
    showCustom: Boolean = true,
    onClick: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val app = group.primary
    val root = showRoot && profile?.allowSu == true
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
    MochiListRow(
        group.title,
        subtitle = subtitle,
        leading = { AppIcon(app.packageName, app.label, accent, AppIconSize) },
        leadingSize = AppIconSize,
        trailing =
            if (hasTags) {
                {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        maxItemsInEachRow = 2,
                    ) {
                        if (root) MochiListStatusChip("ROOT")
                        if (customTag) {
                            MochiListStatusChip("CUSTOM", containerColor = cs.tertiaryContainer, contentColor = cs.onTertiaryContainer)
                        }
                        if (group.userId != 0) {
                            MochiListStatusChip(
                                "USER ${group.userId}",
                                containerColor = cs.surfaceVariant,
                                contentColor = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                null
            },
        chevron = true,
        onClick = onClick,
    )
}

private fun checkIcon(on: Boolean): (@Composable (androidx.compose.ui.graphics.Color) -> Unit)? =
    if (on) {
        { tint -> MochiIonicon("checkmark", tint = tint) }
    } else {
        null
    }

@Composable
private fun PermissionNotice(
    onOpen: () -> Unit,
    onRetry: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    MochiListSection(header = stringResource(R.string.su_perm_section)) {
        MochiListCard {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MochiIonicon("shield-half", tint = cs.primary, size = 20.dp)
                    Text(
                        stringResource(R.string.su_perm_title),
                        style = MochiTheme.textStyles.navTitle,
                        color = cs.onSurface,
                    )
                }
                Text(
                    stringResource(
                        if (AppListAccess.isMiuiFamily()) R.string.su_perm_summary else R.string.su_perm_summary_generic,
                    ),
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MochiButton(onClick = onOpen, style = MochiButtonStyle.Filled) {
                        Text(stringResource(R.string.su_perm_open))
                    }
                    MochiButton(onClick = onRetry, style = MochiButtonStyle.Tonal) {
                        Text(stringResource(R.string.su_perm_retry))
                    }
                }
            }
        }
    }
}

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
import androidx.compose.runtime.saveable.rememberSaveable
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
import me.aqnya.nekosu.data.InstalledApp
import me.aqnya.nekosu.data.InstalledAppsRepository
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.data.SuProfileStore
import me.aqnya.nekosu.data.groupApps
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class MiuixSortType(
    val labelRes: Int,
) {
    NAME(R.string.sort_by_name),
    PACKAGE_NAME(R.string.sort_by_package_name),
    INSTALL_TIME(R.string.sort_by_install_time),
}

@Composable
fun MiuixSuperUserScreen(onOpenApp: (AppGroup) -> Unit) {
    val context = LocalContext.current
    val apps by InstalledAppsRepository.apps.collectAsState()
    var reloadKey by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortType by rememberSaveable { mutableStateOf(MiuixSortType.NAME) }
    var reversed by rememberSaveable { mutableStateOf(false) }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(reloadKey) { InstalledAppsRepository.refresh(context) }
    LaunchedEffect(Unit) { SuProfileStore.refreshFromKernel(context) }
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

    val searching = query.isNotBlank()
    val sortLabels = MiuixSortType.entries.map { stringResource(it.labelRes) }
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
                    MiuixSortType.NAME -> grouped.sortedWith { a, b -> collator.compare(a.title, b.title) }
                    MiuixSortType.PACKAGE_NAME -> grouped.sortedBy { it.primary.packageName }
                    MiuixSortType.INSTALL_TIME -> grouped.sortedByDescending { it.primary.installTime }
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

    MiuixPage(
        title = stringResource(R.string.superuser),
        actions = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Sort1.toImageVector(),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                }
                val optionCount = MiuixSortType.entries.size + 2
                MiuixOptionMenu(show = menu, onDismissRequest = { menu = false }) {
                    MiuixSortType.entries.forEachIndexed { index, type ->
                        DropdownImpl(
                            text = sortLabels[index],
                            optionSize = optionCount,
                            isSelected = sortType == type,
                            index = index,
                            onSelectedIndexChange = {
                                sortType = type
                                menu = false
                            },
                        )
                    }
                    DropdownImpl(
                        text = reverseLabel,
                        optionSize = optionCount,
                        isSelected = reversed,
                        index = MiuixSortType.entries.size,
                        onSelectedIndexChange = { reversed = !reversed },
                    )
                    DropdownImpl(
                        text = systemLabel,
                        optionSize = optionCount,
                        isSelected = showSystem,
                        index = MiuixSortType.entries.size + 1,
                        onSelectedIndexChange = { showSystem = !showSystem },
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
                label = stringResource(R.string.mochi_search_apps),
                useLabelAsPlaceholder = true,
                singleLine = true,
            )
        }
        when {
            apps == null -> {
                item(key = "loading") { MiuixLoading() }
            }

            AppListAccess.looksRestricted(apps.orEmpty()) -> {
                item(key = "perm") {
                    MiuixPermissionNotice(
                        onOpen = { AppListAccess.openPermissionSettings(context) },
                        onRetry = { reloadKey++ },
                    )
                }
            }

            else -> {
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
                            MiuixEmptyState(
                                title = stringResource(R.string.mochi_no_results),
                                icon = MiuixIcons.Symbol.Search.toImageVector(),
                            )
                        }
                    }

                    searching -> {
                        item(key = "results") {
                            MiuixSection {
                                filtered.forEach { group ->
                                    MiuixAppRow(group, profiles[group.uid], onClick = { onOpenApp(group) })
                                }
                            }
                        }
                    }

                    else -> {
                        if (rooted.isNotEmpty()) {
                            item(key = "rooted") {
                                MiuixSection(title = stringResource(R.string.mochi_su_section_root)) {
                                    rooted.forEach { group ->
                                        MiuixAppRow(group, profiles[group.uid], showRoot = false, onClick = { onOpenApp(group) })
                                    }
                                }
                            }
                        }
                        if (custom.isNotEmpty()) {
                            item(key = "custom") {
                                MiuixSection(title = stringResource(R.string.mochi_su_section_custom)) {
                                    custom.forEach { group ->
                                        MiuixAppRow(group, profiles[group.uid], showCustom = false, onClick = { onOpenApp(group) })
                                    }
                                }
                            }
                        }
                        if (others.isNotEmpty()) {
                            item(key = "others") {
                                MiuixSection(title = stringResource(R.string.mochi_su_section_others)) {
                                    others.forEach { group ->
                                        MiuixAppRow(group, profiles[group.uid], onClick = { onOpenApp(group) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiuixAppRow(
    group: AppGroup,
    profile: SuProfile?,
    showRoot: Boolean = true,
    showCustom: Boolean = true,
    onClick: () -> Unit,
) {
    val app = group.primary
    val root = showRoot && profile?.allowSu == true
    val customTag = showCustom && profile?.isCustom == true
    val sharedSummary = stringResource(R.string.group_contains_apps, group.apps.size)
    val subtitle =
        when {
            group.matchedPackages.isNotEmpty() -> group.matchedPackages.joinToString(", ")
            group.shared -> "$sharedSummary · UID ${group.uid}"
            else -> app.packageName
        }
    val tags =
        buildString {
            if (root) append(" ROOT")
            if (customTag) append(" CUSTOM")
            if (group.userId != 0) append(" USER ${group.userId}")
        }
    BasicComponent(
        title = group.title,
        summary = subtitle + tags,
        startAction = {
            androidx.compose.foundation.layout.Box(
                Modifier.padding(end = 12.dp),
            ) { MiuixAppIcon(app.packageName, app.label) }
        },
        onClick = onClick,
    )
}

@Composable
private fun MiuixPermissionNotice(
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
                        if (AppListAccess.isMiuiFamily()) R.string.su_perm_summary else R.string.su_perm_summary_generic,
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

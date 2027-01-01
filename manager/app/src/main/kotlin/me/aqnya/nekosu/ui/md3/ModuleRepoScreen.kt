package me.aqnya.nekosu.ui.md3

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.ArrowBack
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.registry.ModuleRepoSource
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.data.registry.RepoSort
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.viewmodel.ModuleRepoViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import java.io.File

private val RepoSort.md3LabelRes: Int
    get() =
        when (this) {
            RepoSort.UPDATED -> R.string.repo_sort_updated
            RepoSort.NAME -> R.string.repo_sort_name
            RepoSort.STARS -> R.string.repo_sort_stars
        }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3ModuleRepoScreen(
    onBack: () -> Unit,
    onOpenModule: (RepoModule) -> Unit,
    modifier: Modifier = Modifier,
    source: ModuleRepoSource? = null,
) {
    val viewModel =
        appViewModel<ModuleRepoViewModel>(key = "module-repo") {
            ModuleRepoViewModel(it, sourceOverride = source)
        }
    val state by viewModel.state.collectAsState()
    var menuExpanded by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(state.query.isNotBlank()) }
    val scope = rememberCoroutineScope()
    val hideKeyboard = rememberHideKeyboard()

    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    if (searchExpanded) {
                        Md3SearchField(
                            query = state.query,
                            onQueryChange = viewModel::setQuery,
                            placeholder = stringResource(R.string.repo_search),
                            onSearch = { hideKeyboard() },
                            requestFocus = true,
                        )
                    } else {
                        Column {
                            Text(stringResource(R.string.repo_title), fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(R.string.repo_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
                            Icon(Icons.AutoMirrored.TwoTone.ArrowBack, contentDescription = stringResource(R.string.repo_search))
                        }
                    } else {
                        Md3BackButton(onClick = onBack)
                    }
                },
                actions = {
                    if (!searchExpanded) {
                        IconButton(onClick = { searchExpanded = true }) {
                            Icon(Icons.TwoTone.Search, contentDescription = stringResource(R.string.repo_search))
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.TwoTone.FilterList, contentDescription = stringResource(R.string.mochi_more))
                            }
                            Md3DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                RepoSort.entries.forEachIndexed { index, item ->
                                    Md3DropdownMenuItem(
                                        text = stringResource(item.md3LabelRes),
                                        onClick = {
                                            menuExpanded = false
                                            viewModel.setSort(item)
                                        },
                                        index = index,
                                        count = RepoSort.entries.size,
                                        selected = state.sort == item,
                                    )
                                }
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
                    md3RunRefresh(timeoutMs = 30_000) { viewModel.reloadNow() }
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
                val current = state.catalog
                when {
                    current == null && state.loading -> {
                        item(key = "loading") { Md3LoadingBox() }
                    }

                    current == null -> {
                        item(key = "failed") {
                            val noPermission = state.error is SecurityException
                            Md3EmptyState(
                                title = stringResource(R.string.repo_load_failed),
                                message =
                                    stringResource(
                                        if (noPermission) {
                                            R.string.repo_load_failed_permission
                                        } else {
                                            R.string.repo_load_failed_hint
                                        },
                                    ),
                                icon = Icons.TwoTone.CloudOff,
                                action =
                                    if (!noPermission) {
                                        {
                                            FilledTonalButton(onClick = { viewModel.reload() }) {
                                                Text(stringResource(R.string.repo_retry))
                                            }
                                        }
                                    } else {
                                        null
                                    },
                            )
                        }
                    }

                    else -> {
                        if (current.stale) {
                            item(key = "stale") {
                                Text(
                                    text = stringResource(R.string.repo_stale),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                        }
                        if (state.modules.isEmpty()) {
                            item(key = "empty") {
                                Md3EmptyState(
                                    title = stringResource(if (state.searching) R.string.repo_no_results else R.string.repo_empty),
                                    icon = if (state.searching) Icons.TwoTone.Search else Icons.TwoTone.Storefront,
                                )
                            }
                        } else {
                            itemsIndexed(state.modules, key = { _, it -> it.id }) { index, module ->
                                Md3RepoRow(
                                    module = module,
                                    iconDir = viewModel.iconDir,
                                    index = index,
                                    count = state.modules.size,
                                    onClick = { onOpenModule(module) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Md3RepoRow(
    module: RepoModule,
    iconDir: File,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Md3GroupItem(index = index, count = count, onClick = onClick) {
        Md3PreferenceRow(
            title = module.name,
            subtitle = module.summary.ifBlank { module.authorText },
            leading = { Md3RepoIcon(module.iconUrl, module.name, iconDir, size = 40.dp) },
            trailing = {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    module.stars?.let { stars ->
                        Md3StatusChip(
                            label = "★ $stars",
                            containerColor = cs.surfaceContainerHighest,
                            contentColor = cs.onSurfaceVariant,
                        )
                    }
                    if (module.version.isNotBlank()) {
                        Text(
                            text = md3ShortVersion(module.version),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            },
            chevron = true,
        )
    }
}

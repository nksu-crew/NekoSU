package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.registry.ModuleRepoSource
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.data.registry.RepoSort
import me.aqnya.nekosu.ui.mochi.shortVersion
import me.aqnya.nekosu.ui.viewmodel.ModuleRepoViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.icon.symbol.Store
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val RepoSort.miuixLabelRes: Int
    get() =
        when (this) {
            RepoSort.UPDATED -> R.string.repo_sort_updated
            RepoSort.NAME -> R.string.repo_sort_name
            RepoSort.STARS -> R.string.repo_sort_stars
        }

@Composable
fun MiuixModuleRepoScreen(
    onBack: () -> Unit,
    onOpenModule: (RepoModule) -> Unit,
    modifier: Modifier = Modifier,
    source: ModuleRepoSource? = null,
) {
    val viewModel = appViewModel<ModuleRepoViewModel>(key = "module-repo") { ModuleRepoViewModel(it, source) }
    val state by viewModel.state.collectAsState()

    MiuixPage(
        title = stringResource(R.string.repo_title),
        subtitle = stringResource(R.string.repo_subtitle),
        onBack = onBack,
        modifier = modifier,
        refreshing = state.loading && state.catalog != null,
        onRefresh = viewModel::reload,
        searchLabel = stringResource(R.string.repo_search),
        actions = {
            MiuixMenuButton(
                icon = MiuixIcons.Symbol.Sort1.toImageVector(),
                contentDescription = stringResource(R.string.mochi_more),
            ) { dismiss ->
                RepoSort.entries.forEach { item ->
                    GlassPopupItem(
                        text = stringResource(item.miuixLabelRes),
                        selected = state.sort == item,
                        onClick = {
                            viewModel.setSort(item)
                            dismiss()
                        },
                    )
                }
            }
        },
    ) { query ->
        val current = state.catalog
        when {
            current == null && state.loading -> {
                item(key = "loading") { MiuixLoading() }
            }

            current == null -> {
                item(key = "failed") {
                    val noPermission = state.error is SecurityException
                    MiuixEmptyState(
                        title = stringResource(R.string.repo_load_failed),
                        message =
                            stringResource(
                                if (noPermission) R.string.repo_load_failed_permission else R.string.repo_load_failed_hint,
                            ),
                        icon = MiuixIcons.Symbol.Info.toImageVector(),
                    )
                    if (!noPermission) {
                        TextButton(
                            text = stringResource(R.string.repo_retry),
                            onClick = viewModel::reload,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            else -> {
                if (current.stale || state.error != null) {
                    item(key = "stale") {
                        Text(
                            text = stringResource(R.string.repo_stale),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                val modules = state.copy(query = query.orEmpty()).modules
                if (modules.isEmpty()) {
                    item(key = "empty") {
                        MiuixEmptyState(
                            title = stringResource(if (!query.isNullOrBlank()) R.string.repo_no_results else R.string.repo_empty),
                            icon = MiuixIcons.Symbol.Store.toImageVector(),
                        )
                    }
                } else {
                    items(modules, key = { "repo-${it.id}" }) { module ->
                        Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            MiuixRepoRow(module, viewModel.iconDir) { onOpenModule(module) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiuixRepoRow(
    module: RepoModule,
    iconDir: java.io.File,
    onClick: () -> Unit,
) {
    BasicComponent(
        title = module.name,
        summary = module.summary.ifBlank { module.authorText },
        startAction = {
            Box(Modifier.padding(end = 12.dp)) {
                MiuixRepoIcon(module.iconUrl, module.name, iconDir, 42.dp)
            }
        },
        bottomAction = {
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                module.stars?.let { MiuixChip("★ $it") }
                if (module.version.isNotBlank()) MiuixChip(shortVersion(module.version))
            }
        },
        onClick = onClick,
    )
}

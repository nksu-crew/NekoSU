package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.registry.ModuleRepoRepository
import me.aqnya.nekosu.data.registry.ModuleRepoSource
import me.aqnya.nekosu.data.registry.RepoCatalog
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.data.registry.RepoSort
import me.aqnya.nekosu.ui.mochi.repoModules
import me.aqnya.nekosu.ui.mochi.shortVersion
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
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
    source: ModuleRepoSource = ModuleRepoRepository.get(LocalContext.current),
) {
    var catalog by remember { mutableStateOf<RepoCatalog?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reloadKey by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(RepoSort.UPDATED) }
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current

    suspend fun load() {
        loading = true
        try {
            catalog = source.catalog()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = e
        } finally {
            loading = false
        }
    }

    LaunchedEffect(reloadKey) { load() }

    val modules = remember(catalog, query, sort) { repoModules(catalog, query, sort) }
    val searching = query.isNotBlank()
    val sortLabels = RepoSort.entries.map { context.getString(it.miuixLabelRes) }
    val iconDir = remember(context) { ModuleRepoRepository.get(context).iconDir }

    MiuixPage(
        title = stringResource(R.string.repo_title),
        subtitle = stringResource(R.string.repo_subtitle),
        onBack = onBack,
        modifier = modifier,
        actions = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(MiuixIcons.Symbol.Sort1.toImageVector(), contentDescription = null, tint = MiuixTheme.colorScheme.onSurface)
                }
                MiuixOptionMenu(show = menu, onDismissRequest = { menu = false }) {
                    RepoSort.entries.forEachIndexed { index, item ->
                        DropdownImpl(
                            text = sortLabels[index],
                            optionSize = RepoSort.entries.size,
                            isSelected = sort == item,
                            index = index,
                            onSelectedIndexChange = {
                                sort = item
                                menu = false
                            },
                        )
                    }
                }
            }
        },
    ) {
        item(key = "search") {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                label = stringResource(R.string.repo_search),
                useLabelAsPlaceholder = true,
                singleLine = true,
            )
        }
        val current = catalog
        when {
            current == null && loading -> {
                item(key = "loading") { MiuixLoading() }
            }

            current == null -> {
                item(key = "failed") {
                    val noPermission = error is SecurityException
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
                            onClick = { reloadKey++ },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            else -> {
                if (current.stale) {
                    item(key = "stale") {
                        Text(
                            text = stringResource(R.string.repo_stale),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                if (modules.isEmpty()) {
                    item(key = "empty") {
                        MiuixEmptyState(
                            title = stringResource(if (searching) R.string.repo_no_results else R.string.repo_empty),
                            icon = MiuixIcons.Symbol.Store.toImageVector(),
                        )
                    }
                } else {
                    item(key = "modules") {
                        MiuixSection {
                            modules.forEach { module ->
                                MiuixRepoRow(module = module, iconDir = iconDir, onClick = { onOpenModule(module) })
                            }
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
    val cs = MiuixTheme.colorScheme
    val subtitle = module.summary.ifBlank { module.authorText }
    val trailing =
        buildString {
            module.stars?.let { append("★ $it") }
            if (module.version.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(shortVersion(module.version))
            }
        }
    BasicComponent(
        title = module.name,
        summary = if (trailing.isBlank()) subtitle else "$subtitle · $trailing",
        startAction = {
            androidx.compose.foundation.layout.Box(
                Modifier.padding(end = 12.dp),
            ) { MiuixRepoIcon(module.iconUrl, module.name, iconDir, 40.dp) }
        },
        onClick = onClick,
    )
}

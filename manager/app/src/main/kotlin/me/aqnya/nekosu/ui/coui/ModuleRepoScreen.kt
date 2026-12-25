package me.aqnya.nekosu.ui.coui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.FilterList
import androidx.compose.material.icons.twotone.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.DropdownImpl
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.EmptyStateSizeType
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ListPopupColumn
import io.github.suqi8.coui.kmp.basic.ListPopupDefaults
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.overlay.OverlayListPopup
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.registry.RepoIcons
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.data.registry.RepoSort
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.viewmodel.ModuleRepoViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import java.io.File

private val RepoSort.labelRes: Int
    get() =
        when (this) {
            RepoSort.UPDATED -> R.string.repo_sort_updated
            RepoSort.NAME -> R.string.repo_sort_name
            RepoSort.STARS -> R.string.repo_sort_stars
        }

@Composable
fun ModuleRepoScreen(
    onBack: () -> Unit,
    onOpenModule: (RepoModule) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = appViewModel<ModuleRepoViewModel>(key = "module-repo") { ModuleRepoViewModel(it) }
    val state by viewModel.state.collectAsState()
    var searching by rememberSaveable { mutableStateOf(false) }
    val hideKeyboard = rememberHideKeyboard()

    val catalog = state.catalog
    val error = state.error
    val loading = state.loading
    val modules = state.modules
    val searchingNow = state.searching
    val iconDir = viewModel.iconDir

    CouiPage(
        title = stringResource(R.string.repo_title),
        subtitle = stringResource(R.string.repo_subtitle),
        modifier = modifier,
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { viewModel.reload() },
                enabled = !loading,
            ) {
                Icon(
                    imageVector = Icons.TwoTone.Refresh,
                    contentDescription = stringResource(R.string.su_refresh),
                    tint = COUITheme.colorScheme.labelPrimary,
                )
            }
            RepoSortAction(
                sort = state.sort,
                onSelect = viewModel::setSort,
            )
        },
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = state.query,
                onQueryChange = viewModel::setQuery,
                expanded = searching,
                onExpandedChange = { active ->
                    searching = active
                    if (!active) {
                        viewModel.setQuery("")
                        hideKeyboard()
                    }
                },
                cancelText = stringResource(R.string.cancel),
                onSearch = { hideKeyboard() },
                label = stringResource(R.string.repo_search),
            )
        },
    ) {
        when {
            catalog == null && loading -> {
                item(key = "loading") {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CouiSectionSpinner()
                    }
                }
            }

            catalog == null -> {
                item(key = "failed") {
                    val noPermission = error is SecurityException
                    EmptyState(
                        title = stringResource(R.string.repo_load_failed),
                        subtitle =
                            stringResource(
                                if (noPermission) {
                                    R.string.repo_load_failed_permission
                                } else {
                                    R.string.repo_load_failed_hint
                                },
                            ),
                        actionText = if (!noPermission) stringResource(R.string.repo_retry) else null,
                        onActionClick =
                            if (noPermission) {
                                null
                            } else {
                                { viewModel.reload() }
                            },
                        sizeType = EmptyStateSizeType.Small,
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    )
                }
            }

            else -> {
                if (catalog.stale) {
                    item(key = "stale") {
                        Text(
                            text = stringResource(R.string.repo_stale),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.labelSecondary,
                        )
                    }
                }
                if (modules.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            title =
                                stringResource(
                                    if (searchingNow) R.string.repo_no_results else R.string.repo_empty,
                                ),
                            sizeType = EmptyStateSizeType.Small,
                            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        )
                    }
                } else {
                    item(key = "modules") {
                        CouiSection {
                            modules.forEach { module ->
                                item(key = module.id) {
                                    RepoRow(
                                        module = module,
                                        iconDir = iconDir,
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
}

@Composable
private fun RepoSortAction(
    sort: RepoSort,
    onSelect: (RepoSort) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val labels = RepoSort.entries.map { stringResource(it.labelRes) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.TwoTone.FilterList,
                contentDescription = stringResource(R.string.sort_by_name),
                tint = COUITheme.colorScheme.labelPrimary,
            )
        }
        OverlayListPopup(
            show = expanded,
            popupPositionProvider = ListPopupDefaults.ContextMenuPositionProvider,
            alignment = PopupPositionProvider.Align.TopEnd,
            onDismissRequest = { expanded = false },
        ) {
            ListPopupColumn {
                RepoSort.entries.forEachIndexed { index, entry ->
                    DropdownImpl(
                        item =
                            DropdownItem(
                                text = labels[index],
                                selected = sort == entry,
                                onClick = {
                                    expanded = false
                                    onSelect(entry)
                                },
                            ),
                        optionSize = RepoSort.entries.size,
                        isSelected = sort == entry,
                        index = index,
                        onSelectedIndexChange = {
                            expanded = false
                            onSelect(entry)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RepoRow(
    module: RepoModule,
    iconDir: File,
    onClick: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    BasicComponent(
        title = module.name,
        summary = module.summary.ifBlank { module.authorText },
        startAction = {
            CouiRepoIcon(
                url = module.iconUrl,
                name = module.name,
                dir = iconDir,
                size = 40.dp,
            )
        },
        endActions = {
            module.stars?.let { stars ->
                Text(
                    text = "★ $stars",
                    style = COUITheme.textStyles.bodyS,
                    color = colors.labelSecondary,
                    maxLines = 1,
                )
                if (module.version.isNotBlank()) Spacer(Modifier.width(6.dp))
            }
            if (module.version.isNotBlank()) {
                Text(
                    text = repoShortVersion(module.version),
                    style = COUITheme.textStyles.bodyS,
                    color = colors.labelSecondary,
                    maxLines = 1,
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
internal fun CouiRepoIcon(
    url: String?,
    name: String,
    dir: File,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, url) {
        value =
            url?.let {
                withContext(Dispatchers.IO) { RepoIcons.load(it, dir) }?.asImageBitmap()
            }
    }
    val shape = RoundedCornerShape(size * 0.24f)
    val colors = COUITheme.colorScheme
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(shape),
        )
    } else {
        Box(
            modifier =
                modifier
                    .size(size)
                    .clip(shape)
                    .background(colors.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = name.trim().take(1).ifBlank { "?" },
                style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold),
                color = colors.primary,
            )
        }
    }
}

private fun repoShortVersion(version: String): String {
    val body =
        version
            .substringBefore('(')
            .substringBefore('+')
            .trim()
    return if (body.length > 16) body.take(15) + "…" else body.ifBlank { version }
}

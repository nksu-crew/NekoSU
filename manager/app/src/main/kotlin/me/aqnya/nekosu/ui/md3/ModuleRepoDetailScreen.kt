package me.aqnya.nekosu.ui.md3

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.HelpOutline
import androidx.compose.material.icons.automirrored.twotone.OpenInNew
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.registry.ModuleInstallService
import me.aqnya.nekosu.data.registry.ModuleRepoSource
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.data.registry.RepoRelease
import me.aqnya.nekosu.ui.viewmodel.InstallPhase
import me.aqnya.nekosu.ui.viewmodel.ModuleRepoDetailViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private const val MD3_REPO_TAG = "NekoSU/ModuleRepoDetail"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun Md3ModuleRepoDetailScreen(
    module: RepoModule,
    onBack: () -> Unit,
    onOpenInstall: () -> Unit = {},
    modifier: Modifier = Modifier,
    source: ModuleRepoSource? = null,
    installer: ModuleInstallService? = null,
) {
    val context = LocalContext.current
    val viewModel =
        appViewModel<ModuleRepoDetailViewModel>(key = "repo-detail-${module.id}") { app ->
            ModuleRepoDetailViewModel(
                context = app,
                module = module,
                sourceOverride = source,
                installerOverride = installer,
            )
        }
    val state by viewModel.state.collectAsState()
    val iconDir = viewModel.iconDir

    LaunchedEffect(Unit) {
        viewModel.openInstallEvents.collect { onOpenInstall() }
    }

    fun open(url: String?) {
        if (url.isNullOrBlank()) return
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Log.w(MD3_REPO_TAG, "cannot open $url", e)
        }
    }

    val current = state.detail
    val error = state.error
    val phase = state.phase
    val chosen = state.chosenRelease
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            module.name,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (module.version.isBlank()) module.authorText else "v${module.version} · ${module.authorText}",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = { Md3BackButton(onClick = onBack) },
                actions = {
                    IconButton(onClick = { open(current?.webUrl) }) {
                        Icon(Icons.AutoMirrored.TwoTone.OpenInNew, contentDescription = stringResource(R.string.repo_open_web))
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
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "overview") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = cs.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Md3RepoIcon(module.iconUrl, module.name, iconDir, size = 56.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    module.name,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (module.authorText.isNotBlank()) {
                                    Text(
                                        stringResource(R.string.repo_author_value, module.authorText),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (module.summary.isNotBlank()) {
                            Text(
                                module.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        if (module.tags.isNotEmpty() || module.metamodule || module.isScript) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (module.metamodule) {
                                    Md3StatusChip("META", containerColor = cs.tertiaryContainer, contentColor = cs.onTertiaryContainer)
                                }
                                if (module.isScript) {
                                    Md3StatusChip(
                                        stringResource(R.string.repo_script),
                                        containerColor = cs.tertiaryContainer,
                                        contentColor = cs.onTertiaryContainer,
                                    )
                                }
                                module.tags.take(3).forEach { tag ->
                                    Md3StatusChip(tag, containerColor = cs.surfaceContainerHighest, contentColor = cs.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            item(key = "install") {
                Md3SectionHeader(stringResource(R.string.repo_section_install))
                Md3InstallBlock(
                    module = module,
                    releases = current?.releases.orEmpty(),
                    selected = chosen,
                    onSelect = viewModel::selectRelease,
                    phase = phase,
                    onInstall = viewModel::requestInstall,
                    onOpenWeb = { open(current?.webUrl) },
                )
            }

            if (current != null) {
                item(key = "info") {
                    Md3SectionHeader(stringResource(R.string.repo_section_info))
                    val rows =
                        buildList<@Composable () -> Unit> {
                            add {
                                Md3InfoListRow(
                                    stringResource(R.string.repo_version),
                                    "v${module.version} (${module.versionCode})",
                                    Icons.TwoTone.Tag,
                                )
                            }
                            add {
                                Md3InfoListRow(
                                    stringResource(R.string.repo_published),
                                    md3FormatDate(module.releaseEpochMillis),
                                    Icons.TwoTone.CalendarToday,
                                )
                            }
                            module.stars?.let { stars ->
                                add { Md3InfoListRow(stringResource(R.string.repo_stars), stars.toString(), Icons.TwoTone.Star) }
                            }
                            current.license?.let { license ->
                                add { Md3InfoListRow(stringResource(R.string.repo_license), license, Icons.TwoTone.Description) }
                            }
                            current.homepage?.let { url ->
                                add {
                                    Md3PreferenceRow(
                                        title = stringResource(R.string.repo_homepage),
                                        subtitle = md3HostOf(url),
                                        leading = {
                                            Icon(
                                                imageVector = Icons.TwoTone.Link,
                                                contentDescription = null,
                                                tint = cs.onSurfaceVariant,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        },
                                        chevron = true,
                                        onClick = { open(url) },
                                    )
                                }
                            }
                            current.sourceUrl?.let { url ->
                                add {
                                    Md3PreferenceRow(
                                        title = stringResource(R.string.repo_source),
                                        subtitle = current.sourceName ?: md3HostOf(url),
                                        leading = {
                                            Icon(
                                                imageVector = Icons.TwoTone.Code,
                                                contentDescription = null,
                                                tint = cs.onSurfaceVariant,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        },
                                        chevron = true,
                                        onClick = { open(url) },
                                    )
                                }
                            }
                            current.support?.let { url ->
                                add {
                                    Md3PreferenceRow(
                                        title = stringResource(R.string.repo_support),
                                        subtitle = md3HostOf(url),
                                        leading = {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.TwoTone.HelpOutline,
                                                contentDescription = null,
                                                tint = cs.onSurfaceVariant,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        },
                                        chevron = true,
                                        onClick = { open(url) },
                                    )
                                }
                            }
                        }
                    Md3GroupColumn {
                        rows.forEachIndexed { idx, row ->
                            Md3GroupItem(index = idx, count = rows.size) { row() }
                        }
                    }
                }

                item(key = "release") {
                    Md3SectionHeader(stringResource(R.string.repo_section_release))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = cs.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (chosen == null) {
                                Text(
                                    stringResource(R.string.repo_no_changelog),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    chosen.name.ifBlank { chosen.tag },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                )
                                Text(
                                    stringResource(
                                        R.string.repo_release_meta,
                                        chosen.version,
                                        md3FormatIsoDate(chosen.publishedAt, module.releaseEpochMillis),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                                Text(
                                    chosen.changelog?.takeIf { it.isNotBlank() } ?: stringResource(R.string.repo_no_changelog),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 16,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                    chosen?.let {
                        Md3SectionFooter(stringResource(R.string.repo_release_footer, md3FormatSize(it.zipSize)))
                    }
                }
            }

            if (error != null && current == null) {
                item(key = "error") {
                    Text(
                        stringResource(R.string.repo_detail_load_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            item(key = "integrity") {
                Md3SectionFooter(stringResource(R.string.repo_integrity))
            }
        }
    }

    val target = chosen
    if (state.confirm && target != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissConfirm,
            icon = { Icon(Icons.TwoTone.Extension, contentDescription = null) },
            title = { Text(stringResource(R.string.repo_install_confirm_title, module.name)) },
            text = {
                Text(
                    stringResource(
                        R.string.repo_install_confirm_message,
                        target.zipName,
                        md3FormatSize(target.zipSize),
                    ),
                )
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissConfirm) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.install(target) }) {
                    Text(stringResource(R.string.repo_install_now))
                }
            },
        )
    }
}

@Composable
private fun Md3InstallBlock(
    module: RepoModule,
    releases: List<RepoRelease>,
    selected: RepoRelease?,
    onSelect: (RepoRelease) -> Unit,
    phase: InstallPhase,
    onInstall: () -> Unit,
    onOpenWeb: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val busy = phase is InstallPhase.Downloading
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = cs.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                module.isScript -> {
                    Text(
                        stringResource(R.string.repo_script_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                    Button(
                        onClick = onOpenWeb,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.repo_open_web))
                    }
                }

                selected == null -> {
                    Text(
                        stringResource(R.string.repo_no_release),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }

                else -> {
                    var versionsExpanded by remember { mutableStateOf(false) }
                    Box(Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { versionsExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.TwoTone.AccountTree, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (selected.prerelease) {
                                    stringResource(R.string.repo_version_preview, selected.version)
                                } else {
                                    "v${selected.version}"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.TwoTone.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Md3DropdownMenu(
                            expanded = versionsExpanded,
                            onDismissRequest = { versionsExpanded = false },
                        ) {
                            releases.forEachIndexed { index, item ->
                                Md3DropdownMenuItem(
                                    text =
                                        if (item.prerelease) {
                                            stringResource(R.string.repo_version_preview, item.version)
                                        } else {
                                            "v${item.version}"
                                        },
                                    onClick = {
                                        versionsExpanded = false
                                        onSelect(item)
                                    },
                                    index = index,
                                    count = releases.size,
                                    selected = item == selected,
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onInstall,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.TwoTone.CloudDownload, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when (phase) {
                                is InstallPhase.Downloading -> stringResource(R.string.repo_downloading, (phase.progress * 100).toInt())
                                else -> stringResource(R.string.repo_install_now)
                            },
                        )
                    }

                    if (phase is InstallPhase.Downloading) {
                        LinearProgressIndicator(
                            progress = { phase.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Text(
                        stringResource(R.string.repo_install_subtitle, md3FormatSize(selected.zipSize)),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )

                    if (phase is InstallPhase.DownloadFailed) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.TwoTone.Error, contentDescription = null, tint = cs.error, modifier = Modifier.size(18.dp))
                            Text(
                                phase.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Md3InfoListRow(
    title: String,
    value: String,
    icon: ImageVector,
) {
    val cs = MaterialTheme.colorScheme
    Md3PreferenceRow(
        title = title,
        subtitle = value,
        leading = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        },
    )
}

private fun md3HostOf(url: String): String = runCatching { Uri.parse(url).host ?: url }.getOrDefault(url)

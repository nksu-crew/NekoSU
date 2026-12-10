package me.aqnya.nekosu.ui.module

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.ModuleInstallSession
import me.aqnya.nekosu.data.StagedModule
import me.aqnya.nekosu.data.registry.ModuleInstallService
import me.aqnya.nekosu.data.registry.ModuleRepoRepository
import me.aqnya.nekosu.data.registry.ModuleRepoSource
import me.aqnya.nekosu.data.registry.RegistryIntegrityException
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.data.registry.RepoModuleDetail
import me.aqnya.nekosu.data.registry.RepoRelease
import me.aqnya.nekosu.ui.mochi.RepoIcon
import me.aqnya.nekosu.ui.mochi.Tile
import me.aqnya.nekosu.ui.mochi.TileColors
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "NekoSU/ModuleRepoDetail"

private sealed interface InstallPhase {
    data object Idle : InstallPhase

    data class Downloading(
        val progress: Float,
    ) : InstallPhase

    data class DownloadFailed(
        val message: String,
    ) : InstallPhase
}

@Composable
fun ModuleRepoDetailScreen(
    module: RepoModule,
    onBack: () -> Unit,
    onOpenInstall: () -> Unit = {},
    modifier: Modifier = Modifier,
    source: ModuleRepoSource = ModuleRepoRepository.get(LocalContext.current),
    installer: ModuleInstallService = ModuleRepoRepository.get(LocalContext.current),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val iconDir = remember { ModuleRepoRepository.get(context).iconDir }
    var detail by remember(module.id) { mutableStateOf<RepoModuleDetail?>(null) }
    var error by remember(module.id) { mutableStateOf<Throwable?>(null) }
    var phase by remember(module.id) { mutableStateOf<InstallPhase>(InstallPhase.Idle) }
    var confirm by rememberSaveable(module.id) { mutableStateOf(false) }

    LaunchedEffect(module.id) {
        try {
            detail = source.detail(module)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = e
        }
    }

    fun open(url: String?) {
        if (url.isNullOrBlank()) return
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Log.w(TAG, "cannot open $url", e)
        }
    }

    fun install(release: RepoRelease) {
        if (phase is InstallPhase.Downloading) return
        confirm = false
        scope.launch {
            phase = InstallPhase.Downloading(0f)
            val downloaded =
                try {
                    installer.download(release) { progress ->
                        phase = InstallPhase.Downloading(progress)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    phase =
                        InstallPhase.DownloadFailed(
                            if (e is RegistryIntegrityException) {
                                e.message.orEmpty()
                            } else {
                                e.message ?: context.getString(R.string.repo_download_failed)
                            },
                        )
                    return@launch
                }
            phase = InstallPhase.Idle
            ModuleInstallSession.start(
                listOf(StagedModule(downloaded.file, module.name, downloaded.file.length())),
            )
            onOpenInstall()
        }
    }

    val current = detail
    val release = current?.stableRelease
    var selectedRelease by remember(current?.module?.id) { mutableStateOf<RepoRelease?>(null) }
    val chosen = selectedRelease ?: release

    MochiLazyCompactTitleScaffold(
        title = module.name,
        subtitle = if (module.version.isBlank()) module.authorText else "v${module.version} · ${module.authorText}",
        modifier = modifier,
        navigationIcon = { MochiBackButton(onClick = onBack) },
        actions = {
            MochiBarGroup(navId = "repo.detail.actions") {
                MochiBarGroupItem(
                    onClick = { open(current?.webUrl) },
                    navId = "repo.web",
                    contentKey = "open",
                ) { MochiIonicon("open-outline") }
            }
        },
    ) {
        item(key = "overview") {
            MochiListCard {
                Column(Modifier.fillMaxWidth().padding(MochiListDefaults.RowPadding)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RepoIcon(module.iconUrl, module.name, iconDir, size = 52.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                module.name,
                                style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                                color = MochiTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (module.authorText.isNotBlank()) {
                                Text(
                                    stringResource(R.string.repo_author_value, module.authorText),
                                    style = MochiTheme.textStyles.footnote,
                                    color = MochiTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (module.summary.isNotBlank()) {
                        Text(
                            module.summary,
                            modifier = Modifier.padding(top = 12.dp),
                            style = MochiTheme.textStyles.subhead,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (module.tags.isNotEmpty() || module.metamodule || module.isScript) {
                        Row(
                            Modifier.padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (module.metamodule) {
                                MochiListStatusChip(
                                    "META",
                                    containerColor = MochiTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                                    contentColor = MochiTheme.colorScheme.tertiary,
                                )
                            }
                            if (module.isScript) {
                                MochiListStatusChip(
                                    stringResource(R.string.repo_script),
                                    containerColor = MochiTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                                    contentColor = MochiTheme.colorScheme.tertiary,
                                )
                            }
                            module.tags.take(3).forEach { tag ->
                                MochiListStatusChip(
                                    tag,
                                    containerColor = MochiTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                    contentColor = MochiTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "install") {
            MochiListSection(header = stringResource(R.string.repo_section_install)) {
                InstallBlock(
                    module = module,
                    releases = current?.releases.orEmpty(),
                    selected = chosen,
                    onSelect = { selectedRelease = it },
                    phase = phase,
                    onInstall = { confirm = true },
                    onOpenWeb = { open(current?.webUrl) },
                )
            }
        }

        if (current != null) {
            item(key = "info") {
                MochiListSection(header = stringResource(R.string.repo_section_info)) {
                    InfoRow(stringResource(R.string.repo_version), "v${module.version} (${module.versionCode})", icon = "pricetag")
                    InfoRow(stringResource(R.string.repo_published), formatDate(module.releaseEpochMillis), icon = "calendar")
                    module.stars?.let { stars ->
                        InfoRow(stringResource(R.string.repo_stars), stars.toString(), icon = "star")
                    }
                    current.license?.let { InfoRow(stringResource(R.string.repo_license), it, icon = "document-text") }
                    current.homepage?.let { url ->
                        MochiListRow(
                            stringResource(R.string.repo_homepage),
                            subtitle = hostOf(url),
                            leading = { Tile("link", TileColors.Indigo) },
                            chevron = true,
                            onClick = { open(url) },
                        )
                    }
                    current.sourceUrl?.let { url ->
                        MochiListRow(
                            stringResource(R.string.repo_source),
                            subtitle = current.sourceName ?: hostOf(url),
                            leading = { Tile("code-slash", TileColors.Gray) },
                            chevron = true,
                            onClick = { open(url) },
                        )
                    }
                    current.support?.let { url ->
                        MochiListRow(
                            stringResource(R.string.repo_support),
                            subtitle = hostOf(url),
                            leading = { Tile("help-buoy", TileColors.Green) },
                            chevron = true,
                            onClick = { open(url) },
                        )
                    }
                }
            }

            item(key = "release") {
                MochiListSection(
                    header = stringResource(R.string.repo_section_release),
                    footer = chosen?.let { stringResource(R.string.repo_release_footer, formatSize(it.zipSize)) },
                ) {
                    if (chosen == null) {
                        MochiListRow(stringResource(R.string.repo_no_changelog), enabled = false)
                    } else {
                        Column(Modifier.fillMaxWidth().padding(MochiListDefaults.RowPadding)) {
                            Text(
                                chosen.name.ifBlank { chosen.tag },
                                style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                                color = MochiTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(
                                    R.string.repo_release_meta,
                                    chosen.version,
                                    formatIsoDate(chosen.publishedAt, module.releaseEpochMillis),
                                ),
                                modifier = Modifier.padding(top = 2.dp),
                                style = MochiTheme.textStyles.footnote,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                chosen.changelog?.takeIf { it.isNotBlank() } ?: stringResource(R.string.repo_no_changelog),
                                modifier = Modifier.padding(top = 10.dp),
                                style = MochiTheme.textStyles.subhead,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                maxLines = 16,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (error != null && current == null) {
            item(key = "error") {
                Text(
                    stringResource(R.string.repo_detail_load_failed),
                    modifier = Modifier.padding(horizontal = 4.dp),
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item(key = "integrity") {
            Text(
                stringResource(R.string.repo_integrity),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    val target = chosen
    MochiDialog(
        visible = confirm && target != null,
        onDismissRequest = { confirm = false },
        title = stringResource(R.string.repo_install_confirm_title, module.name),
        message =
            target?.let {
                stringResource(
                    R.string.repo_install_confirm_message,
                    it.zipName,
                    formatSize(it.zipSize),
                )
            } ?: "",
        icon = { MochiIonicon("extension-puzzle", size = 44.dp) },
        actions =
            persistentListOf(
                MochiDialogAction(stringResource(android.R.string.cancel), MochiDialogActionRole.Cancel),
                MochiDialogAction(
                    stringResource(R.string.repo_install_now),
                    MochiDialogActionRole.Primary,
                    onClick = { target?.let(::install) },
                ),
            ),
    )
}

@Composable
private fun InstallBlock(
    module: RepoModule,
    releases: List<RepoRelease>,
    selected: RepoRelease?,
    onSelect: (RepoRelease) -> Unit,
    phase: InstallPhase,
    onInstall: () -> Unit,
    onOpenWeb: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val busy = phase is InstallPhase.Downloading
    Column(Modifier.fillMaxWidth().padding(MochiListDefaults.RowPadding)) {
        when {
            module.isScript -> {
                Text(
                    stringResource(R.string.repo_script_hint),
                    style = MochiTheme.textStyles.subhead,
                    color = cs.onSurfaceVariant,
                )
                MochiButton(
                    onClick = onOpenWeb,
                    style = MochiButtonStyle.Filled,
                    modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                ) { Text(stringResource(R.string.repo_open_web)) }
            }

            selected == null -> {
                Text(
                    stringResource(R.string.repo_no_release),
                    style = MochiTheme.textStyles.subhead,
                    color = cs.onSurfaceVariant,
                )
            }

            else -> {
                var versionsExpanded by remember { mutableStateOf(false) }
                val releaseItems = ArrayList<MochiItem>(releases.size)
                for (item in releases) {
                    releaseItems.add(
                        MochiItem(
                            if (item.prerelease) {
                                stringResource(R.string.repo_version_preview, item.version)
                            } else {
                                "v${item.version}"
                            },
                        ),
                    )
                }
                MochiDropdown(
                    expanded = versionsExpanded,
                    onExpandedChange = { versionsExpanded = it },
                    items = releaseItems.toImmutableList(),
                    onItemClick = { index -> onSelect(releases[index]) },
                    selectedIndex = releases.indexOfFirst { it == selected },
                    buttonMinHeight = 44.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MochiIonicon("git-branch", size = 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "v${selected.version}",
                            style = MochiTheme.textStyles.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        MochiIonicon("chevron-down", size = 14.dp)
                    }
                }
                MochiButton(
                    onClick = onInstall,
                    style = MochiButtonStyle.Filled,
                    enabled = !busy,
                    modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                ) {
                    MochiIonicon("cloud-download", size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when (phase) {
                            is InstallPhase.Downloading -> {
                                stringResource(R.string.repo_downloading, (phase.progress * 100).toInt())
                            }

                            else -> {
                                stringResource(R.string.repo_install_now)
                            }
                        },
                    )
                }
                Text(
                    stringResource(R.string.repo_install_subtitle, formatSize(selected.zipSize)),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                if (phase is InstallPhase.DownloadFailed) {
                    Row(
                        Modifier.padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MochiIonicon(
                            "alert-circle",
                            size = 18.dp,
                            tint = cs.error,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            phase.message,
                            style = MochiTheme.textStyles.footnote,
                            color = cs.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(
    title: String,
    value: String,
    icon: String,
) {
    MochiListRow(
        title,
        subtitle = value,
        leading = { Tile(icon, TileColors.Gray) },
    )
}

private fun hostOf(url: String): String = runCatching { Uri.parse(url).host ?: url }.getOrDefault(url)

internal fun formatSize(bytes: Long): String =
    when {
        bytes <= 0 -> "—"
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024L -> String.format(Locale.US, "%d KB", bytes / 1024L)
        else -> "$bytes B"
    }

internal fun formatDate(epochMillis: Long): String {
    if (epochMillis <= 0) return "—"
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    return format.format(Date(epochMillis))
}

internal fun formatIsoDate(
    iso: String,
    fallbackEpochMillis: Long,
): String =
    runCatching {
        formatDate(
            java.time.Instant
                .parse(iso)
                .toEpochMilli(),
        )
    }.getOrElse { formatDate(fallbackEpochMillis) }

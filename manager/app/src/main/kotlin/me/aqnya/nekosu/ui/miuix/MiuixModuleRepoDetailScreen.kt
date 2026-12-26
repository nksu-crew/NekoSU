package me.aqnya.nekosu.ui.miuix

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import me.aqnya.nekosu.ui.mochi.formatIsoDate
import me.aqnya.nekosu.ui.mochi.formatSize
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val TAG = "NekoSU/ModuleRepoDetail"

private sealed interface MiuixInstallPhase {
    data object Idle : MiuixInstallPhase

    data class Downloading(
        val progress: Float,
    ) : MiuixInstallPhase

    data class DownloadFailed(
        val message: String,
    ) : MiuixInstallPhase
}

@Composable
fun MiuixModuleRepoDetailScreen(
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
    var phase by remember(module.id) { mutableStateOf<MiuixInstallPhase>(MiuixInstallPhase.Idle) }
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
        if (phase is MiuixInstallPhase.Downloading) return
        confirm = false
        scope.launch {
            phase = MiuixInstallPhase.Downloading(0f)
            val downloaded =
                try {
                    installer.download(release) { progress ->
                        phase = MiuixInstallPhase.Downloading(progress)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    phase =
                        MiuixInstallPhase.DownloadFailed(
                            if (e is RegistryIntegrityException) {
                                e.message.orEmpty()
                            } else {
                                e.message ?: context.getString(R.string.repo_download_failed)
                            },
                        )
                    return@launch
                }
            phase = MiuixInstallPhase.Idle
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

    MiuixPage(
        title = module.name,
        subtitle = if (module.version.isBlank()) module.authorText else "v${module.version} · ${module.authorText}",
        onBack = onBack,
        modifier = modifier,
        actions = {
            if (current?.webUrl != null) {
                IconButton(onClick = { open(current.webUrl) }) {
                    Icon(MiuixIcons.Symbol.Link.toImageVector(), contentDescription = null, tint = MiuixTheme.colorScheme.onSurface)
                }
            }
        },
    ) {
        item(key = "overview") {
            MiuixSection {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MiuixRepoIcon(module.iconUrl, module.name, iconDir, 52.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = module.name,
                                style = MiuixTheme.textStyles.headline1,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (module.authorText.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.repo_author_value, module.authorText),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (module.summary.isNotBlank()) {
                        Text(
                            text = module.summary,
                            modifier = Modifier.padding(top = 12.dp),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    if (module.tags.isNotEmpty() || module.metamodule || module.isScript) {
                        Row(
                            modifier = Modifier.padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (module.metamodule) MiuixChip("META")
                            if (module.isScript) MiuixChip(stringResource(R.string.repo_script))
                            module.tags.take(3).forEach { tag -> MiuixChip(tag) }
                        }
                    }
                }
            }
        }

        item(key = "install") {
            MiuixSection(title = stringResource(R.string.repo_section_install)) {
                MiuixInstallBlock(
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
                MiuixSection(title = stringResource(R.string.repo_section_info)) {
                    BasicComponent(
                        title = stringResource(R.string.repo_version),
                        summary = "v${module.version} (${module.versionCode})",
                    )
                    BasicComponent(
                        title = stringResource(R.string.repo_published),
                        summary =
                            me.aqnya.nekosu.ui.mochi
                                .formatDate(module.releaseEpochMillis),
                    )
                    module.stars?.let { stars ->
                        BasicComponent(title = stringResource(R.string.repo_stars), summary = stars.toString())
                    }
                    current.license?.let { license ->
                        BasicComponent(title = stringResource(R.string.repo_license), summary = license)
                    }
                    current.homepage?.let { url ->
                        ArrowPreference(
                            title = stringResource(R.string.repo_homepage),
                            summary = hostOf(url),
                            onClick = { open(url) },
                        )
                    }
                    current.sourceUrl?.let { url ->
                        ArrowPreference(
                            title = stringResource(R.string.repo_source),
                            summary = current.sourceName ?: hostOf(url),
                            onClick = { open(url) },
                        )
                    }
                    current.support?.let { url ->
                        ArrowPreference(
                            title = stringResource(R.string.repo_support),
                            summary = hostOf(url),
                            onClick = { open(url) },
                        )
                    }
                }
            }

            item(key = "release") {
                MiuixSection(
                    title = stringResource(R.string.repo_section_release),
                    footer = chosen?.let { stringResource(R.string.repo_release_footer, formatSize(it.zipSize)) },
                ) {
                    if (chosen == null) {
                        BasicComponent(title = stringResource(R.string.repo_no_changelog), enabled = false)
                    } else {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                text = chosen.name.ifBlank { chosen.tag },
                                style = MiuixTheme.textStyles.headline2,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Text(
                                text =
                                    stringResource(
                                        R.string.repo_release_meta,
                                        chosen.version,
                                        formatIsoDate(chosen.publishedAt, module.releaseEpochMillis),
                                    ),
                                modifier = Modifier.padding(top = 2.dp),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Text(
                                text = chosen.changelog?.takeIf { it.isNotBlank() } ?: stringResource(R.string.repo_no_changelog),
                                modifier = Modifier.padding(top = 10.dp),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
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
                    text = stringResource(R.string.repo_detail_load_failed),
                    modifier = Modifier.padding(horizontal = 4.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        item(key = "integrity") {
            Text(
                text = stringResource(R.string.repo_integrity),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }

    val target = chosen
    MiuixConfirmDialog(
        visible = confirm && target != null,
        title = stringResource(R.string.repo_install_confirm_title, module.name),
        message =
            target?.let {
                stringResource(R.string.repo_install_confirm_message, it.zipName, formatSize(it.zipSize))
            } ?: "",
        confirmText = stringResource(R.string.repo_install_now),
        onConfirm = { target?.let(::install) },
        onDismissRequest = { confirm = false },
    )
}

@Composable
private fun MiuixInstallBlock(
    module: RepoModule,
    releases: List<RepoRelease>,
    selected: RepoRelease?,
    onSelect: (RepoRelease) -> Unit,
    phase: MiuixInstallPhase,
    onInstall: () -> Unit,
    onOpenWeb: () -> Unit,
) {
    val cs = MiuixTheme.colorScheme
    val backdrop = LocalMiuixBackdrop.current
    val busy = phase is MiuixInstallPhase.Downloading
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        when {
            module.isScript -> {
                Text(
                    text = stringResource(R.string.repo_script_hint),
                    style = MiuixTheme.textStyles.body2,
                    color = cs.onSurfaceVariantSummary,
                )
                TextButton(
                    text = stringResource(R.string.repo_open_web),
                    onClick = onOpenWeb,
                    modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                )
            }

            selected == null -> {
                Text(
                    text = stringResource(R.string.repo_no_release),
                    style = MiuixTheme.textStyles.body2,
                    color = cs.onSurfaceVariantSummary,
                )
            }

            else -> {
                GlassDropdownPreference(
                    title = stringResource(R.string.repo_version),
                    backdrop = backdrop,
                    items =
                        releases.map { item ->
                            if (item.prerelease) {
                                stringResource(R.string.repo_version_preview, item.version)
                            } else {
                                "v${item.version}"
                            }
                        },
                    selectedIndex = releases.indexOfFirst { it == selected },
                    onSelectedIndexChange = { index -> onSelect(releases[index]) },
                )
                TextButton(
                    text =
                        when (phase) {
                            is MiuixInstallPhase.Downloading ->
                                stringResource(R.string.repo_downloading, (phase.progress * 100).toInt())
                            else -> stringResource(R.string.repo_install_now)
                        },
                    onClick = onInstall,
                    enabled = !busy,
                    modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                    colors =
                        top.yukonga.miuix.kmp.basic.ButtonDefaults
                            .textButtonColorsPrimary(),
                )
                Text(
                    text = stringResource(R.string.repo_install_subtitle, formatSize(selected.zipSize)),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = cs.onSurfaceVariantSummary,
                )
                if (phase is MiuixInstallPhase.DownloadFailed) {
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = phase.message,
                            style = MiuixTheme.textStyles.footnote1,
                            color = cs.error,
                        )
                    }
                }
            }
        }
    }
}

private fun hostOf(url: String): String = runCatching { Uri.parse(url).host ?: url }.getOrDefault(url)

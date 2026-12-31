@file:OptIn(ExperimentalLayoutApi::class)

package me.aqnya.nekosu.ui.coui

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.HelpOutline
import androidx.compose.material.icons.automirrored.twotone.OpenInNew
import androidx.compose.material.icons.twotone.AccountTree
import androidx.compose.material.icons.twotone.CalendarToday
import androidx.compose.material.icons.twotone.CloudDownload
import androidx.compose.material.icons.twotone.Code
import androidx.compose.material.icons.twotone.Description
import androidx.compose.material.icons.twotone.Error
import androidx.compose.material.icons.twotone.Link
import androidx.compose.material.icons.twotone.Star
import androidx.compose.material.icons.twotone.Tag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.data.registry.RepoRelease
import me.aqnya.nekosu.ui.viewmodel.InstallPhase
import me.aqnya.nekosu.ui.viewmodel.ModuleRepoDetailViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val COUI_REPO_DETAIL_TAG = "NekoSU/CouiModuleRepoDetail"

@Composable
fun ModuleRepoDetailScreen(
    module: RepoModule,
    onBack: () -> Unit,
    onOpenInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel =
        appViewModel<ModuleRepoDetailViewModel>(key = "repo-detail-${module.id}") { app ->
            ModuleRepoDetailViewModel(
                context = app,
                module = module,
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
            Log.w(COUI_REPO_DETAIL_TAG, "cannot open $url", e)
        }
    }

    val current = state.detail
    val error = state.error
    val phase = state.phase
    val chosen = state.chosenRelease
    val releases = current?.releases.orEmpty()

    CouiPage(
        title = module.name,
        subtitle = if (module.version.isBlank()) module.authorText else "v${module.version} · ${module.authorText}",
        modifier = modifier,
        onBack = onBack,
        topBarStyle = CouiTopBarStyle.Small,
        actions = {
            IconButton(onClick = { open(current?.webUrl) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.TwoTone.OpenInNew,
                    contentDescription = stringResource(R.string.repo_open_web),
                    tint = COUITheme.colorScheme.labelPrimary,
                )
            }
        },
        overlays = {
            val target = chosen
            CouiConfirmDialog(
                show = state.confirm && target != null,
                title = stringResource(R.string.repo_install_confirm_title, module.name),
                message =
                    target?.let {
                        stringResource(
                            R.string.repo_install_confirm_message,
                            it.zipName,
                            formatSize(it.zipSize),
                        )
                    } ?: "",
                confirmText = stringResource(R.string.repo_install_now),
                onConfirm = { target?.let(viewModel::install) },
                onDismiss = viewModel::dismissConfirm,
            )
        },
    ) {
        item(key = "overview") {
            OverviewCard(module = module, iconDir = iconDir)
        }

        item(key = "install") {
            CouiSection(header = stringResource(R.string.repo_section_install)) {
                when {
                    module.isScript -> {
                        item {
                            ScriptInstallBlock(onOpenWeb = { open(current?.webUrl) })
                        }
                    }

                    chosen == null -> {
                        item {
                            Text(
                                text = stringResource(R.string.repo_no_release),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                style = COUITheme.textStyles.bodyM,
                                color = COUITheme.colorScheme.labelSecondary,
                            )
                        }
                    }

                    else -> {
                        item {
                            CouiPickerRow(
                                title = stringResource(R.string.repo_version),
                                options =
                                    releases.map { release ->
                                        if (release.prerelease) {
                                            stringResource(R.string.repo_version_preview, release.version)
                                        } else {
                                            "v${release.version}"
                                        }
                                    },
                                selectedIndex = releases.indexOf(chosen),
                                onSelect = { index -> releases.getOrNull(index)?.let(viewModel::selectRelease) },
                                icon = Icons.TwoTone.AccountTree,
                            )
                        }
                        item {
                            InstallActionBlock(
                                release = chosen,
                                phase = phase,
                                onInstall = viewModel::requestInstall,
                            )
                        }
                    }
                }
            }
        }

        if (current != null) {
            item(key = "info") {
                InfoSection(
                    module = module,
                    license = current.license,
                    homepage = current.homepage,
                    sourceName = current.sourceName,
                    sourceUrl = current.sourceUrl,
                    support = current.support,
                    onOpen = { url -> open(url) },
                )
            }

            item(key = "release") {
                ReleaseSection(
                    chosen = chosen,
                    fallbackEpochMillis = module.releaseEpochMillis,
                )
            }
        }

        if (error != null && current == null) {
            item(key = "error") {
                Text(
                    text = stringResource(R.string.repo_detail_load_failed),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
            }
        }

        item(key = "integrity") {
            Text(
                text = stringResource(R.string.repo_integrity),
                modifier = Modifier.padding(horizontal = 32.dp).padding(top = 4.dp, bottom = 16.dp),
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary,
            )
        }
    }
}

@Composable
private fun OverviewCard(
    module: RepoModule,
    iconDir: java.io.File,
) {
    val colors = COUITheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CouiRepoIcon(
                    url = module.iconUrl,
                    name = module.name,
                    dir = iconDir,
                    size = 52.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = module.name,
                        style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.labelPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (module.authorText.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.repo_author_value, module.authorText),
                            style = COUITheme.textStyles.bodyS,
                            color = colors.labelSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (module.summary.isNotBlank()) {
                Text(
                    text = module.summary,
                    style = COUITheme.textStyles.bodyM,
                    color = colors.labelSecondary,
                )
            }
            if (module.tags.isNotEmpty() || module.metamodule || module.isScript) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (module.metamodule) {
                        RepoTag(text = "META", accent = true)
                    }
                    if (module.isScript) {
                        RepoTag(text = stringResource(R.string.repo_script), accent = true)
                    }
                    module.tags.take(3).forEach { tag ->
                        RepoTag(text = tag, accent = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun RepoTag(
    text: String,
    accent: Boolean,
) {
    val colors = COUITheme.colorScheme
    val tint = if (accent) colors.primary else colors.labelSecondary
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(tint.copy(alpha = if (accent) 0.12f else 0.08f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = COUITheme.textStyles.bodyXS,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ScriptInstallBlock(onOpenWeb: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.repo_script_hint),
            style = COUITheme.textStyles.bodyM,
            color = COUITheme.colorScheme.labelSecondary,
        )
        Button(
            onClick = onOpenWeb,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text(stringResource(R.string.repo_open_web))
        }
    }
}

@Composable
private fun InstallActionBlock(
    release: RepoRelease,
    phase: InstallPhase,
    onInstall: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    val busy = phase is InstallPhase.Downloading
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = onInstall,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Icon(
                imageVector = Icons.TwoTone.CloudDownload,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                when (phase) {
                    is InstallPhase.Downloading -> {
                        stringResource(
                            R.string.repo_downloading,
                            (phase.progress.coerceIn(0f, 1f) * 100).toInt(),
                        )
                    }

                    else -> {
                        stringResource(R.string.repo_install_now)
                    }
                },
            )
        }
        Text(
            text = stringResource(R.string.repo_install_subtitle, formatSize(release.zipSize)),
            style = COUITheme.textStyles.bodyS,
            color = colors.labelSecondary,
        )
        if (phase is InstallPhase.DownloadFailed) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.TwoTone.Error,
                    contentDescription = null,
                    tint = colors.error,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = phase.message,
                    style = COUITheme.textStyles.bodyS,
                    color = colors.error,
                )
            }
        }
    }
}

@Composable
private fun InfoSection(
    module: RepoModule,
    license: String?,
    homepage: String?,
    sourceName: String?,
    sourceUrl: String?,
    support: String?,
    onOpen: (String?) -> Unit,
) {
    CouiSection(header = stringResource(R.string.repo_section_info)) {
        item {
            RepoInfoRow(
                title = stringResource(R.string.repo_version),
                value = "v${module.version} (${module.versionCode})",
                icon = Icons.TwoTone.Tag,
            )
        }
        item {
            RepoInfoRow(
                title = stringResource(R.string.repo_published),
                value = formatDate(module.releaseEpochMillis),
                icon = Icons.TwoTone.CalendarToday,
            )
        }
        module.stars?.let { stars ->
            item {
                val starsUrl = starRepoUrl(module.starsRepository)
                if (starsUrl != null) {
                    CouiArrowRow(
                        title = stringResource(R.string.repo_stars),
                        value = stars.toString(),
                        icon = Icons.TwoTone.Star,
                        onClick = { onOpen(starsUrl) },
                    )
                } else {
                    RepoInfoRow(
                        title = stringResource(R.string.repo_stars),
                        value = stars.toString(),
                        icon = Icons.TwoTone.Star,
                    )
                }
            }
        }
        license?.takeIf { it.isNotBlank() }?.let { value ->
            item {
                RepoInfoRow(
                    title = stringResource(R.string.repo_license),
                    value = value,
                    icon = Icons.TwoTone.Description,
                )
            }
        }
        homepage?.takeIf { it.isNotBlank() }?.let { url ->
            item {
                CouiArrowRow(
                    title = stringResource(R.string.repo_homepage),
                    summary = hostOf(url),
                    icon = Icons.TwoTone.Link,
                    onClick = { onOpen(url) },
                )
            }
        }
        sourceUrl?.takeIf { it.isNotBlank() }?.let { url ->
            item {
                CouiArrowRow(
                    title = stringResource(R.string.repo_source),
                    summary = sourceName ?: hostOf(url),
                    icon = Icons.TwoTone.Code,
                    onClick = { onOpen(url) },
                )
            }
        }
        support?.takeIf { it.isNotBlank() }?.let { url ->
            item {
                CouiArrowRow(
                    title = stringResource(R.string.repo_support),
                    summary = hostOf(url),
                    icon = Icons.AutoMirrored.TwoTone.HelpOutline,
                    onClick = { onOpen(url) },
                )
            }
        }
    }
}

@Composable
private fun RepoInfoRow(
    title: String,
    value: String,
    icon: ImageVector,
) {
    BasicComponent(
        title = title,
        summary = value,
        startAction = { CouiTile(icon) },
    )
}

@Composable
private fun ReleaseSection(
    chosen: RepoRelease?,
    fallbackEpochMillis: Long,
) {
    val colors = COUITheme.colorScheme
    CouiSection(
        header = stringResource(R.string.repo_section_release),
        footer = chosen?.let { stringResource(R.string.repo_release_footer, formatSize(it.zipSize)) },
    ) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (chosen == null) {
                    Text(
                        text = stringResource(R.string.repo_no_changelog),
                        style = COUITheme.textStyles.bodyM,
                        color = colors.labelSecondary,
                    )
                } else {
                    Text(
                        text = chosen.name.ifBlank { chosen.tag },
                        style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.labelPrimary,
                    )
                    Text(
                        text =
                            stringResource(
                                R.string.repo_release_meta,
                                chosen.version,
                                formatIsoDate(chosen.publishedAt, fallbackEpochMillis),
                            ),
                        style = COUITheme.textStyles.bodyS,
                        color = colors.labelSecondary,
                    )
                    Text(
                        text =
                            chosen.changelog?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.repo_no_changelog),
                        modifier = Modifier.padding(top = 6.dp),
                        style = COUITheme.textStyles.bodyM,
                        color = colors.labelSecondary,
                        maxLines = 16,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun starRepoUrl(repository: String?): String? =
    repository?.trim()?.takeIf { it.isNotEmpty() }?.let { repo ->
        if (repo.startsWith("http://") || repo.startsWith("https://")) {
            repo
        } else {
            "https://github.com/${repo.trim('/')}"
        }
    }

private fun hostOf(url: String): String = runCatching { Uri.parse(url).host ?: url }.getOrDefault(url)

private fun formatSize(bytes: Long): String =
    when {
        bytes <= 0 -> "—"
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024L -> String.format(Locale.US, "%d KB", bytes / 1024L)
        else -> "$bytes B"
    }

private fun formatDate(epochMillis: Long): String {
    if (epochMillis <= 0) return "—"
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    return format.format(Date(epochMillis))
}

private fun formatIsoDate(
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

package me.aqnya.nekosu.ui.md3

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.DeviceInfo
import me.aqnya.nekosu.data.NcoreImage
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.common.openUrl
import me.aqnya.nekosu.ui.theme.LocalMd3SemanticColors
import me.aqnya.nekosu.ui.viewmodel.HomeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private const val REPOSITORY_URL = "https://github.com/nksu-crew/NekoSU"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3HomeScreen(
    onOpenInstaller: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = appViewModel<HomeViewModel> { HomeViewModel(it) }
    LaunchedEffect(Unit) { viewModel.refresh() }
    val state by viewModel.state.collectAsState()
    val status = state.status
    val device = state.device
    val grantedCount = state.profiles.values.count { it.allowSu }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val scrollState = rememberScrollState()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Md3LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    if (status.phase == NekoStatus.Phase.Active) {
                        Md3RebootMenu()
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(scrollState)
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Md3StatusCard(
                status = status,
                grantedCount = grantedCount,
                onClick = onOpenInstaller,
            )
            if (device != null) {
                Md3InfoSections(device)
            }
            Md3SupportSections()
        }
    }
}

@Composable
private fun Md3StatusCard(
    status: NekoStatus,
    grantedCount: Int,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sem = LocalMd3SemanticColors.current

    val targetContainerColor =
        when (status.phase) {
            NekoStatus.Phase.Active -> cs.secondaryContainer
            NekoStatus.Phase.Detached -> sem.warningContainer
            NekoStatus.Phase.Absent -> cs.errorContainer
            NekoStatus.Phase.Checking -> cs.surfaceContainerHigh
        }
    val targetContentColor =
        when (status.phase) {
            NekoStatus.Phase.Active -> cs.onSecondaryContainer
            NekoStatus.Phase.Detached -> sem.onWarningContainer
            NekoStatus.Phase.Absent -> cs.onErrorContainer
            NekoStatus.Phase.Checking -> cs.onSurface
        }

    val containerColor by animateColorAsState(targetContainerColor, tween(280), label = "home-status-bg")
    val contentColor by animateColorAsState(targetContentColor, tween(280), label = "home-status-fg")

    val title =
        stringResource(
            when (status.phase) {
                NekoStatus.Phase.Checking -> R.string.home_status_checking
                NekoStatus.Phase.Active -> R.string.home_status_active
                NekoStatus.Phase.Detached -> R.string.home_status_detached
                NekoStatus.Phase.Absent -> R.string.home_status_absent
            },
        )
    val description =
        when (status.phase) {
            NekoStatus.Phase.Checking -> stringResource(R.string.home_status_checking_hint)
            NekoStatus.Phase.Active -> stringResource(R.string.home_short_info, grantedCount, status.moduleCount ?: 0)
            NekoStatus.Phase.Detached -> stringResource(R.string.home_status_detached_hint)
            NekoStatus.Phase.Absent -> stringResource(R.string.home_status_absent_hint)
        }
    val statusIcon =
        when (status.phase) {
            NekoStatus.Phase.Checking -> null
            NekoStatus.Phase.Active -> Icons.Rounded.CheckCircle
            NekoStatus.Phase.Detached -> Icons.Rounded.Warning
            NekoStatus.Phase.Absent -> Icons.Rounded.Error
        }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        contentColor = contentColor,
        onClick = onClick,
    ) {
        ListItem(
            leadingContent = {
                if (statusIcon == null) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp, color = contentColor, modifier = Modifier.size(24.dp))
                } else {
                    Icon(statusIcon, contentDescription = null)
                }
            },
            trailingContent =
                if (status.phase == NekoStatus.Phase.Active) {
                    { Md3StatusChip("LKM", containerColor = cs.primary, contentColor = cs.onPrimary) }
                } else {
                    null
                },
            supportingContent = { Text(description, style = MaterialTheme.typography.bodyMedium) },
            verticalAlignment = Alignment.CenterVertically,
            colors =
                ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = contentColor,
                    leadingContentColor = contentColor,
                    trailingContentColor = contentColor,
                    supportingContentColor = contentColor,
                ),
            content = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                    if (status.ncore == NcoreImage.Present) {
                        Md3StatusChip(
                            label = "ncore",
                            containerColor = contentColor.copy(alpha = 0.12f),
                            contentColor = contentColor,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun Md3InfoSections(info: DeviceInfo) {
    val selinux =
        when (info.selinuxStatus) {
            "Enforcing" -> stringResource(R.string.selinux_status_enforcing)
            "Permissive" -> stringResource(R.string.selinux_status_permissive)
            "Disabled" -> stringResource(R.string.selinux_status_disabled)
            else -> stringResource(R.string.selinux_status_unknown)
        }
    val seccomp =
        when (info.seccompStatus) {
            -1 -> stringResource(R.string.seccomp_status_not_supported)
            0 -> stringResource(R.string.seccomp_status_disabled)
            1 -> stringResource(R.string.seccomp_status_strict)
            2 -> stringResource(R.string.seccomp_status_filter)
            else -> stringResource(R.string.seccomp_status_unknown)
        }

    Md3InfoGroup(
        listOf(
            Md3InfoEntry(Icons.Filled.Tag, stringResource(R.string.home_manager_version), info.managerVersion),
            Md3InfoEntry(Icons.Filled.DeveloperBoard, stringResource(R.string.home_kernel), info.kernel),
            Md3InfoEntry(Icons.Filled.Smartphone, stringResource(R.string.home_device_model), info.model),
            Md3InfoEntry(Icons.Filled.Apps, stringResource(R.string.home_system_version), info.system),
            Md3InfoEntry(Icons.Filled.Fingerprint, stringResource(R.string.home_fingerprint), info.fingerprint),
        ),
    )
    Md3InfoGroup(
        listOf(
            Md3InfoEntry(Icons.Filled.Security, stringResource(R.string.home_selinux_status), selinux),
            Md3InfoEntry(Icons.Filled.FilterList, stringResource(R.string.home_seccomp_status), seccomp),
        ),
    )
}

private data class Md3InfoEntry(
    val icon: ImageVector,
    val title: String,
    val description: String,
    val onClick: (() -> Unit)? = null,
)

@Composable
private fun Md3InfoGroup(entries: List<Md3InfoEntry>) {
    Md3GroupColumn {
        entries.forEachIndexed { index, entry ->
            Md3GroupItem(index = index, count = entries.size, onClick = entry.onClick) {
                Md3PreferenceRow(
                    title = entry.title,
                    subtitle = entry.description,
                    subtitleMaxLines = Int.MAX_VALUE,
                    leading = { Icon(entry.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    chevron = entry.onClick != null,
                )
            }
        }
    }
}

@Composable
private fun Md3SupportSections() {
    val context = LocalContext.current
    var showSponsorNotice by remember { mutableStateOf(false) }
    val entries =
        listOf(
            Md3InfoEntry(
                icon = Icons.Filled.VolunteerActivism,
                title = stringResource(R.string.home_support_title),
                description = stringResource(R.string.mochi_home_support_short),
                onClick = { showSponsorNotice = true },
            ),
            Md3InfoEntry(
                icon = Icons.AutoMirrored.Filled.MenuBook,
                title = stringResource(R.string.home_learn_nekosu),
                description = stringResource(R.string.mochi_home_learn_short),
                onClick = { openUrl(context, REPOSITORY_URL) },
            ),
        )
    Md3InfoGroup(entries = entries)

    if (showSponsorNotice) {
        AlertDialog(
            onDismissRequest = { showSponsorNotice = false },
            title = { Text(stringResource(R.string.home_support_title)) },
            text = { Text(stringResource(R.string.home_sponsor_paused)) },
            confirmButton = {
                TextButton(onClick = { showSponsorNotice = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
}

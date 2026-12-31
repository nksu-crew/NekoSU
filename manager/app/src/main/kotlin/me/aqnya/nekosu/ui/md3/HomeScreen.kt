package me.aqnya.nekosu.ui.md3

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.MenuBook
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.DeviceInfo
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.common.RootTabKey
import me.aqnya.nekosu.ui.common.openUrl
import me.aqnya.nekosu.ui.theme.LocalMd3SemanticColors
import me.aqnya.nekosu.ui.viewmodel.HomeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private const val REPOSITORY_URL = "https://github.com/nksu-crew/NekoSU"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3HomeScreen(
    onOpenTab: (RootTabKey) -> Unit,
    modifier: Modifier = Modifier,
    functionalTabs: Boolean = true,
    onOpenInstaller: () -> Unit = {},
) {
    val viewModel = appViewModel<HomeViewModel> { HomeViewModel(it) }
    LaunchedEffect(Unit) { viewModel.refresh() }
    val state by viewModel.state.collectAsState()
    val status = state.status
    val device = state.device
    val grantedCount = state.profiles.values.count { it.allowSu }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scrollState = rememberScrollState()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                actions = {
                    if (status.phase == NekoStatus.Phase.Active) {
                        Md3RebootMenu()
                    }
                },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(innerPadding)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 24.dp,
                    ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Md3StatusCard(
                status = status,
                grantedCount = grantedCount,
                moduleCount = status.moduleCount,
                functionalTabs = functionalTabs,
                onClick = onOpenInstaller,
            )
            if (device != null) {
                Md3InfoSections(device)
            }
            Md3SupportSections()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Md3StatusCard(
    status: NekoStatus,
    grantedCount: Int,
    moduleCount: Int?,
    functionalTabs: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sem = LocalMd3SemanticColors.current

    val targetContainer =
        when (status.phase) {
            NekoStatus.Phase.Active -> cs.secondaryContainer
            NekoStatus.Phase.Detached -> sem.warningContainer
            NekoStatus.Phase.Absent -> cs.errorContainer
            NekoStatus.Phase.Checking -> cs.surfaceContainerHigh
        }
    val targetContent =
        when (status.phase) {
            NekoStatus.Phase.Active -> cs.onSecondaryContainer
            NekoStatus.Phase.Detached -> sem.onWarningContainer
            NekoStatus.Phase.Absent -> cs.onErrorContainer
            NekoStatus.Phase.Checking -> cs.onSurface
        }
    val targetIconBg =
        when (status.phase) {
            NekoStatus.Phase.Active -> cs.secondary
            NekoStatus.Phase.Detached -> sem.warning
            NekoStatus.Phase.Absent -> cs.error
            NekoStatus.Phase.Checking -> cs.surfaceContainerHighest
        }
    val targetIconTint =
        when (status.phase) {
            NekoStatus.Phase.Active -> cs.secondary
            NekoStatus.Phase.Detached -> sem.onWarning
            NekoStatus.Phase.Absent -> cs.onError
            NekoStatus.Phase.Checking -> cs.onSurfaceVariant
        }

    val container by animateColorAsState(targetContainer, tween(280), label = "home-status-bg")
    val content by animateColorAsState(targetContent, tween(280), label = "home-status-fg")
    val iconBg by animateColorAsState(targetIconBg, tween(280), label = "home-status-icon-bg")
    val iconTint by animateColorAsState(targetIconTint, tween(280), label = "home-status-icon-fg")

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
            NekoStatus.Phase.Checking -> {
                stringResource(R.string.home_status_checking_hint)
            }

            NekoStatus.Phase.Active -> {
                if (functionalTabs) {
                    stringResource(R.string.home_short_info, grantedCount, moduleCount ?: 0)
                } else {
                    stringResource(R.string.home_status_kernel, md3ShortKernelVersion(status.kernelVersion.orEmpty()))
                }
            }

            NekoStatus.Phase.Detached -> {
                stringResource(R.string.home_status_detached_hint)
            }

            NekoStatus.Phase.Absent -> {
                stringResource(R.string.home_status_absent_hint)
            }
        }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = md3GroupItemShape(index = 0, count = 1, outerCorner = 22.dp),
        color = container,
        contentColor = content,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .then(
                            if (status.phase == NekoStatus.Phase.Active) {
                                Modifier
                            } else {
                                Modifier.clip(CircleShape).background(iconBg)
                            },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                when (status.phase) {
                    NekoStatus.Phase.Checking -> {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            color = iconTint,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    NekoStatus.Phase.Active -> {
                        Icon(Icons.TwoTone.CheckCircle, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
                    }

                    NekoStatus.Phase.Detached -> {
                        Icon(Icons.TwoTone.Warning, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
                    }

                    NekoStatus.Phase.Absent -> {
                        Icon(Icons.TwoTone.Error, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = content,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = content.copy(alpha = 0.86f),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (status.phase == NekoStatus.Phase.Active || status.phase == NekoStatus.Phase.Detached) {
                    FlowRow(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (status.phase == NekoStatus.Phase.Active) {
                            Md3StatusChip(
                                label = "LKM",
                                containerColor = content.copy(alpha = 0.14f),
                                contentColor = content,
                            )
                        }
                        Md3StatusChip(
                            label = "ncore",
                            containerColor = content.copy(alpha = 0.14f),
                            contentColor = content,
                        )
                    }
                }
            }
            Icon(
                imageVector = Icons.TwoTone.ChevronRight,
                contentDescription = null,
                tint = content.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp),
            )
        }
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

    val deviceRows =
        listOf(
            Md3InfoEntry(Icons.TwoTone.Smartphone, stringResource(R.string.home_device_model), info.model),
            Md3InfoEntry(Icons.TwoTone.Apps, stringResource(R.string.home_system_version), info.system),
            Md3InfoEntry(Icons.TwoTone.Memory, stringResource(R.string.home_kernel), md3ShortKernelVersion(info.kernel)),
            Md3InfoEntry(Icons.TwoTone.Tag, stringResource(R.string.home_manager_version), info.managerVersion),
            Md3InfoEntry(Icons.TwoTone.Fingerprint, stringResource(R.string.home_fingerprint), info.fingerprint),
        )
    val statusRows =
        listOf(
            Md3InfoEntry(Icons.TwoTone.Security, stringResource(R.string.home_selinux_status), selinux),
            Md3InfoEntry(Icons.TwoTone.FilterList, stringResource(R.string.home_seccomp_status), seccomp),
        )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Md3InfoGroup(
            title = stringResource(R.string.mochi_home_details),
            entries = deviceRows,
        )
        Md3InfoGroup(
            title = stringResource(R.string.home_status_info),
            entries = statusRows,
        )
    }
}

private data class Md3InfoEntry(
    val icon: ImageVector,
    val title: String,
    val description: String,
)

@Composable
private fun Md3InfoGroup(
    title: String,
    entries: List<Md3InfoEntry>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Md3SectionHeader(title = title)
        Md3GroupColumn {
            entries.forEachIndexed { index, entry ->
                Md3GroupItem(index = index, count = entries.size) {
                    Md3InfoRow(entry)
                }
            }
        }
    }
}

@Composable
private fun Md3InfoRow(entry: Md3InfoEntry) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = entry.icon,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.description,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Md3SupportSections() {
    val context = LocalContext.current
    var showSponsorNotice by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Md3LinkSection(
            title = stringResource(R.string.home_support_title),
            icon = Icons.TwoTone.Favorite,
            rowTitle = stringResource(R.string.home_support_title),
            description = stringResource(R.string.mochi_home_support_short),
            onClick = { showSponsorNotice = true },
        )
        Md3LinkSection(
            title = stringResource(R.string.home_learn_nekosu),
            icon = Icons.AutoMirrored.TwoTone.MenuBook,
            rowTitle = stringResource(R.string.home_learn_nekosu),
            description = stringResource(R.string.mochi_home_learn_short),
            onClick = { openUrl(context, REPOSITORY_URL) },
        )
    }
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

@Composable
private fun Md3LinkSection(
    title: String,
    icon: ImageVector,
    rowTitle: String,
    description: String,
    onClick: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Md3SectionHeader(title = title)
        Md3GroupColumn {
            Md3GroupItem(index = 0, count = 1, onClick = onClick) {
                val cs = MaterialTheme.colorScheme
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = rowTitle,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.TwoTone.ChevronRight,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

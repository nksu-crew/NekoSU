package me.aqnya.nekosu.ui.coui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.MenuBook
import androidx.compose.material.icons.twotone.CheckCircle
import androidx.compose.material.icons.twotone.Error
import androidx.compose.material.icons.twotone.Extension
import androidx.compose.material.icons.twotone.Favorite
import androidx.compose.material.icons.twotone.RemoveCircle
import androidx.compose.material.icons.twotone.Security
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.DeviceInfo
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.common.RootTabKey
import me.aqnya.nekosu.ui.common.openUrl
import me.aqnya.nekosu.ui.mochi.shortKernelVersion
import me.aqnya.nekosu.ui.viewmodel.HomeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private const val REPOSITORY_URL = "https://github.com/nksu-crew/NekoSU"

@Composable
fun HomeScreen(
    onOpenTab: (RootTabKey) -> Unit,
    modifier: Modifier = Modifier,
    functionalTabs: Boolean = true,
    onOpenInstaller: () -> Unit = {},
) {
    val viewModel = appViewModel<HomeViewModel> { HomeViewModel(it) }
    LaunchedEffect(Unit) { viewModel.refresh() }
    val state by viewModel.state.collectAsState()
    val profiles = state.profiles
    val status = state.status
    val device = state.device
    var showSponsorNotice by remember { mutableStateOf(false) }

    CouiPage(
        title = stringResource(R.string.app_name),
        modifier = modifier,
        topBarStyle = CouiTopBarStyle.Large,
        actions = {
            if (status.phase == NekoStatus.Phase.Active) CouiRebootMenu()
        },
        overlays = {
            CouiNoticeDialog(
                show = showSponsorNotice,
                title = stringResource(R.string.home_support_title),
                message = stringResource(R.string.home_sponsor_paused),
                onDismiss = { showSponsorNotice = false },
            )
        },
    ) {
        item(key = "status") {
            ActiveCard(status = status, onClick = onOpenInstaller)
        }
        if (functionalTabs) {
            item(key = "stats") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatCard(
                        title = stringResource(R.string.superuser),
                        icon = Icons.TwoTone.Security,
                        count = profiles.values.count { it.allowSu },
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenTab(RootTabKey.SuperUser) },
                    )
                    StatCard(
                        title = stringResource(R.string.module),
                        icon = Icons.TwoTone.Extension,
                        count = status.moduleCount,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenTab(RootTabKey.Module) },
                    )
                }
            }
        }
        if (device != null) {
            item(key = "info") { SystemInfoSection(device) }
        }
        item(key = "support") {
            val context = LocalContext.current
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SupportCard(
                    icon = Icons.TwoTone.Favorite,
                    title = stringResource(R.string.home_support_title),
                    summary = stringResource(R.string.mochi_home_support_short),
                    modifier = Modifier.weight(1f),
                    onClick = { showSponsorNotice = true },
                )
                SupportCard(
                    icon = Icons.AutoMirrored.TwoTone.MenuBook,
                    title = stringResource(R.string.home_learn_nekosu),
                    summary = stringResource(R.string.mochi_home_learn_short),
                    modifier = Modifier.weight(1f),
                    onClick = { openUrl(context, REPOSITORY_URL) },
                )
            }
        }
    }
}

@Composable
private fun ActiveCard(
    status: NekoStatus,
    onClick: (() -> Unit)? = null,
) {
    val colors = COUITheme.colorScheme
    val (icon, accent) =
        when (status.phase) {
            NekoStatus.Phase.Active -> Icons.TwoTone.CheckCircle to colors.success
            NekoStatus.Phase.Detached -> Icons.TwoTone.Error to colors.orange
            NekoStatus.Phase.Absent -> Icons.TwoTone.RemoveCircle to colors.labelSecondary
            NekoStatus.Phase.Checking -> null to colors.labelSecondary
        }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (status.phase == NekoStatus.Phase.Checking) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(28.dp), color = accent)
            } else if (icon != null) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text =
                        stringResource(
                            when (status.phase) {
                                NekoStatus.Phase.Checking -> R.string.home_status_checking
                                NekoStatus.Phase.Active -> R.string.home_status_active
                                NekoStatus.Phase.Detached -> R.string.home_status_detached
                                NekoStatus.Phase.Absent -> R.string.home_status_absent
                            },
                        ),
                    style = COUITheme.textStyles.headlineS,
                    color = colors.labelPrimary,
                )
                if (status.phase == NekoStatus.Phase.Active || status.phase == NekoStatus.Phase.Detached) {
                    Text(
                        text = if (status.phase == NekoStatus.Phase.Active) "LKM · ncore" else "ncore",
                        style = COUITheme.textStyles.bodyS,
                        color = colors.labelSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    icon: ImageVector,
    count: Int?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    Card(modifier = modifier, onClick = onClick) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = colors.labelSecondary, modifier = Modifier.size(18.dp))
                Text(title, style = COUITheme.textStyles.bodyS, color = colors.labelSecondary)
            }
            Text(
                text = count?.toString() ?: "—",
                style = COUITheme.textStyles.headlineM.copy(fontWeight = FontWeight.SemiBold),
                color = colors.labelPrimary,
            )
        }
    }
}

@Composable
private fun SystemInfoSection(info: DeviceInfo) {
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
    CouiSection(header = stringResource(R.string.mochi_home_details)) {
        item {
            CouiActionRow(
                title = stringResource(R.string.home_device_model),
                summary = info.model,
                icon = Icons.TwoTone.CheckCircle,
                onClick = {},
            )
        }
        item {
            CouiActionRow(
                title = stringResource(R.string.home_system_version),
                summary = info.system,
                icon = Icons.TwoTone.CheckCircle,
                onClick = {},
            )
        }
        item {
            CouiActionRow(
                title = stringResource(R.string.home_kernel),
                summary = shortKernelVersion(info.kernel),
                icon = Icons.TwoTone.CheckCircle,
                onClick = {},
            )
        }
        item {
            CouiActionRow(
                title = stringResource(R.string.home_selinux_status),
                summary = selinux,
                icon = Icons.TwoTone.CheckCircle,
                onClick = {},
            )
        }
        item {
            CouiActionRow(
                title = stringResource(R.string.home_seccomp_status),
                summary = seccomp,
                icon = Icons.TwoTone.CheckCircle,
                onClick = {},
            )
        }
        item {
            CouiActionRow(
                title = stringResource(R.string.home_manager_version),
                summary = info.managerVersion,
                icon = Icons.TwoTone.CheckCircle,
                onClick = {},
            )
        }
        item {
            CouiActionRow(
                title = stringResource(R.string.home_fingerprint),
                summary = info.fingerprint,
                icon = Icons.TwoTone.CheckCircle,
                onClick = {},
            )
        }
    }
}

@Composable
private fun SupportCard(
    icon: ImageVector,
    title: String,
    summary: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    Card(modifier = modifier, onClick = onClick) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = colors.labelSecondary, modifier = Modifier.size(20.dp))
            Text(title, style = COUITheme.textStyles.bodyM, color = colors.labelPrimary, maxLines = 1)
            Text(summary, style = COUITheme.textStyles.bodyS, color = colors.labelSecondary, maxLines = 2)
        }
    }
}

package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.DeviceInfo
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.common.RootTabKey
import me.aqnya.nekosu.ui.viewmodel.HomeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.BookCourseSchedule
import top.yukonga.miuix.kmp.icon.symbol.Close2
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.FingerprintFacePassword
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.PhoneBackupRestore
import top.yukonga.miuix.kmp.icon.symbol.PrivacySecurity
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Security2
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.icon.symbol.OuterScreenApps
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixHomeScreen(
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

    MiuixPage(
        title = stringResource(R.string.app_name),
        modifier = modifier,
        actions = {
            if (status.phase == NekoStatus.Phase.Active) MiuixRebootMenu()
        },
    ) {
        item(key = "overview") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MiuixStatusCard(status = status, onClick = onOpenInstaller)
                if (functionalTabs) {
                    MiuixQuickAccessCard(
                        grantedCount = profiles.values.count { it.allowSu },
                        moduleCount = status.moduleCount,
                        onOpenTab = onOpenTab,
                    )
                }
            }
        }
        if (device != null) {
            item(key = "info") { MiuixSystemInfoSection(device) }
        }
        item(key = "support") { MiuixSupportSection() }
        item(key = "bottom") {
            Box(Modifier.size(12.dp))
        }
    }
}

@Composable
private fun MiuixStatusCard(
    status: NekoStatus,
    onClick: () -> Unit,
) {
    val accent =
        when (status.phase) {
            NekoStatus.Phase.Active -> MiuixTheme.colorScheme.primary
            NekoStatus.Phase.Detached -> MiuixTheme.colorScheme.error
            else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        }
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (status.phase) {
                NekoStatus.Phase.Checking -> InfiniteProgressIndicator(color = accent, size = 26.dp)
                NekoStatus.Phase.Active ->
                    Icon(
                        MiuixIcons.Symbol.Ok.toImageVector(),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(28.dp),
                    )
                NekoStatus.Phase.Detached ->
                    Icon(
                        MiuixIcons.Symbol.Info.toImageVector(),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(28.dp),
                    )
                NekoStatus.Phase.Absent ->
                    Icon(
                        MiuixIcons.Symbol.Close2.toImageVector(),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(28.dp),
                    )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                    style = MiuixTheme.textStyles.title3,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                if (status.phase == NekoStatus.Phase.Active) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiuixChip("LKM")
                        MiuixChip("ncore")
                    }
                } else if (status.phase == NekoStatus.Phase.Detached) {
                    MiuixChip("ncore")
                }
            }
        }
    }
}

@Composable
private fun MiuixQuickAccessCard(
    grantedCount: Int,
    moduleCount: Int?,
    onOpenTab: (RootTabKey) -> Unit,
) {
    MiuixCard {
        ArrowPreference(
            title = stringResource(R.string.superuser),
            startAction = {
                Icon(
                    imageVector = MiuixIcons.Symbol.PrivacySecurity.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.padding(end = 12.dp).size(24.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            },
            endActions = { MiuixCountText(grantedCount) },
            onClick = { onOpenTab(RootTabKey.SuperUser) },
        )
        ArrowPreference(
            title = stringResource(R.string.module),
            startAction = {
                Icon(
                    imageVector = MiuixIcons.Symbol.OuterScreenApps.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.padding(end = 12.dp).size(24.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            },
            endActions = { MiuixCountText(moduleCount) },
            onClick = { onOpenTab(RootTabKey.Module) },
        )
    }
}

@Composable
private fun MiuixCountText(count: Int?) {
    Text(
        text = count?.toString() ?: "—",
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
    )
}

@Composable
private fun MiuixInfoRow(
    icon: ImageVector,
    title: String,
    content: String,
    bottomPadding: Int = 24,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = bottomPadding.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            modifier = Modifier.padding(end = 12.dp).size(24.dp),
            tint = MiuixTheme.colorScheme.onSurface,
        )
        Column {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = content,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun MiuixSystemInfoSection(info: DeviceInfo) {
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
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MiuixCard {
            Column(Modifier.padding(16.dp)) {
                MiuixInfoRow(
                    icon = MiuixIcons.Symbol.Tags.toImageVector(),
                    title = stringResource(R.string.home_manager_version),
                    content = info.managerVersion,
                )
                MiuixInfoRow(
                    icon = MiuixIcons.Symbol.Processor.toImageVector(),
                    title = stringResource(R.string.home_kernel),
                    content = miuixShortKernelVersion(info.kernel),
                )
                MiuixInfoRow(
                    icon = MiuixIcons.Symbol.PhoneBackupRestore.toImageVector(),
                    title = stringResource(R.string.home_device_model),
                    content = info.model,
                )
                MiuixInfoRow(
                    icon = MiuixIcons.Symbol.FingerprintFacePassword.toImageVector(),
                    title = stringResource(R.string.home_fingerprint),
                    content = info.fingerprint,
                    bottomPadding = 0,
                )
            }
        }
        MiuixCard {
            Column(Modifier.padding(16.dp)) {
                MiuixInfoRow(
                    icon = MiuixIcons.Symbol.Security2.toImageVector(),
                    title = stringResource(R.string.home_selinux_status),
                    content = selinux,
                )
                MiuixInfoRow(
                    icon = MiuixIcons.Symbol.Filter.toImageVector(),
                    title = stringResource(R.string.home_seccomp_status),
                    content = seccomp,
                    bottomPadding = 0,
                )
            }
        }
    }
}

@Composable
private fun MiuixSupportSection() {
    MiuixCard {
        BasicComponent(
            title = stringResource(R.string.home_support_title),
            summary = stringResource(R.string.mochi_home_support_short),
            startAction = {
                Icon(
                    imageVector = MiuixIcons.Symbol.Favorites.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.padding(end = 12.dp).size(24.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            },
        )
        BasicComponent(
            title = stringResource(R.string.home_learn_nekosu),
            summary = stringResource(R.string.mochi_home_learn_short),
            startAction = {
                Icon(
                    imageVector = MiuixIcons.Symbol.BookCourseSchedule.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.padding(end = 12.dp).size(24.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            },
        )
    }
}

private fun miuixShortKernelVersion(full: String): String =
    Regex("""^\d+\.\d+(\.\d+)?(-android\d+-\d+)?""").find(full)?.value?.takeIf { it.isNotEmpty() } ?: full

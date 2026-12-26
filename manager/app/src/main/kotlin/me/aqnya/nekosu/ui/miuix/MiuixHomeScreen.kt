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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.DeviceInfo
import me.aqnya.nekosu.data.DeviceInfoRepository
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.data.NekoStatusRepository
import me.aqnya.nekosu.data.SuProfileStore
import me.aqnya.nekosu.ui.common.RootTabKey
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close2
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Ok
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
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        NekoStatusRepository.refresh(context)
        SuProfileStore.refreshFromKernel(context)
    }
    val profiles by SuProfileStore.profiles.collectAsState()
    val status by NekoStatusRepository.state.collectAsState()
    val device = remember { DeviceInfoRepository.current() ?: DeviceInfoRepository.loadNow(context) }

    MiuixPage(
        title = stringResource(R.string.app_name),
        modifier = modifier,
        actions = {
            if (status.phase == NekoStatus.Phase.Active) MiuixRebootMenu()
        },
    ) {
        item(key = "overview") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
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
        item(key = "info") { MiuixSystemInfoSection(device) }
        item(key = "support") { MiuixSupportSection() }
        item(key = "bottom") {
            Box(Modifier.size(4.dp))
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
    Card(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (status.phase) {
                NekoStatus.Phase.Checking -> InfiniteProgressIndicator(color = accent, size = 24.dp)
                NekoStatus.Phase.Active ->
                    Icon(
                        MiuixIcons.Symbol.Ok.toImageVector(),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(26.dp),
                    )
                NekoStatus.Phase.Detached ->
                    Icon(
                        MiuixIcons.Symbol.Info.toImageVector(),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(26.dp),
                    )
                NekoStatus.Phase.Absent ->
                    Icon(
                        MiuixIcons.Symbol.Close2.toImageVector(),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(26.dp),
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
    Card(modifier = Modifier.fillMaxWidth()) {
        ArrowPreference(
            title = stringResource(R.string.superuser),
            endActions = { MiuixCountText(grantedCount) },
            onClick = { onOpenTab(RootTabKey.SuperUser) },
        )
        ArrowPreference(
            title = stringResource(R.string.module),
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
    MiuixSection(title = stringResource(R.string.mochi_home_details)) {
        BasicComponent(
            title = stringResource(R.string.home_device_model),
            summary = info.model,
        )
        BasicComponent(
            title = stringResource(R.string.home_system_version),
            summary = info.system,
        )
        BasicComponent(
            title = stringResource(R.string.home_kernel),
            summary = miuixShortKernelVersion(info.kernel),
        )
        BasicComponent(
            title = stringResource(R.string.home_selinux_status),
            summary = selinux,
        )
        BasicComponent(
            title = stringResource(R.string.home_seccomp_status),
            summary = seccomp,
        )
        BasicComponent(
            title = stringResource(R.string.home_manager_version),
            summary = info.managerVersion,
        )
        BasicComponent(
            title = stringResource(R.string.home_fingerprint),
            summary = info.fingerprint,
        )
    }
}

@Composable
private fun MiuixSupportSection() {
    MiuixSection {
        BasicComponent(
            title = stringResource(R.string.home_support_title),
            summary = stringResource(R.string.mochi_home_support_short),
        )
        BasicComponent(
            title = stringResource(R.string.home_learn_nekosu),
            summary = stringResource(R.string.mochi_home_learn_short),
        )
    }
}

private fun miuixShortKernelVersion(full: String): String =
    Regex("""^\d+\.\d+(\.\d+)?(-android\d+-\d+)?""").find(full)?.value?.takeIf { it.isNotEmpty() } ?: full

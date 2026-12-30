package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.DeviceInfo
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.viewmodel.HomeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.BookCourseSchedule
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.FingerprintFacePassword
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.MyDevice
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Security2
import top.yukonga.miuix.kmp.icon.symbol.SystemUpdate
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun MiuixHomeScreen(
    modifier: Modifier = Modifier,
    onOpenInstaller: () -> Unit = {},
) {
    val viewModel = appViewModel<HomeViewModel> { HomeViewModel(it) }
    LaunchedEffect(viewModel) { viewModel.refresh() }
    val state by viewModel.state.collectAsState()
    val status = state.status
    MiuixPage(
        title = stringResource(R.string.app_name),
        modifier = modifier,
        actions = {
            if (status.phase == NekoStatus.Phase.Active) MiuixRebootMenu()
        },
    ) {
        item(key = "overview") {
            MiuixStatusCard(status, state.profiles.values.count { it.allowSu }, onOpenInstaller)
        }
        state.device?.let { device ->
            item(key = "device") {
                MiuixSection(title = stringResource(R.string.mochi_home_details)) {
                    SelectionContainer {
                        Column {
                            InfoRow(MiuixIcons.Symbol.MyDevice.toImageVector(), R.string.home_device_model, device.model)
                            InfoRow(MiuixIcons.Symbol.SystemUpdate.toImageVector(), R.string.home_system_version, device.system)
                            InfoRow(MiuixIcons.Symbol.Tags.toImageVector(), R.string.home_manager_version, device.managerVersion)
                            InfoRow(MiuixIcons.Symbol.Processor.toImageVector(), R.string.home_kernel, device.kernel)
                            InfoRow(MiuixIcons.Symbol.FingerprintFacePassword.toImageVector(), R.string.home_fingerprint, device.fingerprint)
                        }
                    }
                }
            }
            item(key = "security") { SecuritySection(device) }
        }
        item(key = "project") {
            MiuixSection(title = stringResource(R.string.about_project)) {
                InfoRow(
                    MiuixIcons.Symbol.Favorites.toImageVector(),
                    R.string.home_support_title,
                    stringResource(R.string.mochi_home_support_short),
                )
                InfoRow(
                    MiuixIcons.Symbol.BookCourseSchedule.toImageVector(),
                    R.string.home_learn_nekosu,
                    stringResource(R.string.mochi_home_learn_short),
                )
            }
        }
    }
}

@Composable
private fun MiuixStatusCard(
    status: NekoStatus,
    granted: Int,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val phase = status.phase
    val warning = phase == NekoStatus.Phase.Detached
    val accent = if (warning) colors.error else colors.primary
    val foreground = if (warning) colors.onErrorContainer else colors.onSecondaryContainerVariant
    val title =
        when (phase) {
            NekoStatus.Phase.Checking -> R.string.home_status_checking
            NekoStatus.Phase.Active -> R.string.home_status_active
            NekoStatus.Phase.Detached -> R.string.home_status_detached
            NekoStatus.Phase.Absent -> R.string.home_status_absent
        }
    val summary =
        when (phase) {
            NekoStatus.Phase.Checking -> stringResource(R.string.home_status_checking_hint)
            NekoStatus.Phase.Active -> stringResource(R.string.home_status_kernel, status.kernelVersion.orEmpty())
            NekoStatus.Phase.Detached -> stringResource(R.string.home_status_detached_hint)
            NekoStatus.Phase.Absent -> stringResource(R.string.home_status_absent_hint)
        }
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        cornerRadius = 24.dp,
        colors =
            CardDefaults.defaultColors(
                color = if (warning) colors.errorContainer else colors.secondaryContainerVariant,
                contentColor = foreground,
            ),
        onClick = onClick,
        pressFeedbackType = PressFeedbackType.Tilt,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier.size(48.dp).background(accent.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (phase == NekoStatus.Phase.Checking) {
                    InfiniteProgressIndicator(color = accent, size = 24.dp)
                } else {
                    val symbol =
                        when (phase) {
                            NekoStatus.Phase.Active -> MiuixIcons.Symbol.Ok
                            NekoStatus.Phase.Absent -> MiuixIcons.Symbol.Download
                            else -> MiuixIcons.Symbol.Info
                        }
                    Icon(symbol.toImageVector(), null, Modifier.size(26.dp), tint = accent)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(title), style = MiuixTheme.textStyles.title3, color = foreground)
                Text(summary, style = MiuixTheme.textStyles.body2, color = foreground)
                if (phase == NekoStatus.Phase.Active && status.moduleCount != null) {
                    Text(
                        stringResource(R.string.home_short_info, granted, status.moduleCount),
                        style = MiuixTheme.textStyles.footnote1,
                        color = foreground.copy(alpha = 0.8f),
                    )
                }
            }
            Icon(MiuixIcons.Symbol.ChevronForward.toImageVector(), stringResource(R.string.install), Modifier.size(18.dp), tint = foreground)
        }
    }
}

@Composable
private fun SecuritySection(info: DeviceInfo) {
    val selinux =
        when (info.selinuxStatus) {
            "Enforcing" -> R.string.selinux_status_enforcing
            "Permissive" -> R.string.selinux_status_permissive
            "Disabled" -> R.string.selinux_status_disabled
            else -> R.string.selinux_status_unknown
        }
    val seccomp =
        when (info.seccompStatus) {
            -1 -> R.string.seccomp_status_not_supported
            0 -> R.string.seccomp_status_disabled
            1 -> R.string.seccomp_status_strict
            2 -> R.string.seccomp_status_filter
            else -> R.string.seccomp_status_unknown
        }
    MiuixSection(title = stringResource(R.string.home_status_info)) {
        InfoRow(MiuixIcons.Symbol.Security2.toImageVector(), R.string.home_selinux_status, stringResource(selinux))
        InfoRow(MiuixIcons.Symbol.Filter.toImageVector(), R.string.home_seccomp_status, stringResource(seccomp))
    }
}

@Composable
private fun InfoRow(
    icon: ImageVector,
    title: Int,
    value: String,
) {
    BasicComponent(
        title = stringResource(title),
        summary = value,
        startAction = {
            Icon(icon, null, Modifier.padding(end = 14.dp).size(24.dp), tint = MiuixTheme.colorScheme.primary)
        },
    )
}

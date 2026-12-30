package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.FingerprintFacePassword
import top.yukonga.miuix.kmp.icon.symbol.PhoneBackupRestore
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Security2
import top.yukonga.miuix.kmp.icon.symbol.SystemUpdate
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun MiuixHomeScreen(
    modifier: Modifier = Modifier,
    onOpenInstaller: () -> Unit,
    onOpenAbout: () -> Unit,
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
                InfoCard {
                    InfoRow(MiuixIcons.Symbol.Tags.toImageVector(), R.string.home_manager_version, device.managerVersion)
                    InfoRow(MiuixIcons.Symbol.Processor.toImageVector(), R.string.home_kernel, device.kernel)
                    InfoRow(MiuixIcons.Symbol.PhoneBackupRestore.toImageVector(), R.string.home_device_model, device.model)
                    InfoRow(MiuixIcons.Symbol.SystemUpdate.toImageVector(), R.string.home_system_version, device.system)
                    InfoRow(MiuixIcons.Symbol.FingerprintFacePassword.toImageVector(), R.string.home_fingerprint, device.fingerprint)
                }
            }
            item(key = "security") { SecuritySection(device) }
        }
        item(key = "project") {
            val context = LocalContext.current
            MiuixSection {
                ArrowPreference(
                    title = stringResource(R.string.about_repository),
                    summary = stringResource(R.string.about_repository_summary),
                    startAction = { Icon(MiuixIcons.Symbol.Favorites.toImageVector(), null, Modifier.padding(end = 6.dp).size(24.dp)) },
                    onClick = { openUrl(context, REPOSITORY_URL) },
                )
                ArrowPreference(
                    title = stringResource(R.string.home_learn_nekosu),
                    summary = stringResource(R.string.settings_about_summary),
                    startAction = {
                        Icon(
                            MiuixIcons.Symbol.BookCourseSchedule.toImageVector(),
                            null,
                            Modifier.padding(end = 6.dp).size(24.dp),
                        )
                    },
                    onClick = onOpenAbout,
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
    val modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
    if (phase != NekoStatus.Phase.Active) {
        val (title, hint) =
            when (phase) {
                NekoStatus.Phase.Checking -> R.string.home_status_checking to R.string.home_status_checking_hint
                NekoStatus.Phase.Detached -> R.string.home_status_detached to R.string.home_status_detached_hint
                else -> R.string.home_status_absent to R.string.home_status_absent_hint
            }
        Card(modifier = modifier, onClick = onClick, showIndication = true, pressFeedbackType = PressFeedbackType.Tilt) {
            BasicComponent(
                title = stringResource(title),
                summary = stringResource(hint),
                startAction = {
                    Box(Modifier.padding(end = 6.dp)) {
                        if (phase == NekoStatus.Phase.Checking) {
                            InfiniteProgressIndicator(size = 24.dp)
                        } else {
                            Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(24.dp), tint = colors.error)
                        }
                    }
                },
            )
        }
        return
    }

    val dynamic = MiuixTheme.isDynamicColor
    val background =
        when {
            dynamic -> colors.secondaryContainerVariant
            colors.background.luminance() < 0.5f -> Color(0xFF1A3825)
            else -> Color(0xFFDFFAE4)
        }
    val foreground = if (dynamic) colors.onSecondaryContainerVariant else colors.onSurfaceContainer
    Card(
        modifier = modifier,
        colors = CardDefaults.defaultColors(color = background, contentColor = foreground),
        onClick = onClick,
        showIndication = true,
        pressFeedbackType = PressFeedbackType.Tilt,
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 110.dp)) {
            Icon(
                imageVector = Icons.Rounded.CheckCircleOutline,
                contentDescription = stringResource(R.string.install),
                modifier = Modifier.align(Alignment.BottomEnd).offset(27.dp, 31.dp).size(110.dp),
                tint = if (dynamic) colors.primary.copy(alpha = 0.8f) else Color(0xFF36D167),
            )
            Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 78.dp, bottom = 10.dp)) {
                Text(stringResource(R.string.home_status_active), color = foreground, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.home_status_kernel, status.kernelVersion.orEmpty()), color = foreground, fontSize = 15.sp)
                Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("LKM", color = foreground, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    status.moduleCount?.let { count ->
                        Text(
                            stringResource(R.string.home_short_info, granted, count),
                            modifier = Modifier.padding(start = 10.dp),
                            color = foreground.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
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
    InfoCard {
        InfoRow(MiuixIcons.Symbol.Security2.toImageVector(), R.string.home_selinux_status, stringResource(selinux))
        InfoRow(MiuixIcons.Symbol.Filter.toImageVector(), R.string.home_seccomp_status, stringResource(seccomp))
    }
}

@Composable
private fun InfoCard(content: @Composable ColumnScope.() -> Unit) {
    MiuixSection {
        SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp), content = content)
        }
    }
}

@Composable
private fun InfoRow(
    icon: ImageVector,
    title: Int,
    value: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.padding(end = 12.dp).size(24.dp), tint = MiuixTheme.colorScheme.onSurface)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.Medium)
            Text(value, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

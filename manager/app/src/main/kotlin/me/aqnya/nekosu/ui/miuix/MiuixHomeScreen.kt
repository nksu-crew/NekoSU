package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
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
import top.yukonga.miuix.kmp.icon.symbol.Close2
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.FingerprintFacePassword
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.PhoneBackupRestore
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Security2
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.isDynamicColor
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun MiuixHomeScreen(
    modifier: Modifier = Modifier,
    onOpenInstaller: () -> Unit = {},
) {
    val viewModel = appViewModel<HomeViewModel> { HomeViewModel(it) }
    LaunchedEffect(Unit) { viewModel.refresh() }
    val state by viewModel.state.collectAsState()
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
            MiuixStatusCard(
                status = status,
                version = device?.managerVersion,
                onClick = onOpenInstaller,
            )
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
    version: String?,
    onClick: () -> Unit,
) {
    if (status.phase == NekoStatus.Phase.Active) {
        MiuixInstalledCard(version = version, onClick = onClick)
        return
    }
    val accent =
        when (status.phase) {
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
                NekoStatus.Phase.Detached ->
                    Icon(
                        MiuixIcons.Symbol.Info.toImageVector(),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(28.dp),
                    )
                else ->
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
                                NekoStatus.Phase.Detached -> R.string.home_status_detached
                                else -> R.string.home_status_absent
                            },
                        ),
                    style = MiuixTheme.textStyles.title3,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** KSU-style installed status card. */
@Composable
private fun MiuixInstalledCard(
    version: String?,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dynamic = MiuixTheme.isDynamicColor
    val dark = colors.background.luminance() < 0.5f
    val contentColor = if (dynamic) colors.onSecondaryContainerVariant else colors.onSurfaceContainer
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        colors =
            CardDefaults.defaultColors(
                color =
                    when {
                        dynamic -> colors.secondaryContainerVariant
                        dark -> Color(0xFF1A3825)
                        else -> Color(0xFFDFFAE4)
                    },
                contentColor = contentColor,
            ),
        onClick = onClick,
        pressFeedbackType = PressFeedbackType.Tilt,
    ) {
        Box(Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 18.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircleOutline,
                    contentDescription = null,
                    modifier = Modifier.size(72.dp),
                    tint =
                        if (dynamic) {
                            colors.primary.copy(alpha = 0.8f)
                        } else {
                            Color(0xFF36D167)
                        },
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_status_active),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                )
                if (!version.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = version,
                        fontSize = 14.sp,
                        color = contentColor.copy(alpha = 0.72f),
                    )
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "LKM",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = contentColor,
                )
            }
        }
    }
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

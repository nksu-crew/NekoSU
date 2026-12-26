package me.aqnya.nekosu.ui.miuix

import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppLanguage
import me.aqnya.nekosu.data.KernelFeature
import me.aqnya.nekosu.data.LogAction
import me.aqnya.nekosu.data.LogExportState
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.viewmodel.KernelFeatureViewModel
import me.aqnya.nekosu.ui.viewmodel.SettingsViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
fun MiuixSettingsScreen(
    onOpenTheme: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<SettingsViewModel> { SettingsViewModel(it) }
    val state by viewModel.state.collectAsState()
    val exportState = state.exportState
    val appearance = state.appearance
    val language = state.language
    val languageOptions =
        listOf(
            stringResource(R.string.language_system),
            stringResource(R.string.language_chinese),
            stringResource(R.string.language_chinese_cat),
            stringResource(R.string.language_english),
        )
    val status = state.status
    val backdrop = LocalMiuixBackdrop.current

    MiuixPage(title = stringResource(R.string.settings)) {
        item(key = "general") {
            MiuixCard {
                GlassDropdownPreference(
                    title = stringResource(R.string.settings_language),
                    items = languageOptions,
                    selectedIndex = language.ordinal,
                    backdrop = backdrop,
                    onSelectedIndexChange = { index ->
                        val next = AppLanguage.entries.getOrNull(index)
                        if (next != null && next != language) {
                            viewModel.setLanguage(next)
                            Toast.makeText(context, R.string.language_restart_required, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
        item(key = "appearance") {
            MiuixCard {
                ArrowPreference(
                    title = stringResource(R.string.settings_theme),
                    summary = stringResource(R.string.settings_theme_summary),
                    onClick = onOpenTheme,
                )
                SwitchPreference(
                    title = stringResource(R.string.settings_tab_badges),
                    summary = stringResource(R.string.settings_tab_badges_summary),
                    checked = appearance.tabBadge,
                    onCheckedChange = { viewModel.setTabBadge(it) },
                )
            }
        }
        if (status.phase == NekoStatus.Phase.Active) {
            item(key = "features") {
                MiuixCard {
                    MiuixKernelFeatures()
                }
            }
        }
        item(key = "about") {
            MiuixCard {
                ArrowPreference(
                    title = stringResource(R.string.save_log),
                    summary = stringResource(R.string.save_log_summary),
                    onClick = { viewModel.startLogExport(LogAction.Save) },
                )
                ArrowPreference(
                    title = stringResource(R.string.send_log),
                    summary = stringResource(R.string.send_log_summary),
                    onClick = { viewModel.startLogExport(LogAction.Share) },
                )
                ArrowPreference(
                    title = stringResource(R.string.about),
                    summary = stringResource(R.string.settings_about_summary),
                    onClick = onOpenAbout,
                )
            }
        }
        item(key = "bottom") {
            Spacer(Modifier.height(12.dp))
        }
    }

    if (exportState is LogExportState.Collecting || exportState is LogExportState.Saving) {
        MiuixConfirmDialog(
            visible = true,
            title =
                stringResource(
                    if (exportState is LogExportState.Saving) R.string.log_saving_title else R.string.log_collecting_title,
                ),
            message =
                stringResource(
                    if (exportState is LogExportState.Saving) R.string.log_saving_message else R.string.log_collecting_message,
                ),
            confirmText = stringResource(android.R.string.ok),
            onConfirm = {},
            onDismissRequest = {},
            dismissText = null,
        )
    }
    (exportState as? LogExportState.ConfirmPartial)?.let { log ->
        MiuixConfirmDialog(
            visible = true,
            title = stringResource(R.string.log_no_root_title),
            message = stringResource(R.string.log_no_root_message, log.missing),
            confirmText = stringResource(R.string.log_continue),
            onConfirm = viewModel::confirmPartialExport,
            dismissText = stringResource(android.R.string.cancel),
            onDismissRequest = viewModel::cancelPartialExport,
        )
    }
    (exportState as? LogExportState.Notice)?.let { notice ->
        MiuixConfirmDialog(
            visible = true,
            title = notice.title,
            message = notice.message,
            confirmText = stringResource(android.R.string.ok),
            onConfirm = viewModel::dismissExportNotice,
            onDismissRequest = viewModel::dismissExportNotice,
            dismissText = null,
        )
    }
}

@Composable
private fun MiuixKernelFeatures() {
    val viewModel = appViewModel<KernelFeatureViewModel> { KernelFeatureViewModel() }
    val state by viewModel.state.collectAsState()

    state.features.forEach { feature ->
        SwitchPreference(
            title = featureLabel(feature),
            summary = featureSummary(feature),
            checked = feature.enabled,
            enabled = !state.busy,
            onCheckedChange = { checked -> viewModel.setEnabled(feature.id, checked) },
        )
    }
}

@Composable
private fun featureLabel(feature: KernelFeature.Info): String =
    when (feature.id) {
        KernelFeature.SELINUX_HIDE -> stringResource(R.string.settings_selinux_hide)
        KernelFeature.UMOUNT -> stringResource(R.string.settings_kernel_umount)
        else -> feature.name
    }

@Composable
private fun featureSummary(feature: KernelFeature.Info): String? =
    when (feature.id) {
        KernelFeature.SELINUX_HIDE -> stringResource(R.string.settings_selinux_hide_summary)
        KernelFeature.UMOUNT -> stringResource(R.string.settings_kernel_umount_summary)
        else -> null
    }

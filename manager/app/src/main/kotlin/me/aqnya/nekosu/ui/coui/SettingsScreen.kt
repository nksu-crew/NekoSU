package me.aqnya.nekosu.ui.coui

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Info
import androidx.compose.material.icons.twotone.Language
import androidx.compose.material.icons.twotone.Notifications
import androidx.compose.material.icons.twotone.Palette
import androidx.compose.material.icons.twotone.Save
import androidx.compose.material.icons.twotone.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppLanguage
import me.aqnya.nekosu.data.LogAction
import me.aqnya.nekosu.data.LogExportState
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.viewmodel.SettingsViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
fun SettingsScreen(
    onOpenTheme: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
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

    CouiPage(
        title = stringResource(R.string.settings),
        modifier = modifier,
        overlays = {
            CouiProgressDialog(
                show = exportState is LogExportState.Collecting || exportState is LogExportState.Saving,
                title =
                    stringResource(
                        if (exportState is LogExportState.Saving) {
                            R.string.log_saving_title
                        } else {
                            R.string.log_collecting_title
                        },
                    ),
                message =
                    stringResource(
                        if (exportState is LogExportState.Saving) {
                            R.string.log_saving_message
                        } else {
                            R.string.log_collecting_message
                        },
                    ),
            )
            (exportState as? LogExportState.ConfirmPartial)?.let { log ->
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.log_no_root_title),
                    message = stringResource(R.string.log_no_root_message, log.missing),
                    confirmText = stringResource(R.string.log_continue),
                    onConfirm = { viewModel.confirmPartialExport() },
                    onDismiss = { viewModel.cancelPartialExport() },
                )
            }
            (exportState as? LogExportState.Notice)?.let { notice ->
                CouiNoticeDialog(
                    show = true,
                    title = notice.title,
                    message = notice.message,
                    onDismiss = { viewModel.dismissExportNotice() },
                )
            }
        },
    ) {
        item(key = "general") {
            CouiSection(header = stringResource(R.string.settings_section_general)) {
                item {
                    CouiPickerRow(
                        title = stringResource(R.string.settings_language),
                        options = languageOptions,
                        selectedIndex = language.ordinal,
                        icon = Icons.TwoTone.Language,
                        onSelect = { index ->
                            val next = AppLanguage.entries.getOrNull(index)
                            if (next != null && next != language) {
                                viewModel.setLanguage(next)
                                Toast.makeText(context, R.string.language_restart_required, Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
            }
        }
        item(key = "appearance") {
            CouiSection {
                item {
                    CouiArrowRow(
                        title = stringResource(R.string.settings_theme),
                        summary = stringResource(R.string.settings_theme_summary),
                        icon = Icons.TwoTone.Palette,
                        onClick = onOpenTheme,
                    )
                }
                item {
                    CouiSwitchRow(
                        title = stringResource(R.string.settings_tab_badges),
                        summary = stringResource(R.string.settings_tab_badges_summary),
                        checked = appearance.tabBadge,
                        onCheckedChange = { viewModel.setTabBadge(it) },
                        icon = Icons.TwoTone.Notifications,
                    )
                }
            }
        }
        if (status.phase == NekoStatus.Phase.Active) {
            item(key = "features") {
                CouiSection {
                    item { CouiKernelFeatureSection() }
                }
            }
        }
        item(key = "about") {
            CouiSection {
                item {
                    CouiActionRow(
                        title = stringResource(R.string.save_log),
                        summary = stringResource(R.string.save_log_summary),
                        icon = Icons.TwoTone.Save,
                        onClick = { viewModel.startLogExport(LogAction.Save) },
                    )
                }
                item {
                    CouiActionRow(
                        title = stringResource(R.string.send_log),
                        summary = stringResource(R.string.send_log_summary),
                        icon = Icons.TwoTone.Share,
                        onClick = { viewModel.startLogExport(LogAction.Share) },
                    )
                }
                item {
                    CouiArrowRow(
                        title = stringResource(R.string.about),
                        summary = stringResource(R.string.settings_about_summary),
                        icon = Icons.TwoTone.Info,
                        onClick = onOpenAbout,
                    )
                }
            }
        }
    }
}

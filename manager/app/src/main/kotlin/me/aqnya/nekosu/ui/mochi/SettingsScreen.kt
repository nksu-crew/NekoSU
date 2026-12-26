package me.aqnya.nekosu.ui.mochi

import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppLanguage
import me.aqnya.nekosu.data.LogAction
import me.aqnya.nekosu.data.LogExportState
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.mochi.Tile
import me.aqnya.nekosu.ui.mochi.TileColors
import me.aqnya.nekosu.ui.viewmodel.SettingsViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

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
        persistentListOf(
            stringResource(R.string.language_system),
            stringResource(R.string.language_chinese),
            stringResource(R.string.language_chinese_cat),
            stringResource(R.string.language_english),
        )
    val status = state.status

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.settings),
        modifier = modifier,
    ) {
        item(key = "general") {
            MochiListSection(header = stringResource(R.string.settings_section_general)) {
                MochiListPickerRow(
                    stringResource(R.string.settings_language),
                    options = languageOptions,
                    selectedIndex = language.ordinal,
                    onSelect = { index ->
                        val next = AppLanguage.entries.getOrNull(index)
                        if (next != null && next != language) {
                            viewModel.setLanguage(next)
                            Toast.makeText(context, R.string.language_restart_required, Toast.LENGTH_SHORT).show()
                        }
                    },
                    leading = { Tile("language", TileColors.Teal) },
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
            }
        }
        item(key = "appearance") {
            MochiListSection {
                MochiListRow(
                    stringResource(R.string.settings_theme),
                    subtitle = stringResource(R.string.settings_theme_summary),
                    leading = { Tile("color-palette", TileColors.Indigo) },
                    chevron = true,
                    onClick = onOpenTheme,
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
                MochiListRow(
                    stringResource(R.string.settings_tab_badges),
                    subtitle = stringResource(R.string.settings_tab_badges_summary),
                    leading = { Tile("notifications", TileColors.Orange) },
                    trailing = { MochiSwitch(appearance.tabBadge, onCheckedChange = { viewModel.setTabBadge(it) }) },
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
            }
        }
        if (status.phase == NekoStatus.Phase.Active) {
            item(key = "features") {
                MochiListSection {
                    KernelFeatureSection()
                }
            }
        }
        item(key = "about") {
            MochiListSection {
                MochiListRow(
                    stringResource(R.string.save_log),
                    subtitle = stringResource(R.string.save_log_summary),
                    leading = { Tile("save") },
                    onClick = { viewModel.startLogExport(LogAction.Save) },
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
                MochiListRow(
                    stringResource(R.string.send_log),
                    subtitle = stringResource(R.string.send_log_summary),
                    leading = { Tile("share") },
                    onClick = { viewModel.startLogExport(LogAction.Share) },
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
                MochiListRow(
                    stringResource(R.string.about),
                    subtitle = stringResource(R.string.settings_about_summary),
                    leading = { Tile("information-circle", TileColors.Blue) },
                    chevron = true,
                    onClick = onOpenAbout,
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
            }
        }
    }

    MochiDialog(
        visible = exportState is LogExportState.Collecting || exportState is LogExportState.Saving,
        onDismissRequest = {},
        title =
            stringResource(
                if (exportState is LogExportState.Saving) R.string.log_saving_title else R.string.log_collecting_title,
            ),
        message =
            stringResource(
                if (exportState is LogExportState.Saving) R.string.log_saving_message else R.string.log_collecting_message,
            ),
        icon = { CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(28.dp)) },
        actions = persistentListOf(),
    )
    (exportState as? LogExportState.ConfirmPartial)?.let { log ->
        MochiDialog(
            visible = true,
            onDismissRequest = { viewModel.cancelPartialExport() },
            title = stringResource(R.string.log_no_root_title),
            message = stringResource(R.string.log_no_root_message, log.missing),
            icon = { Tile("shield", TileColors.Gray) },
            actions =
                persistentListOf(
                    MochiDialogAction(
                        stringResource(android.R.string.cancel),
                        MochiDialogActionRole.Cancel,
                        onClick = { viewModel.cancelPartialExport() },
                    ),
                    MochiDialogAction(
                        stringResource(R.string.log_continue),
                        MochiDialogActionRole.Primary,
                        onClick = { viewModel.confirmPartialExport() },
                    ),
                ),
        )
    }
    (exportState as? LogExportState.Notice)?.let { notice ->
        MochiDialog(
            visible = true,
            onDismissRequest = { viewModel.dismissExportNotice() },
            title = notice.title,
            message = notice.message,
            actions =
                persistentListOf(
                    MochiDialogAction(
                        stringResource(android.R.string.ok),
                        MochiDialogActionRole.Primary,
                        onClick = { viewModel.dismissExportNotice() },
                    ),
                ),
        )
    }
}

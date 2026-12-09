package me.aqnya.nekosu.ui.settings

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
import me.aqnya.nekosu.data.AppearanceSettings
import me.aqnya.nekosu.data.LanguageSettings
import me.aqnya.nekosu.data.LogAction
import me.aqnya.nekosu.data.LogExportCoordinator
import me.aqnya.nekosu.data.LogExportState
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.data.NekoStatusRepository
import me.aqnya.nekosu.ui.mochi.Tile
import me.aqnya.nekosu.ui.mochi.TileColors
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSwitch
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
    val exportState = LogExportCoordinator.state
    val appearance = AppearanceSettings.get(context)
    val language = LanguageSettings.get(context)
    val languageOptions =
        persistentListOf(
            stringResource(R.string.language_system),
            stringResource(R.string.language_chinese),
            stringResource(R.string.language_english),
        )
    val status by NekoStatusRepository.state.collectAsState()

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.settings),
        modifier = modifier,
    ) {
        item(key = "general") {
            MochiListSection(header = stringResource(R.string.settings_section_general)) {
                MochiListPickerRow(
                    stringResource(R.string.settings_language),
                    options = languageOptions,
                    selectedIndex = language.language.ordinal,
                    onSelect = { index ->
                        val next = AppLanguage.entries.getOrNull(index)
                        if (next != null && next != language.language) {
                            language.update(next)
                            Toast.makeText(context, R.string.language_restart_required, Toast.LENGTH_SHORT).show()
                        }
                    },
                    leading = { Tile("language", TileColors.Teal) },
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
                )
                MochiListRow(
                    stringResource(R.string.settings_tab_badges),
                    subtitle = stringResource(R.string.settings_tab_badges_summary),
                    leading = { Tile("notifications", TileColors.Orange) },
                    trailing = { MochiSwitch(appearance.tabBadge, onCheckedChange = { appearance.updateTabBadge(it) }) },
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
                    onClick = { LogExportCoordinator.start(context, LogAction.Save) },
                )
                MochiListRow(
                    stringResource(R.string.send_log),
                    subtitle = stringResource(R.string.send_log_summary),
                    leading = { Tile("share") },
                    onClick = { LogExportCoordinator.start(context, LogAction.Share) },
                )
                MochiListRow(
                    stringResource(R.string.about),
                    subtitle = stringResource(R.string.settings_about_summary),
                    leading = { Tile("information-circle", TileColors.Blue) },
                    chevron = true,
                    onClick = onOpenAbout,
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
            onDismissRequest = { LogExportCoordinator.cancelPartial() },
            title = stringResource(R.string.log_no_root_title),
            message = stringResource(R.string.log_no_root_message, log.missing),
            icon = { Tile("shield", TileColors.Gray) },
            actions =
                persistentListOf(
                    MochiDialogAction(
                        stringResource(android.R.string.cancel),
                        MochiDialogActionRole.Cancel,
                        onClick = { LogExportCoordinator.cancelPartial() },
                    ),
                    MochiDialogAction(
                        stringResource(R.string.log_continue),
                        MochiDialogActionRole.Primary,
                        onClick = { LogExportCoordinator.confirm(context) },
                    ),
                ),
        )
    }
    (exportState as? LogExportState.Notice)?.let { notice ->
        MochiDialog(
            visible = true,
            onDismissRequest = { LogExportCoordinator.dismiss() },
            title = notice.title,
            message = notice.message,
            actions =
                persistentListOf(
                    MochiDialogAction(
                        stringResource(android.R.string.ok),
                        MochiDialogActionRole.Primary,
                        onClick = { LogExportCoordinator.dismiss() },
                    ),
                ),
        )
    }
}

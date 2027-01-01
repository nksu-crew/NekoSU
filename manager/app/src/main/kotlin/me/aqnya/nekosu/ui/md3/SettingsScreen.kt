package me.aqnya.nekosu.ui.md3

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppLanguage
import me.aqnya.nekosu.data.LogAction
import me.aqnya.nekosu.data.LogExportState
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.ui.viewmodel.SettingsViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3SettingsScreen(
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
    val status = state.status
    var showLanguageDialog by remember { mutableStateOf(false) }

    val languageOptions =
        listOf(
            stringResource(R.string.language_system),
            stringResource(R.string.language_chinese),
            stringResource(R.string.language_chinese_cat),
            stringResource(R.string.language_english),
        )
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings), fontWeight = FontWeight.SemiBold) },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.surfaceContainer,
                        scrolledContainerColor = cs.surfaceContainer,
                    ),
            )
        },
        containerColor = cs.surfaceContainer,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 4.dp,
                    bottom = innerPadding.calculateBottomPadding() + 24.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "general") {
                Md3SectionHeader(stringResource(R.string.settings_section_general))
                Md3GroupColumn {
                    Md3GroupItem(index = 0, count = 1) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.settings_language),
                            value = languageOptions.getOrElse(language.ordinal) { languageOptions.first() },
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Language,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            chevron = true,
                            onClick = { showLanguageDialog = true },
                        )
                    }
                }
            }

            item(key = "appearance") {
                Md3GroupColumn {
                    Md3GroupItem(index = 0, count = 2) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.settings_theme),
                            subtitle = stringResource(R.string.settings_theme_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Palette,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            chevron = true,
                            onClick = onOpenTheme,
                        )
                    }
                    Md3GroupItem(index = 1, count = 2) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.settings_tab_badges),
                            subtitle = stringResource(R.string.settings_tab_badges_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Notifications,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            trailing = {
                                Switch(
                                    checked = appearance.tabBadge,
                                    onCheckedChange = { viewModel.setTabBadge(it) },
                                )
                            },
                            onClick = { viewModel.setTabBadge(!appearance.tabBadge) },
                        )
                    }
                }
            }

            if (status.phase == NekoStatus.Phase.Active) {
                item(key = "features") {
                    Md3KernelFeatureSection()
                }
            }

            item(key = "about") {
                Md3GroupColumn {
                    Md3GroupItem(index = 0, count = 3) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.save_log),
                            subtitle = stringResource(R.string.save_log_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Save,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            onClick = { viewModel.startLogExport(LogAction.Save) },
                        )
                    }
                    Md3GroupItem(index = 1, count = 3) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.send_log),
                            subtitle = stringResource(R.string.send_log_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Share,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            onClick = { viewModel.startLogExport(LogAction.Share) },
                        )
                    }
                    Md3GroupItem(index = 2, count = 3) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.about),
                            subtitle = stringResource(R.string.settings_about_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Info,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            chevron = true,
                            onClick = onOpenAbout,
                        )
                    }
                }
            }
        }
    }

    if (showLanguageDialog) {
        Md3PickerDialog(
            title = stringResource(R.string.settings_language),
            options = languageOptions,
            selectedIndex = language.ordinal,
            onSelect = { index ->
                val next = AppLanguage.entries.getOrNull(index)
                if (next != null && next != language) {
                    viewModel.setLanguage(next)
                    Toast.makeText(context, R.string.language_restart_required, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (exportState is LogExportState.Collecting || exportState is LogExportState.Saving) {
        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(
                    stringResource(
                        if (exportState is LogExportState.Saving) R.string.log_saving_title else R.string.log_collecting_title,
                    ),
                )
            },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                    Text(
                        stringResource(
                            if (exportState is LogExportState.Saving) R.string.log_saving_message else R.string.log_collecting_message,
                        ),
                    )
                }
            },
            confirmButton = {},
        )
    }

    (exportState as? LogExportState.ConfirmPartial)?.let { log ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelPartialExport() },
            title = { Text(stringResource(R.string.log_no_root_title)) },
            text = { Text(stringResource(R.string.log_no_root_message, log.missing)) },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelPartialExport() }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmPartialExport() }) {
                    Text(stringResource(R.string.log_continue))
                }
            },
        )
    }

    (exportState as? LogExportState.Notice)?.let { notice ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissExportNotice() },
            title = { Text(notice.title) },
            text = { Text(notice.message) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissExportNotice() }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
}

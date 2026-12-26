package me.aqnya.nekosu.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
fun MiuixThemeScreen(onBack: () -> Unit) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()

    MiuixPage(
        title = stringResource(R.string.settings_theme),
        subtitle = stringResource(R.string.settings_theme_summary),
        onBack = onBack,
    ) {
        item(key = "theme") {
            MiuixSection(title = stringResource(R.string.theme_section_style)) {
                OverlayDropdownPreference(
                    title = stringResource(R.string.theme_ui_title),
                    summary = stringResource(R.string.settings_theme_summary),
                    items =
                        AppTheme.entries.map { theme ->
                            stringResource(
                                when (theme) {
                                    AppTheme.Mochi -> R.string.theme_ui_mochi
                                    AppTheme.Material3 -> R.string.theme_ui_material3
                                    AppTheme.Coui -> R.string.theme_ui_coui
                                    AppTheme.Miuix -> R.string.theme_ui_miuix
                                },
                            )
                        },
                    selectedIndex = AppTheme.entries.indexOf(appearance.theme),
                    onSelectedIndexChange = { index -> viewModel.setTheme(AppTheme.entries[index]) },
                )
            }
        }
        item(key = "glass") {
            MiuixSection(title = stringResource(R.string.theme_section_materials)) {
                SwitchPreference(
                    title = stringResource(R.string.theme_glass_style),
                    summary = stringResource(R.string.theme_miuix_glass_style_summary),
                    checked = appearance.miuixGlass,
                    onCheckedChange = viewModel::setMiuixGlass,
                )
            }
        }
    }
}

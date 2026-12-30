package me.aqnya.nekosu.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.data.Md3DarkMode
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.preference.SwitchPreference

private val Md3DarkMode.labelRes: Int
    get() =
        when (this) {
            Md3DarkMode.System -> R.string.theme_md3_dark_mode_system
            Md3DarkMode.Light -> R.string.theme_md3_dark_mode_light
            Md3DarkMode.Dark -> R.string.theme_md3_dark_mode_dark
        }

@Composable
fun MiuixThemeScreen(onBack: () -> Unit) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    val themeOptions =
        AppTheme.entries.map { theme ->
            stringResource(
                when (theme) {
                    AppTheme.Mochi -> R.string.theme_ui_mochi
                    AppTheme.Material3 -> R.string.theme_ui_material3
                    AppTheme.Coui -> R.string.theme_ui_coui
                    AppTheme.Miuix -> R.string.theme_ui_miuix
                },
            )
        }
    val darkModeOptions = Md3DarkMode.entries.map { stringResource(it.labelRes) }

    MiuixPage(
        title = stringResource(R.string.settings_theme),
        onBack = onBack,
    ) {
        item(key = "theme") {
            MiuixSection(title = stringResource(R.string.theme_section_style)) {
                MiuixDropdown(
                    title = stringResource(R.string.theme_ui_title),
                    summary = stringResource(R.string.settings_theme_summary),
                    items = themeOptions,
                    selectedIndex = AppTheme.entries.indexOf(appearance.theme),
                    onSelectedIndexChange = { viewModel.setTheme(AppTheme.entries[it]) },
                )
                MiuixDropdown(
                    title = stringResource(R.string.theme_md3_dark_mode),
                    items = darkModeOptions,
                    selectedIndex = Md3DarkMode.entries.indexOf(appearance.md3DarkMode),
                    onSelectedIndexChange = { viewModel.setMd3DarkMode(Md3DarkMode.entries[it]) },
                )
                SwitchPreference(
                    title = stringResource(R.string.theme_md3_pure_black),
                    summary = stringResource(R.string.theme_md3_pure_black_summary),
                    checked = appearance.md3PureBlack,
                    onCheckedChange = viewModel::setMd3PureBlack,
                )
            }
        }
        if (miuixGlassSupported()) {
            item(key = "glass") {
                MiuixSection(title = stringResource(R.string.theme_section_materials)) {
                    SwitchPreference(
                        title = stringResource(R.string.theme_glass),
                        summary = stringResource(R.string.theme_miuix_glass_style_summary),
                        checked = appearance.miuixGlass,
                        onCheckedChange = viewModel::setMiuixGlass,
                    )
                }
            }
        }
    }
}

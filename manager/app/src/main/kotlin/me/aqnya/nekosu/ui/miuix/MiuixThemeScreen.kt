package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.data.Md3ColorSpec
import me.aqnya.nekosu.data.Md3DarkMode
import me.aqnya.nekosu.data.Md3PaletteStyle
import me.aqnya.nekosu.ui.theme.Md3SeedColors
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val Md3DarkMode.labelRes: Int
    get() =
        when (this) {
            Md3DarkMode.System -> R.string.theme_md3_dark_mode_system
            Md3DarkMode.Light -> R.string.theme_md3_dark_mode_light
            Md3DarkMode.Dark -> R.string.theme_md3_dark_mode_dark
        }

private val Md3PaletteStyle.labelRes: Int
    get() =
        when (this) {
            Md3PaletteStyle.TonalSpot -> R.string.theme_md3_palette_tonal_spot
            Md3PaletteStyle.Neutral -> R.string.theme_md3_palette_neutral
            Md3PaletteStyle.Vibrant -> R.string.theme_md3_palette_vibrant
            Md3PaletteStyle.Expressive -> R.string.theme_md3_palette_expressive
            Md3PaletteStyle.Rainbow -> R.string.theme_md3_palette_rainbow
            Md3PaletteStyle.FruitSalad -> R.string.theme_md3_palette_fruit_salad
            Md3PaletteStyle.Monochrome -> R.string.theme_md3_palette_monochrome
            Md3PaletteStyle.Fidelity -> R.string.theme_md3_palette_fidelity
            Md3PaletteStyle.Content -> R.string.theme_md3_palette_content
        }

private val Md3ColorSpec.labelRes: Int
    get() =
        when (this) {
            Md3ColorSpec.Spec2021 -> R.string.theme_md3_spec_2021
            Md3ColorSpec.Spec2025 -> R.string.theme_md3_spec_2025
        }

@OptIn(ExperimentalLayoutApi::class)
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
    val paletteOptions = Md3PaletteStyle.entries.map { stringResource(it.labelRes) }
    val colorSpecOptions = Md3ColorSpec.entries.map { stringResource(it.labelRes) }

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
            }
        }
        item(key = "palette") {
            MiuixSection(title = stringResource(R.string.miuix_colors)) {
                SwitchPreference(
                    title = stringResource(R.string.theme_md3_dynamic_color),
                    summary = stringResource(R.string.theme_md3_dynamic_color_summary),
                    checked = appearance.md3DynamicColor,
                    onCheckedChange = viewModel::setMd3DynamicColor,
                )
                SwitchPreference(
                    title = stringResource(R.string.theme_md3_pure_black),
                    summary = stringResource(R.string.theme_md3_pure_black_summary),
                    checked = appearance.md3PureBlack,
                    enabled = appearance.md3DynamicColor,
                    onCheckedChange = viewModel::setMd3PureBlack,
                )
                MiuixDropdown(
                    title = stringResource(R.string.theme_md3_palette_style),
                    summary = stringResource(R.string.theme_md3_palette_style_summary),
                    items = paletteOptions,
                    selectedIndex = Md3PaletteStyle.entries.indexOf(appearance.md3PaletteStyle),
                    onSelectedIndexChange = { viewModel.setMd3PaletteStyle(Md3PaletteStyle.entries[it]) },
                )
                MiuixDropdown(
                    title = stringResource(R.string.theme_md3_color_spec),
                    summary = stringResource(R.string.theme_md3_color_spec_summary),
                    items = colorSpecOptions,
                    selectedIndex = Md3ColorSpec.entries.indexOf(appearance.md3ColorSpec),
                    onSelectedIndexChange = { viewModel.setMd3ColorSpec(Md3ColorSpec.entries[it]) },
                )
            }
        }
        if (!appearance.md3DynamicColor) {
            item(key = "seed") {
                MiuixSection {
                    BasicComponent(
                        title = stringResource(R.string.theme_md3_seed_color),
                        summary = stringResource(R.string.theme_md3_seed_color_summary),
                    )
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        maxItemsInEachRow = 5,
                    ) {
                        val label = stringResource(R.string.theme_md3_seed_color)
                        Md3SeedColors.forEach { seed ->
                            val selected = appearance.md3SeedColor == seed
                            val color = Color(seed)
                            Box(
                                modifier =
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                        .then(
                                            if (selected) {
                                                Modifier.border(3.dp, MiuixTheme.colorScheme.primary, CircleShape)
                                            } else {
                                                Modifier
                                            },
                                        ).semantics { contentDescription = "$label #${seed.toUInt().toString(16).takeLast(6)}" }
                                        .selectable(selected = selected, role = Role.RadioButton) { viewModel.setMd3SeedColor(seed) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    val luminance = color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Ok.toImageVector(),
                                        contentDescription = null,
                                        tint = if (luminance > 0.5f) Color.Black else Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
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

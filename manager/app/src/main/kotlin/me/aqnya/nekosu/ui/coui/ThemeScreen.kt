package me.aqnya.nekosu.ui.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Check
import androidx.compose.material.icons.twotone.ColorLens
import androidx.compose.material.icons.twotone.Contrast
import androidx.compose.material.icons.twotone.DarkMode
import androidx.compose.material.icons.twotone.Palette
import androidx.compose.material.icons.twotone.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.data.Md3ColorSpec
import me.aqnya.nekosu.data.Md3DarkMode
import me.aqnya.nekosu.data.Md3PaletteStyle
import me.aqnya.nekosu.ui.theme.Md3SeedColors
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    val colors = COUITheme.colorScheme

    val themeOptions =
        AppTheme.entries.map {
            stringResource(
                when (it) {
                    AppTheme.Mochi -> R.string.theme_ui_mochi
                    AppTheme.Material3 -> R.string.theme_ui_material3
                    AppTheme.Coui -> R.string.theme_ui_coui
                    AppTheme.Miuix -> R.string.theme_ui_miuix
                },
            )
        }
    val darkModeOptions =
        Md3DarkMode.entries.map {
            stringResource(
                when (it) {
                    Md3DarkMode.System -> R.string.theme_md3_dark_mode_system
                    Md3DarkMode.Light -> R.string.theme_md3_dark_mode_light
                    Md3DarkMode.Dark -> R.string.theme_md3_dark_mode_dark
                },
            )
        }
    val paletteOptions =
        Md3PaletteStyle.entries.map {
            stringResource(
                when (it) {
                    Md3PaletteStyle.TonalSpot -> R.string.theme_md3_palette_tonal_spot
                    Md3PaletteStyle.Neutral -> R.string.theme_md3_palette_neutral
                    Md3PaletteStyle.Vibrant -> R.string.theme_md3_palette_vibrant
                    Md3PaletteStyle.Expressive -> R.string.theme_md3_palette_expressive
                    Md3PaletteStyle.Rainbow -> R.string.theme_md3_palette_rainbow
                    Md3PaletteStyle.FruitSalad -> R.string.theme_md3_palette_fruit_salad
                    Md3PaletteStyle.Monochrome -> R.string.theme_md3_palette_monochrome
                    Md3PaletteStyle.Fidelity -> R.string.theme_md3_palette_fidelity
                    Md3PaletteStyle.Content -> R.string.theme_md3_palette_content
                },
            )
        }
    val colorSpecOptions =
        Md3ColorSpec.entries.map {
            stringResource(
                when (it) {
                    Md3ColorSpec.Spec2021 -> R.string.theme_md3_spec_2021
                    Md3ColorSpec.Spec2025 -> R.string.theme_md3_spec_2025
                },
            )
        }

    CouiPage(
        title = stringResource(R.string.settings_theme),
        subtitle = stringResource(R.string.settings_theme_summary),
        modifier = modifier,
        onBack = onBack,
    ) {
        item(key = "style") {
            CouiSection(header = stringResource(R.string.theme_section_style)) {
                item {
                    CouiPickerRow(
                        title = stringResource(R.string.theme_ui_title),
                        options = themeOptions,
                        selectedIndex = AppTheme.entries.indexOf(appearance.theme),
                        onSelect = { viewModel.setTheme(AppTheme.entries[it]) },
                        icon = Icons.TwoTone.Palette,
                    )
                }
            }
        }
        item(key = "palette") {
            CouiSection(header = stringResource(R.string.theme_md3_section_palette)) {
                item {
                    CouiPickerRow(
                        title = stringResource(R.string.theme_md3_dark_mode),
                        options = darkModeOptions,
                        selectedIndex = Md3DarkMode.entries.indexOf(appearance.md3DarkMode),
                        onSelect = { viewModel.setMd3DarkMode(Md3DarkMode.entries[it]) },
                        icon = Icons.TwoTone.DarkMode,
                    )
                }
                item {
                    CouiSwitchRow(
                        title = stringResource(R.string.theme_md3_dynamic_color),
                        summary = stringResource(R.string.theme_md3_dynamic_color_summary),
                        checked = appearance.md3DynamicColor,
                        onCheckedChange = viewModel::setMd3DynamicColor,
                        icon = Icons.TwoTone.ColorLens,
                    )
                }
                item {
                    CouiSwitchRow(
                        title = stringResource(R.string.theme_md3_pure_black),
                        summary = stringResource(R.string.theme_md3_pure_black_summary),
                        checked = appearance.md3PureBlack,
                        onCheckedChange = viewModel::setMd3PureBlack,
                        icon = Icons.TwoTone.Contrast,
                        enabled = appearance.md3DarkMode == Md3DarkMode.Dark,
                    )
                }
                item {
                    CouiSwitchRow(
                        title = stringResource(R.string.theme_md3_high_contrast),
                        summary = stringResource(R.string.theme_md3_high_contrast_summary),
                        checked = appearance.md3HighContrast,
                        onCheckedChange = viewModel::setMd3HighContrast,
                        icon = Icons.TwoTone.Contrast,
                    )
                }
                item {
                    CouiPickerRow(
                        title = stringResource(R.string.theme_md3_palette_style),
                        summary = stringResource(R.string.theme_md3_palette_style_summary),
                        options = paletteOptions,
                        selectedIndex = Md3PaletteStyle.entries.indexOf(appearance.md3PaletteStyle),
                        onSelect = { viewModel.setMd3PaletteStyle(Md3PaletteStyle.entries[it]) },
                        icon = Icons.TwoTone.Tune,
                    )
                }
                item {
                    CouiPickerRow(
                        title = stringResource(R.string.theme_md3_color_spec),
                        summary = stringResource(R.string.theme_md3_color_spec_summary),
                        options = colorSpecOptions,
                        selectedIndex = Md3ColorSpec.entries.indexOf(appearance.md3ColorSpec),
                        onSelect = { viewModel.setMd3ColorSpec(Md3ColorSpec.entries[it]) },
                        icon = Icons.TwoTone.Tune,
                    )
                }
            }
        }
        if (!appearance.md3DynamicColor) {
            item(key = "seed") {
                PreferenceCategory(stringResource(R.string.theme_md3_seed_color))
                Card(
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
                ) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        BasicComponent(
                            title = stringResource(R.string.theme_md3_seed_color),
                            summary = stringResource(R.string.theme_md3_seed_color_summary),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            maxItemsInEachRow = 5,
                        ) {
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
                                                    Modifier.border(3.dp, colors.labelPrimary, CircleShape)
                                                } else {
                                                    Modifier
                                                },
                                            ).clickable { viewModel.setMd3SeedColor(seed) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        val luminance = color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f
                                        Icon(
                                            imageVector = Icons.TwoTone.Check,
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
        }
    }
}

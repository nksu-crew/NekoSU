package me.aqnya.nekosu.ui.md3

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.data.Md3ColorSpec
import me.aqnya.nekosu.data.Md3DarkMode
import me.aqnya.nekosu.data.Md3PaletteStyle
import me.aqnya.nekosu.ui.theme.LocalMd3IsDark
import me.aqnya.nekosu.ui.theme.Md3SeedColors
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun Md3ThemeScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    val isDark = LocalMd3IsDark.current
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showPaletteStyleDialog by remember { mutableStateOf(false) }
    var showColorSpecDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Md3LargeFlexibleTopAppBar(
                title = {
                    Text(
                        stringResource(R.string.settings_theme),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                subtitle = {
                    Text(
                        stringResource(R.string.settings_theme_summary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { Md3BackButton(onClick = onBack) },
                scrollBehavior = scrollBehavior,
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
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 24.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "preview") {
                Md3ThemePreviewCard(stringResource(appearance.md3PaletteStyle.labelRes), isDark)
            }

            item(key = "style") {
                Md3SectionHeader(stringResource(R.string.theme_section_style))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = cs.surfaceBright,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.theme_ui_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            AppTheme.entries.forEachIndexed { index, theme ->
                                SegmentedButton(
                                    selected = appearance.theme == theme,
                                    onClick = { viewModel.setTheme(theme) },
                                    shape = SegmentedButtonDefaults.itemShape(index, AppTheme.entries.size),
                                ) {
                                    Text(
                                        stringResource(
                                            when (theme) {
                                                AppTheme.Mochi -> R.string.theme_ui_mochi
                                                AppTheme.Material3 -> R.string.theme_ui_material3
                                                AppTheme.Miuix -> R.string.theme_ui_miuix
                                            },
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "palette") {
                Md3SectionHeader(stringResource(R.string.theme_md3_section_palette))
                Md3GroupColumn {
                    Md3GroupItem(index = 0, count = 6) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.TwoTone.DarkMode,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                                Text(
                                    text = stringResource(R.string.theme_md3_dark_mode),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = cs.onSurface,
                                )
                            }
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                Md3DarkMode.entries.forEachIndexed { index, mode ->
                                    SegmentedButton(
                                        selected = appearance.md3DarkMode == mode,
                                        onClick = { viewModel.setMd3DarkMode(mode) },
                                        shape = SegmentedButtonDefaults.itemShape(index, Md3DarkMode.entries.size),
                                    ) {
                                        Text(
                                            stringResource(
                                                when (mode) {
                                                    Md3DarkMode.System -> R.string.theme_md3_dark_mode_system
                                                    Md3DarkMode.Light -> R.string.theme_md3_dark_mode_light
                                                    Md3DarkMode.Dark -> R.string.theme_md3_dark_mode_dark
                                                },
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Md3GroupItem(index = 1, count = 6) {
                        Md3SwitchRow(
                            title = stringResource(R.string.theme_md3_dynamic_color),
                            subtitle = stringResource(R.string.theme_md3_dynamic_color_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Colorize,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            checked = appearance.md3DynamicColor,
                            onCheckedChange = viewModel::setMd3DynamicColor,
                        )
                    }
                    Md3GroupItem(index = 2, count = 6) {
                        Md3SwitchRow(
                            title = stringResource(R.string.theme_md3_pure_black),
                            subtitle = stringResource(R.string.theme_md3_pure_black_summary),
                            enabled = isDark,
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Brightness2,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            checked = appearance.md3PureBlack,
                            onCheckedChange = viewModel::setMd3PureBlack,
                        )
                    }
                    Md3GroupItem(index = 3, count = 6) {
                        Md3SwitchRow(
                            title = stringResource(R.string.theme_md3_high_contrast),
                            subtitle = stringResource(R.string.theme_md3_high_contrast_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Contrast,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            checked = appearance.md3HighContrast,
                            onCheckedChange = viewModel::setMd3HighContrast,
                        )
                    }
                    Md3GroupItem(index = 4, count = 6) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.theme_md3_palette_style),
                            subtitle = stringResource(R.string.theme_md3_palette_style_summary),
                            value = stringResource(appearance.md3PaletteStyle.labelRes),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Palette,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            chevron = true,
                            onClick = { showPaletteStyleDialog = true },
                        )
                    }
                    Md3GroupItem(index = 5, count = 6) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.theme_md3_color_spec),
                            subtitle = stringResource(R.string.theme_md3_color_spec_summary),
                            value = stringResource(appearance.md3ColorSpec.labelRes),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Tune,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            chevron = true,
                            onClick = { showColorSpecDialog = true },
                        )
                    }
                }
            }

            item(key = "seed") {
                AnimatedVisibility(visible = !appearance.md3DynamicColor) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        shape = MaterialTheme.shapes.large,
                        color = cs.surfaceBright,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.theme_md3_seed_color),
                                    style = MaterialTheme.typography.titleSmallEmphasized,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.theme_md3_seed_color_summary),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                maxItemsInEachRow = 5,
                            ) {
                                Md3SeedColors.forEach { seed ->
                                    Md3SeedButton(
                                        seed = seed,
                                        selected = appearance.md3SeedColor == seed,
                                        onClick = { viewModel.setMd3SeedColor(seed) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPaletteStyleDialog) {
        Md3PickerDialog(
            title = stringResource(R.string.theme_md3_palette_style),
            options = Md3PaletteStyle.entries.map { stringResource(it.labelRes) },
            selectedIndex = Md3PaletteStyle.entries.indexOf(appearance.md3PaletteStyle),
            onSelect = { viewModel.setMd3PaletteStyle(Md3PaletteStyle.entries[it]) },
            onDismiss = { showPaletteStyleDialog = false },
        )
    }
    if (showColorSpecDialog) {
        Md3PickerDialog(
            title = stringResource(R.string.theme_md3_color_spec),
            options = Md3ColorSpec.entries.map { stringResource(it.labelRes) },
            selectedIndex = Md3ColorSpec.entries.indexOf(appearance.md3ColorSpec),
            onSelect = { viewModel.setMd3ColorSpec(Md3ColorSpec.entries[it]) },
            onDismiss = { showColorSpecDialog = false },
        )
    }
}

@Composable
private fun Md3ThemePreviewCard(
    palette: String,
    isDark: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    Md3GroupColumn {
        Md3GroupItem(index = 0, count = 2, containerColor = cs.secondaryContainer) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.TwoTone.Palette, contentDescription = null, tint = cs.onSecondaryContainer)
                Text(
                    text = stringResource(R.string.theme_md3_preview),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = cs.onSecondaryContainer,
                )
                Md3StatusChip(
                    label = stringResource(if (isDark) R.string.theme_md3_dark_mode_dark else R.string.theme_md3_dark_mode_light),
                    containerColor = cs.primary,
                    contentColor = cs.onPrimary,
                )
            }
        }
        Md3GroupItem(index = 1, count = 2) {
            Md3PreferenceRow(
                title = stringResource(R.string.app_name),
                subtitle = palette,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(cs.primary, cs.secondary, cs.tertiary).forEach { color ->
                            Box(Modifier.size(24.dp).background(color, CircleShape))
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun Md3SeedButton(
    seed: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val color = Color(seed)
    val label = remember(seed) { "#%06X".format(seed and 0xFFFFFF) }
    val ring = if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .semantics { contentDescription = label }
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .then(ring)
                .padding(4.dp)
                .background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.TwoTone.Check,
                contentDescription = null,
                tint = if (color.luminance() > 0.179f) Color.Black else Color.White,
            )
        }
    }
}

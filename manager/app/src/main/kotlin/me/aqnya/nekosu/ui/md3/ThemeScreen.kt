package me.aqnya.nekosu.ui.md3

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var showPaletteStyleDialog by remember { mutableStateOf(false) }
    var showColorSpecDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.settings_theme), fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(R.string.settings_theme_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = { Md3BackButton(onClick = onBack) },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.background,
                        scrolledContainerColor = cs.surfaceContainer,
                    ),
            )
        },
        containerColor = cs.background,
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
                Md3ThemePreviewCard()
            }

            item(key = "style") {
                Md3SectionHeader(stringResource(R.string.theme_section_style))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surfaceContainerLow,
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
                                                AppTheme.Coui -> R.string.theme_ui_coui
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
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.theme_md3_dark_mode),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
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
                        Md3PreferenceRow(
                            title = stringResource(R.string.theme_md3_dynamic_color),
                            subtitle = stringResource(R.string.theme_md3_dynamic_color_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Colorize,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            trailing = {
                                Switch(
                                    checked = appearance.md3DynamicColor,
                                    onCheckedChange = viewModel::setMd3DynamicColor,
                                )
                            },
                            onClick = { viewModel.setMd3DynamicColor(!appearance.md3DynamicColor) },
                        )
                    }
                    Md3GroupItem(index = 2, count = 6) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.theme_md3_pure_black),
                            subtitle = stringResource(R.string.theme_md3_pure_black_summary),
                            enabled = isDark,
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Contrast,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            trailing = {
                                Switch(
                                    checked = appearance.md3PureBlack,
                                    onCheckedChange = viewModel::setMd3PureBlack,
                                    enabled = isDark,
                                )
                            },
                            onClick = { if (isDark) viewModel.setMd3PureBlack(!appearance.md3PureBlack) },
                        )
                    }
                    Md3GroupItem(index = 3, count = 6) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.theme_md3_high_contrast),
                            subtitle = stringResource(R.string.theme_md3_high_contrast_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Contrast,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            trailing = {
                                Switch(
                                    checked = appearance.md3HighContrast,
                                    onCheckedChange = viewModel::setMd3HighContrast,
                                )
                            },
                            onClick = { viewModel.setMd3HighContrast(!appearance.md3HighContrast) },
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
                                    modifier = Modifier.size(20.dp),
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
                                    modifier = Modifier.size(20.dp),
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
                        shape = RoundedCornerShape(20.dp),
                        color = cs.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.theme_md3_seed_color),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.theme_md3_seed_color_summary),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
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
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(color)
                                                .then(
                                                    if (selected) {
                                                        Modifier.border(3.dp, cs.onSurface, CircleShape)
                                                    } else {
                                                        Modifier
                                                    },
                                                ).clickable { viewModel.setMd3SeedColor(seed) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.TwoTone.Check,
                                                contentDescription = null,
                                                tint =
                                                    if (color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f >
                                                        0.5f
                                                    ) {
                                                        Color.Black
                                                    } else {
                                                        Color.White
                                                    },
                                                modifier = Modifier.size(20.dp),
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
private fun Md3ThemePreviewCard() {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.theme_md3_preview),
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(cs.primary))
                    Box(Modifier.size(14.dp).clip(CircleShape).background(cs.secondary))
                    Box(Modifier.size(14.dp).clip(CircleShape).background(cs.tertiary))
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = cs.primaryContainer,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(32.dp).clip(CircleShape).background(cs.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.TwoTone.Check, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            Modifier
                                .width(96.dp)
                                .height(10.dp)
                                .clip(CircleShape)
                                .background(cs.onPrimaryContainer.copy(alpha = 0.8f)),
                        )
                        Box(
                            Modifier
                                .width(140.dp)
                                .height(7.dp)
                                .clip(CircleShape)
                                .background(cs.onPrimaryContainer.copy(alpha = 0.35f)),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = cs.secondaryContainer,
                ) {}
                Surface(
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = cs.tertiaryContainer,
                ) {}
                Surface(
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = cs.surfaceContainerHighest,
                ) {}
            }
        }
    }
}

package me.aqnya.nekosu.ui.mochi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import me.aqnya.nekosu.BuildConfig
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.data.GlassStyle
import me.aqnya.nekosu.data.TopBarStyle
import me.aqnya.nekosu.ui.mochi.Tile
import me.aqnya.nekosu.ui.mochi.TileColors
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

private val TOP_BAR_STYLES =
    listOf(
        TopBarStyle.Frosted to R.string.theme_top_bar_style_frosted,
        TopBarStyle.GradientBlur to R.string.theme_top_bar_style_gradient_blur,
        TopBarStyle.SolidFade to R.string.theme_top_bar_style_solid_fade,
        TopBarStyle.TranslucentFade to R.string.theme_top_bar_style_translucent_fade,
    )

@Composable
fun ThemeScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    var confirmGlass by rememberSaveable { mutableStateOf(false) }
    val cs = MochiTheme.colorScheme
    val styles = GlassStyle.entries

    MochiLazyCompactTitleScaffold(
        title = stringResource(R.string.settings_theme),
        subtitle = stringResource(R.string.settings_theme_summary),
        modifier = modifier,
        navigationIcon = { MochiBackButton(onClick = onBack) },
    ) {
        if (BuildConfig.FULL_THEMES) {
            item(key = "theme") {
                MochiListSection(header = stringResource(R.string.theme_section_style)) {
                    MochiListPickerRow(
                        stringResource(R.string.theme_ui_title),
                        options =
                            persistentListOf(
                                *AppTheme.entries
                                    .map {
                                        stringResource(
                                            when (it) {
                                                AppTheme.Mochi -> R.string.theme_ui_mochi
                                                AppTheme.Material3 -> R.string.theme_ui_material3
                                                AppTheme.Coui -> R.string.theme_ui_coui
                                                AppTheme.Miuix -> R.string.theme_ui_miuix
                                            },
                                        )
                                    }.toTypedArray(),
                            ),
                        selectedIndex = AppTheme.entries.indexOf(appearance.theme),
                        onSelect = { viewModel.setTheme(AppTheme.entries[it]) },
                        leading = { Tile("color-palette", TileColors.Indigo) },
                        leadingStyle = MochiListLeadingStyle.Tile,
                    )
                }
            }
        }
        item(key = "materials") {
            MochiListSection(
                header = stringResource(R.string.theme_section_materials),
                footer = stringResource(R.string.theme_glass_footer),
            ) {
                MochiListRow(
                    stringResource(R.string.theme_glass),
                    subtitle = stringResource(R.string.theme_glass_summary),
                    leading = { Tile("water", TileColors.Blue) },
                    trailing = {
                        MochiSwitch(
                            appearance.glass || confirmGlass,
                            { on ->
                                if (on) {
                                    confirmGlass = true
                                } else {
                                    viewModel.setGlass(false)
                                }
                            },
                        )
                    },
                    onClick = {
                        if (appearance.glass) viewModel.setGlass(false) else confirmGlass = true
                    },
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
                if (appearance.glass) {
                    MochiListPickerRow(
                        stringResource(R.string.theme_glass_style),
                        options = persistentListOf(*styles.map { stringResource(it.label) }.toTypedArray()),
                        selectedIndex = styles.indexOf(appearance.glassStyle),
                        onSelect = { viewModel.setGlassStyle(styles[it]) },
                        leading = { Tile("layers", TileColors.Indigo) },
                        leadingStyle = MochiListLeadingStyle.Tile,
                    )
                }
                MochiListPickerRow(
                    stringResource(R.string.theme_top_bar_style),
                    options = persistentListOf(*TOP_BAR_STYLES.map { stringResource(it.second) }.toTypedArray()),
                    selectedIndex = TOP_BAR_STYLES.indexOfFirst { it.first == appearance.topBarStyle }.coerceAtLeast(0),
                    onSelect = { viewModel.setTopBarStyle(TOP_BAR_STYLES[it].first) },
                    leading = { Tile("aperture", TileColors.Teal) },
                    leadingStyle = MochiListLeadingStyle.Tile,
                )
            }
        }
    }

    MochiDialog(
        visible = confirmGlass,
        onDismissRequest = { confirmGlass = false },
        title = stringResource(R.string.theme_glass_warning_title),
        message = stringResource(R.string.theme_glass_warning_message),
        icon = { MochiIonicon("warning", tint = cs.error, size = 44.dp) },
        actions =
            persistentListOf(
                MochiDialogAction(stringResource(android.R.string.cancel), MochiDialogActionRole.Cancel),
                MochiDialogAction(
                    stringResource(R.string.theme_glass_enable),
                    MochiDialogActionRole.Primary,
                    onClick = {
                        viewModel.setGlass(true)
                        confirmGlass = false
                    },
                ),
            ),
    )
}

internal val GlassStyle.label: Int
    get() =
        when (this) {
            GlassStyle.Regular -> R.string.theme_glass_style_regular
            GlassStyle.Frosted -> R.string.theme_glass_style_frosted
            GlassStyle.Thick -> R.string.theme_glass_style_thick
        }

internal val GlassStyle.description: Int
    get() =
        when (this) {
            GlassStyle.Regular -> R.string.theme_glass_style_regular_desc
            GlassStyle.Frosted -> R.string.theme_glass_style_frosted_desc
            GlassStyle.Thick -> R.string.theme_glass_style_thick_desc
        }

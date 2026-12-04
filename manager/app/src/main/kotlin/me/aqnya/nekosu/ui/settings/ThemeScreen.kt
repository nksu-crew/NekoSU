package me.aqnya.nekosu.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppearanceSettings
import me.aqnya.nekosu.data.GlassStyle
import me.aqnya.nekosu.ui.mochi.KsuTile
import me.aqnya.nekosu.ui.mochi.KsuTileColors
import me.aqnya.nekosu.ui.mochi.MochiFootnote
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun ThemeScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appearance = AppearanceSettings.get(context)
    var confirmGlass by rememberSaveable { mutableStateOf(false) }
    val cs = MochiTheme.colorScheme
    val styles = GlassStyle.entries

    MochiLazyCompactTitleScaffold(
        title = stringResource(R.string.settings_theme),
        subtitle = stringResource(R.string.settings_theme_summary),
        modifier = modifier,
        navigationIcon = { MochiBackButton(onClick = onBack) },
    ) {
        item(key = "materials") {
            MochiListSection(
                header = stringResource(R.string.theme_section_materials),
                footer = stringResource(R.string.theme_glass_footer),
            ) {
                MochiListRow(
                    stringResource(R.string.theme_glass),
                    subtitle = stringResource(R.string.theme_glass_summary),
                    leading = { KsuTile("water", KsuTileColors.Blue) },
                    trailing = {
                        MochiSwitch(
                            appearance.glass || confirmGlass,
                            { on ->
                                if (on) {
                                    confirmGlass = true
                                } else {
                                    appearance.updateGlass(false)
                                }
                            },
                        )
                    },
                    onClick = {
                        if (appearance.glass) appearance.updateGlass(false) else confirmGlass = true
                    },
                )
                if (appearance.glass) {
                    MochiListPickerRow(
                        stringResource(R.string.theme_glass_style),
                        options = persistentListOf(*styles.map { stringResource(it.label) }.toTypedArray()),
                        selectedIndex = styles.indexOf(appearance.glassStyle),
                        onSelect = { appearance.updateGlassStyle(styles[it]) },
                        leading = { KsuTile("layers", KsuTileColors.Indigo) },
                    )
                }
                MochiListRow(
                    stringResource(R.string.theme_blur),
                    subtitle = stringResource(R.string.theme_blur_summary),
                    leading = { KsuTile("aperture", KsuTileColors.Teal) },
                    trailing = {
                        MochiSwitch(
                            appearance.blurEffects,
                            { appearance.updateBlurEffects(it) },
                        )
                    },
                    onClick = { appearance.updateBlurEffects(!appearance.blurEffects) },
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
                        appearance.updateGlass(true)
                        confirmGlass = false
                    },
                ),
            ),
    )
}

internal val GlassStyle.label: Int
    get() = when (this) {
        GlassStyle.Regular -> R.string.theme_glass_style_regular
        GlassStyle.Thick -> R.string.theme_glass_style_thick
    }

internal val GlassStyle.description: Int
    get() = when (this) {
        GlassStyle.Regular -> R.string.theme_glass_style_regular_desc
        GlassStyle.Thick -> R.string.theme_glass_style_thick_desc
    }

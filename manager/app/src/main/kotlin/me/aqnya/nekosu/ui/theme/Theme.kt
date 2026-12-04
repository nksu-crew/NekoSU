package me.aqnya.nekosu.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.aqnya.nekosu.data.AppearanceSettings
import me.aqnya.nekosu.data.GlassStyle
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassDefaults
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.ThemeController
import ui.feice.mochi.theme.mochiGlassMaterials

@Composable
fun NekoSUTheme(content: @Composable () -> Unit) {
    val appearance = AppearanceSettings.get(LocalContext.current)
    val glass = appearance.glass
    val style = appearance.glassStyle
    val blurEffects = appearance.blurEffects
    val materials = remember(glass, style, blurEffects) { mochiMaterialsFor(glass, style, blurEffects) }
    MochiTheme(
        controller = remember { ThemeController(ColorSchemeMode.MonetSystem) },
        materials = materials,
    ) {
        content()
    }
}

internal fun mochiMaterialsFor(
    glass: Boolean,
    style: GlassStyle = GlassStyle.Regular,
    blurEffects: Boolean = true,
): MochiMaterials {
    val scrollEdge = if (blurEffects) MochiScrollEdge.Default else null
    return if (glass) {
        mochiGlassMaterials(glass = style.toMochiGlass(), scrollEdge = scrollEdge)
    } else {
        MochiMaterials(scrollEdge = scrollEdge)
    }
}

internal fun GlassStyle.toMochiGlass(): MochiGlass =
    when (this) {
        GlassStyle.Regular -> MochiGlassDefaults.Regular
        GlassStyle.Thick -> MochiGlassDefaults.Thick
    }

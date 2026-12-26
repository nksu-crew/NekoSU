package me.aqnya.nekosu.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.data.GlassStyle
import me.aqnya.nekosu.data.TopBarStyle
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassDefaults
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiTopBarStyle
import ui.feice.mochi.theme.ThemeController
import ui.feice.mochi.theme.mochiGlassMaterials

val LocalAppTheme = staticCompositionLocalOf { AppTheme.Mochi }

@Composable
fun NekoSUTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppTheme provides AppTheme.Mochi) {
        MochiAppTheme(content)
    }
}

@Composable
fun MochiAppTheme(content: @Composable () -> Unit) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    val materials =
        remember(appearance.glass, appearance.glassStyle, appearance.topBarStyle) {
            mochiMaterialsFor(appearance.glass, appearance.glassStyle, appearance.topBarStyle)
        }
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
    topBarStyle: TopBarStyle = TopBarStyle.Frosted,
): MochiMaterials {
    val scrollEdge = MochiScrollEdge.of(topBarStyle.toMochiTopBarStyle())
    return if (glass) {
        mochiGlassMaterials(glass = style.toMochiGlass(), scrollEdge = scrollEdge)
    } else {
        MochiMaterials(scrollEdge = scrollEdge)
    }
}

internal fun TopBarStyle.toMochiTopBarStyle(): MochiTopBarStyle =
    when (this) {
        TopBarStyle.Frosted -> MochiTopBarStyle.Frosted
        TopBarStyle.GradientBlur -> MochiTopBarStyle.GradientBlur
        TopBarStyle.SolidFade -> MochiTopBarStyle.SolidFade
        TopBarStyle.TranslucentFade -> MochiTopBarStyle.TranslucentFade
    }

internal fun GlassStyle.toMochiGlass(): MochiGlass =
    when (this) {
        GlassStyle.Regular -> MochiGlassDefaults.Regular
        GlassStyle.Frosted -> MochiGlass(style = MochiGlassStyle.Frosted)
        GlassStyle.Thick -> MochiGlassDefaults.Thick
    }

internal tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

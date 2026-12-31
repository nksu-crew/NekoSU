package me.aqnya.nekosu.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import me.aqnya.nekosu.BuildConfig
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.data.GlassStyle
import me.aqnya.nekosu.data.Md3DarkMode
import me.aqnya.nekosu.data.TopBarStyle
import me.aqnya.nekosu.ui.miuix.LocalMiuixGlassEnabled
import me.aqnya.nekosu.ui.miuix.miuixGlassSupported
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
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
import io.github.suqi8.coui.kmp.theme.COUITheme as CouiTheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode as CouiColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController as CouiThemeController

val LocalAppTheme = staticCompositionLocalOf { AppTheme.Mochi }

/** Applies the theme chosen in settings. Page content is dispatched separately by route. */
@Composable
fun NekoSUTheme(content: @Composable () -> Unit) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    CompositionLocalProvider(LocalAppTheme provides appearance.theme) {
        when (appearance.theme) {
            AppTheme.Mochi -> MochiAppTheme(content)
            AppTheme.Material3 -> if (BuildConfig.FULL_THEMES) Md3AppTheme(content) else MochiAppTheme(content)
            AppTheme.Coui -> if (BuildConfig.FULL_THEMES) CouiAppTheme(content) else MochiAppTheme(content)
            AppTheme.Miuix -> if (BuildConfig.FULL_THEMES) MiuixAppTheme(content) else MochiAppTheme(content)
        }
    }
}

/** The ColorOS 17 (COUI) theme backed by suqi8's COUI component library. */
@Composable
fun CouiAppTheme(content: @Composable () -> Unit) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    val controller =
        remember(
            appearance.md3DynamicColor,
            appearance.md3DarkMode,
            appearance.md3SeedColor,
        ) {
            val mode =
                when (appearance.md3DarkMode) {
                    me.aqnya.nekosu.data.Md3DarkMode.System -> {
                        if (appearance.md3DynamicColor) {
                            CouiColorSchemeMode.MonetSystem
                        } else {
                            CouiColorSchemeMode.System
                        }
                    }

                    me.aqnya.nekosu.data.Md3DarkMode.Light -> {
                        if (appearance.md3DynamicColor) {
                            CouiColorSchemeMode.MonetLight
                        } else {
                            CouiColorSchemeMode.Light
                        }
                    }

                    me.aqnya.nekosu.data.Md3DarkMode.Dark -> {
                        if (appearance.md3DynamicColor) {
                            CouiColorSchemeMode.MonetDark
                        } else {
                            CouiColorSchemeMode.Dark
                        }
                    }
                }
            CouiThemeController(
                colorSchemeMode = mode,
                keyColor =
                    if (appearance.md3DynamicColor) {
                        null
                    } else {
                        androidx.compose.ui.graphics
                            .Color(appearance.md3SeedColor)
                    },
            )
        }
    CouiTheme(controller = controller) { content() }
}

/** The Miuix (HyperOS) theme with its built-in light and dark colors. */
@Composable
fun MiuixAppTheme(content: @Composable () -> Unit) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val darkTheme =
        when (appearance.md3DarkMode) {
            Md3DarkMode.System -> systemDark
            Md3DarkMode.Light -> false
            Md3DarkMode.Dark -> true
        }
    val colors =
        remember(darkTheme, appearance.md3PureBlack) {
            when {
                !darkTheme -> lightColorScheme()
                appearance.md3PureBlack -> darkColorScheme(background = Color.Black, surface = Color.Black)
                else -> darkColorScheme()
            }
        }
    MiuixTheme(colors = colors) {
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val window = view.context.findActivity()?.window ?: return@SideEffect
                val bars = WindowCompat.getInsetsController(window, view)
                bars.isAppearanceLightStatusBars = !darkTheme
                bars.isAppearanceLightNavigationBars = !darkTheme
            }
        }
        val glass = appearance.miuixGlass && miuixGlassSupported()
        CompositionLocalProvider(LocalMiuixGlassEnabled provides glass) {
            // Dialogs can be siblings of a page, including during route transitions.
            Scaffold { content() }
        }
    }
}

/** The Mochi (MD3 Expressive) theme; also used by stand-alone screens that stay Mochi-styled. */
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

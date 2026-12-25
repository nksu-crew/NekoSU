package me.aqnya.nekosu.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.hct.Hct
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFidelity
import com.materialkolor.scheme.SchemeFruitSalad
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeRainbow
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import me.aqnya.nekosu.data.MD3_FALLBACK_SEED_COLOR
import me.aqnya.nekosu.data.Md3ColorSpec
import me.aqnya.nekosu.data.Md3DarkMode
import me.aqnya.nekosu.data.Md3PaletteStyle
import me.aqnya.nekosu.ui.viewmodel.ThemeViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

val LocalMd3SemanticColors = staticCompositionLocalOf { LightSemanticColors }

val LocalMd3IsDark = staticCompositionLocalOf { false }

/** Seed color choices exposed in the MD3 theme settings. */
val Md3SeedColors: List<Int> =
    listOf(
        0xFFF44336,
        0xFFE91E63,
        0xFF9C27B0,
        0xFF673AB7,
        0xFF3F51B5,
        0xFF2196F3,
        0xFF00BCD4,
        0xFF009688,
        0xFF4FAF50,
        0xFFFFEB3B,
        0xFFFFC107,
        0xFFFF9800,
        0xFF795548,
        0xFF607D8F,
        0xFFFF9CA8,
    ).map { it.toInt() }

private val FallbackSeedColor = Color(MD3_FALLBACK_SEED_COLOR)

/** The Material Design 3 Expressive theme with MaterialKolor dynamic color generation. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Md3AppTheme(content: @Composable () -> Unit) {
    val viewModel = appViewModel<ThemeViewModel> { ThemeViewModel(it) }
    val appearance by viewModel.state.collectAsState()
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val isDark =
        when (appearance.md3DarkMode) {
            Md3DarkMode.System -> systemDark
            Md3DarkMode.Light -> false
            Md3DarkMode.Dark -> true
        }
    val seedColor =
        if (appearance.md3DynamicColor) {
            Color.Unspecified
        } else {
            Color(appearance.md3SeedColor)
        }
    val colorScheme =
        rememberMd3ColorScheme(
            seedColor = seedColor,
            isDark = isDark,
            isAmoled = isDark && appearance.md3PureBlack,
            paletteStyle = appearance.md3PaletteStyle,
            colorSpec = appearance.md3ColorSpec,
            highContrast = appearance.md3HighContrast,
        ).animateAsState()
    val semanticColors = if (isDark) DarkSemanticColors else LightSemanticColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    CompositionLocalProvider(
        LocalMd3SemanticColors provides semanticColors,
        LocalMd3IsDark provides isDark,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = Md3Shapes,
            typography = Typography,
            content = content,
        )
    }
}

@Composable
fun rememberMd3ColorScheme(
    seedColor: Color,
    isDark: Boolean,
    isAmoled: Boolean,
    paletteStyle: Md3PaletteStyle,
    colorSpec: Md3ColorSpec,
    highContrast: Boolean = false,
): ColorScheme {
    val context = LocalContext.current
    val seed =
        when {
            seedColor != Color.Unspecified -> {
                seedColor
            }

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (isDark) dynamicDarkColorScheme(context).primary else dynamicLightColorScheme(context).primary
            }

            else -> {
                FallbackSeedColor
            }
        }
    return remember(seed, isDark, isAmoled, paletteStyle, colorSpec, highContrast) {
        createDynamicScheme(
            seedColor = seed,
            isDark = isDark,
            paletteStyle = paletteStyle,
            colorSpec = colorSpec.effectiveFor(paletteStyle),
            contrastLevel = if (highContrast) 1.0 else 0.0,
        ).toColorScheme().amoledBackground(isAmoled)
    }
}

private fun createDynamicScheme(
    seedColor: Color,
    isDark: Boolean,
    paletteStyle: Md3PaletteStyle,
    colorSpec: ColorSpec.SpecVersion,
    contrastLevel: Double,
): DynamicScheme {
    val seed = Hct.fromInt(seedColor.toArgb())
    val platform = DynamicScheme.Platform.PHONE
    return when (paletteStyle) {
        Md3PaletteStyle.TonalSpot -> SchemeTonalSpot(seed, isDark, contrastLevel, colorSpec, platform)
        Md3PaletteStyle.Neutral -> SchemeNeutral(seed, isDark, contrastLevel, colorSpec, platform)
        Md3PaletteStyle.Vibrant -> SchemeVibrant(seed, isDark, contrastLevel, colorSpec, platform)
        Md3PaletteStyle.Expressive -> SchemeExpressive(seed, isDark, contrastLevel, colorSpec, platform)
        Md3PaletteStyle.Rainbow -> SchemeRainbow(seed, isDark, contrastLevel, colorSpec, platform)
        Md3PaletteStyle.FruitSalad -> SchemeFruitSalad(seed, isDark, contrastLevel, colorSpec, platform)
        Md3PaletteStyle.Monochrome -> SchemeMonochrome(seed, isDark, contrastLevel, colorSpec, platform)
        Md3PaletteStyle.Fidelity -> SchemeFidelity(seed, isDark, contrastLevel, colorSpec, platform)
        Md3PaletteStyle.Content -> SchemeContent(seed, isDark, contrastLevel, colorSpec, platform)
    }
}

private fun Md3ColorSpec.effectiveFor(style: Md3PaletteStyle): ColorSpec.SpecVersion {
    val spec =
        when (this) {
            Md3ColorSpec.Spec2021 -> ColorSpec.SpecVersion.SPEC_2021
            Md3ColorSpec.Spec2025 -> ColorSpec.SpecVersion.SPEC_2025
        }
    return if (spec == ColorSpec.SpecVersion.SPEC_2025 && !style.supportsSpec2025) {
        ColorSpec.SpecVersion.SPEC_2021
    } else {
        spec
    }
}

private fun DynamicScheme.toColorScheme(): ColorScheme =
    ColorScheme(
        primary = Color(primary),
        onPrimary = Color(onPrimary),
        primaryContainer = Color(primaryContainer),
        onPrimaryContainer = Color(onPrimaryContainer),
        inversePrimary = Color(inversePrimary),
        secondary = Color(secondary),
        onSecondary = Color(onSecondary),
        secondaryContainer = Color(secondaryContainer),
        onSecondaryContainer = Color(onSecondaryContainer),
        tertiary = Color(tertiary),
        onTertiary = Color(onTertiary),
        tertiaryContainer = Color(tertiaryContainer),
        onTertiaryContainer = Color(onTertiaryContainer),
        background = Color(background),
        onBackground = Color(onBackground),
        surface = Color(surface),
        onSurface = Color(onSurface),
        surfaceVariant = Color(surfaceVariant),
        onSurfaceVariant = Color(onSurfaceVariant),
        surfaceTint = Color(surfaceTint),
        inverseSurface = Color(inverseSurface),
        inverseOnSurface = Color(inverseOnSurface),
        error = Color(error),
        onError = Color(onError),
        errorContainer = Color(errorContainer),
        onErrorContainer = Color(onErrorContainer),
        outline = Color(outline),
        outlineVariant = Color(outlineVariant),
        scrim = Color(scrim),
        surfaceBright = Color(surfaceBright),
        surfaceDim = Color(surfaceDim),
        surfaceContainer = Color(surfaceContainer),
        surfaceContainerHigh = Color(surfaceContainerHigh),
        surfaceContainerHighest = Color(surfaceContainerHighest),
        surfaceContainerLow = Color(surfaceContainerLow),
        surfaceContainerLowest = Color(surfaceContainerLowest),
        primaryFixed = Color(primaryFixed),
        primaryFixedDim = Color(primaryFixedDim),
        onPrimaryFixed = Color(onPrimaryFixed),
        onPrimaryFixedVariant = Color(onPrimaryFixedVariant),
        secondaryFixed = Color(secondaryFixed),
        secondaryFixedDim = Color(secondaryFixedDim),
        onSecondaryFixed = Color(onSecondaryFixed),
        onSecondaryFixedVariant = Color(onSecondaryFixedVariant),
        tertiaryFixed = Color(tertiaryFixed),
        tertiaryFixedDim = Color(tertiaryFixedDim),
        onTertiaryFixed = Color(onTertiaryFixed),
        onTertiaryFixedVariant = Color(onTertiaryFixedVariant),
    )

internal fun ColorScheme.amoledBackground(amoled: Boolean): ColorScheme =
    if (!amoled) {
        this
    } else {
        copy(
            background = Color.Black,
            onBackground = Color.White,
            surface = Color.Black,
            onSurface = Color.White,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color.Black,
            surfaceContainer = Color.Black,
            surfaceContainerHigh = Color.Black,
            surfaceContainerHighest = Color.Black,
        )
    }

@Composable
internal fun ColorScheme.animateAsState(): ColorScheme {
    @Composable
    fun animate(color: Color): Color =
        animateColorAsState(
            targetValue = color,
            animationSpec = spring(),
            label = "md3_theme_color",
        ).value

    return copy(
        primary = animate(primary),
        onPrimary = animate(onPrimary),
        primaryContainer = animate(primaryContainer),
        onPrimaryContainer = animate(onPrimaryContainer),
        inversePrimary = animate(inversePrimary),
        secondary = animate(secondary),
        onSecondary = animate(onSecondary),
        secondaryContainer = animate(secondaryContainer),
        onSecondaryContainer = animate(onSecondaryContainer),
        tertiary = animate(tertiary),
        onTertiary = animate(onTertiary),
        tertiaryContainer = animate(tertiaryContainer),
        onTertiaryContainer = animate(onTertiaryContainer),
        background = animate(background),
        onBackground = animate(onBackground),
        surface = animate(surface),
        onSurface = animate(onSurface),
        surfaceVariant = animate(surfaceVariant),
        onSurfaceVariant = animate(onSurfaceVariant),
        surfaceTint = animate(surfaceTint),
        inverseSurface = animate(inverseSurface),
        inverseOnSurface = animate(inverseOnSurface),
        error = animate(error),
        onError = animate(onError),
        errorContainer = animate(errorContainer),
        onErrorContainer = animate(onErrorContainer),
        outline = animate(outline),
        outlineVariant = animate(outlineVariant),
        scrim = animate(scrim),
        surfaceBright = animate(surfaceBright),
        surfaceDim = animate(surfaceDim),
        surfaceContainer = animate(surfaceContainer),
        surfaceContainerHigh = animate(surfaceContainerHigh),
        surfaceContainerHighest = animate(surfaceContainerHighest),
        surfaceContainerLow = animate(surfaceContainerLow),
        surfaceContainerLowest = animate(surfaceContainerLowest),
        primaryFixed = animate(primaryFixed),
        primaryFixedDim = animate(primaryFixedDim),
        onPrimaryFixed = animate(onPrimaryFixed),
        onPrimaryFixedVariant = animate(onPrimaryFixedVariant),
        secondaryFixed = animate(secondaryFixed),
        secondaryFixedDim = animate(secondaryFixedDim),
        onSecondaryFixed = animate(onSecondaryFixed),
        onSecondaryFixedVariant = animate(onSecondaryFixedVariant),
        tertiaryFixed = animate(tertiaryFixed),
        tertiaryFixedDim = animate(tertiaryFixedDim),
        onTertiaryFixed = animate(onTertiaryFixed),
        onTertiaryFixedVariant = animate(onTertiaryFixedVariant),
    )
}

internal tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

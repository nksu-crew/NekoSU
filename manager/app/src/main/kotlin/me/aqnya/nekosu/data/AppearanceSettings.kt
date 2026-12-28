package me.aqnya.nekosu.data

import android.content.Context
import android.content.SharedPreferences
import me.aqnya.nekosu.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class GlassStyle {
    Regular,
    Frosted,
    Thick,
    ;

    companion object {
        fun from(raw: String?): GlassStyle = entries.firstOrNull { it.name == raw } ?: Regular
    }
}

/** The app-wide visual theme; screens are dispatched to a theme-specific page implementation. */
enum class AppTheme {
    Mochi,
    Material3,
    Coui,
    Miuix,
    ;

    val isAvailable: Boolean get() = this == Mochi || BuildConfig.FULL_THEMES

    companion object {
        fun from(raw: String?): AppTheme {
            val theme = entries.firstOrNull { it.name == raw } ?: Mochi
            return if (theme.isAvailable) theme else Mochi
        }
    }
}

/** Dark-mode policy for the Material 3 theme. */
enum class Md3DarkMode {
    System,
    Light,
    Dark,
    ;

    companion object {
        fun from(raw: String?): Md3DarkMode = entries.firstOrNull { it.name == raw } ?: System
    }
}

/** Material Color Utilities palette style used to generate the MD3 color scheme. */
enum class Md3PaletteStyle {
    TonalSpot,
    Neutral,
    Vibrant,
    Expressive,
    Rainbow,
    FruitSalad,
    Monochrome,
    Fidelity,
    Content,
    ;

    val supportsSpec2025: Boolean
        get() =
            this == TonalSpot ||
                this == Neutral ||
                this == Vibrant ||
                this == Expressive

    companion object {
        fun from(raw: String?): Md3PaletteStyle = entries.firstOrNull { it.name == raw } ?: TonalSpot
    }
}

/** Material Color Utilities color specification version. */
enum class Md3ColorSpec {
    Spec2021,
    Spec2025,
    ;

    companion object {
        fun from(raw: String?): Md3ColorSpec = entries.firstOrNull { it.name == raw } ?: Spec2025
    }
}

/** Fallback seed color used when dynamic wallpaper color is unavailable (matches SukiSU). */
val MD3_FALLBACK_SEED_COLOR: Int = 0xFFFF9CA8.toInt()

/** Data-layer representation of the top bar material; mapped to the UI toolkit in the UI layer. */
enum class TopBarStyle {
    Frosted,
    GradientBlur,
    SolidFade,
    TranslucentFade,
    ;

    companion object {
        fun from(raw: String?): TopBarStyle? = entries.firstOrNull { it.name == raw }
    }
}

data class AppearanceState(
    val theme: AppTheme = AppTheme.Mochi,
    val glass: Boolean = false,
    val glassStyle: GlassStyle = GlassStyle.Regular,
    val topBarStyle: TopBarStyle = TopBarStyle.Frosted,
    val tabBadge: Boolean = true,
    val miuixGlass: Boolean = false,
    val md3DarkMode: Md3DarkMode = Md3DarkMode.System,
    val md3DynamicColor: Boolean = true,
    val md3PureBlack: Boolean = false,
    val md3SeedColor: Int = MD3_FALLBACK_SEED_COLOR,
    val md3PaletteStyle: Md3PaletteStyle = Md3PaletteStyle.TonalSpot,
    val md3ColorSpec: Md3ColorSpec = Md3ColorSpec.Spec2025,
    val md3HighContrast: Boolean = false,
)

/**
 * Appearance preferences backed by [SharedPreferences]. Exposes a [StateFlow] so the UI layer can
 * observe changes without the data layer depending on Compose runtime APIs.
 */
class AppearanceSettings private constructor(
    private val prefs: SharedPreferences,
) {
    private val _state = MutableStateFlow(readState(prefs))
    val state: StateFlow<AppearanceState> = _state.asStateFlow()

    val theme: AppTheme get() = _state.value.theme
    val glass: Boolean get() = _state.value.glass
    val glassStyle: GlassStyle get() = _state.value.glassStyle
    val topBarStyle: TopBarStyle get() = _state.value.topBarStyle
    val tabBadge: Boolean get() = _state.value.tabBadge
    val miuixGlass: Boolean get() = _state.value.miuixGlass
    val md3DarkMode: Md3DarkMode get() = _state.value.md3DarkMode
    val md3DynamicColor: Boolean get() = _state.value.md3DynamicColor
    val md3PureBlack: Boolean get() = _state.value.md3PureBlack
    val md3SeedColor: Int get() = _state.value.md3SeedColor
    val md3PaletteStyle: Md3PaletteStyle get() = _state.value.md3PaletteStyle
    val md3ColorSpec: Md3ColorSpec get() = _state.value.md3ColorSpec
    val md3HighContrast: Boolean get() = _state.value.md3HighContrast

    fun updateTheme(value: AppTheme) {
        val theme = if (value.isAvailable) value else AppTheme.Mochi
        prefs.edit().putString(KEY_THEME, theme.name).apply()
        _state.update { it.copy(theme = theme) }
    }

    fun updateGlass(value: Boolean) {
        prefs.edit().putBoolean(KEY_GLASS, value).apply()
        _state.update { it.copy(glass = value) }
    }

    fun updateGlassStyle(value: GlassStyle) {
        prefs.edit().putString(KEY_GLASS_STYLE, value.name).apply()
        _state.update { it.copy(glassStyle = value) }
    }

    fun updateTopBarStyle(value: TopBarStyle) {
        prefs.edit().putString(KEY_TOP_BAR_STYLE, value.name).apply()
        _state.update { it.copy(topBarStyle = value) }
    }

    fun updateTabBadge(value: Boolean) {
        prefs.edit().putBoolean(KEY_TAB_BADGE, value).apply()
        _state.update { it.copy(tabBadge = value) }
    }

    fun updateMiuixGlass(value: Boolean) {
        prefs.edit().putBoolean(KEY_MIUIX_GLASS, value).apply()
        _state.update { it.copy(miuixGlass = value) }
    }

    fun updateMd3DarkMode(value: Md3DarkMode) {
        prefs.edit().putString(KEY_MD3_DARK_MODE, value.name).apply()
        _state.update { it.copy(md3DarkMode = value) }
    }

    fun updateMd3DynamicColor(value: Boolean) {
        prefs.edit().putBoolean(KEY_MD3_DYNAMIC_COLOR, value).apply()
        _state.update { it.copy(md3DynamicColor = value) }
    }

    fun updateMd3PureBlack(value: Boolean) {
        prefs.edit().putBoolean(KEY_MD3_PURE_BLACK, value).apply()
        _state.update { it.copy(md3PureBlack = value) }
    }

    fun updateMd3SeedColor(value: Int) {
        prefs.edit().putInt(KEY_MD3_SEED_COLOR, value).apply()
        _state.update { it.copy(md3SeedColor = value) }
    }

    fun updateMd3PaletteStyle(value: Md3PaletteStyle) {
        prefs.edit().putString(KEY_MD3_PALETTE_STYLE, value.name).apply()
        _state.update { it.copy(md3PaletteStyle = value) }
    }

    fun updateMd3ColorSpec(value: Md3ColorSpec) {
        prefs.edit().putString(KEY_MD3_COLOR_SPEC, value.name).apply()
        _state.update { it.copy(md3ColorSpec = value) }
    }

    fun updateMd3HighContrast(value: Boolean) {
        prefs.edit().putBoolean(KEY_MD3_HIGH_CONTRAST, value).apply()
        _state.update { it.copy(md3HighContrast = value) }
    }

    companion object {
        private const val PREFS = "settings"
        private const val KEY_THEME = "app_theme"
        private const val KEY_GLASS = "mochi_glass"
        private const val KEY_GLASS_STYLE = "mochi_glass_style"
        private const val KEY_BLUR = "mochi_blur"
        private const val KEY_TOP_BAR_STYLE = "mochi_top_bar_style"
        private const val KEY_TAB_BADGE = "mochi_tab_badge"
        private const val KEY_MIUIX_GLASS = "miuix_glass"
        private const val KEY_MD3_DARK_MODE = "md3_dark_mode"
        private const val KEY_MD3_DYNAMIC_COLOR = "md3_dynamic_color"
        private const val KEY_MD3_PURE_BLACK = "md3_pure_black"
        private const val KEY_MD3_SEED_COLOR = "md3_seed_color"
        private const val KEY_MD3_PALETTE_STYLE = "md3_palette_style"
        private const val KEY_MD3_COLOR_SPEC = "md3_color_spec"
        private const val KEY_MD3_HIGH_CONTRAST = "md3_high_contrast"
        private const val KEY_MD3_LEGACY_PRESET = "md3_color_preset"

        @Volatile
        private var instance: AppearanceSettings? = null

        fun get(context: Context): AppearanceSettings =
            instance ?: synchronized(this) {
                instance ?: AppearanceSettings(
                    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                ).also { instance = it }
            }

        internal fun resetForTests() {
            instance = null
        }

        private fun readState(prefs: SharedPreferences): AppearanceState =
            AppearanceState(
                theme = AppTheme.from(prefs.getString(KEY_THEME, null)),
                glass = prefs.getBoolean(KEY_GLASS, false),
                glassStyle = GlassStyle.from(prefs.getString(KEY_GLASS_STYLE, null)),
                topBarStyle =
                    TopBarStyle.from(prefs.getString(KEY_TOP_BAR_STYLE, null))
                        ?: if (prefs.getBoolean(KEY_BLUR, true)) TopBarStyle.Frosted else TopBarStyle.SolidFade,
                tabBadge = prefs.getBoolean(KEY_TAB_BADGE, true),
                miuixGlass = prefs.getBoolean(KEY_MIUIX_GLASS, false),
                md3DarkMode = Md3DarkMode.from(prefs.getString(KEY_MD3_DARK_MODE, null)),
                md3DynamicColor = prefs.getBoolean(KEY_MD3_DYNAMIC_COLOR, true),
                md3PureBlack = prefs.getBoolean(KEY_MD3_PURE_BLACK, false),
                md3SeedColor =
                    if (prefs.contains(KEY_MD3_SEED_COLOR)) {
                        prefs.getInt(KEY_MD3_SEED_COLOR, MD3_FALLBACK_SEED_COLOR)
                    } else {
                        legacyPresetSeed(prefs.getString(KEY_MD3_LEGACY_PRESET, null)) ?: MD3_FALLBACK_SEED_COLOR
                    },
                md3PaletteStyle = Md3PaletteStyle.from(prefs.getString(KEY_MD3_PALETTE_STYLE, null)),
                md3ColorSpec = Md3ColorSpec.from(prefs.getString(KEY_MD3_COLOR_SPEC, null)),
                md3HighContrast = prefs.getBoolean(KEY_MD3_HIGH_CONTRAST, false),
            )

        private fun legacyPresetSeed(raw: String?): Int? =
            when (raw) {
                "Ocean" -> 0xFF00506E.toInt()
                "Sakura" -> 0xFF984061.toInt()
                "Forest" -> 0xFF2C6A45.toInt()
                "Lavender" -> 0xFF6750A4.toInt()
                "Amber" -> 0xFF8C5000.toInt()
                else -> null
            }
    }
}

package me.aqnya.nekosu.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.data.AppearanceSettings
import me.aqnya.nekosu.data.AppearanceState
import me.aqnya.nekosu.data.GlassStyle
import me.aqnya.nekosu.data.Md3ColorSpec
import me.aqnya.nekosu.data.Md3DarkMode
import me.aqnya.nekosu.data.Md3PaletteStyle
import me.aqnya.nekosu.data.TopBarStyle

class ThemeViewModel(
    context: Context,
) : ViewModel() {
    private val settings = AppearanceSettings.get(context.applicationContext)
    val state: StateFlow<AppearanceState> = settings.state

    fun setTheme(theme: AppTheme) {
        settings.updateTheme(theme)
    }

    fun setGlass(enabled: Boolean) {
        settings.updateGlass(enabled)
    }

    fun setGlassStyle(style: GlassStyle) {
        settings.updateGlassStyle(style)
    }

    fun setTopBarStyle(style: TopBarStyle) {
        settings.updateTopBarStyle(style)
    }

    fun setMiuixGlass(enabled: Boolean) {
        settings.updateMiuixGlass(enabled)
    }

    fun setMd3DarkMode(mode: Md3DarkMode) {
        settings.updateMd3DarkMode(mode)
    }

    fun setMd3DynamicColor(enabled: Boolean) {
        settings.updateMd3DynamicColor(enabled)
    }

    fun setMd3PureBlack(enabled: Boolean) {
        settings.updateMd3PureBlack(enabled)
    }

    fun setMd3SeedColor(color: Int) {
        settings.updateMd3SeedColor(color)
    }

    fun setMd3PaletteStyle(style: Md3PaletteStyle) {
        settings.updateMd3PaletteStyle(style)
    }

    fun setMd3ColorSpec(spec: Md3ColorSpec) {
        settings.updateMd3ColorSpec(spec)
    }

    fun setMd3HighContrast(enabled: Boolean) {
        settings.updateMd3HighContrast(enabled)
    }
}

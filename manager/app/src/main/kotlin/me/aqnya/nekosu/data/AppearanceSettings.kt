package me.aqnya.nekosu.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class GlassStyle {
    Regular,
    Thick,
    ;

    companion object {
        fun from(raw: String?): GlassStyle = entries.firstOrNull { it.name == raw } ?: Regular
    }
}

class AppearanceSettings private constructor(
    private val prefs: SharedPreferences,
) {
    var glass by mutableStateOf(prefs.getBoolean(KEY_GLASS, false))
        private set

    var glassStyle by mutableStateOf(GlassStyle.from(prefs.getString(KEY_GLASS_STYLE, null)))
        private set

    var blurEffects by mutableStateOf(prefs.getBoolean(KEY_BLUR, true))
        private set

    var tabBadge by mutableStateOf(prefs.getBoolean(KEY_TAB_BADGE, true))
        private set

    fun updateGlass(value: Boolean) {
        glass = value
        prefs.edit().putBoolean(KEY_GLASS, value).apply()
    }

    fun updateGlassStyle(value: GlassStyle) {
        glassStyle = value
        prefs.edit().putString(KEY_GLASS_STYLE, value.name).apply()
    }

    fun updateBlurEffects(value: Boolean) {
        blurEffects = value
        prefs.edit().putBoolean(KEY_BLUR, value).apply()
    }

    fun updateTabBadge(value: Boolean) {
        tabBadge = value
        prefs.edit().putBoolean(KEY_TAB_BADGE, value).apply()
    }

    companion object {
        private const val PREFS = "settings"
        private const val KEY_GLASS = "mochi_glass"
        private const val KEY_GLASS_STYLE = "mochi_glass_style"
        private const val KEY_BLUR = "mochi_blur"
        private const val KEY_TAB_BADGE = "mochi_tab_badge"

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
    }
}

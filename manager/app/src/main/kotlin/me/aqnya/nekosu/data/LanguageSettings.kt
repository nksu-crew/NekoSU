package me.aqnya.nekosu.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

enum class AppLanguage(
    val tag: String?,
) {
    System(null),
    Chinese("zh-CN"),
    English("en"),
    ;

    companion object {
        fun from(raw: String?): AppLanguage = entries.firstOrNull { it.name == raw } ?: System
    }
}

class LanguageSettings private constructor(
    private val prefs: SharedPreferences,
) {
    var language by mutableStateOf(AppLanguage.from(prefs.getString(KEY_LANGUAGE, null)))
        private set

    fun update(value: AppLanguage) {
        if (language == value) return
        language = value
        prefs.edit().putString(KEY_LANGUAGE, value.name).apply()
    }

    companion object {
        private const val PREFS = "settings"
        private const val KEY_LANGUAGE = "app_language"

        private val systemLocale: Locale = Locale.getDefault()

        @Volatile
        private var instance: LanguageSettings? = null

        fun get(context: Context): LanguageSettings =
            instance ?: synchronized(this) {
                instance ?: LanguageSettings(
                    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                ).also { instance = it }
            }

        internal fun resetForTests() {
            instance = null
        }

        internal fun stored(context: Context): AppLanguage =
            AppLanguage.from(
                context
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_LANGUAGE, null),
            )

        fun localize(context: Context): Context {
            val tag = stored(context).tag
            if (tag == null) {
                Locale.setDefault(systemLocale)
                return context
            }
            val locale = Locale.forLanguageTag(tag)
            Locale.setDefault(locale)
            val config =
                Configuration(context.resources.configuration).apply {
                    setLocale(locale)
                    setLocales(LocaleList(locale))
                }
            return context.createConfigurationContext(config)
        }
    }
}

package me.aqnya.nekosu.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.LocaleList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class AppLanguage(
    val tag: String?,
    // Android only matches resources for valid BCP 47 locales; zh-nya is not one.
    val localeTag: String? = tag,
) {
    System(null),
    Chinese("zh-CN"),
    ChineseCat("zh-nya", "zh-NY"),
    English("en"),
    ;

    companion object {
        fun from(raw: String?): AppLanguage = entries.firstOrNull { it.name == raw } ?: Chinese
    }
}

/** Language preference backed by [SharedPreferences] and exposed as a [StateFlow]. */
class LanguageSettings private constructor(
    private val prefs: SharedPreferences,
) {
    private val _language = MutableStateFlow(AppLanguage.from(prefs.getString(KEY_LANGUAGE, null)))
    val languageFlow: StateFlow<AppLanguage> = _language.asStateFlow()

    val language: AppLanguage get() = _language.value

    fun update(value: AppLanguage) {
        if (_language.value == value) return
        prefs.edit().putString(KEY_LANGUAGE, value.name).apply()
        _language.value = value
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
            val tag = stored(context).localeTag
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

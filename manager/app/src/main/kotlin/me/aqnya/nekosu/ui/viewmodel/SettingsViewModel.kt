package me.aqnya.nekosu.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.aqnya.nekosu.data.AppLanguage
import me.aqnya.nekosu.data.AppearanceSettings
import me.aqnya.nekosu.data.AppearanceState
import me.aqnya.nekosu.data.LanguageSettings
import me.aqnya.nekosu.data.LogAction
import me.aqnya.nekosu.data.LogExportCoordinator
import me.aqnya.nekosu.data.LogExportState
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.data.NekoStatusRepository

data class SettingsUiState(
    val appearance: AppearanceState = AppearanceState(),
    val language: AppLanguage = AppLanguage.Chinese,
    val status: NekoStatus = NekoStatus(),
    val exportState: LogExportState = LogExportState.Idle,
)

class SettingsViewModel(
    context: Context,
) : ViewModel() {
    private val appContext = context.applicationContext
    private val appearance = AppearanceSettings.get(appContext)
    private val language = LanguageSettings.get(appContext)

    val state: StateFlow<SettingsUiState> =
        combine(
            appearance.state,
            language.languageFlow,
            NekoStatusRepository.state,
            LogExportCoordinator.stateFlow,
        ) { appearanceState, languageState, status, exportState ->
            SettingsUiState(
                appearance = appearanceState,
                language = languageState,
                status = status,
                exportState = exportState,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue =
                SettingsUiState(
                    appearance = appearance.state.value,
                    language = language.language,
                    status = NekoStatusRepository.state.value,
                    exportState = LogExportCoordinator.stateFlow.value,
                ),
        )

    fun setLanguage(language: AppLanguage) {
        this.language.update(language)
    }

    fun setTabBadge(enabled: Boolean) {
        appearance.updateTabBadge(enabled)
    }

    fun startLogExport(action: LogAction) {
        LogExportCoordinator.start(appContext, action)
    }

    fun confirmPartialExport() {
        LogExportCoordinator.confirm(appContext)
    }

    fun cancelPartialExport() {
        LogExportCoordinator.cancelPartial()
    }

    fun dismissExportNotice() {
        LogExportCoordinator.dismiss()
    }
}

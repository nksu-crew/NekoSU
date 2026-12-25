package me.aqnya.nekosu.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.ModuleActionSession
import me.aqnya.nekosu.data.ModuleEntry
import me.aqnya.nekosu.data.ModuleInstallSession
import me.aqnya.nekosu.data.ModuleRepository
import me.aqnya.nekosu.data.ModuleUpdateInfo
import me.aqnya.nekosu.data.ModuleUpdates
import me.aqnya.nekosu.data.StagedModule

sealed interface UpdatePhase {
    data object Idle : UpdatePhase

    data class Confirm(
        val module: ModuleEntry,
        val info: ModuleUpdateInfo,
    ) : UpdatePhase

    data class Downloading(
        val module: ModuleEntry,
        val progress: Float,
    ) : UpdatePhase

    data class Failed(
        val message: String,
    ) : UpdatePhase
}

sealed interface ImportPhase {
    data object Idle : ImportPhase

    data class Confirm(
        val items: List<StagedModule>,
    ) : ImportPhase

    data class Failed(
        val message: String,
    ) : ImportPhase
}

sealed interface ModuleEvent {
    data object OpenInstall : ModuleEvent

    data class OpenAction(
        val moduleId: String,
    ) : ModuleEvent
}

data class ModuleUiState(
    val modules: List<ModuleEntry> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val query: String = "",
    val actionFirst: Boolean = false,
    val enabledFirst: Boolean = false,
    val updates: Map<String, ModuleUpdateInfo> = emptyMap(),
    val updatePhase: UpdatePhase = UpdatePhase.Idle,
    val importPhase: ImportPhase = ImportPhase.Idle,
) {
    val visible: List<ModuleEntry>
        get() {
            val searching = query.isNotBlank()
            return modules
                .filter {
                    !searching ||
                        it.name.contains(query, ignoreCase = true) ||
                        it.id.contains(query, ignoreCase = true) ||
                        it.description.contains(query, ignoreCase = true)
                }.sortedWith(
                    when {
                        actionFirst -> compareByDescending<ModuleEntry> { it.hasAction }.thenByDescending { it.id }
                        enabledFirst -> compareByDescending<ModuleEntry> { it.enabled && !it.remove }
                        else -> compareBy { it.id }
                    },
                )
        }
}

class ModuleViewModel(
    context: Context,
    private val repository: ModuleRepository,
) : ViewModel() {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(ModuleUiState())
    val state: StateFlow<ModuleUiState> = _state.asStateFlow()

    private val eventsChannel = Channel<ModuleEvent>(Channel.BUFFERED)
    val events: Flow<ModuleEvent> = eventsChannel.receiveAsFlow()

    private var loadJob: Job? = null
    private var updateJob: Job? = null

    init {
        viewModelScope.launch {
            ModuleUpdates.updates.collect { updates ->
                _state.update { it.copy(updates = updates) }
            }
        }
        reload()
    }

    fun reload() {
        loadJob?.cancel()
        loadJob =
            viewModelScope.launch {
                try {
                    reloadNow()
                } catch (e: CancellationException) {
                    throw e
                }
            }
    }

    suspend fun reloadNow() {
        _state.update { it.copy(loading = true) }
        val loaded =
            try {
                repository.load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        val modules = loaded.orEmpty()
        _state.update { it.copy(modules = modules, failed = loaded == null, loading = false) }
        repository.refreshUpdates(modules)
    }

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun toggleActionFirst() {
        _state.update { it.copy(actionFirst = !it.actionFirst) }
    }

    fun toggleEnabledFirst() {
        _state.update { it.copy(enabledFirst = !it.enabledFirst) }
    }

    fun toggleEnabled(module: ModuleEntry) {
        viewModelScope.launch {
            if (repository.setEnabled(module.id, !module.enabled)) {
                reloadNow()
            }
        }
    }

    fun uninstall(module: ModuleEntry) {
        viewModelScope.launch {
            if (repository.uninstall(module.id)) {
                reloadNow()
            }
        }
    }

    fun runAction(module: ModuleEntry) {
        ModuleActionSession.start(module.id, module.name)
        eventsChannel.trySend(ModuleEvent.OpenAction(module.id))
    }

    fun undoUninstall(module: ModuleEntry) {
        viewModelScope.launch {
            if (repository.undoUninstall(module.id)) {
                reloadNow()
            }
        }
    }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val staged =
                try {
                    repository.importModules(appContext, uris)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    _state.update {
                        it.copy(
                            importPhase =
                                ImportPhase.Failed(
                                    e.message ?: appContext.getString(R.string.module_import_read_failed),
                                ),
                        )
                    }
                    return@launch
                }
            if (staged.size == 1) {
                beginInstall(staged)
            } else {
                _state.update { it.copy(importPhase = ImportPhase.Confirm(staged)) }
            }
        }
    }

    fun beginInstall(items: List<StagedModule>) {
        ModuleInstallSession.start(items)
        _state.update { it.copy(importPhase = ImportPhase.Idle) }
        eventsChannel.trySend(ModuleEvent.OpenInstall)
    }

    fun dismissImport() {
        _state.update { it.copy(importPhase = ImportPhase.Idle) }
    }

    fun confirmUpdate(
        module: ModuleEntry,
        info: ModuleUpdateInfo,
    ) {
        if (updateJob?.isActive == true) return
        _state.update { it.copy(updatePhase = UpdatePhase.Confirm(module, info)) }
    }

    fun downloadUpdate(
        module: ModuleEntry,
        info: ModuleUpdateInfo,
    ) {
        _state.update { it.copy(updatePhase = UpdatePhase.Downloading(module, 0f)) }
        updateJob =
            viewModelScope.launch {
                try {
                    val staged =
                        repository.downloadUpdate(appContext, module, info) { progress ->
                            _state.update { state ->
                                val phase = state.updatePhase
                                if (phase is UpdatePhase.Downloading && phase.module.id == module.id) {
                                    state.copy(updatePhase = UpdatePhase.Downloading(module, progress))
                                } else {
                                    state
                                }
                            }
                        }
                    _state.update { it.copy(updatePhase = UpdatePhase.Idle) }
                    ModuleInstallSession.start(listOf(staged))
                    eventsChannel.trySend(ModuleEvent.OpenInstall)
                } catch (e: CancellationException) {
                    _state.update { it.copy(updatePhase = UpdatePhase.Idle) }
                    throw e
                } catch (e: Throwable) {
                    _state.update {
                        it.copy(
                            updatePhase =
                                UpdatePhase.Failed(
                                    appContext.getString(
                                        R.string.module_update_download_failed,
                                        e.message ?: appContext.getString(R.string.error_network),
                                    ),
                                ),
                        )
                    }
                }
            }
    }

    fun cancelUpdate() {
        updateJob?.cancel()
        updateJob = null
        _state.update { it.copy(updatePhase = UpdatePhase.Idle) }
    }

    fun dismissUpdate() {
        _state.update { it.copy(updatePhase = UpdatePhase.Idle) }
    }
}

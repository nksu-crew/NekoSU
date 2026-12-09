package me.aqnya.nekosu.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object ModuleUpdates {
    private val _updates = MutableStateFlow<Map<String, ModuleUpdateInfo>>(emptyMap())

    val updates: StateFlow<Map<String, ModuleUpdateInfo>> = _updates

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile
    private var started = false

    fun refresh(modules: List<ModuleEntry>) {
        job?.cancel()
        started = true
        val snapshot = modules.toList()
        val ids = snapshot.mapTo(HashSet()) { it.id }
        _updates.update { current -> current.filterKeys { it in ids } }
        job = scope.launch { checkAll(snapshot) }
    }

    fun startOnce() {
        if (started) return
        started = true
        _updates.value = emptyMap()
        job =
            scope.launch {
                val modules = ModuleStore.load()
                if (modules == null) {
                    started = false
                    return@launch
                }
                checkAll(modules)
            }
    }

    private suspend fun checkAll(modules: List<ModuleEntry>) {
        coroutineScope {
            for (module in modules) {
                if (module.remove || (!module.hasUpdate && module.updateJson.isBlank())) {
                    _updates.update { it - module.id }
                    continue
                }
                launch {
                    val result = ModuleUpdate.check(module)
                    _updates.update { current ->
                        when (result) {
                            is ModuleUpdate.CheckResult.Available -> current + (module.id to result.info)
                            else -> current - module.id
                        }
                    }
                }
            }
        }
    }
}

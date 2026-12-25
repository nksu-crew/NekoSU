package me.aqnya.nekosu.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModuleActionState(
    val moduleId: String = "",
    val moduleName: String = "",
    val running: Boolean = false,
    val started: Boolean = false,
    val lines: List<String> = emptyList(),
    val exitCode: Int? = null,
    val error: String? = null,
) {
    val finished: Boolean get() = started && !running

    val text: String get() = lines.joinToString("\n")
}

object ModuleActionSession {
    private const val MAX_LINES = 1500

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(ModuleActionState())
    val state: StateFlow<ModuleActionState> = _state.asStateFlow()

    private var job: Job? = null

    fun start(
        moduleId: String,
        moduleName: String,
    ) {
        if (job?.isActive == true) return
        _state.value =
            ModuleActionState(
                moduleId = moduleId,
                moduleName = moduleName,
                running = true,
                started = true,
            )
        job =
            scope.launch {
                try {
                    val result = ModuleStore.runActionStreaming(moduleId, ::append)
                    _state.update { state ->
                        state.copy(
                            running = false,
                            exitCode = result.exitCode,
                            lines = if (state.lines.isEmpty() && result.output.isNotEmpty()) result.output.lines() else state.lines,
                        )
                    }
                } catch (e: CancellationException) {
                    _state.update { it.copy(running = false) }
                    throw e
                } catch (e: Throwable) {
                    _state.update {
                        it.copy(
                            running = false,
                            error = e.message ?: "Action failed",
                        )
                    }
                }
            }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false) }
    }

    fun dismiss() {
        if (job?.isActive == true) return
        _state.value = ModuleActionState()
    }

    private fun append(raw: String) {
        _state.update { state ->
            val next =
                if (state.lines.size >= MAX_LINES) {
                    state.lines.subList(state.lines.size - MAX_LINES + 1, state.lines.size) + raw
                } else {
                    state.lines + raw
                }
            state.copy(lines = next)
        }
    }
}

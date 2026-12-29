package me.aqnya.nekosu.data.installer

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object InitBootInstallSession {
    data class State(
        val running: Boolean = false,
        val done: Boolean = false,
        val success: Boolean? = null,
        val log: String = "",
        val result: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun startImage(
        context: Context,
        imageUri: Uri?,
        koName: String?,
        koUri: Uri?,
        auto: Boolean,
        targetInactive: Boolean = false,
    ) {
        start(context.applicationContext) { app, log ->
            InitBootInstaller.installImage(app, imageUri, koName, koUri, log, auto, targetInactive)
        }
    }

    private fun start(
        app: Context,
        action: suspend (Context, (String) -> Unit) -> String,
    ) {
        if (_state.value.running) return
        _state.value = State(running = true)
        scope.launch {
            val log = StringBuilder()
            val emit: (String) -> Unit = { line ->
                log.append(line).append('\n')
                _state.value = _state.value.copy(log = log.toString())
            }
            runCatching { action(app, emit) }
                .onSuccess { result ->
                    _state.value =
                        _state.value.copy(
                            running = false,
                            done = true,
                            success = true,
                            log = log.toString(),
                            result = result,
                        )
                }.onFailure { error ->
                    val message = error.message ?: error::class.java.simpleName
                    emit("ERROR: $message")
                    _state.value =
                        _state.value.copy(
                            running = false,
                            done = true,
                            success = false,
                            log = log.toString(),
                            result = null,
                        )
                }
        }
    }

    fun dismiss() {
        if (_state.value.running) return
        _state.value = State()
    }
}

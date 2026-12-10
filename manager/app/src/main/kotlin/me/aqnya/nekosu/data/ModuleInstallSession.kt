package me.aqnya.nekosu.data

import android.util.Log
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
import me.aqnya.nekosu.data.registry.InstallOutcome
import me.aqnya.nekosu.data.registry.ModuleInstaller
import java.io.File

data class InstallState(
    val items: List<StagedModule> = emptyList(),
    val index: Int = 0,
    val running: Boolean = false,
    val started: Boolean = false,
    val cancelled: Boolean = false,
    val lines: List<String> = emptyList(),
    val success: Int = 0,
    val failures: List<String> = emptyList(),
    val needsReboot: Boolean = false,
) {
    val current: StagedModule? get() = items.getOrNull(index)

    val finished: Boolean get() = started && !running

    val failed: Boolean get() = cancelled || failures.isNotEmpty() || (finished && success == 0)

    val text: String get() = lines.joinToString("\n")
}

object ModuleInstallSession {
    private const val TAG = "NekoSU/Install"

    private const val MAX_LINES = 1500

    private const val CLEAR = "\u001b[H\u001b[J"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(InstallState())
    val state: StateFlow<InstallState> = _state.asStateFlow()

    private var job: Job? = null
    private var shell: StreamingShell? = null

    var installer: suspend (File, (StreamingShell) -> Unit, (String) -> Unit) -> InstallOutcome =
        { file, onStart, onLine -> ModuleInstaller.installStreaming(file, onStart, onLine) }

    var rebootRequired: suspend (File) -> Boolean = { ModuleInstaller.needsReboot(it) }

    fun start(items: List<StagedModule>) {
        if (items.isEmpty()) return
        if (job?.isActive == true) return
        shell = null
        _state.value = InstallState(items = items, running = true, started = true)
        job =
            scope.launch {
                var success = 0
                var reboot = false
                val failures = mutableListOf<String>()
                try {
                    items.forEachIndexed { index, item ->
                        _state.update { it.copy(index = index) }
                        append(">>> Installing ${item.displayName} (${index + 1}/${items.size})")
                        val outcome =
                            try {
                                installer(item.file, { shell = it }, ::append)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                InstallOutcome.Failure(e.message ?: "Install failed")
                            }
                        when (outcome) {
                            is InstallOutcome.Success -> {
                                success++
                                if (!reboot) {
                                    reboot =
                                        runCatching { rebootRequired(item.file) }.getOrElse {
                                            true
                                        }
                                }
                                append("[Done] ${item.displayName}")
                            }

                            is InstallOutcome.Failure -> {
                                failures += "${item.displayName}: ${outcome.message}"
                                append("[Failed] ${item.displayName}: ${outcome.message}")
                            }
                        }
                        _state.update { it.copy(success = success, failures = failures.toList(), needsReboot = reboot) }
                    }
                } catch (e: CancellationException) {
                    append("[Cancelled] Installation interrupted")
                    _state.update { it.copy(cancelled = true) }
                    throw e
                } finally {
                    shell = null
                    _state.update { it.copy(running = false) }
                }
            }
    }

    fun reboot() {
        scope.launch {
            try {
                val result = RootShell.exec("svc power reboot || reboot")
                Log.w(TAG, "reboot command returned exit=${result.exitCode}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "reboot failed", e)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        shell = null
    }

    fun dismiss() {
        if (job?.isActive == true) return
        _state.value = InstallState()
    }

    private fun append(raw: String) {
        var line = raw
        if (line.startsWith(CLEAR)) {
            _state.update { it.copy(lines = emptyList()) }
            line = line.removePrefix(CLEAR)
            if (line.isEmpty()) return
        }
        _state.update { state ->
            val next =
                if (state.lines.size >= MAX_LINES) {
                    state.lines.subList(state.lines.size - MAX_LINES + 1, state.lines.size) + line
                } else {
                    state.lines + line
                }
            state.copy(lines = next)
        }
    }
}

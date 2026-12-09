package me.aqnya.nekosu.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.aqnya.nekosu.neko.NekoKernel

enum class NcoreImage {
    Present,

    Missing,

    Unknown,
}

data class NekoStatus(
    val kernelVersion: String? = null,
    val ncore: NcoreImage = NcoreImage.Unknown,
    val moduleCount: Int? = null,
    val checked: Boolean = false,
) {
    enum class Phase {
        Checking,

        Active,

        Detached,

        Absent,
    }

    val phase: Phase
        get() =
            when {
                !checked -> Phase.Checking
                kernelVersion != null -> Phase.Active
                ncore == NcoreImage.Present -> Phase.Detached
                else -> Phase.Absent
            }
}

object NekoStatusRepository : PreloadRepository(tag = "NekoSU/Status", timeoutMs = 3_000L) {
    private const val TAG = "NekoSU/Status"

    const val NCORE_PATH = "/data/adb/ncore"

    private val _state = MutableStateFlow(NekoStatus())
    val state: StateFlow<NekoStatus> = _state

    override suspend fun onPreload(appContext: Context) {
        refresh(appContext)
    }

    override fun onTimeout(appContext: Context) {
        _state.value = NekoStatus(checked = true)
    }

    suspend fun refresh(context: Context) {
        val app = context.applicationContext

        val version =
            withContext(Dispatchers.IO) {
                runCatching { NekoKernel.version() }
                    .onFailure { Log.w(TAG, "read kernel version failed", it) }
                    .getOrNull()
            }
        val image = probeNcore()
        val modules = if (version != null) ModuleStore.load().orEmpty().size else null

        _state.value =
            NekoStatus(
                kernelVersion = version,
                ncore = image,
                moduleCount = modules,
                checked = true,
            )
        Log.i(TAG, "refresh done kernel=${version ?: "unavailable"} ncore=$image modules=${modules ?: "unknown"}")
    }

    private suspend fun probeNcore(): NcoreImage =
        withContext(Dispatchers.IO) {
            val result =
                runCatching {
                    RootShell.exec("test -x $NCORE_PATH && echo present || echo missing", 20L)
                }.getOrNull() ?: return@withContext NcoreImage.Unknown
            classifyNcore(result.output)
        }

    internal fun classifyNcore(output: String): NcoreImage =
        when {
            output.contains("present") -> NcoreImage.Present
            output.contains("missing") -> NcoreImage.Missing
            else -> NcoreImage.Unknown
        }
}

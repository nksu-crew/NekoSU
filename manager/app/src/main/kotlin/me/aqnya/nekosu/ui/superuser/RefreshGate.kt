package me.aqnya.nekosu.ui.superuser

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val RefreshMinDurationMs = 350L

internal const val RefreshTimeoutMs = 15_000L

internal suspend fun runRefresh(
    minDurationMs: Long = RefreshMinDurationMs,
    timeoutMs: Long = RefreshTimeoutMs,
    load: suspend () -> Unit,
) {
    try {
        withTimeoutOrNull(timeoutMs) {
            coroutineScope {
                launch { load() }
                launch { delay(minDurationMs) }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
    }
}

package me.aqnya.nekosu.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

abstract class PreloadRepository(
    private val tag: String,
    private val timeoutMs: Long = 3_000L,
) {
    @Volatile
    private var preloaded = false

    fun preload(
        context: Context,
        force: Boolean = false,
    ) {
        if (!force && preloaded) return
        val appContext = context.applicationContext
        runBlocking {
            try {
                withTimeout(timeoutMs) {
                    withContext(Dispatchers.IO) {
                        onPreload(appContext)
                    }
                }
                preloaded = true
            } catch (_: TimeoutCancellationException) {
                Log.w(tag, "preload timed out timeout=${timeoutMs}ms")
                onTimeout(appContext)
            } catch (e: Exception) {
                Log.w(tag, "preload failed", e)
            }
        }
    }

    fun resetPreload() {
        preloaded = false
    }

    protected abstract suspend fun onPreload(appContext: Context)

    protected open fun onTimeout(appContext: Context) {}
}

package me.aqnya.nekosu.data

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.aqnya.nekosu.neko.NekoKernel
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

private const val TAG = "NekoSU/Shell"

data class RootShellResult(
    val exitCode: Int,
    val output: String,
)

class RootUnavailableException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

class ShellTimeoutException(
    message: String,
) : Exception(message)

object RootShell {
    private const val MAX_OUTPUT_CHARS = 4 * 1024 * 1024

    private val SU_CANDIDATES = listOf("/system/bin/su", "su")

    suspend fun exec(
        command: String,
        timeoutSeconds: Long = 60L,
    ): RootShellResult {
        var last: Throwable? = null
        for (su in SU_CANDIDATES) {
            val result =
                try {
                    run(listOf(su, "-c", command), timeoutSeconds)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    last = e
                    continue
                }
            if (result.exitCode == 127 && result.output.contains("not found")) {
                last = IOException("$su not found")
                continue
            }
            return result
        }
        throw RootUnavailableException("Could not run su: ${last?.message}", last)
    }

    suspend fun execStreaming(
        command: String,
        timeoutSeconds: Long = 120L,
        onStart: (StreamingShell) -> Unit = {},
        onLine: (String) -> Unit,
    ): RootShellResult {
        var last: Throwable? = null
        for (su in SU_CANDIDATES) {
            val result =
                try {
                    runStreaming(listOf(su, "-c", command), timeoutSeconds, onStart, onLine)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    last = e
                    continue
                }
            if (result.exitCode == 127 && result.output.contains("not found")) {
                last = IOException("$su not found")
                continue
            }
            return result
        }
        throw RootUnavailableException("Could not run su: ${last?.message}", last)
    }

    suspend fun execAsUser(
        command: String,
        timeoutSeconds: Long = 60L,
    ): RootShellResult = run(listOf("sh", "-c", command), timeoutSeconds)

    fun openSuReadStream(command: String): InputStream? {
        for (su in SU_CANDIDATES) {
            val process =
                try {
                    ProcessBuilder(listOf(su, "-c", command)).start()
                } catch (e: IOException) {
                    continue
                }
            val exited = runCatching { process.exitValue() }.getOrNull()
            if (exited != null && exited != 0) {
                process.destroy()
                continue
            }
            Thread({
                try {
                    // Read stderr to EOF and discard it, so a full pipe never blocks su.
                    process.errorStream.use { stream ->
                        val buffer = ByteArray(8 * 1024)
                        while (stream.read(buffer) >= 0) {
                            // discard
                        }
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "drain stderr failed", e)
                }
            }, "nekosu-su-stderr").apply { isDaemon = true }.start()
            return process.inputStream
        }
        return null
    }

    suspend fun isRootAvailable(timeoutSeconds: Long = 30L): Boolean {
        val viaKernel = withContext(Dispatchers.IO) { NekoKernel.available }
        if (viaKernel) return true
        return try {
            exec("id -u", timeoutSeconds).output.trim() == "0"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            false
        }
    }

    private suspend fun run(
        argv: List<String>,
        timeoutSeconds: Long,
    ): RootShellResult =
        withContext(Dispatchers.IO) {
            val process =
                try {
                    ProcessBuilder(argv).redirectErrorStream(true).start()
                } catch (e: IOException) {
                    throw RootUnavailableException("Could not run ${argv.firstOrNull()}: ${e.message}", e)
                }
            val output = StringBuilder()
            val readerThread =
                Thread({
                    val buffer = ByteArray(8 * 1024)
                    try {
                        process.inputStream.use { input ->
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (output.length < MAX_OUTPUT_CHARS) {
                                    output.append(String(buffer, 0, count, Charsets.UTF_8))
                                }
                            }
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "read output failed", e)
                    }
                }, "nekosu-shell-reader").apply { isDaemon = true }
            readerThread.start()

            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(500)
                val cmd = argv.joinToString(" ")
                Log.w(TAG, "command timed out timeout=${timeoutSeconds}s cmd=${cmd.take(120)}")
                throw ShellTimeoutException("Command timed out (${timeoutSeconds}s): ${cmd.take(60)}")
            }
            readerThread.join(1_000)
            val result = RootShellResult(process.exitValue(), output.toString().trim())
            Log.d(
                TAG,
                "command finished exit=${result.exitCode} outChars=${result.output.length} " +
                    "cmd=${argv.joinToString(" ").take(120)}",
            )
            result
        }

    private suspend fun runStreaming(
        argv: List<String>,
        timeoutSeconds: Long,
        onStart: (StreamingShell) -> Unit,
        onLine: (String) -> Unit,
    ): RootShellResult =
        withContext(Dispatchers.IO) {
            val process =
                try {
                    ProcessBuilder(argv).redirectErrorStream(true).start()
                } catch (e: IOException) {
                    throw RootUnavailableException("Could not run ${argv.firstOrNull()}: ${e.message}", e)
                }

            val output = StringBuilder()
            val readerThread =
                Thread({
                    try {
                        process.inputStream.bufferedReader().use { reader ->
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (output.length < MAX_OUTPUT_CHARS) output.append(line).append('\n')
                                try {
                                    onLine(line)
                                } catch (e: Throwable) {
                                    Log.w(TAG, "line callback failed", e)
                                }
                            }
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "read output failed", e)
                    }
                }, "nekosu-shell-stream").apply { isDaemon = true }
            readerThread.start()

            try {
                onStart(StreamingShell(process))
            } catch (e: Throwable) {
                Log.w(TAG, "start callback failed", e)
            }

            val deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(timeoutSeconds)
            try {
                while (!process.waitFor(200, TimeUnit.MILLISECONDS)) {
                    currentCoroutineContext().ensureActive()
                    if (System.currentTimeMillis() > deadline) {
                        process.destroyForcibly()
                        readerThread.join(500)
                        throw ShellTimeoutException("Command timed out (${timeoutSeconds}s): ${argv.lastOrNull()?.take(60)}")
                    }
                }
            } catch (e: CancellationException) {
                process.destroyForcibly()
                throw e
            }

            readerThread.join(1_000)
            RootShellResult(process.exitValue(), output.toString().trim())
        }
}

class StreamingShell internal constructor(
    private val process: Process,
) {
    fun send(line: String): Boolean =
        try {
            val stream = process.outputStream
            stream.write((line + "\n").toByteArray(Charsets.UTF_8))
            stream.flush()
            true
        } catch (e: IOException) {
            Log.w(TAG, "write stdin failed", e)
            false
        }
}

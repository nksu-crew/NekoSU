package me.aqnya.nekosu.ui.webui

import android.util.Log
import me.aqnya.nekosu.neko.NekoNative
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

internal object WebShell {
    private const val TAG = "NekoSU/WebUI"

    private const val MAX_BYTES = 64 * 1024 * 1024

    private val SU_CANDIDATES = listOf("/system/bin/su", "su")

    data class Result(
        val code: Int,
        val output: String,
    ) {
        val ok: Boolean get() = code == 0
    }

    data class Output(
        val code: Int,
        val stdout: String,
        val stderr: String,
    )

    fun exec(cmd: String): Result {
        val (code, bytes) = run(listOf("-c", withPath(cmd)), mergeStderr = true, timeoutSeconds = 0)
        return Result(code, String(bytes, Charsets.UTF_8))
    }

    fun execSplit(cmd: String): Output {
        val process =
            start(listOf("-c", withPath(cmd)), mergeStderr = false)
                ?: return Output(-1, "", "root shell unavailable")
        return runCatching {
            val stdout = StringBuilder()
            val stderr = StringBuilder()
            val outThread = drain(process.inputStream) { stdout.append(it).append('\n') }
            val errThread = drain(process.errorStream) { stderr.append(it).append('\n') }
            outThread.start()
            errThread.start()
            val code = process.waitFor()
            outThread.join(2000)
            errThread.join(2000)
            Output(code, stdout.toString(), stderr.toString())
        }.getOrElse {
            Output(-1, "", it.message.orEmpty())
        }
    }

    fun execStreamingSplit(
        cmd: String,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Int {
        val process =
            start(listOf("-c", withPath(cmd)), mergeStderr = false)
                ?: run {
                    onStderr("root shell unavailable")
                    return -1
                }
        return runCatching {
            val outThread = drain(process.inputStream, onStdout)
            val errThread = drain(process.errorStream, onStderr)
            outThread.start()
            errThread.start()
            val code = process.waitFor()
            outThread.join(2000)
            errThread.join(2000)
            code
        }.getOrElse {
            onStderr(it.message.orEmpty())
            -1
        }
    }

    fun readFileBytes(path: String): ByteArray? = NekoNative.readRootFile(path)

    private fun start(
        args: List<String>,
        mergeStderr: Boolean,
    ): Process? {
        for (su in SU_CANDIDATES) {
            val process =
                try {
                    ProcessBuilder(listOf(su) + args).redirectErrorStream(mergeStderr).start()
                } catch (e: Exception) {
                    continue
                }
            val exited = runCatching { process.exitValue() }.getOrNull()
            if (exited != null && exited != 0) {
                try {
                    process.destroy()
                } catch (e: Exception) {
                    Log.w(TAG, "destroy failed su=$su", e)
                }
                continue
            }
            return process
        }
        Log.w(TAG, "no su candidate cmd=${args.lastOrNull()?.take(80)}")
        return null
    }

    private fun run(
        args: List<String>,
        mergeStderr: Boolean,
        timeoutSeconds: Long,
    ): Pair<Int, ByteArray> {
        val process = start(args, mergeStderr) ?: return -1 to ByteArray(0)
        return runCatching {
            val sink = ByteArrayOutputStream()
            val reader =
                Thread({
                    try {
                        process.inputStream.use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (sink.size() < MAX_BYTES) sink.write(buffer, 0, count)
                            }
                        }
                    } catch (_: Exception) {
                        // The process ended or was killed; whatever reached the sink is still returned.
                    }
                }, "nekosu-webui-read").apply { isDaemon = true }
            reader.start()

            val finished =
                if (timeoutSeconds > 0) {
                    process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
                } else {
                    process.waitFor()
                    true
                }
            if (!finished) {
                process.destroyForcibly()
                reader.join(2000)
                return@runCatching -1 to sink.toByteArray()
            }
            reader.join(2000)
            process.exitValue() to sink.toByteArray()
        }.getOrElse { -1 to ByteArray(0) }
    }

    private fun drain(
        input: java.io.InputStream,
        onLine: (String) -> Unit,
    ): Thread =
        Thread({
            try {
                input.bufferedReader().useLines { lines -> lines.forEach(onLine) }
            } catch (_: Exception) {
                // The stream closed under us; lines delivered so far are already reported.
            }
        }, "nekosu-webui-drain").apply { isDaemon = true }

    private fun withPath(cmd: String): String = "PATH=/sbin:/system/sbin:/system/bin:/system/xbin; export PATH; $cmd"
}

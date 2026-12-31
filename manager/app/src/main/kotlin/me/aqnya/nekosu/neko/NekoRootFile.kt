package me.aqnya.nekosu.neko

import android.util.Log
import com.sun.jna.Native
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicReference

object NekoRootFile {
    private const val TAG = "NekoSU/RootFile"
    private const val MAX_BYTES = 32 * 1024 * 1024
    private const val CHUNK_SIZE = 64 * 1024

    fun read(path: String): ByteArray? = readOnRootThread(path)?.takeIf { it.isNotEmpty() }

    // Linux credentials are per-thread and bionic's setresuid is a raw syscall;
    // each read uses a fresh thread so root credentials die when it exits.
    private fun readOnRootThread(path: String): ByteArray? {
        val result = AtomicReference<ByteArray?>()
        val worker =
            Thread({
                try {
                    result.set(readAsRoot(path))
                } catch (t: Throwable) {
                    Log.w(TAG, "root read failed: $path", t)
                }
            }, "nekosu-root-read")
        worker.isDaemon = true
        worker.start()
        try {
            worker.join()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.w(TAG, "root read interrupted: $path", e)
            return null
        }
        return result.get()
    }

    private fun readAsRoot(path: String): ByteArray? {
        if (nekoLibC.setresuid(0, 0, 0) != 0) {
            Log.w(TAG, "setresuid failed: errno=${Native.getLastError()}")
            return null
        }
        val uid = nekoLibC.getuid()
        if (uid != 0) {
            Log.w(TAG, "root read rejected: uid=$uid")
            return null
        }

        val file = File(path)
        if (!file.isFile) {
            Log.w(TAG, "not a regular file: $path")
            return null
        }
        val length = file.length()
        if (length > MAX_BYTES) {
            Log.w(TAG, "file too large: $path ($length bytes)")
            return null
        }

        FileInputStream(file).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(CHUNK_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (out.size() + count > MAX_BYTES) {
                    Log.w(TAG, "file grew beyond limit: $path")
                    return null
                }
                out.write(buffer, 0, count)
            }
            return out.toByteArray()
        }
    }
}

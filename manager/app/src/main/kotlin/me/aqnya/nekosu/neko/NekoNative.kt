package me.aqnya.nekosu.neko

import android.util.Log

object NekoNative {
    private const val TAG = "NekoSU/Native"

    val loaded: Boolean =
        runCatching { System.loadLibrary("neko") }
            .onFailure { Log.w(TAG, "load libneko.so failed", it) }
            .isSuccess

    @JvmStatic
    private external fun nativeReadRootFile(path: String): ByteArray?

    @JvmStatic
    private external fun nativePatchInitBoot(
        imagePath: String,
        modulePath: String,
        initPath: String,
        outputPath: String,
    ): String?

    fun readRootFile(path: String): ByteArray? = call { nativeReadRootFile(path) }?.takeIf { it.isNotEmpty() }

    fun patchInitBoot(
        imagePath: String,
        modulePath: String,
        initPath: String,
        outputPath: String,
    ): String? =
        call {
            nativePatchInitBoot(imagePath, modulePath, initPath, outputPath)
        }?.takeIf { it.isNotEmpty() }

    private inline fun <T> call(block: () -> T): T? {
        if (!loaded) return null
        return runCatching(block)
            .onFailure { Log.w(TAG, "JNI call failed", it) }
            .getOrNull()
    }
}

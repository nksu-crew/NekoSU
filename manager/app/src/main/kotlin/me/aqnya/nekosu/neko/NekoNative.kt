package me.aqnya.nekosu.neko

import android.util.Log

object NekoNative {
    private const val TAG = "NekoSU/Native"

    val loaded: Boolean =
        runCatching { System.loadLibrary("neko") }
            .onFailure { Log.w(TAG, "load libneko.so failed", it) }
            .isSuccess

    @JvmStatic
    private external fun nativeVersion(): String?

    @JvmStatic
    private external fun nativeAvailable(): Boolean

    @JvmStatic
    private external fun nativeRemoveProfile(uid: Int): Int

    @JvmStatic
    private external fun nativeListProfiles(): String?

    @JvmStatic
    private external fun nativeSetProfile(
        uid: Int,
        caps: Long,
        domain: String,
        ns: Int,
        rootUid: Int,
    ): Int

    @JvmStatic
    private external fun nativeFeatureList(): String?

    @JvmStatic
    private external fun nativeFeatureGet(id: Int): Long

    @JvmStatic
    private external fun nativeFeatureSet(
        id: Int,
        value: Long,
    ): Int

    @JvmStatic
    private external fun nativeReadRootFile(path: String): ByteArray?

    @JvmStatic
    private external fun nativePatchInitBoot(
        imagePath: String,
        modulePath: String,
        initPath: String,
        outputPath: String,
    ): String?

    fun version(): String? = call { nativeVersion() }

    fun available(): Boolean = call { nativeAvailable() } ?: false

    fun removeProfile(uid: Int): Boolean = call { nativeRemoveProfile(uid) } == 0

    fun listProfiles(): String? = call { nativeListProfiles() }

    fun setProfile(
        uid: Int,
        caps: Long,
        domain: String,
        ns: Int,
        rootUid: Int,
    ): Boolean = call { nativeSetProfile(uid, caps, domain, ns, rootUid) } == 0

    fun featureList(): String? = call { nativeFeatureList() }

    fun featureGet(id: Int): Long? = call { nativeFeatureGet(id) }?.takeIf { it >= 0 }

    fun featureSet(
        id: Int,
        value: Long,
    ): Boolean = call { nativeFeatureSet(id, value) } == 0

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

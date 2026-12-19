package me.aqnya.nekosu.data.installer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import me.aqnya.nekosu.data.RootShell
import java.io.File

object NcoreBoot {
    const val NCORE_DIR = "/data/adb/nksu"
    const val BOOT_PATH = "/data/adb/ncore"

    private const val TAG = "NekoSU/NcoreBoot"
    private const val PREFS_NAME = "ncore_boot"
    private const val KEY_INSTALLED_VERSION = "installed_version"
    private const val NCORE_LIB_NAME = "libncore.so"
    private const val SU_ASSET_NAME = "nksu-su"
    private const val SU_PAYLOAD_NAME = SU_ASSET_NAME
    private const val SU_PAYLOAD_PATH = "$NCORE_DIR/bin/$SU_PAYLOAD_NAME"
    private const val SU_INSTALL_PATH = "/data/adb/nksu-su"
    private const val SU_CACHE_PATH = SU_PAYLOAD_PATH

    internal fun bundledNcorePath(context: Context): File = File(context.applicationInfo.nativeLibraryDir, NCORE_LIB_NAME)
    internal fun bundledSuPath(context: Context): File = File(context.cacheDir, SU_ASSET_NAME)

    private fun extractSuAsset(context: Context, destination: File): Boolean =
        runCatching {
            context.assets.open(SU_ASSET_NAME).use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            check(destination.setExecutable(true, true)) { "cannot mark ${destination.absolutePath} executable" }
            true
        }.getOrElse { error ->
            Log.w(TAG, "standalone su asset extraction failed", error)
            false
        }

    internal fun shouldInstall(
        cachedVersion: Long,
        runningVersion: Long,
    ): Boolean = runningVersion == 0L || cachedVersion != runningVersion

    internal fun installCommand(ncorePath: String): String = "${quote(ncorePath)} install"

    suspend fun install(context: Context): Boolean {
        val app = context.applicationContext
        val ncore = bundledNcorePath(app)
        if (!ncore.exists()) {
            Log.w(TAG, "bundled ncore missing: ${ncore.absolutePath}")
            return false
        }

        val su = bundledSuPath(app)
        if (!extractSuAsset(app, su)) return false

        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val version = appVersionCode(app)
        val cached = prefs.getLong(KEY_INSTALLED_VERSION, -1L)
        val suReady =
            runCatching {
                RootShell.exec("test -x ${quote(SU_INSTALL_PATH)}").exitCode == 0
            }.getOrDefault(false)
        if (!shouldInstall(cached, version) && suReady) return true

        val ok =
            try {
                val stage = "mkdir -p ${quote(NCORE_DIR + "/bin")} && cp ${quote(su.absolutePath)} ${quote(SU_CACHE_PATH)} && chmod 755 ${quote(SU_CACHE_PATH)}"
                if (RootShell.exec(stage).exitCode != 0) {
                    false
                } else {
                    val installed = RootShell.exec(installCommand(ncore.absolutePath)).exitCode == 0
                    val copied = RootShell.exec("test -x ${quote(SU_INSTALL_PATH)}").exitCode == 0
                    installed && copied
                }
            } catch (e: Exception) {
                Log.w(TAG, "ncore/su install failed", e)
                false
            }
        if (ok && version != 0L) {
            prefs.edit().putLong(KEY_INSTALLED_VERSION, version).apply()
        }
        Log.i(TAG, "ncore install cached=$cached version=$version ok=$ok")
        return ok
    }

    internal fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun appVersionCode(context: Context): Long {
        val pm = context.packageManager
        val info =
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(context.packageName, 0)
                }
            }.getOrNull() ?: return 0L
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }
}

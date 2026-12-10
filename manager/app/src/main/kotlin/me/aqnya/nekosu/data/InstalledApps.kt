package me.aqnya.nekosu.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

data class InstalledApp(
    val packageName: String,
    val label: String,
    val uid: Int,
    val userId: Int,
    val isSystem: Boolean,
    val hasLauncher: Boolean,
    val installTime: Long,
    val enabled: Boolean,
    val sharedUserId: String? = null,
    val sharedLabel: String? = null,
)

object InstalledAppsRepository {
    private const val TAG = "NekoSU/InstalledApps"

    private val _apps = MutableStateFlow<List<InstalledApp>?>(null)

    val apps: StateFlow<List<InstalledApp>?> = _apps

    private val loadLock = Mutex()

    suspend fun preload(context: Context) {
        if (_apps.value != null) return
        if (AppListAccess.supportsRuntimeRequest(context) && !AppListAccess.isGranted(context)) return
        refresh(context)
    }

    suspend fun refresh(context: Context): List<InstalledApp> =
        loadLock.withLock {
            val loaded =
                try {
                    query(context)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "load installed apps failed", e)
                    null
                }
            when {
                loaded != null -> _apps.value = loaded
                _apps.value == null -> _apps.value = emptyList()
            }
            loaded ?: _apps.value.orEmpty()
        }

    private suspend fun query(context: Context): List<InstalledApp> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val self = context.packageName
            val launcherPackages = launcherPackages(pm)
            val collator = Collator.getInstance(Locale.CHINA)
            installedPackages(pm)
                .asSequence()
                .mapNotNull { info -> info.applicationInfo?.let { info to it } }
                .filter { (_, ai) -> ai.packageName != self }
                .filter { (_, ai) -> ai.enabled && !isArchived(ai) }
                .map { (info, ai) ->
                    InstalledApp(
                        packageName = ai.packageName,
                        label = labelOf(pm, ai),
                        uid = ai.uid,
                        userId = userIdOf(ai.uid),
                        isSystem = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0,
                        hasLauncher = ai.packageName in launcherPackages,
                        installTime = info.firstInstallTime,
                        enabled = ai.enabled,
                        sharedUserId = info.sharedUserId,
                        sharedLabel = sharedLabelOf(pm, info, ai),
                    )
                }.toList()
                .sortedWith { a, b -> collator.compare(a.label, b.label) }
        }

    private fun installedPackages(pm: PackageManager): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }

    private fun launcherPackages(pm: PackageManager): Set<String> =
        runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, 0)
                }
            resolved.mapNotNull { it.activityInfo?.packageName }.toSet()
        }.getOrDefault(emptySet())

    private fun labelOf(
        pm: PackageManager,
        ai: ApplicationInfo,
    ): String =
        runCatching { pm.getApplicationLabel(ai).toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: ai.packageName

    private fun userIdOf(uid: Int): Int = uid / 100_000

    private fun sharedLabelOf(
        pm: PackageManager,
        info: PackageInfo,
        ai: ApplicationInfo,
    ): String? {
        val resId = info.sharedUserLabel
        if (resId == 0) return null
        return runCatching { pm.getText(ai.packageName, resId, ai)?.toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    @Suppress("NewApi")
    private fun isArchived(ai: ApplicationInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 35) runCatching { ai.isArchived }.getOrDefault(false) else false
}

object AppIcons {
    private const val ICON_PX = 144

    private val cache =
        object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ): Int = value.width * value.height * 4
        }

    fun cached(packageName: String): ImageBitmap? = cache.get(packageName)

    suspend fun load(
        context: Context,
        packageName: String,
    ): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toImageBitmap(ICON_PX)
            }.getOrNull()?.also { cache.put(packageName, it) }
        }
    }

    private fun Drawable.toImageBitmap(sizePx: Int): ImageBitmap {
        val original = bounds
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, sizePx, sizePx)
        draw(Canvas(bitmap))
        bounds = original
        return bitmap.asImageBitmap()
    }
}

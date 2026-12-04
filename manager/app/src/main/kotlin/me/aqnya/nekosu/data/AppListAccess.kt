package me.aqnya.nekosu.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

object AppListAccess {
    const val PERMISSION = "com.android.permission.GET_INSTALLED_APPS"

    private const val PERMISSION_PROVIDER = "com.lbe.security.miui"
    private const val PREFS = "app_list_access"
    private const val KEY_ASKED = "asked_runtime_permission"

    fun supportsRuntimeRequest(context: Context): Boolean =
        runCatching {
            val info = context.packageManager.getPermissionInfo(PERMISSION, 0)
            info != null && info.packageName == PERMISSION_PROVIDER
        }.getOrDefault(false)

    fun isGranted(context: Context): Boolean =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun shouldAskOnce(context: Context): Boolean {
        if (!supportsRuntimeRequest(context) || isGranted(context)) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ASKED, false)) return false
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        return true
    }

    fun looksRestricted(apps: List<InstalledApp>): Boolean = apps.none { !it.isSystem }

    fun isMiuiFamily(): Boolean {
        val brand = "${Build.BRAND} ${Build.MANUFACTURER}".lowercase()
        return listOf("xiaomi", "redmi", "poco").any { brand.contains(it) }
    }

    fun openPermissionSettings(context: Context): Boolean {
        val pkg = context.packageName
        val candidates =
            buildList {
                add(miuiPermissionIntent("com.miui.permcenter.permissions.PermissionsEditorActivity", pkg))
                add(miuiPermissionIntent("com.miui.permcenter.permissions.PkgAppPermissionsEditorActivity", pkg))
                add(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(Uri.fromParts("package", pkg, null)),
                )
                add(Intent(Settings.ACTION_SETTINGS))
            }

        for (intent in candidates) {
            val started =
                runCatching {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
            if (started) return true
        }
        return false
    }

    private fun miuiPermissionIntent(
        activity: String,
        pkg: String,
    ): Intent =
        Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            component = ComponentName("com.miui.securitycenter", activity)
            putExtra("extra_pkgname", pkg)
        }
}

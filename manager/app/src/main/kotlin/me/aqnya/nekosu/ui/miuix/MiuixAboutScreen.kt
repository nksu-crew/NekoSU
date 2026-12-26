package me.aqnya.nekosu.ui.miuix

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import top.yukonga.miuix.kmp.preference.ArrowPreference

private const val REPOSITORY_URL = "https://github.com/nksu-crew/NekoSU"

private const val TAG = "NekoSU/About"

@Composable
fun MiuixAboutScreen(
    onBack: () -> Unit,
    onOpenOpenSource: () -> Unit,
) {
    val context = LocalContext.current
    val versionName = remember(context) { managerVersion(context) }
    val unknown = stringResource(R.string.about_unknown_version)

    MiuixPage(title = stringResource(R.string.about), onBack = onBack) {
        item(key = "information") {
            MiuixSection(title = stringResource(R.string.about_information)) {
                ArrowPreference(
                    title = stringResource(R.string.home_manager_version),
                    summary = versionName ?: unknown,
                )
                ArrowPreference(
                    title = stringResource(R.string.about_license),
                    summary = stringResource(R.string.about_license_value),
                )
            }
        }
        item(key = "project") {
            MiuixSection(title = stringResource(R.string.about_project)) {
                ArrowPreference(
                    title = stringResource(R.string.about_repository),
                    summary = stringResource(R.string.about_repository_summary),
                    onClick = { openUrl(context, REPOSITORY_URL) },
                )
                ArrowPreference(
                    title = stringResource(R.string.about_open_source),
                    summary = stringResource(R.string.about_open_source_summary),
                    onClick = onOpenOpenSource,
                )
            }
        }
    }
}

private fun managerVersion(context: Context): String? =
    runCatching {
        val pm = context.packageManager
        val info =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
        info.versionName
    }.getOrNull()?.takeIf { it.isNotBlank() }

private fun openUrl(
    context: Context,
    url: String,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Log.w(TAG, "cannot open $url", e)
    }
}

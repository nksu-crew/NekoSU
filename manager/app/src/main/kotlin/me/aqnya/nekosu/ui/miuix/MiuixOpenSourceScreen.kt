package me.aqnya.nekosu.ui.miuix

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.common.openSourceLicenses
import top.yukonga.miuix.kmp.preference.ArrowPreference

private const val TAG = "NekoSU/OpenSource"

@Composable
fun MiuixOpenSourceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    MiuixPage(title = stringResource(R.string.about_open_source), onBack = onBack) {
        item(key = "licenses") {
            MiuixSection(title = stringResource(R.string.about_open_source)) {
                openSourceLicenses.forEach { item ->
                    ArrowPreference(
                        title = item.name,
                        summary = "${item.author} · ${item.license}",
                        onClick = { openLicenseUrl(context, item.url) },
                    )
                }
            }
        }
    }
}

private fun openLicenseUrl(
    context: Context,
    url: String,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Log.w(TAG, "cannot open $url", e)
    }
}

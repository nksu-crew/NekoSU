package me.aqnya.nekosu.ui.miuix

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.AboutViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference

private const val REPOSITORY_URL = "https://github.com/nksu-crew/NekoSU"

private const val TAG = "NekoSU/About"

@Composable
fun MiuixAboutScreen(
    onBack: () -> Unit,
    onOpenOpenSource: () -> Unit,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<AboutViewModel> { AboutViewModel(it) }
    val versionName by viewModel.versionName.collectAsState()
    val unknown = stringResource(R.string.about_unknown_version)

    MiuixPage(title = stringResource(R.string.about), onBack = onBack) {
        item(key = "information") {
            MiuixSection(title = stringResource(R.string.about_information)) {
                BasicComponent(
                    title = stringResource(R.string.home_manager_version),
                    summary = versionName ?: unknown,
                )
                BasicComponent(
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

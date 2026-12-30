package me.aqnya.nekosu.ui.miuix

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.AboutViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val REPOSITORY_URL = "https://github.com/nksu-crew/NekoSU"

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

    MiuixPage(title = stringResource(R.string.about), onBack = onBack, expandable = false) {
        item(key = "identity") {
            val name = stringResource(R.string.app_name)
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MiuixAppIcon(context.packageName, name, 88.dp)
                Text(name, modifier = Modifier.padding(top = 12.dp, bottom = 5.dp), fontSize = 35.sp, fontWeight = FontWeight.Bold)
                Text(versionName ?: unknown, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
        item(key = "information") {
            MiuixSection {
                BasicComponent(
                    title = stringResource(R.string.about_license),
                    summary = stringResource(R.string.about_license_value),
                )
            }
        }
        item(key = "project") {
            MiuixSection {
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

internal fun openUrl(
    context: Context,
    url: String,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Log.w(TAG, "cannot open $url", e)
    }
}

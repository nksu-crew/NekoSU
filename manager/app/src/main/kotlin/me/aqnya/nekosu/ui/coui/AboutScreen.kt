package me.aqnya.nekosu.ui.coui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.AutoAwesome
import androidx.compose.material.icons.twotone.Code
import androidx.compose.material.icons.twotone.Description
import androidx.compose.material.icons.twotone.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.AboutViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private const val REPOSITORY_URL = "https://github.com/nksu-crew/NekoSU"
private const val TAG = "NekoSU/About"

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onOpenOpenSource: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<AboutViewModel> { AboutViewModel(it) }
    val versionName by viewModel.versionName.collectAsState()
    val unknown = stringResource(R.string.about_unknown_version)

    CouiPage(
        title = stringResource(R.string.about),
        modifier = modifier,
        onBack = onBack,
    ) {
        item(key = "information") {
            CouiSection(header = stringResource(R.string.about_information)) {
                item {
                    CouiActionRow(
                        title = stringResource(R.string.home_manager_version),
                        value = versionName ?: unknown,
                        icon = Icons.TwoTone.Info,
                        onClick = {},
                    )
                }
                item {
                    CouiActionRow(
                        title = stringResource(R.string.about_license),
                        value = stringResource(R.string.about_license_value),
                        icon = Icons.TwoTone.Description,
                        onClick = {},
                    )
                }
            }
        }
        item(key = "project") {
            CouiSection(header = stringResource(R.string.about_project)) {
                item {
                    CouiArrowRow(
                        title = stringResource(R.string.about_repository),
                        summary = stringResource(R.string.about_repository_summary),
                        icon = Icons.TwoTone.Code,
                        onClick = { openUrl(context, REPOSITORY_URL) },
                    )
                }
                item {
                    CouiArrowRow(
                        title = stringResource(R.string.about_open_source),
                        summary = stringResource(R.string.about_open_source_summary),
                        icon = Icons.TwoTone.AutoAwesome,
                        onClick = onOpenOpenSource,
                    )
                }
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

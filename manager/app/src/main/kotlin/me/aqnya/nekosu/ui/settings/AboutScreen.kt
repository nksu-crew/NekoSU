package me.aqnya.nekosu.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.mochi.Tile
import me.aqnya.nekosu.ui.mochi.TileColors
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

private const val REPOSITORY_URL = "https://github.com/nksu-crew/NekoSU"

private const val TAG = "NekoSU/About"

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onOpenOpenSource: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val versionName = remember(context) { managerVersion(context) }
    val unknown = stringResource(R.string.about_unknown_version)

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.about),
        modifier = modifier,
        navigationIcon = { MochiBackButton(onClick = onBack) },
    ) {
        item(key = "information") {
            MochiListSection(header = stringResource(R.string.about_information)) {
                MochiListRow(
                    stringResource(R.string.home_manager_version),
                    value = versionName ?: unknown,
                    leading = { Tile("information-circle", TileColors.Blue) },
                )
                MochiListRow(
                    stringResource(R.string.about_license),
                    value = stringResource(R.string.about_license_value),
                    leading = { Tile("document-text", TileColors.Gray) },
                )
            }
        }

        item(key = "project") {
            MochiListSection(header = stringResource(R.string.about_project)) {
                MochiListRow(
                    stringResource(R.string.about_repository),
                    subtitle = stringResource(R.string.about_repository_summary),
                    leading = { Tile("code-slash", TileColors.Indigo) },
                    chevron = true,
                    onClick = { openUrl(context, REPOSITORY_URL) },
                )
                MochiListRow(
                    stringResource(R.string.about_open_source),
                    subtitle = stringResource(R.string.about_open_source_summary),
                    leading = { Tile("sparkles", TileColors.Green) },
                    chevron = true,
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

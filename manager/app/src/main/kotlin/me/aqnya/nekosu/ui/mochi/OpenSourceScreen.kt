package me.aqnya.nekosu.ui.mochi

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.common.openSourceLicenses
import me.aqnya.nekosu.ui.common.openUrl
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

private const val TAG = "NekoSU/OpenSource"

@Composable
fun OpenSourceScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.about_open_source),
        modifier = modifier,
        navigationIcon = { MochiBackButton(onClick = onBack) },
    ) {
        item(key = "licenses") {
            MochiListSection(header = stringResource(R.string.about_open_source)) {
                openSourceLicenses.forEach { item ->
                    MochiListRow(
                        item.name,
                        subtitle = "${item.author} · ${item.license}",
                        chevron = true,
                        onClick = { openUrl(context, item.url) },
                    )
                }
            }
        }
    }
}

package me.aqnya.nekosu.ui.coui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Description
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.common.openSourceLicenses

private const val TAG = "NekoSU/OpenSource"

@Composable
fun OpenSourceScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    CouiPage(
        title = stringResource(R.string.about_open_source),
        modifier = modifier,
        onBack = onBack,
    ) {
        item(key = "licenses") {
            PreferenceCategory(stringResource(R.string.about_open_source))
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    openSourceLicenses.forEach { item ->
                        item(key = item.name) {
                            CouiArrowRow(
                                title = item.name,
                                summary = "${item.author} · ${item.license}",
                                icon = Icons.TwoTone.Description,
                                onClick = { openLicenseUrl(context, item.url) },
                            )
                        }
                    }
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

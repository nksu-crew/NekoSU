package me.aqnya.nekosu.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

private const val TAG = "NekoSU/OpenSource"

private data class LicenseItem(
    val name: String,
    val author: String,
    val license: String,
    val url: String,
)

private val LICENSES =
    listOf(
        LicenseItem("Jetpack Compose", "Google", "Apache-2.0", "https://developer.android.com/jetpack/compose"),
        LicenseItem("Material 3", "Google", "Apache-2.0", "https://m3.material.io/"),
        LicenseItem("Kotlin", "JetBrains", "Apache-2.0", "https://kotlinlang.org/"),
        LicenseItem("Mochi Compose", "feice11", "MIT", "https://github.com/feice11/mochi-compose"),
        LicenseItem("AndroidX WebKit", "Google", "Apache-2.0", "https://developer.android.com/reference/androidx/webkit/package-summary"),
        LicenseItem("Kotlin Coroutines", "JetBrains", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    )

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
                LICENSES.forEach { item ->
                    MochiListRow(
                        item.name,
                        subtitle = "${item.author} · ${item.license}",
                        chevron = true,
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

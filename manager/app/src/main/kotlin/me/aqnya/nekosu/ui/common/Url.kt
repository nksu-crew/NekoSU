package me.aqnya.nekosu.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

private const val TAG = "openUrl"

fun openUrl(
    context: Context,
    url: String,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Log.w(TAG, "cannot open $url", e)
    }
}

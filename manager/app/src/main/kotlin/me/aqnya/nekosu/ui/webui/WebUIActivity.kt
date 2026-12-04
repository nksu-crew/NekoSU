package me.aqnya.nekosu.ui.webui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import me.aqnya.nekosu.data.LanguageSettings
import me.aqnya.nekosu.ui.theme.NekoSUTheme

class WebUIActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LanguageSettings.localize(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val moduleId = intent.getStringExtra(EXTRA_ID) ?: intent.data?.getQueryParameter("id")
        if (moduleId.isNullOrBlank()) {
            finish()
            return
        }
        setContent {
            NekoSUTheme {
                WebUIScreen(moduleId = moduleId, onExit = { finish() })
            }
        }
    }

    companion object {
        const val EXTRA_ID = "id"

        fun intent(
            context: Context,
            moduleId: String,
        ): Intent =
            Intent(context, WebUIActivity::class.java)
                .putExtra(EXTRA_ID, moduleId)
                .setData(Uri.parse("nksu://webui?id=$moduleId"))
    }
}

fun webUiIntent(
    context: Context,
    moduleId: String,
): Intent = WebUIActivity.intent(context, moduleId)

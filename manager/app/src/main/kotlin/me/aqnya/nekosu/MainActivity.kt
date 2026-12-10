package me.aqnya.nekosu

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.aqnya.nekosu.data.DeviceInfoRepository
import me.aqnya.nekosu.data.InstalledAppsRepository
import me.aqnya.nekosu.data.LanguageSettings
import me.aqnya.nekosu.data.NekoStatusRepository
import me.aqnya.nekosu.data.ProfileTrimmer
import me.aqnya.nekosu.data.SuProfileStore
import me.aqnya.nekosu.data.installer.NcoreBoot
import me.aqnya.nekosu.ui.MochiRoot
import me.aqnya.nekosu.ui.theme.NekoSUTheme

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LanguageSettings.localize(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        DeviceInfoRepository.preload(applicationContext)
        NekoStatusRepository.preload(applicationContext)
        SuProfileStore.preload(applicationContext)

        lifecycleScope.launch(Dispatchers.IO) {
            InstalledAppsRepository.preload(this@MainActivity)
            NcoreBoot.install(applicationContext)
            ProfileTrimmer.trim(applicationContext)
        }
        setContent {
            NekoSUTheme {
                MochiRoot()
            }
        }
    }
}

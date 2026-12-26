package me.aqnya.nekosu.ui.miuix

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.Reboot
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixRebootMenu() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pm = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager? }
    val targets =
        remember {
            @Suppress("DEPRECATION")
            Reboot.targets(pm?.isRebootingUserspaceSupported == true)
        }

    MiuixMenuButton(
        icon = MiuixIcons.Symbol.Refresh.toImageVector(),
        contentDescription = stringResource(R.string.reboot_menu_title),
        tint = MiuixTheme.colorScheme.onSurface,
    ) { dismiss ->
        targets.forEach { target ->
            GlassPopupItem(
                text = stringResource(target.labelRes),
                onClick = {
                    dismiss()
                    scope.launch { Reboot.perform(target) }
                },
            )
        }
    }
}

package me.aqnya.nekosu.ui.miuix

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.Reboot
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixRebootMenu() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    val pm = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager? }
    val targets =
        remember {
            @Suppress("DEPRECATION")
            Reboot.targets(pm?.isRebootingUserspaceSupported == true)
        }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                contentDescription = stringResource(R.string.reboot_menu_title),
                tint = MiuixTheme.colorScheme.onSurface,
            )
        }
        MiuixOptionMenu(show = expanded, onDismissRequest = { expanded = false }) {
            targets.forEachIndexed { index, target ->
                DropdownImpl(
                    text = stringResource(target.labelRes),
                    optionSize = targets.size,
                    isSelected = false,
                    index = index,
                    onSelectedIndexChange = {
                        expanded = false
                        scope.launch { Reboot.perform(target) }
                    },
                )
            }
        }
    }
}

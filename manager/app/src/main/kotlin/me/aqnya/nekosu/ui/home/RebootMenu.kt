package me.aqnya.nekosu.ui.home

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.Reboot
import me.aqnya.nekosu.data.RebootTarget
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.icons.MochiIonicon

@Composable
fun RebootMenu() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rebootLabel = stringResource(R.string.reboot_menu_title)
    var expanded by remember { mutableStateOf(false) }
    val pm = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager? }
    val targets =
        remember {
            @Suppress("DEPRECATION")
            Reboot.targets(pm?.isRebootingUserspaceSupported == true)
        }
    val items =
        remember(targets) {
            targets.map { MochiItem(context.getString(it.labelRes)) }.toImmutableList()
        }
    MochiBarIconDropdown(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        items = items,
        onItemClick = { index ->
            expanded = false
            scope.launch { Reboot.perform(targets[index]) }
        },
        navId = "home.reboot",
        contentKey = "power",
    ) {
        Box(
            Modifier.semantics { contentDescription = rebootLabel },
        ) {
            MochiIonicon("power")
        }
    }
}

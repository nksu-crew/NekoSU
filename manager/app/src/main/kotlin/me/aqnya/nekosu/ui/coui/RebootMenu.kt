package me.aqnya.nekosu.ui.coui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.PowerSettingsNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.menu.OverlayIconDropdownMenu
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.RebootViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
fun CouiRebootMenu() {
    val context = LocalContext.current
    val viewModel = appViewModel<RebootViewModel> { RebootViewModel(it) }
    val rebootLabel = stringResource(R.string.reboot_menu_title)
    val entry =
        remember(viewModel.targets) {
            DropdownEntry(
                viewModel.targets.mapIndexed { index, target ->
                    DropdownItem(
                        text = context.getString(target.labelRes),
                        onClick = { viewModel.perform(index) },
                    )
                },
            )
        }
    OverlayIconDropdownMenu(entry = entry) {
        Icon(
            imageVector = Icons.TwoTone.PowerSettingsNew,
            contentDescription = rebootLabel,
            modifier = Modifier.semantics { contentDescription = rebootLabel },
        )
    }
}

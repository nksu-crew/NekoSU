package me.aqnya.nekosu.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.RebootViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector

@Composable
fun MiuixRebootMenu() {
    val viewModel = appViewModel<RebootViewModel> { RebootViewModel(it) }
    MiuixMenuButton(
        icon = MiuixIcons.Symbol.Refresh.toImageVector(),
        contentDescription = stringResource(R.string.reboot_menu_title),
    ) { dismiss ->
        viewModel.targets.forEachIndexed { index, target ->
            GlassPopupItem(
                text = stringResource(target.labelRes),
                onClick = {
                    dismiss()
                    viewModel.perform(index)
                },
            )
        }
    }
}

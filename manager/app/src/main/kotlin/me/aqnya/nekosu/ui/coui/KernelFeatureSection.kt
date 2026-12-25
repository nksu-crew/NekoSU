package me.aqnya.nekosu.ui.coui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Layers
import androidx.compose.material.icons.twotone.Tune
import androidx.compose.material.icons.twotone.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.KernelFeature
import me.aqnya.nekosu.ui.viewmodel.KernelFeatureViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
fun CouiKernelFeatureSection() {
    val viewModel = appViewModel<KernelFeatureViewModel> { KernelFeatureViewModel() }
    val state by viewModel.state.collectAsState()

    if (state.features.isEmpty()) return

    state.features.forEach { feature ->
        CouiSwitchRow(
            title = feature.label(),
            summary = feature.summary(),
            checked = feature.enabled,
            onCheckedChange = { checked -> viewModel.setEnabled(feature.id, checked) },
            icon = feature.icon(),
            enabled = !state.busy,
        )
    }
}

@Composable
private fun KernelFeature.Info.label(): String =
    when (id) {
        KernelFeature.SELINUX_HIDE -> stringResource(R.string.settings_selinux_hide)
        KernelFeature.UMOUNT -> stringResource(R.string.settings_kernel_umount)
        else -> name
    }

@Composable
private fun KernelFeature.Info.summary(): String? =
    when (id) {
        KernelFeature.SELINUX_HIDE -> stringResource(R.string.settings_selinux_hide_summary)
        KernelFeature.UMOUNT -> stringResource(R.string.settings_kernel_umount_summary)
        else -> null
    }

private fun KernelFeature.Info.icon(): ImageVector =
    when (id) {
        KernelFeature.SELINUX_HIDE -> Icons.TwoTone.VisibilityOff
        KernelFeature.UMOUNT -> Icons.TwoTone.Layers
        else -> Icons.TwoTone.Tune
    }

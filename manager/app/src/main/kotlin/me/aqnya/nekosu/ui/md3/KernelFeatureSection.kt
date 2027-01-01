package me.aqnya.nekosu.ui.md3

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.KernelFeature
import me.aqnya.nekosu.ui.viewmodel.KernelFeatureViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
internal fun Md3KernelFeatureSection() {
    val viewModel = appViewModel<KernelFeatureViewModel> { KernelFeatureViewModel() }
    val state by viewModel.state.collectAsState()
    val features = state.features
    if (features.isEmpty()) return

    val cs = MaterialTheme.colorScheme
    Md3GroupColumn {
        features.forEachIndexed { index, feature ->
            Md3GroupItem(index = index, count = features.size) {
                Md3PreferenceRow(
                    title = feature.md3Label(),
                    subtitle = feature.md3Summary(),
                    enabled = !state.busy,
                    leading = {
                        Icon(
                            imageVector = feature.md3Icon(),
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    trailing = {
                        Switch(
                            checked = feature.enabled,
                            onCheckedChange = { checked -> viewModel.setEnabled(feature.id, checked) },
                            enabled = !state.busy,
                        )
                    },
                    onClick = { viewModel.setEnabled(feature.id, !feature.enabled) },
                )
            }
        }
    }
}

@Composable
private fun KernelFeature.Info.md3Label(): String =
    when (id) {
        KernelFeature.SELINUX_HIDE -> stringResource(R.string.settings_selinux_hide)
        KernelFeature.UMOUNT -> stringResource(R.string.settings_kernel_umount)
        else -> name
    }

@Composable
private fun KernelFeature.Info.md3Summary(): String? =
    when (id) {
        KernelFeature.SELINUX_HIDE -> stringResource(R.string.settings_selinux_hide_summary)
        KernelFeature.UMOUNT -> stringResource(R.string.settings_kernel_umount_summary)
        else -> null
    }

private fun KernelFeature.Info.md3Icon() =
    when (id) {
        KernelFeature.SELINUX_HIDE -> Icons.TwoTone.VisibilityOff
        KernelFeature.UMOUNT -> Icons.TwoTone.Layers
        else -> Icons.TwoTone.Tune
    }

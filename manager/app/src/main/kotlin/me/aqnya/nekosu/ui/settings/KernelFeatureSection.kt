package me.aqnya.nekosu.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.KernelFeature
import me.aqnya.nekosu.ui.mochi.KsuSwitchRow
import me.aqnya.nekosu.ui.mochi.KsuTileColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun KernelFeatureSection() {
    val scope = rememberCoroutineScope()
    var features by remember { mutableStateOf<List<KernelFeature.Info>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    suspend fun reload() {
        features = withContext(Dispatchers.IO) { KernelFeature.list() }
    }
    LaunchedEffect(Unit) { reload() }

    if (features.isEmpty()) return

    features.forEach { feature ->
        KsuSwitchRow(
            feature.label(),
            feature.enabled,
            onCheckedChange = { checked ->
                scope.launch {
                    busy = true
                    val ok = withContext(Dispatchers.IO) { KernelFeature.set(feature.id, checked) }
                    busy = false
                    if (ok) reload()
                }
            },
            icon = feature.icon(),
            color = KsuTileColors.Green,
            subtitle = feature.summary(),
            enabled = !busy,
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

private fun KernelFeature.Info.icon(): String =
    when (id) {
        KernelFeature.SELINUX_HIDE -> "eye-off"
        KernelFeature.UMOUNT -> "layers"
        else -> "tune"
    }

package me.aqnya.nekosu.ui.miuix

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.PopupLayout

@Composable
internal fun MiuixBarButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    GlassIconButton(onClick = onClick, modifier = modifier) {
        Icon(icon, label, Modifier.size(28.dp), tint = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun MiuixMenuButton(
    icon: ImageVector,
    contentDescription: String,
    content: @Composable (dismiss: () -> Unit) -> Unit,
) {
    val open = remember { mutableStateOf(false) }
    val dismiss = remember { { open.value = false } }
    val backdrop = LocalMiuixBackdrop.current
    val bounds = remember { mutableStateOf(Rect.Zero) }
    Box {
        MiuixBarButton(
            icon = icon,
            label = contentDescription,
            modifier = Modifier.onGloballyPositioned { bounds.value = it.boundsInWindow() },
            onClick = { open.value = true },
        )
        PopupLayout(
            visible = open,
            enableWindowDim = false,
            enableBackHandler = false,
            enterTransition = EnterTransition.None,
            exitTransition = ExitTransition.None,
        ) {
            Box(Modifier.fillMaxSize()) {
                GlassDropdownPopup(
                    show = open.value,
                    onDismissRequest = dismiss,
                    anchorBounds = bounds.value,
                    backdrop = backdrop,
                ) { content(dismiss) }
            }
        }
    }
}

@Composable
internal fun MiuixDropdown(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val backdrop = LocalMiuixBackdrop.current
    GlassDropdownPreference(
        title = title,
        summary = summary,
        items = items,
        selectedIndex = selectedIndex,
        enabled = enabled,
        backdrop = backdrop,
        onSelectedIndexChange = onSelectedIndexChange,
    )
}

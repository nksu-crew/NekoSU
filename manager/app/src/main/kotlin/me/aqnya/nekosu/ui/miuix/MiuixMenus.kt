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
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.PopupLayout

@Composable
internal fun MiuixBarButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val content: @Composable () -> Unit = {
        Icon(icon, label, Modifier.size(24.dp), tint = MiuixTheme.colorScheme.onSurface)
    }
    if (LocalMiuixBackdrop.current == null) {
        IconButton(onClick = onClick, modifier = modifier, content = content)
    } else {
        GlassIconButton(onClick = onClick, modifier = modifier, content = content)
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
        if (backdrop == null) {
            OverlayListPopup(
                show = open.value,
                alignment = PopupPositionProvider.Align.End,
                onDismissRequest = dismiss,
            ) {
                ListPopupColumn { content(dismiss) }
            }
        } else {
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
    if (backdrop == null) {
        OverlayDropdownPreference(
            title = title,
            summary = summary,
            items = items,
            selectedIndex = selectedIndex,
            enabled = enabled,
            onSelectedIndexChange = onSelectedIndexChange,
        )
    } else {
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
}

package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val LocalMiuixMenus = staticCompositionLocalOf<MiuixMenuHostState?> { null }

private class MiuixMenuEntry(
    val menu: MiuixMenuState,
    val content: @Composable BoxScope.() -> Unit,
)

private class MiuixMenuHostState {
    val entries = mutableStateListOf<MiuixMenuEntry>()
    var latest by mutableStateOf<MiuixMenuState?>(null)
        private set

    fun open(menu: MiuixMenuState) {
        if (latest === menu) return
        latest?.dismiss()
        latest = menu
    }

    fun remove(entry: MiuixMenuEntry) {
        entries.remove(entry)
        if (latest === entry.menu) latest = null
    }
}

internal class MiuixMenuState(
    private val onOpen: (MiuixMenuState) -> Unit,
) {
    var isOpen by mutableStateOf(false)
        private set

    fun open() {
        onOpen(this)
        isOpen = true
    }

    fun dismiss() {
        isOpen = false
    }
}

@Composable
private fun rememberMiuixMenuState(): MiuixMenuState {
    val host = LocalMiuixMenus.current
    return remember(host) { MiuixMenuState { host?.open(it) } }
}

@Composable
internal fun MiuixMenuHost(content: @Composable () -> Unit) {
    val host = remember { MiuixMenuHostState() }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalMiuixMenus provides host, content = content)
        host.entries.forEach { entry ->
            key(entry) {
                if (entry.menu.isOpen) {
                    Box(Modifier.fillMaxSize().zIndex(1f)) { entry.content(this) }
                }
            }
        }
    }
}

@Composable
private fun MiuixMenuLayer(
    menu: MiuixMenuState,
    content: @Composable BoxScope.() -> Unit,
) {
    val host = LocalMiuixMenus.current
    if (host == null) {
        Box(content = content)
        return
    }
    val currentContent by rememberUpdatedState(content)
    val entry = remember(menu) { MiuixMenuEntry(menu) { currentContent() } }
    DisposableEffect(host, entry) {
        host.entries.add(entry)
        onDispose { host.remove(entry) }
    }
}

@Composable
internal fun MiuixMenuButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurface,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    val menu = rememberMiuixMenuState()
    val dismiss = remember(menu) { menu::dismiss }
    val bounds = remember { mutableStateOf(Rect.Zero) }
    val backdrop: Backdrop? = LocalMiuixBackdrop.current
    MiuixMenuLayer(menu) {
        GlassDropdownPopup(
            show = menu.isOpen,
            onDismissRequest = dismiss,
            anchorBounds = bounds.value,
            backdrop = backdrop,
        ) { content(dismiss) }
    }
    GlassIconButton(
        onClick = { if (menu.isOpen) menu.dismiss() else menu.open() },
        modifier = modifier.onGloballyPositioned { bounds.value = it.boundsInWindow() },
    ) {
        Icon(icon, contentDescription, Modifier.size(28.dp), tint = tint)
    }
}

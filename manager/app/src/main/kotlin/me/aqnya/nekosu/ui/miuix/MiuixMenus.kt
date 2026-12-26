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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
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
                Box(
                    modifier =
                        Modifier
                            .zIndex(if (host.latest === entry.menu) 1f else 0f)
                            .focusProperties { if (!entry.menu.isOpen) canFocus = false },
                    content = entry.content,
                )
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
        Box(Modifier.focusProperties { if (!menu.isOpen) canFocus = false }, content = content)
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
    val anchor = rememberGlassPopupAnchor()
    val menu = rememberMiuixMenuState()
    val dismiss = remember(menu) { menu::dismiss }
    val backdrop = LocalMiuixBackdrop.current
    MiuixMenuLayer(menu) {
        GlassTransformPopup(
            show = menu.isOpen,
            onDismissRequest = dismiss,
            anchor = anchor,
            backdrop = backdrop,
            anchorContent = { Icon(icon, null, Modifier.size(28.dp), tint = tint) },
        ) { content(dismiss) }
    }
    GlassIconButton(
        onClick = { if (menu.isOpen) menu.dismiss() else menu.open() },
        modifier = modifier.glassPopupAnchor(anchor, GlassTopAppBarDefaults.ButtonSize / 2, floating = true),
    ) {
        Icon(icon, contentDescription, Modifier.size(28.dp).glassPopupAnchorContent(anchor), tint = tint)
    }
}

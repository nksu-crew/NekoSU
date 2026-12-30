package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.ui.RouteGraphParams
import me.aqnya.nekosu.ui.common.RootTab
import me.aqnya.nekosu.ui.common.RootTabKey
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.common.rootTabsFor
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppSettings
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.OuterScreenApps
import top.yukonga.miuix.kmp.icon.symbol.PrivacySecurity
import top.yukonga.miuix.kmp.symbol.toImageVector

internal fun rootTabIcon(key: RootTabKey): ImageVector =
    when (key) {
        RootTabKey.Home -> MiuixIcons.Symbol.HomeScreen.toImageVector()
        RootTabKey.SuperUser -> MiuixIcons.Symbol.PrivacySecurity.toImageVector()
        RootTabKey.Module -> MiuixIcons.Symbol.OuterScreenApps.toImageVector()
        RootTabKey.Settings -> MiuixIcons.Symbol.AppSettings.toImageVector()
    }

@Composable
internal fun MiuixMainTabs(params: RouteGraphParams) {
    val tabs =
        remember(params.phase, params.grantedCount, params.moduleUpdateCount, params.showBadges) {
            rootTabsFor(
                params.phase,
                params.grantedCount,
                params.moduleUpdateCount,
                params.showBadges,
            )
        }
    var selectedKey by rememberSaveable { mutableStateOf(RootTabKey.Home) }
    val selected = tabs.firstOrNull { it.key == selectedKey } ?: tabs.last()
    LaunchedEffect(tabs) {
        if (tabs.none { it.key == selectedKey }) selectedKey = tabs.last().key
    }
    val hideKeyboard = rememberHideKeyboard()
    val pages = rememberSaveableStateHolder()
    val bottomBar: @Composable () -> Unit = {
        MiuixTabBar(tabs, selected) { key ->
            hideKeyboard()
            selectedKey = key
        }
    }
    CompositionLocalProvider(LocalMiuixBottomBar provides bottomBar) {
        pages.SaveableStateProvider(selected.key.name) {
            when (selected.key) {
                RootTabKey.Home -> MiuixHomeScreen(onOpenInstaller = params.onOpenInstaller)
                RootTabKey.SuperUser -> MiuixSuperUserScreen(onOpenApp = params.onOpenGroup)
                RootTabKey.Module ->
                    MiuixModuleScreen(
                        onOpenRepo = params.onOpenRepo,
                        onOpenInstall = params.onOpenInstall,
                        onOpenAction = params.onOpenModuleAction,
                        reloadEvents = params.moduleReloadEvents,
                    )
                RootTabKey.Settings ->
                    MiuixSettingsScreen(
                        onOpenTheme = params.onOpenTheme,
                        onOpenAbout = params.onOpenAbout,
                    )
            }
        }
    }
}

@Composable
private fun MiuixTabBar(
    tabs: List<RootTab>,
    selected: RootTab,
    onSelect: (RootTabKey) -> Unit,
) {
    val backdrop = LocalMiuixBackdrop.current
    if (backdrop == null) {
        NavigationBar {
            tabs.forEach { tab ->
                NavigationBarItem(
                    icon = rootTabIcon(tab.key),
                    label = stringResource(tab.labelRes),
                    badge = tabBadge(tab.badge),
                    selected = tab.key == selected.key,
                    onClick = { onSelect(tab.key) },
                )
            }
        }
    } else {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            GlassNavigationBar(
                items =
                    tabs.map { tab ->
                        GlassNavigationItem(
                            icon = rootTabIcon(tab.key),
                            label = stringResource(tab.labelRes),
                            badge = tabBadge(tab.badge),
                        )
                    },
                selectedIndex = tabs.indexOf(selected),
                onSelect = { onSelect(tabs[it].key) },
                backdrop = backdrop,
                modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 440.dp),
            )
        }
    }
}

private fun tabBadge(value: String?): (@Composable () -> Unit)? =
    if (value == null) null else {
        { Badge { Text(value) } }
    }

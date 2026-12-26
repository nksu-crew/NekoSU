package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.receiveAsFlow
import me.aqnya.nekosu.ui.RouteGraphParams
import me.aqnya.nekosu.ui.common.RootTab
import me.aqnya.nekosu.ui.common.RootTabKey
import me.aqnya.nekosu.ui.common.rootTabsFor
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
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
    var reloadKey by remember { mutableIntStateOf(0) }
    val selected = tabs.firstOrNull { it.key == selectedKey } ?: tabs.last()
    LaunchedEffect(tabs) {
        if (tabs.none { it.key == selectedKey }) selectedKey = tabs.last().key
    }
    LaunchedEffect(params.moduleReloadEvents) {
        params.moduleReloadEvents.receiveAsFlow().collect { reloadKey++ }
    }

    val context = LocalContext.current
    val backdrop = rememberMiuixBackdrop(context)

    Scaffold(
        bottomBar = {
            Box(Modifier.fillMaxWidth()) {
                GlassNavigationBar(
                    items =
                        tabs.map { tab ->
                            GlassNavigationItem(
                                icon = rootTabIcon(tab.key),
                                label = stringResource(tab.labelRes),
                                badge =
                                    tab.badge?.let { badge ->
                                        {
                                            Badge {
                                                Text(badge)
                                            }
                                        }
                                    },
                            )
                        },
                    selectedIndex = tabs.indexOf(selected),
                    onSelect = { index -> selectedKey = tabs[index].key },
                    backdrop = backdrop,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 24.dp)
                            .widthIn(max = 400.dp),
                )
            }
        },
    ) { padding ->
        CompositionLocalProvider(LocalMiuixBottomPadding provides padding.calculateBottomPadding()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            ) {
                when (selected.key) {
                    RootTabKey.Home -> {
                        MiuixHomeScreen(
                            functionalTabs = tabs.any { it.key == RootTabKey.SuperUser },
                            onOpenInstaller = params.onOpenInstaller,
                            onOpenTab = { key ->
                                if (tabs.any { it.key == key }) selectedKey = key
                            },
                        )
                    }

                    RootTabKey.SuperUser -> {
                        MiuixSuperUserScreen(onOpenApp = params.onOpenGroup)
                    }

                    RootTabKey.Module -> {
                        MiuixModuleScreen(
                            onOpenRepo = params.onOpenRepo,
                            onOpenInstall = params.onOpenInstall,
                            onOpenAction = params.onOpenModuleAction,
                            reloadKey = reloadKey,
                        )
                    }

                    RootTabKey.Settings -> {
                        MiuixSettingsScreen(
                            onOpenTheme = params.onOpenTheme,
                            onOpenAbout = params.onOpenAbout,
                        )
                    }
                }
            }
        }
    }
}

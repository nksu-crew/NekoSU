package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.aqnya.nekosu.ui.RouteGraphParams
import me.aqnya.nekosu.ui.common.RootTabKey
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.common.rootTabsFor
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassNavigationRail
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppSettings
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.OuterScreenApps
import top.yukonga.miuix.kmp.icon.symbol.PrivacySecurity
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun rootTabIcon(key: RootTabKey): ImageVector =
    when (key) {
        RootTabKey.Home -> MiuixIcons.Symbol.HomeScreen.toImageVector()
        RootTabKey.SuperUser -> MiuixIcons.Symbol.PrivacySecurity.toImageVector()
        RootTabKey.Module -> MiuixIcons.Symbol.OuterScreenApps.toImageVector(weight = SymbolWeights.Max)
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
    val pager = rememberPagerState { tabs.size }
    val scope = rememberCoroutineScope()
    val hideKeyboard = rememberHideKeyboard()
    val appSearch = rememberSaveable { mutableStateOf(false) }
    val moduleSearch = rememberSaveable { mutableStateOf(false) }
    val selected = pager.currentPage.coerceIn(tabs.indices)
    val searching =
        when (tabs[selected].key) {
            RootTabKey.SuperUser -> appSearch.value
            RootTabKey.Module -> moduleSearch.value
            else -> false
        }
    val items =
        tabs.map { tab ->
            GlassNavigationItem(
                icon = rootTabIcon(tab.key),
                label = stringResource(tab.labelRes),
                badge = tab.badge?.let { value -> { TabBadge(tab.key, value) } },
            )
        }
    val select: (Int) -> Unit = { index ->
        hideKeyboard()
        appSearch.value = false
        moduleSearch.value = false
        scope.launch { pager.animateScrollToPage(index) }
    }
    val backdrop = LocalMiuixBackdrop.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val railWidth = if (wide) GlassNavigationRailDefaults.ExpandedWidth + GlassNavigationRailDefaults.Margin else 0.dp
        Scaffold(
            bottomBar = {
                if (!wide) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        GlassNavigationBar(
                            items = items,
                            selectedIndex = selected,
                            onSelect = select,
                            backdrop = backdrop,
                            visible = !searching,
                            modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 400.dp),
                        )
                    }
                }
            },
        ) { padding ->
            HorizontalPager(
                state = pager,
                key = { tabs[it].key.name },
                userScrollEnabled = !searching,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                        .padding(start = railWidth),
            ) { index ->
                // Each visible page must record its own layer while the pager is moving.
                CompositionLocalProvider(
                    LocalMiuixBackdrop provides rememberMiuixBackdrop(),
                    LocalMiuixBottomPadding provides padding.calculateBottomPadding(),
                ) {
                    val tab = tabs[index]
                    val settled = pager.settledPage == index
                    var visited by rememberSaveable { mutableStateOf(settled) }
                    LaunchedEffect(settled) { if (settled) visited = true }
                    if (!visited && !settled) {
                        // Precomposition must not consume the one-time app-list permission prompt.
                        MiuixPage(title = stringResource(tab.labelRes)) { item { MiuixLoading() } }
                    } else {
                        when (tab.key) {
                            RootTabKey.Home -> {
                                MiuixHomeScreen(onOpenInstaller = params.onOpenInstaller, onOpenAbout = params.onOpenAbout)
                            }

                            RootTabKey.SuperUser -> {
                                MiuixSuperUserScreen(onOpenApp = params.onOpenGroup, searchExpanded = appSearch)
                            }

                            RootTabKey.Module -> {
                                MiuixModuleScreen(
                                    onOpenRepo = params.onOpenRepo,
                                    onOpenInstall = params.onOpenInstall,
                                    onOpenAction = params.onOpenModuleAction,
                                    reloadEvents = params.moduleReloadEvents,
                                    searchExpanded = moduleSearch,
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
        if (wide) {
            GlassNavigationRail(
                items = items,
                selectedIndex = selected,
                onSelect = select,
                backdrop = backdrop,
                showToggle = false,
            )
        }
    }
}

@Composable
private fun TabBadge(
    key: RootTabKey,
    value: String,
) {
    if (key == RootTabKey.SuperUser) {
        val colors = MiuixTheme.colorScheme
        Badge(containerColor = colors.primary, contentColor = colors.onPrimary) { Text(value) }
    } else {
        Badge { Text(value) }
    }
}

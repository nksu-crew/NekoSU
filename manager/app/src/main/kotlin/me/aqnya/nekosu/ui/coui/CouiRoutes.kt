package me.aqnya.nekosu.ui.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Extension
import androidx.compose.material.icons.twotone.Home
import androidx.compose.material.icons.twotone.Security
import androidx.compose.material.icons.twotone.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.ui.AppRoute
import me.aqnya.nekosu.ui.common.RootTab
import me.aqnya.nekosu.ui.common.RootTabKey
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.common.rootTabsFor
import me.aqnya.nekosu.ui.viewmodel.AppProfileRouteState
import me.aqnya.nekosu.ui.viewmodel.AppProfileRouteViewModel
import me.aqnya.nekosu.ui.viewmodel.ModuleRepoLookupViewModel
import me.aqnya.nekosu.ui.viewmodel.RepoModuleLookupState
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import ui.feice.mochi.navigation.MochiNavigator

@Composable
internal fun CouiRouteGraph(
    route: String,
    navigator: MochiNavigator,
    phase: NekoStatus.Phase,
    grantedCount: Int,
    moduleUpdateCount: Int?,
    showBadges: Boolean,
    moduleReloadEvents: Channel<Unit>,
    onOpenGroup: (AppGroup) -> Unit,
    onOpenModule: (RepoModule) -> Unit,
    onOpenRepo: () -> Unit,
    onOpenInstall: () -> Unit,
    onOpenModuleAction: (String) -> Unit,
    onOpenInstaller: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenOpenSource: () -> Unit,
    onModuleReload: () -> Unit,
) {
    val hideKeyboard = rememberHideKeyboard()
    LaunchedEffect(route) {
        if (AppRoute.fromKey(route) != AppRoute.Main) hideKeyboard()
    }
    when (AppRoute.fromKey(route)) {
        AppRoute.AppProfile -> {
            val uid = AppRoute.AppProfile.argument(route)?.toIntOrNull()
            if (uid == null) {
                LaunchedEffect(Unit) { navigator.popTo(0) }
            } else {
                val viewModel =
                    appViewModel<AppProfileRouteViewModel>(key = "app-profile-route-$uid") {
                        AppProfileRouteViewModel(uid)
                    }
                val state by viewModel.state.collectAsState()
                when (val current = state) {
                    is AppProfileRouteState.Found -> {
                        AppProfileScreen(group = current.group, onBack = { navigator.pop() })
                    }

                    is AppProfileRouteState.Missing -> {
                        LaunchedEffect(Unit) { navigator.popTo(0) }
                    }

                    is AppProfileRouteState.Loading -> {}
                }
            }
        }

        AppRoute.ModuleRepo -> {
            ModuleRepoScreen(
                onBack = { navigator.pop() },
                onOpenModule = onOpenModule,
            )
        }

        AppRoute.ModuleRepoDetail -> {
            val moduleId = AppRoute.ModuleRepoDetail.argument(route)
            if (moduleId == null) {
                LaunchedEffect(Unit) { navigator.popTo(0) }
            } else {
                val viewModel =
                    appViewModel<ModuleRepoLookupViewModel>(key = "repo-detail-lookup-$moduleId") {
                        ModuleRepoLookupViewModel(it, moduleId)
                    }
                val state by viewModel.state.collectAsState()
                when (val current = state) {
                    is RepoModuleLookupState.Found -> {
                        ModuleRepoDetailScreen(
                            module = current.module,
                            onBack = { navigator.pop() },
                            onOpenInstall = onOpenInstall,
                        )
                    }

                    is RepoModuleLookupState.Missing -> {
                        LaunchedEffect(Unit) { navigator.popTo(0) }
                    }

                    is RepoModuleLookupState.Loading -> {}
                }
            }
        }

        AppRoute.ModuleInstall -> {
            ModuleInstallScreen(
                onExit = {
                    onModuleReload()
                    navigator.pop()
                },
            )
        }

        AppRoute.ModuleAction -> {
            val moduleId = AppRoute.ModuleAction.argument(route)
            if (moduleId == null) {
                LaunchedEffect(Unit) { navigator.popTo(0) }
            } else {
                ModuleActionScreen(
                    moduleId = moduleId,
                    onExit = { navigator.pop() },
                )
            }
        }

        AppRoute.Install -> {
            InitBootInstallScreen(onBack = { navigator.pop() })
        }

        AppRoute.Theme -> {
            ThemeScreen(onBack = { navigator.pop() })
        }

        AppRoute.About -> {
            AboutScreen(
                onBack = { navigator.pop() },
                onOpenOpenSource = onOpenOpenSource,
            )
        }

        AppRoute.OpenSource -> {
            OpenSourceScreen(onBack = { navigator.pop() })
        }

        else -> {
            CouiMainTabs(
                phase = phase,
                grantedCount = grantedCount,
                moduleUpdateCount = moduleUpdateCount,
                showBadges = showBadges,
                moduleReloadEvents = moduleReloadEvents,
                onOpenGroup = onOpenGroup,
                onOpenRepo = onOpenRepo,
                onOpenInstall = onOpenInstall,
                onOpenModuleAction = onOpenModuleAction,
                onOpenInstaller = onOpenInstaller,
                onOpenTheme = onOpenTheme,
                onOpenAbout = onOpenAbout,
            )
        }
    }
}

@Composable
private fun tabIcon(key: RootTabKey): ImageVector =
    when (key) {
        RootTabKey.Home -> Icons.TwoTone.Home
        RootTabKey.SuperUser -> Icons.TwoTone.Security
        RootTabKey.Module -> Icons.TwoTone.Extension
        RootTabKey.Settings -> Icons.TwoTone.Settings
    }

@Composable
private fun CouiMainTabs(
    phase: NekoStatus.Phase,
    grantedCount: Int,
    moduleUpdateCount: Int?,
    showBadges: Boolean,
    moduleReloadEvents: Channel<Unit>,
    onOpenGroup: (AppGroup) -> Unit,
    onOpenRepo: () -> Unit,
    onOpenInstall: () -> Unit,
    onOpenModuleAction: (String) -> Unit,
    onOpenInstaller: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val tabs =
        remember(phase, grantedCount, moduleUpdateCount, showBadges) {
            rootTabsFor(phase, grantedCount, moduleUpdateCount, showBadges)
        }
    var selectedKey by rememberSaveable { mutableStateOf(RootTabKey.Home) }
    val selectedIndex =
        tabs.indexOfFirst { it.key == selectedKey }.takeIf { it >= 0 } ?: 0

    io.github.suqi8.coui.kmp.basic.Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            io.github.suqi8.coui.kmp.basic.FloatingNavigationBar(
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                tabs.forEachIndexed { index, tab ->
                    io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem(
                        selected = index == selectedIndex,
                        onClick = { selectedKey = tab.key },
                        icon = tabIcon(tab.key),
                        label = stringResource(tab.labelRes),
                        badge = tab.badge?.let { raw -> raw.toIntOrNull() ?: 99 },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalCouiBottomInset provides innerPadding.calculateBottomPadding()) {
                when (tabs.getOrNull(selectedIndex)?.key) {
                    RootTabKey.Home -> {
                        HomeScreen(
                            functionalTabs = tabs.any { it.key == RootTabKey.SuperUser },
                            onOpenInstaller = onOpenInstaller,
                            onOpenTab = { key ->
                                if (tabs.any { it.key == key }) selectedKey = key
                            },
                        )
                    }

                    RootTabKey.SuperUser -> {
                        SuperUserScreen(onOpenApp = onOpenGroup)
                    }

                    RootTabKey.Module -> {
                        ModuleScreen(
                            onOpenRepo = onOpenRepo,
                            onOpenInstall = onOpenInstall,
                            onOpenAction = onOpenModuleAction,
                            reloadEvents = moduleReloadEvents,
                            modifier = Modifier,
                        )
                    }

                    else -> {
                        SettingsScreen(onOpenTheme = onOpenTheme, onOpenAbout = onOpenAbout)
                    }
                }
            }
            io.github.suqi8.coui.kmp.basic.FloatingNavigationBarScrim(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            )
        }
    }
}

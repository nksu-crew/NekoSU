package me.aqnya.nekosu.ui.md3

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import me.aqnya.nekosu.ui.AppRoute
import me.aqnya.nekosu.ui.RouteGraphParams
import me.aqnya.nekosu.ui.common.RootTabKey
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.common.rootTabsFor
import me.aqnya.nekosu.ui.viewmodel.AppProfileRouteState
import me.aqnya.nekosu.ui.viewmodel.AppProfileRouteViewModel
import me.aqnya.nekosu.ui.viewmodel.ModuleRepoLookupViewModel
import me.aqnya.nekosu.ui.viewmodel.RepoModuleLookupState
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@Composable
internal fun Md3RouteGraph(params: RouteGraphParams) {
    val route = params.route
    val navigator = params.navigator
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
                        Md3AppProfileScreen(group = current.group, onBack = { navigator.pop() })
                    }

                    is AppProfileRouteState.Missing -> {
                        LaunchedEffect(Unit) { navigator.popTo(0) }
                    }

                    is AppProfileRouteState.Loading -> {}
                }
            }
        }

        AppRoute.ModuleRepo -> {
            Md3ModuleRepoScreen(
                onBack = { navigator.pop() },
                onOpenModule = params.onOpenModule,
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
                        Md3ModuleRepoDetailScreen(
                            module = current.module,
                            onBack = { navigator.pop() },
                            onOpenInstall = params.onOpenInstall,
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
            Md3ModuleInstallScreen(
                onExit = {
                    params.onModuleReload()
                    navigator.pop()
                },
            )
        }

        AppRoute.ModuleAction -> {
            val moduleId = AppRoute.ModuleAction.argument(route)
            if (moduleId == null) {
                LaunchedEffect(Unit) { navigator.popTo(0) }
            } else {
                Md3ModuleActionScreen(
                    moduleId = moduleId,
                    onExit = { navigator.pop() },
                )
            }
        }

        AppRoute.Install -> {
            Md3InitBootInstallScreen(onBack = { navigator.pop() })
        }

        AppRoute.Theme -> {
            Md3ThemeScreen(onBack = { navigator.pop() })
        }

        AppRoute.About -> {
            Md3AboutScreen(
                onBack = { navigator.pop() },
                onOpenOpenSource = params.onOpenOpenSource,
            )
        }

        AppRoute.OpenSource -> {
            Md3OpenSourceScreen(onBack = { navigator.pop() })
        }

        else -> {
            Md3MainTabs(params)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Md3MainTabs(params: RouteGraphParams) {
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
    LaunchedEffect(tabs) {
        if (tabs.none { it.key == selectedKey }) {
            selectedKey = tabs.lastOrNull()?.key ?: RootTabKey.Home
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            ShortNavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                tabs.forEach { tab ->
                    val selected = tab.key == selectedKey
                    val label = stringResource(tab.labelRes)
                    ShortNavigationBarItem(
                        selected = selected,
                        onClick = { selectedKey = tab.key },
                        icon = {
                            if (!tab.badge.isNullOrBlank()) {
                                BadgedBox(
                                    badge = {
                                        if (tab.key == RootTabKey.SuperUser) {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                            ) { Text(tab.badge) }
                                        } else {
                                            Badge { Text(tab.badge) }
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = tab.key.md3Icon(selected),
                                        contentDescription = null,
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = tab.key.md3Icon(selected),
                                    contentDescription = null,
                                )
                            }
                        },
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(bottom = innerPadding.calculateBottomPadding())
                    .consumeWindowInsets(innerPadding),
        ) {
            Crossfade(
                targetState = selectedKey,
                animationSpec = tween(durationMillis = 180),
                label = "md3-tab",
            ) { key ->
                when (key) {
                    RootTabKey.Home -> {
                        Md3HomeScreen(onOpenInstaller = params.onOpenInstaller)
                    }

                    RootTabKey.SuperUser -> {
                        Md3SuperUserScreen(onOpenApp = params.onOpenGroup)
                    }

                    RootTabKey.Module -> {
                        Md3ModuleScreen(
                            onOpenRepo = params.onOpenRepo,
                            onOpenInstall = params.onOpenInstall,
                            onOpenAction = params.onOpenModuleAction,
                            reloadEvents = params.moduleReloadEvents,
                        )
                    }

                    RootTabKey.Settings -> {
                        Md3SettingsScreen(
                            onOpenTheme = params.onOpenTheme,
                            onOpenAbout = params.onOpenAbout,
                        )
                    }
                }
            }
        }
    }
}

private fun RootTabKey.md3Icon(selected: Boolean): ImageVector =
    when (this) {
        RootTabKey.Home -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
        RootTabKey.SuperUser -> if (selected) Icons.Filled.Shield else Icons.Outlined.Shield
        RootTabKey.Module -> if (selected) Icons.Filled.Extension else Icons.Outlined.Extension
        RootTabKey.Settings -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
    }

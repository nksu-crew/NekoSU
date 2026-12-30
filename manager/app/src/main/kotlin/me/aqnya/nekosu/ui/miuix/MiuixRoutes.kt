package me.aqnya.nekosu.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import me.aqnya.nekosu.ui.AppRoute
import me.aqnya.nekosu.ui.RouteGraphParams
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.viewmodel.AppProfileRouteState
import me.aqnya.nekosu.ui.viewmodel.AppProfileRouteViewModel
import me.aqnya.nekosu.ui.viewmodel.ModuleRepoLookupViewModel
import me.aqnya.nekosu.ui.viewmodel.RepoModuleLookupState
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun rememberMiuixBackdrop(): LayerBackdrop? =
    if (LocalMiuixGlassEnabled.current) {
        rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    } else {
        null
    }

@Composable
internal fun MiuixRouteGraph(params: RouteGraphParams) {
    CompositionLocalProvider(LocalMiuixBackdrop provides rememberMiuixBackdrop()) {
        MiuixDestination(params)
    }
}

@Composable
private fun MiuixDestination(params: RouteGraphParams) {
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
                        MiuixAppProfileScreen(group = current.group, onBack = { navigator.pop() })
                    }

                    is AppProfileRouteState.Missing -> {
                        LaunchedEffect(Unit) { navigator.popTo(0) }
                    }

                    is AppProfileRouteState.Loading -> {
                        MiuixLoading()
                    }
                }
            }
        }

        AppRoute.ModuleRepo -> {
            MiuixModuleRepoScreen(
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
                        MiuixModuleRepoDetailScreen(
                            module = current.module,
                            onBack = { navigator.pop() },
                            onOpenInstall = params.onOpenInstall,
                        )
                    }

                    is RepoModuleLookupState.Missing -> {
                        LaunchedEffect(Unit) { navigator.popTo(0) }
                    }

                    is RepoModuleLookupState.Loading -> {
                        MiuixLoading()
                    }
                }
            }
        }

        AppRoute.ModuleInstall -> {
            MiuixModuleInstallScreen(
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
                MiuixModuleActionScreen(
                    moduleId = moduleId,
                    onExit = { navigator.pop() },
                )
            }
        }

        AppRoute.Install -> {
            MiuixInitBootInstallScreen(onBack = { navigator.pop() })
        }

        AppRoute.Theme -> {
            MiuixThemeScreen(onBack = { navigator.pop() })
        }

        AppRoute.About -> {
            MiuixAboutScreen(
                onBack = { navigator.pop() },
                onOpenOpenSource = params.onOpenOpenSource,
            )
        }

        AppRoute.OpenSource -> {
            MiuixOpenSourceScreen(onBack = { navigator.pop() })
        }

        else -> {
            MiuixMainTabs(params)
        }
    }
}

package me.aqnya.nekosu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.ui.mochi.MochiRouteGraph
import me.aqnya.nekosu.ui.viewmodel.AppViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.rememberMochiNavigator

@Composable
fun NekoSUApp(statusFlow: StateFlow<NekoStatus>? = null) {
    val navigator = rememberMochiNavigator(root = AppRoute.Main.key)
    val viewModel = appViewModel<AppViewModel> { AppViewModel(it, statusFlow) }
    val state by viewModel.state.collectAsState()
    val appearance = state.appearance

    val moduleReloadEvents = remember { Channel<Unit>(Channel.CONFLATED) }

    val grantedCount = state.profiles.values.count { it.allowSu }
    val onOpenGroup: (AppGroup) -> Unit = { navigator.push(AppRoute.AppProfile.route(it.uid.toString())) }
    val onOpenModule: (RepoModule) -> Unit = { navigator.push(AppRoute.ModuleRepoDetail.route(it.id)) }
    val onOpenRepo = { navigator.push(AppRoute.ModuleRepo.key) }
    val onOpenInstall = { navigator.push(AppRoute.ModuleInstall.key) }
    val onOpenModuleAction: (String) -> Unit = { navigator.push(AppRoute.ModuleAction.route(it)) }
    val onOpenInstaller = { navigator.push(AppRoute.Install.key) }
    val onOpenTheme = { navigator.push(AppRoute.Theme.key) }
    val onOpenAbout = { navigator.push(AppRoute.About.key) }
    val onOpenOpenSource = { navigator.push(AppRoute.OpenSource.key) }
    val onModuleReload: () -> Unit = { moduleReloadEvents.trySend(Unit) }

    MochiNavHost(navigator = navigator) { route ->
        val params =
            RouteGraphParams(
                route = route,
                navigator = navigator,
                phase = state.status.phase,
                grantedCount = grantedCount,
                moduleUpdateCount = state.moduleUpdateCount,
                showBadges = appearance.tabBadge,
                moduleReloadEvents = moduleReloadEvents,
                onOpenGroup = onOpenGroup,
                onOpenModule = onOpenModule,
                onOpenRepo = onOpenRepo,
                onOpenInstall = onOpenInstall,
                onOpenModuleAction = onOpenModuleAction,
                onOpenInstaller = onOpenInstaller,
                onOpenTheme = onOpenTheme,
                onOpenAbout = onOpenAbout,
                onOpenOpenSource = onOpenOpenSource,
                onModuleReload = onModuleReload,
            )
        MochiRouteGraph(params)
    }
}

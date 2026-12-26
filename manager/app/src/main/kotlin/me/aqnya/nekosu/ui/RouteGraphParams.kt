package me.aqnya.nekosu.ui

import kotlinx.coroutines.channels.Channel
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.data.registry.RepoModule
import ui.feice.mochi.navigation.MochiNavigator

/** State and navigation callbacks shared by every theme's route graph. */
internal data class RouteGraphParams(
    val route: String,
    val navigator: MochiNavigator,
    val phase: NekoStatus.Phase,
    val grantedCount: Int,
    val moduleUpdateCount: Int?,
    val showBadges: Boolean,
    val moduleReloadEvents: Channel<Unit>,
    val onOpenGroup: (AppGroup) -> Unit,
    val onOpenModule: (RepoModule) -> Unit,
    val onOpenRepo: () -> Unit,
    val onOpenInstall: () -> Unit,
    val onOpenModuleAction: (String) -> Unit,
    val onOpenInstaller: () -> Unit,
    val onOpenTheme: () -> Unit,
    val onOpenAbout: () -> Unit,
    val onOpenOpenSource: () -> Unit,
    val onModuleReload: () -> Unit,
)

package me.aqnya.nekosu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.StateFlow
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.AppearanceSettings
import me.aqnya.nekosu.data.ModuleUpdates
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.data.NekoStatusRepository
import me.aqnya.nekosu.data.SuProfileStore
import me.aqnya.nekosu.data.registry.RepoModule
import me.aqnya.nekosu.ui.home.HomeScreen
import me.aqnya.nekosu.ui.install.InitBootInstallScreen
import me.aqnya.nekosu.ui.module.ModuleInstallScreen
import me.aqnya.nekosu.ui.module.ModuleRepoDetailScreen
import me.aqnya.nekosu.ui.module.ModuleRepoScreen
import me.aqnya.nekosu.ui.module.ModuleScreen
import me.aqnya.nekosu.ui.profile.AppProfileScreen
import me.aqnya.nekosu.ui.settings.AboutScreen
import me.aqnya.nekosu.ui.settings.OpenSourceScreen
import me.aqnya.nekosu.ui.settings.SettingsScreen
import me.aqnya.nekosu.ui.settings.ThemeScreen
import me.aqnya.nekosu.ui.superuser.SuperUserScreen
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState

private const val RouteMain = "main"
private const val RouteAppProfile = "su/profile"
private const val RouteModuleRepo = "module/repo"
private const val RouteModuleDetail = "module/repo/detail"
private const val RouteModuleInstall = "module/install"
private const val RouteInstall = "install"
private const val RouteTheme = "settings/theme"
private const val RouteAbout = "settings/about"
private const val RouteOpenSource = "settings/about/open-source"

enum class RootTabKey {
    Home,
    SuperUser,
    Module,
    Settings,
}

internal data class RootTab(
    val key: RootTabKey,
    val labelRes: Int,
    val icon: String,
    val badge: String? = null,
)

internal fun rootTabsFor(
    phase: NekoStatus.Phase,
    grantedCount: Int? = null,
    moduleUpdateCount: Int? = null,
    showBadges: Boolean = true,
): List<RootTab> {
    val installed = phase == NekoStatus.Phase.Active || phase == NekoStatus.Phase.Detached
    return buildList {
        add(RootTab(RootTabKey.Home, R.string.tab_home, "home"))
        if (installed) {
            add(RootTab(RootTabKey.SuperUser, R.string.superuser, "shield-checkmark", tabBadgeText(grantedCount, showBadges)))
            add(RootTab(RootTabKey.Module, R.string.module, "extension-puzzle", tabBadgeText(moduleUpdateCount, showBadges)))
        }
        add(RootTab(RootTabKey.Settings, R.string.settings, "settings"))
    }
}

internal const val MAX_TAB_BADGE = 99

internal fun tabBadgeText(
    count: Int?,
    show: Boolean = true,
): String? {
    if (!show) return null
    val value = count?.takeIf { it > 0 } ?: return null
    return if (value > MAX_TAB_BADGE) "$MAX_TAB_BADGE+" else value.toString()
}

@Composable
fun MochiRoot(statusFlow: StateFlow<NekoStatus> = NekoStatusRepository.state) {
    val navigator = rememberMochiNavigator(root = RouteMain)
    val context = LocalContext.current
    val status by statusFlow.collectAsState()
    val appearance = AppearanceSettings.get(context)
    val profiles by SuProfileStore.profiles.collectAsState()
    val moduleUpdates by ModuleUpdates.updates.collectAsState()

    LaunchedEffect(status.phase, appearance.tabBadge) {
        if (appearance.tabBadge &&
            (status.phase == NekoStatus.Phase.Active || status.phase == NekoStatus.Phase.Detached)
        ) {
            ModuleUpdates.startOnce()
        }
    }
    val hideKeyboard = rememberHideKeyboard()
    var openedGroup by remember { mutableStateOf<AppGroup?>(null) }
    var openedRepoModule by remember { mutableStateOf<RepoModule?>(null) }
    var moduleReloadKey by remember { mutableIntStateOf(0) }

    MochiNavHost(navigator = navigator) { route ->
        LaunchedEffect(route) {
            if (route != RouteMain) hideKeyboard()
        }
        when (route) {
            RouteAppProfile -> {
                val group = openedGroup
                if (group == null) {
                    LaunchedEffect(Unit) { navigator.popTo(0) }
                } else {
                    AppProfileScreen(group = group, onBack = { navigator.pop() })
                }
            }

            RouteModuleRepo -> {
                ModuleRepoScreen(
                    onBack = { navigator.pop() },
                    onOpenModule = { module ->
                        openedRepoModule = module
                        navigator.push(RouteModuleDetail)
                    },
                )
            }

            RouteModuleDetail -> {
                val module = openedRepoModule
                if (module == null) {
                    LaunchedEffect(Unit) { navigator.popTo(0) }
                } else {
                    ModuleRepoDetailScreen(
                        module = module,
                        onBack = { navigator.pop() },
                        onOpenInstall = { navigator.push(RouteModuleInstall) },
                    )
                }
            }

            RouteModuleInstall -> {
                ModuleInstallScreen(
                    onExit = {
                        moduleReloadKey++
                        navigator.pop()
                    },
                )
            }

            RouteInstall -> {
                InitBootInstallScreen(onBack = { navigator.pop() })
            }

            RouteTheme -> {
                ThemeScreen(onBack = { navigator.pop() })
            }

            RouteAbout -> {
                AboutScreen(
                    onBack = { navigator.pop() },
                    onOpenOpenSource = { navigator.push(RouteOpenSource) },
                )
            }

            RouteOpenSource -> {
                OpenSourceScreen(onBack = { navigator.pop() })
            }

            else -> {
                MainTabs(
                    phase = status.phase,
                    grantedCount = profiles.values.count { it.allowSu },
                    moduleUpdateCount = moduleUpdates.size,
                    showBadges = appearance.tabBadge,
                    moduleReloadKey = moduleReloadKey,
                    onOpenGroup = { group ->
                        openedGroup = group
                        navigator.push(RouteAppProfile)
                    },
                    onOpenRepo = { navigator.push(RouteModuleRepo) },
                    onOpenInstall = { navigator.push(RouteModuleInstall) },
                    onOpenInstaller = { navigator.push(RouteInstall) },
                    onOpenTheme = { navigator.push(RouteTheme) },
                    onOpenAbout = { navigator.push(RouteAbout) },
                )
            }
        }
    }
}

@Composable
private fun MainTabs(
    phase: NekoStatus.Phase,
    grantedCount: Int,
    moduleUpdateCount: Int?,
    showBadges: Boolean,
    moduleReloadKey: Int,
    onOpenGroup: (AppGroup) -> Unit,
    onOpenRepo: () -> Unit,
    onOpenInstall: () -> Unit,
    onOpenInstaller: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val tabs =
        remember(phase, grantedCount, moduleUpdateCount, showBadges) {
            rootTabsFor(phase, grantedCount, moduleUpdateCount, showBadges).toImmutableList()
        }
    val tabState = rememberMochiTabScaffoldState(initialIndex = 0)
    var selectedKey by rememberSaveable { mutableStateOf(RootTabKey.Home) }
    LaunchedEffect(tabs) {
        val index = tabs.indexOfFirst { it.key == selectedKey }.takeIf { it >= 0 } ?: tabs.lastIndex
        if (tabState.selectedIndex != index) tabState.select(index)
    }
    val functionalTabs = tabs.any { it.key == RootTabKey.SuperUser }
    val items = ArrayList<MochiTabItem>(tabs.size)
    for (tab in tabs) {
        items.add(
            MochiTabItem(label = stringResource(tab.labelRes), badge = tab.badge) { tint ->
                MochiIonicon(tab.icon, tint = tint, size = 22.dp)
            },
        )
    }
    val tabItems = items.toImmutableList()

    MochiTabScaffold(
        items = tabItems,
        state = tabState,
        onSelect = { index -> tabs.getOrNull(index)?.key?.let { selectedKey = it } },
        collapseOnScroll = false,
        behavior = MochiTabBarDefaults.iconOnlyBehavior(selectedLabelOnly = true),
    ) { index ->
        when (tabs.getOrNull(index)?.key) {
            RootTabKey.Home -> {
                HomeScreen(
                    functionalTabs = functionalTabs,
                    onOpenInstaller = onOpenInstaller,
                    onOpenTab = { key ->
                        val target = tabs.indexOfFirst { it.key == key }
                        if (target >= 0) {
                            selectedKey = key
                            tabState.select(target)
                        }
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
                    reloadKey = moduleReloadKey,
                    modifier = Modifier,
                )
            }

            else -> {
                SettingsScreen(onOpenTheme = onOpenTheme, onOpenAbout = onOpenAbout)
            }
        }
    }
}

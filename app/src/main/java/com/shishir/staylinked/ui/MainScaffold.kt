package com.shishir.staylinked.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.shishir.staylinked.ui.screens.*
import kotlinx.coroutines.launch

data class Tab(val route: String, val label: String, val icon: ImageVector)

@Composable
fun MainScaffold(vm: AppViewModel) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val settings by vm.settings.collectAsState()
    val toast by vm.toast.collectAsState()
    val navRequest by vm.navRequest.collectAsState()
    val showUpdate by vm.showUpdateDialog.collectAsState()
    val updateInfo by vm.updateInfo.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val wide = LocalConfiguration.current.screenWidthDp >= 640
    val isHub by vm.isHub.collectAsState()

    val tabs = if (isHub) listOf(
        Tab("home", "Home", Icons.Rounded.Home),
        Tab("camera", "Camera", Icons.Rounded.Videocam),
        Tab("devices", "Devices", Icons.Rounded.Devices),
        Tab("settings", "Settings", Icons.Rounded.Settings)
    ) else listOf(
        Tab("home", "Home", Icons.Rounded.Home),
        Tab("reminders", "Checklist", Icons.AutoMirrored.Rounded.ListAlt),
        Tab("clips", "Clips", Icons.Rounded.VideoLibrary),
        Tab("settings", "Settings", Icons.Rounded.Settings)
    )
    val tabRoutes = tabs.map { it.route }
    val showBars = currentRoute in tabRoutes

    LaunchedEffect(navRequest) {
        navRequest?.let { r ->
            nav.navigate(r) { launchSingleTop = true }
            vm.requestNav(null)
        }
    }
    LaunchedEffect(toast) {
        toast?.let {
            scope.launch { snackbar.showSnackbar(it) }
            vm.clearToast()
        }
    }

    PermissionGate(vm)

    if (showUpdate && updateInfo != null) {
        UpdateDialog(vm, updateInfo!!)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (showBars && !wide) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Row(Modifier.padding(padding).fillMaxSize()) {
            if (showBars && wide) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.padding(vertical = 12.dp)
                ) {
                    Spacer(Modifier.height(16.dp))
                    tabs.forEach { tab ->
                        NavigationRailItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                indicatorColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
            }
            NavHost(
                navController = nav,
                startDestination = "home",
                modifier = Modifier.weight(1f),
                enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 12 } },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(260)) { it / 12 } }
            ) {
                composable("home") { if (isHub) HubHomeScreen(vm, nav) else CompanionHomeScreen(vm, nav) }
                composable("camera") { CameraScreen(vm) }
                composable("devices") { DevicesScreen(vm) }
                composable("reminders") { RemindersScreen(vm) }
                composable("clips") { ClipsScreen(vm) }
                composable("live") { LiveScreen(vm, nav) }
                composable("presence") { PresenceScreen(vm, nav) }
                composable("wol") { WolScreen(vm, nav) }
                composable("weather") { WeatherScreen(vm, nav) }
                composable("settings") { SettingsScreen(vm, nav) }
                composable("about") { AboutScreen(vm, nav) }
                composable("standby") { StandbyScreen(vm, nav) }
            }
        }
    }
}
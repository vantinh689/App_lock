package com.kidguard.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CameraFront
import androidx.compose.material.icons.outlined.PublicOff
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kidguard.app.ui.contentfilter.ContentFilterScreen
import com.kidguard.app.ui.contentfilter.ContentFilterViewModel
import com.kidguard.app.ui.dashboard.DashboardScreen
import com.kidguard.app.ui.dashboard.DashboardViewModel
import com.kidguard.app.ui.intruder.IntruderGalleryScreen
import com.kidguard.app.ui.intruder.IntruderGalleryViewModel
import com.kidguard.app.ui.onboarding.OnboardingScreen
import com.kidguard.app.ui.onboarding.OnboardingViewModel
import com.kidguard.app.ui.settings.SettingsScreen
import com.kidguard.app.ui.settings.SettingsViewModel
import com.kidguard.app.ui.theme.VaultThemeExtras

private enum class VaultTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Apps", Icons.Outlined.Apps),
    CONTENT_FILTER("content_filter", "Web & Reels", Icons.Outlined.PublicOff),
    INTRUDERS("intruders", "Intruders", Icons.Outlined.CameraFront),
    SETTINGS("settings", "Security", Icons.Outlined.Tune)
}

@Composable
fun VaultAppRoot(
    rootViewModel: VaultRootViewModel
) {
    val destination by rootViewModel.rootState.collectAsState()

    when (val current = destination) {
        RootDestinationState.Loading -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }

        RootDestinationState.Onboarding -> {
            val onboardingVm: OnboardingViewModel = hiltViewModel()
            OnboardingScreen(
                viewModel = onboardingVm,
                onPrepareExternalNavigation = rootViewModel::markLaunchingExternalSystemSettings
            )
        }

        is RootDestinationState.AdminLocked -> {
            VaultAdminGateScreen(
                state = current,
                onSubmitPin = rootViewModel::verifyAdminPin,
                onSubmitPattern = rootViewModel::verifyAdminPattern,
                onBiometricSuccess = rootViewModel::onBiometricAdminVerified,
                onRecoverWithKey = rootViewModel::recoverWithOfflineKey,
                onRecoverWithAnswer = rootViewModel::recoverWithSecurityAnswer
            )
        }

        is RootDestinationState.UnlockedVault -> {
            UnlockedVaultShell(
                intruderCount = current.intruderCount,
                onPrepareExternalNavigation = rootViewModel::markLaunchingExternalSystemSettings
            )
        }
    }
}

@Composable
private fun UnlockedVaultShell(
    intruderCount: Int,
    onPrepareExternalNavigation: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: VaultTab.DASHBOARD.route
    val semantic = VaultThemeExtras.semanticColors

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                VaultTab.entries.forEach { tab ->
                    val selected = currentRoute == tab.route
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (!selected) {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        icon = {
                            if (tab == VaultTab.INTRUDERS && intruderCount > 0) {
                                BadgedBox(
                                    badge = {
                                        Badge(containerColor = semantic.dangerRed) {
                                            Text(intruderCount.toString())
                                        }
                                    }
                                ) {
                                    Icon(imageVector = tab.icon, contentDescription = tab.label)
                                }
                            } else {
                                Icon(imageVector = tab.icon, contentDescription = tab.label)
                            }
                        },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = VaultTab.DASHBOARD.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(VaultTab.DASHBOARD.route) {
                val dashboardVm: DashboardViewModel = hiltViewModel()
                DashboardScreen(
                    viewModel = dashboardVm,
                    onPrepareExternalNavigation = onPrepareExternalNavigation
                )
            }

            composable(VaultTab.CONTENT_FILTER.route) {
                val filterVm: ContentFilterViewModel = hiltViewModel()
                ContentFilterScreen(viewModel = filterVm)
            }

            composable(VaultTab.INTRUDERS.route) {
                val intruderVm: IntruderGalleryViewModel = hiltViewModel()
                IntruderGalleryScreen(
                    viewModel = intruderVm,
                    onNavigateToSettings = {
                        navController.navigate(VaultTab.SETTINGS.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            composable(VaultTab.SETTINGS.route) {
                val settingsVm: SettingsViewModel = hiltViewModel()
                SettingsScreen(
                    viewModel = settingsVm,
                    onPrepareExternalNavigation = onPrepareExternalNavigation
                )
            }
        }
    }
}

package com.nonggaon.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nonggaon.app.R
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.di.AppContainer
import com.nonggaon.app.ui.compare.CompareScreen
import com.nonggaon.app.ui.compare.CompareViewModel
import com.nonggaon.app.ui.detail.DetailScreen
import com.nonggaon.app.ui.detail.DetailViewModel
import com.nonggaon.app.ui.home.HomeScreen
import com.nonggaon.app.ui.home.HomeViewModel
import com.nonggaon.app.ui.raw.RawScreen
import com.nonggaon.app.ui.raw.RawViewModel
import com.nonggaon.app.ui.settings.SettingsScreen

object Routes {
    const val HOME = "home"
    const val COMPARE = "compare"
    const val RAW = "raw"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{market}/{itemId}"

    fun detail(market: Market, itemId: String) = "detail/${market.code}/$itemId"
}

@Composable
fun NongGaOnNav(
    container: AppContainer,
    onServerChanged: () -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in listOf(Routes.HOME, Routes.COMPARE, Routes.RAW, Routes.SETTINGS)

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    val destinations = listOf(
                        Triple(Routes.HOME, "시세홈", Icons.Filled.Home),
                        Triple(Routes.COMPARE, "법인비교", null),
                        Triple(Routes.RAW, "RAW", null),
                        Triple(Routes.SETTINGS, "설정", Icons.Filled.Settings),
                    )
                    destinations.forEach { (route, label, icon) ->
                        val selected = backStackEntry?.destination?.hierarchy
                            ?.any { it.route == route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                when (route) {
                                    Routes.COMPARE -> Icon(
                                        painter = painterResource(R.drawable.ic_nav_chart),
                                        contentDescription = label,
                                    )
                                    Routes.RAW -> Icon(
                                        painter = painterResource(R.drawable.ic_nav_raw),
                                        contentDescription = label,
                                    )
                                    else -> Icon(icon!!, contentDescription = label)
                                }
                            },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.HOME) {
                val viewModel = androidx.lifecycle.viewmodel.compose.viewModel<HomeViewModel> {
                    HomeViewModel(container.repository)
                }
                HomeScreen(
                    viewModel = viewModel,
                    onItemClick = { itemId, market ->
                        navController.navigate(Routes.detail(market, itemId))
                    },
                )
            }

            composable(Routes.COMPARE) {
                val viewModel = androidx.lifecycle.viewmodel.compose.viewModel<CompareViewModel> {
                    CompareViewModel(container.repository)
                }
                CompareScreen(viewModel = viewModel)
            }

            composable(Routes.RAW) {
                val viewModel = androidx.lifecycle.viewmodel.compose.viewModel<RawViewModel> {
                    RawViewModel(container.repository)
                }
                RawScreen(viewModel = viewModel)
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    prefs = container.preferences,
                    api = container.api,
                    repository = container.repository,
                    updateState = container.updateCoordinator.state,
                    onCheckUpdate = { container.updateCoordinator.checkNow(manual = true) },
                    onClearCache = { /* 화면이 직접 캐시를 비우고 안내 */ },
                    onServerChanged = onServerChanged,
                )
            }

            composable(
                route = Routes.DETAIL,
                arguments = listOf(
                    navArgument("market") { type = NavType.StringType },
                    navArgument("itemId") { type = NavType.StringType },
                ),
            ) { entry ->
                val marketCode = entry.arguments?.getString("market") ?: Market.GARAK.code
                val itemId = entry.arguments?.getString("itemId") ?: "carrot"
                val market = Market.fromCode(marketCode)
                val viewModel = androidx.lifecycle.viewmodel.compose.viewModel<DetailViewModel> {
                    DetailViewModel(container.repository, market, itemId)
                }
                DetailScreen(
                    viewModel = viewModel,
                    market = market,
                    itemId = itemId,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

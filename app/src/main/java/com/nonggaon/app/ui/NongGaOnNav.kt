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
import androidx.compose.runtime.setValue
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
import com.nonggaon.app.ui.alerts.AlertsScreen
import com.nonggaon.app.ui.alerts.AlertsViewModel
import com.nonggaon.app.ui.compare.CompareScreen
import com.nonggaon.app.ui.compare.CompareViewModel
import com.nonggaon.app.ui.compare.MarketCompareScreen
import com.nonggaon.app.ui.compare.MarketCompareViewModel
import com.nonggaon.app.ui.detail.DetailScreen
import com.nonggaon.app.ui.detail.DetailViewModel
import com.nonggaon.app.ui.home.HomeScreen
import com.nonggaon.app.ui.home.HomeViewModel
import com.nonggaon.app.ui.links.LinksScreen
import com.nonggaon.app.ui.settings.SettingsScreen

object Routes {
    const val HOME = "home"
    const val COMPARE = "compare"
    const val LINKS = "links"
    const val SETTINGS = "settings"
    const val ALERTS = "alerts"
    const val MARKET_COMPARE = "market-compare"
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
    val showBottomBar = currentRoute in listOf(Routes.HOME, Routes.COMPARE, Routes.LINKS, Routes.SETTINGS)

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    val destinations = listOf(
                        Triple(Routes.HOME, "시세홈", Icons.Filled.Home),
                        Triple(Routes.COMPARE, "법인비교", null),
                        Triple(Routes.LINKS, "링크", null),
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
                                    Routes.LINKS -> Icon(
                                        painter = painterResource(R.drawable.ic_nav_link),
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
                    HomeViewModel(container.repository, container.preferences)
                }
                HomeScreen(
                    viewModel = viewModel,
                    onItemClick = { itemId, market ->
                        navController.navigate(Routes.detail(market, itemId))
                    },
                    onOpenMarketCompare = { navController.navigate(Routes.MARKET_COMPARE) },
                )
            }

            composable(Routes.COMPARE) {
                val viewModel = androidx.lifecycle.viewmodel.compose.viewModel<CompareViewModel> {
                    CompareViewModel(container.repository)
                }
                CompareScreen(
                    viewModel = viewModel,
                    onOpenAlerts = { navController.navigate(Routes.ALERTS) },
                )
            }

            composable(Routes.ALERTS) {
                val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
                    as android.app.Application
                val viewModel = androidx.lifecycle.viewmodel.compose.viewModel<AlertsViewModel> {
                    AlertsViewModel(app, container.repository, container.preferences)
                }
                AlertsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }

            composable(Routes.MARKET_COMPARE) {
                val viewModel = androidx.lifecycle.viewmodel.compose.viewModel<MarketCompareViewModel> {
                    MarketCompareViewModel(container.repository)
                }
                var national by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                if (national) MarketCompareScreen(viewModel = viewModel, onBack = { national = false })
                else com.nonggaon.app.ui.compare.PurchaseScreen(container.api,
                    { navController.popBackStack() }, { national = true })
            }

            composable(Routes.LINKS) {
                LinksScreen()
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    prefs = container.preferences,
                    api = container.api,
                    repository = container.repository,
                    updateState = container.updateCoordinator.state,
                    onCheckUpdate = { container.updateCoordinator.checkNow(manual = true) },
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
                val market = container.repository.cachedMarket(marketCode)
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

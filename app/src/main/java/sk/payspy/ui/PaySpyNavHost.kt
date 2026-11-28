package sk.payspy.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.navArgument
import java.time.YearMonth
import sk.payspy.AppContainer
import sk.payspy.PaySpyApp
import sk.payspy.R
import sk.payspy.data.repo.TxFilter
import sk.payspy.domain.TxType
import sk.payspy.ui.cards.CardEditorScreen
import sk.payspy.ui.cards.CardEditorViewModel
import sk.payspy.ui.cards.CardsScreen
import sk.payspy.ui.cards.CardsViewModel
import sk.payspy.ui.editor.TransactionEditorScreen
import sk.payspy.ui.editor.TransactionEditorViewModel
import sk.payspy.ui.report.ReportScreen
import sk.payspy.ui.report.ReportViewModel
import sk.payspy.ui.settings.CategoriesScreen
import sk.payspy.ui.settings.CategoriesViewModel
import sk.payspy.ui.settings.RulesScreen
import sk.payspy.ui.settings.RulesViewModel
import sk.payspy.ui.settings.SettingsScreen
import sk.payspy.ui.settings.SettingsViewModel
import sk.payspy.ui.transactions.TransactionListScreen
import sk.payspy.ui.transactions.TransactionListViewModel

private enum class Tab(val route: String, @StringRes val label: Int, @StringRes val placeholder: Int? = null) {
    REPORT("report", R.string.nav_report),
    TRANSACTIONS("transactions", R.string.nav_transactions),
    CARDS("cards", R.string.nav_cards),
    SETTINGS("settings", R.string.nav_settings),
}

/** Routes (section 7). The editor and filtered list use optional query arguments. */
private const val TX_ROUTE = "transactions?month={month}&categoryId={categoryId}&cardId={cardId}"
private const val CARD_EDITOR_ROUTE = "cardEditor?id={id}"
private const val EDITOR_ROUTE = "editor?id={id}&type={type}"

@Composable
fun PaySpyNavHost() {
    val container = (LocalContext.current.applicationContext as PaySpyApp).container
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute?.startsWith(tab.route) == true,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Tab.REPORT.route,
            modifier = Modifier.padding(padding),
        ) {
            Tab.entries.filter { it.placeholder != null }.forEach { tab ->
                composable(tab.route) { PlaceholderScreen(stringResource(tab.placeholder!!)) }
            }
            composable(Tab.SETTINGS.route) {
                val vm: SettingsViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { SettingsViewModel(container.settingsRepository, container.rateRepository) }
                    },
                )
                SettingsScreen(
                    vm,
                    onOpenCategories = { navController.navigate("categories") },
                    onOpenRules = { navController.navigate("rules") },
                )
            }
            composable("categories") {
                val vm: CategoriesViewModel = viewModel(
                    factory = viewModelFactory { initializer { CategoriesViewModel(container.categoryRepository) } },
                )
                CategoriesScreen(vm, onClose = { navController.popBackStack() })
            }
            composable("rules") {
                val vm: RulesViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { RulesViewModel(container.ruleRepository, container.categoryRepository) }
                    },
                )
                RulesScreen(vm, onClose = { navController.popBackStack() })
            }
            composable(Tab.REPORT.route) {
                val vm: ReportViewModel = viewModel(
                    factory = viewModelFactory { initializer { ReportViewModel(container.reportRepository, container.clock) } },
                )
                ReportScreen(
                    vm,
                    onOpenCategory = { month, categoryId ->
                        navController.navigate("transactions?month=$month&categoryId=$categoryId")
                    },
                )
            }
            composable(
                TX_ROUTE,
                arguments = listOf(
                    navArgument("month") { type = NavType.StringType; defaultValue = "" },
                    navArgument("categoryId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("cardId") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { entry ->
                val month = entry.arguments?.getString("month")?.takeIf { it.isNotEmpty() }?.let { YearMonth.parse(it) }
                val categoryId = entry.arguments?.getLong("categoryId")?.takeIf { it >= 0 }
                val cardId = entry.arguments?.getLong("cardId")?.takeIf { it >= 0 }
                val vm: TransactionListViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer {
                            TransactionListViewModel(
                                container.transactionRepository, container.cardRepository, container.categoryRepository,
                                container.settingsRepository, container.clock,
                                initial = if (month != null) TxFilter(month, categoryId, cardId) else null,
                            )
                        }
                    },
                )
                TransactionListScreen(
                    vm,
                    onOpen = { id -> navController.navigate("editor?id=$id") },
                    onAdd = { navController.navigate("editor") },
                )
            }
            composable(Tab.CARDS.route) {
                val vm: CardsViewModel = viewModel(
                    factory = viewModelFactory { initializer { CardsViewModel(container.cardRepository, container.clock) } },
                )
                CardsScreen(
                    vm,
                    onOpenCard = { id -> navController.navigate("cardEditor?id=$id") },
                    onAddCard = { navController.navigate("cardEditor") },
                )
            }
            composable(
                CARD_EDITOR_ROUTE,
                arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = -1L }),
            ) { entry ->
                val id = entry.arguments?.getLong("id")?.takeIf { it >= 0 }
                val vm: CardEditorViewModel = viewModel(
                    key = "cardEditor-$id",
                    factory = viewModelFactory { initializer { CardEditorViewModel(container.cardRepository, id) } },
                )
                CardEditorScreen(vm, onClose = { navController.popBackStack() })
            }
            composable(
                EDITOR_ROUTE,
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("type") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                val id = entry.arguments?.getLong("id")?.takeIf { it >= 0 }
                val type = entry.arguments?.getString("type")?.let { name -> TxType.entries.firstOrNull { it.name == name } }
                val vm: TransactionEditorViewModel = viewModel(
                    key = "editor-$id-$type",
                    factory = viewModelFactory {
                        initializer {
                            TransactionEditorViewModel(
                                container.transactionRepository, container.cardRepository, container.categoryRepository,
                                container.clock, id, type,
                            )
                        }
                    },
                )
                TransactionEditorScreen(vm, onClose = { navController.popBackStack() })
            }
        }
    }
}

@Composable
private fun PlaceholderScreen(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text)
    }
}

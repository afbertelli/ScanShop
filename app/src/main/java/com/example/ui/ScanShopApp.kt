package com.example.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.example.AppContainer
import com.example.R
import com.example.domain.model.StoreType
import com.example.ui.components.MlOAuthConnectDialog
import com.example.ui.screens.about.AboutScreen
import com.example.ui.screens.favorites.FavoritesScreen
import com.example.ui.screens.favorites.FavoritesViewModel
import com.example.ui.screens.promos.PromosScreen
import com.example.ui.screens.promos.PromosViewModel
import com.example.ui.screens.search.SearchScreen
import com.example.ui.screens.search.SearchViewModel
import kotlinx.coroutines.launch

const val ROUTE_SEARCH = "search"
const val ROUTE_PROMOS = "promos"
const val ROUTE_FAVORITES = "favorites"
const val ROUTE_ABOUT = "about"

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val topLevelDestinations = listOf(
    TopLevelDestination(
        route = ROUTE_SEARCH,
        labelRes = R.string.nav_search,
        selectedIcon = Icons.Filled.Search,
        unselectedIcon = Icons.Outlined.Search,
    ),
    TopLevelDestination(
        route = ROUTE_PROMOS,
        labelRes = R.string.nav_promos,
        selectedIcon = Icons.Filled.LocalOffer,
        unselectedIcon = Icons.Outlined.LocalOffer,
    ),
    TopLevelDestination(
        route = ROUTE_FAVORITES,
        labelRes = R.string.nav_favorites,
        selectedIcon = Icons.Filled.Favorite,
        unselectedIcon = Icons.Outlined.FavoriteBorder,
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanShopApp(
    container: AppContainer,
    openFavoritesOnLaunch: Boolean = false,
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val searchViewModel: SearchViewModel = viewModel(
        factory = SearchViewModel.factory(container.storeRepository),
    )
    val promosViewModel: PromosViewModel = viewModel(
        factory = PromosViewModel.factory(container.storeRepository),
    )
    val favoritesViewModel: FavoritesViewModel = viewModel(
        factory = FavoritesViewModel.factory(container.favoritesRepository),
    )

    val searchState by searchViewModel.uiState.collectAsStateWithLifecycle()
    val promosState by promosViewModel.uiState.collectAsStateWithLifecycle()
    val favoritesList by favoritesViewModel.favorites.collectAsStateWithLifecycle()
    val favoriteCount by favoritesViewModel.favoriteCount.collectAsStateWithLifecycle()
    val favoriteIds by favoritesViewModel.favoriteIds.collectAsStateWithLifecycle()
    val favoritesUiState by favoritesViewModel.uiState.collectAsStateWithLifecycle()
    val mlAuthState by container.mercadoLivreAuthManager.authState.collectAsStateWithLifecycle()
    val appScope = rememberCoroutineScope()
    var showMlAuthDialog by remember { mutableStateOf(false) }
    var wasMlConnected by remember { mutableStateOf(mlAuthState.isConnected) }

    LaunchedEffect(mlAuthState.isConnected) {
        if (mlAuthState.isConnected && !wasMlConnected) {
            showMlAuthDialog = false
            searchViewModel.retryStore(StoreType.MERCADO_LIVRE)
            promosViewModel.retryStore(StoreType.MERCADO_LIVRE)
        }
        wasMlConnected = mlAuthState.isConnected
    }

    LaunchedEffect(mlAuthState.statusMessage) {
        mlAuthState.statusMessage?.let { msg ->
            if (!showMlAuthDialog) {
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                container.mercadoLivreAuthManager.consumeStatusMessage()
            }
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_SEARCH
    val isTopLevel = currentRoute != ROUTE_ABOUT

    LaunchedEffect(openFavoritesOnLaunch) {
        if (openFavoritesOnLaunch) {
            navController.navigate(ROUTE_FAVORITES) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 680.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (isTopLevel) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_scanshop_emblem),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = stringResource(R.string.app_tagline),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = { navController.navigate(ROUTE_ABOUT) },
                                modifier = Modifier.testTag("about_info_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = stringResource(R.string.cd_about_button),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            },
            bottomBar = {
                if (isTopLevel && !useNavRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    DestinationIcon(
                                        destination = dest,
                                        selected = selected,
                                        favoriteCount = favoriteCount,
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("nav_tab_${dest.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (isTopLevel && useNavRail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    DestinationIcon(
                                        destination = dest,
                                        selected = selected,
                                        favoriteCount = favoriteCount,
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("nav_rail_${dest.route}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_SEARCH,
                    ) {
                        composable(ROUTE_SEARCH) {
                            SearchScreen(
                                uiState = searchState,
                                favoriteIds = favoriteIds,
                                onQueryChanged = searchViewModel::onQueryChanged,
                                onSubmitSearch = searchViewModel::submitSearch,
                                onClearSearch = searchViewModel::clearSearch,
                                onSortChanged = searchViewModel::updateSort,
                                onPriceRangeChanged = searchViewModel::updatePriceRange,
                                onToggleSmartFilter = searchViewModel::toggleSmartFilter,
                                onRetryStore = searchViewModel::retryStore,
                                onLoadMoreStore = searchViewModel::loadMore,
                                onToggleFavorite = favoritesViewModel::toggleFavorite,
                                onConnectMercadoLivre = { showMlAuthDialog = true },
                            )
                        }

                        composable(ROUTE_PROMOS) {
                            PromosScreen(
                                uiState = promosState,
                                favoriteIds = favoriteIds,
                                onSelectCategory = promosViewModel::selectCategory,
                                onRefreshAll = promosViewModel::refreshAll,
                                onRetryStore = promosViewModel::retryStore,
                                onLoadMoreStore = promosViewModel::loadMore,
                                onToggleFavorite = favoritesViewModel::toggleFavorite,
                                onConnectMercadoLivre = { showMlAuthDialog = true },
                            )
                        }

                        composable(ROUTE_FAVORITES) {
                            FavoritesScreen(
                                favorites = favoritesList,
                                uiState = favoritesUiState,
                                onCheckPricesNow = { favoritesViewModel.checkPricesNow(context) },
                                onUpdateTargetPrice = favoritesViewModel::updateTargetPrice,
                                onRemoveFavorite = favoritesViewModel::removeFavorite,
                                onClearAllFavorites = favoritesViewModel::clearAllFavorites,
                                onConsumeStatusMessage = favoritesViewModel::consumeStatusMessage,
                            )
                        }

                        composable(ROUTE_ABOUT) {
                            AboutScreen(
                                onBack = { navController.popBackStack() },
                                mlOAuthConnected = mlAuthState.isConnected,
                                onConnectMercadoLivre = { showMlAuthDialog = true },
                            )
                        }
                    }
                }
            }
        }

        if (showMlAuthDialog) {
            MlOAuthConnectDialog(
                authState = mlAuthState,
                onDismiss = {
                    showMlAuthDialog = false
                    container.mercadoLivreAuthManager.consumeStatusMessage()
                },
                onLaunchBrowserAuth = { redirectUri ->
                    container.mercadoLivreAuthManager.launchAuthorization(context, redirectUri)
                },
                onSubmitManualCode = { input ->
                    appScope.launch {
                        container.mercadoLivreAuthManager.exchangeManualCodeOrUrl(input)
                    }
                },
                onDisconnect = {
                    container.mercadoLivreAuthManager.disconnect()
                    showMlAuthDialog = false
                },
            )
        }
    }
}

@Composable
private fun DestinationIcon(
    destination: TopLevelDestination,
    selected: Boolean,
    favoriteCount: Int,
) {
    val iconVector = if (selected) destination.selectedIcon else destination.unselectedIcon
    if (destination.route == ROUTE_FAVORITES && favoriteCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    modifier = Modifier.testTag("favorites_count_badge"),
                ) {
                    Text(text = if (favoriteCount > 99) "99+" else favoriteCount.toString())
                }
            },
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = stringResource(destination.labelRes),
            )
        }
    } else {
        Icon(
            imageVector = iconVector,
            contentDescription = stringResource(destination.labelRes),
        )
    }
}

package com.example.harpapp.presentation.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.harpapp.R
import com.example.harpapp.di.AppContainer
import com.example.harpapp.presentation.ui.components.GuideFab
import com.example.harpapp.presentation.ui.components.NavBar
import com.example.harpapp.presentation.ui.components.NavSideBar
import com.example.harpapp.presentation.ui.components.TopBar
import com.example.harpapp.presentation.ui.screens.BluetoothScreen
import com.example.harpapp.presentation.ui.screens.HarpScreen
import com.example.harpapp.presentation.ui.screens.HomeScreen
import com.example.harpapp.presentation.ui.screens.InitializationErrorScreen
import com.example.harpapp.presentation.ui.screens.GuideScreen
import com.example.harpapp.presentation.ui.screens.LearningStatisticsScreen
import com.example.harpapp.presentation.ui.screens.SettingsScreen
import com.example.harpapp.presentation.ui.screens.SongEmptyScreen
import com.example.harpapp.presentation.ui.screens.SongScreen
import com.example.harpapp.presentation.ui.isLowWindow
import com.example.harpapp.initialization.AppInitializationState
import com.example.harpapp.presentation.viewmodel.BluetoothViewModel
import com.example.harpapp.presentation.viewmodel.GuideViewModel
import com.example.harpapp.presentation.viewmodel.HarpViewModel
import com.example.harpapp.presentation.viewmodel.HomeViewModel
import com.example.harpapp.presentation.viewmodel.LearningStatisticsViewModel
import com.example.harpapp.presentation.viewmodel.SettingsViewModel
import com.example.harpapp.presentation.viewmodel.LessonWriteOperation
import com.example.harpapp.presentation.viewmodel.SongViewModel

@Composable
fun AppNavGraph(
    appContainer: AppContainer,
    settingsViewModel: SettingsViewModel,
    initializationState: AppInitializationState,
    onRetryInitialization: () -> Unit
) {
    when (initializationState) {
        AppInitializationState.Loading -> return

        is AppInitializationState.Error -> {
            InitializationErrorScreen(
                error = initializationState,
                onRetry = onRetryInitialization
            )
            return
        }

        AppInitializationState.Ready -> Unit
    }

    val navController = rememberNavController()

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val normalizedRoute = when {
        currentRoute == Routes.HOME -> Routes.HOME
        currentRoute == Routes.PROGRESS -> Routes.PROGRESS
        currentRoute == Routes.SETTINGS -> Routes.SETTINGS
        currentRoute == Routes.BLUETOOTH -> Routes.BLUETOOTH
        currentRoute == Routes.GUIDE -> Routes.GUIDE
        currentRoute == Routes.HARP_PATTERN -> Routes.HARP
        currentRoute == Routes.DEV_SIMULATOR -> Routes.DEV_SIMULATOR
        currentRoute?.startsWith("song/") == true -> Routes.SONG
        else -> currentRoute
    }

    val activeHarpSongId = navBackStackEntry
        ?.takeIf { it.destination.route == Routes.HARP_PATTERN }
        ?.arguments
        ?.getString("songId")

    val isTopLevelRoute = when (currentRoute) {
        Routes.HOME,
        Routes.PROGRESS,
        Routes.SONG,
        Routes.SETTINGS -> true
        Routes.HARP_PATTERN -> activeHarpSongId == null
        else -> false
    }

    val homeViewModel: HomeViewModel = viewModel(factory = appContainer.homeViewModelFactory)
    val bluetoothViewModel: BluetoothViewModel =
        viewModel(factory = appContainer.bluetoothViewModelFactory)
    val songViewModel: SongViewModel = viewModel(factory = appContainer.songViewModelFactory)
    val isLearningMode by songViewModel.isLearningMode
    val showGuideButton by settingsViewModel.showGuideButton.collectAsState()
    val harpViewModel: HarpViewModel = viewModel(factory = appContainer.harpViewModelFactory)
    val learningStatisticsViewModel: LearningStatisticsViewModel =
        viewModel(factory = appContainer.learningStatisticsViewModelFactory)
    val activeSongId = navBackStackEntry
        ?.takeIf { it.destination.route == Routes.SONG_PATTERN }
        ?.arguments
        ?.getString("songId")

    val isRouteKnown = currentRoute != null

    LaunchedEffect(isRouteKnown, activeSongId) {
        when {
            activeSongId != null -> songViewModel.startSession(activeSongId)
            isRouteKnown -> songViewModel.endSession()
        }
    }

    val isBluetoothConnected by bluetoothViewModel.isConnected.collectAsState()
    val connectedDeviceName by bluetoothViewModel.connectedDeviceName.collectAsState(initial = null)
    val batteryStatus by bluetoothViewModel.batteryStatus.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val lowBatteryMessage = stringResource(R.string.battery_low_warning)

    LaunchedEffect(lowBatteryMessage) {
        bluetoothViewModel.lowBatteryWarnings.collect {
            snackbarHostState.showSnackbar(lowBatteryMessage)
        }
    }

    val lessonFeedbackErrorMessage = stringResource(R.string.lesson_feedback_command_failed)
    LaunchedEffect(lessonFeedbackErrorMessage, songViewModel) {
        songViewModel.lessonFeedbackErrors.collect {
            snackbarHostState.showSnackbar(lessonFeedbackErrorMessage)
        }
    }

    val saveProgressError = stringResource(R.string.lesson_save_progress_failed)
    val saveAttemptError = stringResource(R.string.lesson_save_attempt_failed)
    val deleteProgressError = stringResource(R.string.lesson_delete_progress_failed)
    val retry = stringResource(R.string.retry)
    LaunchedEffect(songViewModel, saveProgressError, saveAttemptError, deleteProgressError, retry) {
        songViewModel.lessonWriteErrors.collect { failure ->
            if (!failure.isCurrent()) return@collect
            val message = when (failure.operation) {
                LessonWriteOperation.SAVE_PROGRESS -> saveProgressError
                LessonWriteOperation.SAVE_ATTEMPT -> saveAttemptError
                LessonWriteOperation.DELETE_PROGRESS -> deleteProgressError
            }
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = retry,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) failure.retry()
        }
    }

    fun navigateToTopLevel(route: String) {
        val isTopLevelDestination = route == Routes.HOME ||
            route == Routes.SONG ||
            route == Routes.HARP ||
            route == Routes.PROGRESS ||
            route == Routes.SETTINGS

        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = isTopLevelRoute
            }
            launchSingleTop = true
            restoreState = isTopLevelDestination
        }
    }

    fun navigateToHome() {
        if (navController.currentDestination?.route == Routes.HOME) return

        navController.navigate(Routes.HOME) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = false
            }
            launchSingleTop = true
            restoreState = false
        }
    }

    fun navigateToSingleEntry(route: String) {
        if (navController.popBackStack(route, false)) return

        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    fun navigateToBluetooth() {
        navigateToSingleEntry(Routes.BLUETOOTH)
    }

    fun navigateToGuide() {
        navigateToSingleEntry(Routes.GUIDE)
    }

    fun navigateToSimulator() {
        navigateToSingleEntry(Routes.DEV_SIMULATOR)
    }

    fun navigateToSong(songId: String) {
        navigateToSingleEntry(Routes.createSongRoute(songId))
    }

    fun navigateToHarp(songId: String) {
        navigateToSingleEntry(Routes.createHarpRoute(songId))
    }

    fun navigateBackToSong(songId: String) {
        val songRoute = Routes.createSongRoute(songId)
        if (navController.popBackStack(songRoute, false)) return

        navController.navigate(songRoute) {
            popUpTo(Routes.HARP_PATTERN) {
                inclusive = true
            }
            launchSingleTop = true
        }
    }

    fun navigateBackFromCurrentRoute() {
        when {
            currentRoute == Routes.SONG_PATTERN -> {
                navigateToHome()
            }

            currentRoute == Routes.HARP_PATTERN && activeHarpSongId != null -> {
                navigateBackToSong(activeHarpSongId)
            }

            !navController.popBackStack() -> navigateToHome()
        }
    }

    fun onNavItemClick(targetRoute: String) {
        if (targetRoute == Routes.HOME) {
            navigateToHome()
            return
        }

        val finalRoute = if (targetRoute == Routes.SONG) {
            songViewModel.song.value?.id
                ?.takeIf { it.isNotBlank() }
                ?.let { songId -> Routes.createSongRoute(songId) }
                ?: Routes.SONG
        } else {
            targetRoute
        }

        navigateToTopLevel(finalRoute)
    }

    val lowWindow = isLowWindow()
    val showSideBar = lowWindow && currentRoute != null

    Row(modifier = Modifier.fillMaxSize()) {
        if (showSideBar) {
            NavSideBar(
                currentRoute = normalizedRoute,
                onNavigate = ::onNavItemClick
            )
        }

        Scaffold(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (showSideBar) {
                        Modifier.consumeWindowInsets(
                            NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)
                        )
                    } else {
                        Modifier
                    }
                ),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                val showGuideFab = showGuideButton &&
                    currentRoute != null &&
                    normalizedRoute in setOf(Routes.HOME, Routes.SONG, Routes.HARP, Routes.SETTINGS) &&
                    !(normalizedRoute == Routes.SONG && isLearningMode)
                if (showGuideFab) {
                    GuideFab(onClick = ::navigateToGuide)
                }
            },
            topBar = {
                val title = when (normalizedRoute) {
                    Routes.HOME -> stringResource(R.string.app_name)
                    Routes.PROGRESS -> stringResource(R.string.progress_title)
                    Routes.SETTINGS -> stringResource(R.string.nav_settings)
                    Routes.BLUETOOTH -> stringResource(R.string.title_bluetooth)
                    Routes.HARP -> stringResource(R.string.title_harp)
                    Routes.SONG -> stringResource(R.string.title_song_details)
                    Routes.GUIDE -> stringResource(R.string.key_info_screen_title)
                    Routes.DEV_SIMULATOR -> "Symulator harfy" //to jest tylko w trybie debug więc nie dodawałam tego do string.xml
                    else -> stringResource(R.string.app_name)
                }

                if (currentRoute != null) {
                    TopBar(
                        title = title,
                        onBackClick = ::navigateBackFromCurrentRoute,
                        showBackButton = !isTopLevelRoute,
                        isBluetoothConnected = isBluetoothConnected,
                        onBluetoothClick = ::navigateToBluetooth,
                        compact = lowWindow,
                        connectedDeviceName = connectedDeviceName,
                        batteryStatus = batteryStatus
                    )
                }
            },
            bottomBar = {
                if (currentRoute != null && !lowWindow) {
                    NavBar(
                        currentRoute = normalizedRoute,
                        onNavigate = ::onNavItemClick
                    )
                }
            }
        ) { innerPadding ->

            Box(modifier = Modifier.padding(innerPadding)) {
            NavHost(
                navController = navController,
                startDestination = Routes.HOME
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        viewModel = homeViewModel,
                        onNavigateToSong = { songId ->
                            navigateToSong(songId)
                        }
                    )
                }

                composable(Routes.PROGRESS) {
                    LearningStatisticsScreen(
                        viewModel = learningStatisticsViewModel
                    )
                }

                composable(Routes.SONG) {
                    SongEmptyScreen(
                        onNavigateToHome = {
                            navigateToTopLevel(Routes.HOME)
                        }
                    )
                }

                composable(
                    route = Routes.SONG_PATTERN,
                    arguments = listOf(
                        navArgument("songId") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val songId = backStackEntry.arguments?.getString("songId").orEmpty()
                    SongScreen(
                        songId = songId,
                        viewModel = songViewModel,
                        onNavigateToHarp = {
                            navigateToHarp(songId)
                        },
                        onNavigateToBluetooth = ::navigateToBluetooth,
                        onNavigateToGuide = ::navigateToGuide,
                        onNavigateToProgress = {
                            songViewModel.dismissLearningCompleteDialog()
                            navigateToTopLevel(Routes.PROGRESS)
                        }
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        viewModel = settingsViewModel,
                        onNavigateToBluetooth = ::navigateToBluetooth,
                        devTools = appContainer.devTools,
                        onNavigateToSimulator = ::navigateToSimulator
                    )
                }

                composable(
                    route = Routes.HARP_PATTERN,
                    arguments = listOf(
                        navArgument("songId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { backStackEntry ->
                    val targetSongId = backStackEntry.arguments?.getString("songId")
                    LaunchedEffect(targetSongId) {
                        harpViewModel.setTargetSong(targetSongId)
                    }
                    HarpScreen(
                        viewModel = harpViewModel,
                        onNavigateToBluetooth = ::navigateToBluetooth,
                        onBackToSong = {
                            targetSongId?.let(::navigateBackToSong)
                        },
                        onNavigateToGuide = ::navigateToGuide
                    )
                }

                composable(Routes.GUIDE) {
                    val guideViewModel: GuideViewModel = viewModel(factory = appContainer.guideViewModelFactory)
                    val tuningCatalog by guideViewModel.tuningCatalog.collectAsState()
                    GuideScreen(tuningCatalog, onRetryTuningCatalog = guideViewModel::retryTuningCatalog)
                }

                composable(Routes.BLUETOOTH) {
                    BluetoothScreen(
                        viewModel = bluetoothViewModel
                    )
                }

                appContainer.devTools?.let { devTools ->
                    composable(Routes.DEV_SIMULATOR) {
                        devTools.SimulatorPanel()
                    }
                }
            }

            if (currentRoute?.startsWith("song/") == true) {
                appContainer.devTools?.FloatingStrings(Modifier.fillMaxSize())
            }
            }
        }
    }
}

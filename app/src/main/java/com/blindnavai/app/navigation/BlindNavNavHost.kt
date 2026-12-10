package com.blindnavai.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.blindnavai.app.audio.GlobalActionEvent
import com.blindnavai.app.audio.SpeechPriority
import com.blindnavai.app.data.local.UserPreferences
import com.blindnavai.app.ui.components.BlindNavBottomNavBar
import com.blindnavai.app.ui.components.GlobalVoiceControlBar
import com.blindnavai.app.ui.screens.EmergencyAssistScreen
import com.blindnavai.app.ui.screens.HelpScreen
import com.blindnavai.app.ui.screens.HistoryScreen
import com.blindnavai.app.ui.screens.HomeScreen
import com.blindnavai.app.ui.screens.NavigationAssistScreen
import com.blindnavai.app.ui.screens.OfflineReadinessScreen
import com.blindnavai.app.ui.screens.OnboardingScreen
import com.blindnavai.app.ui.screens.PlacesCompassScreen
import com.blindnavai.app.ui.screens.PrivacyScreen
import com.blindnavai.app.ui.screens.ReadingAssistScreen
import com.blindnavai.app.ui.screens.SettingsScreen
import com.blindnavai.app.ui.screens.SplashScreen
import com.blindnavai.app.ui.screens.VoiceCommandScreen
import com.blindnavai.app.ui.viewmodel.BlindNavViewModelFactory
import com.blindnavai.app.ui.viewmodel.EmergencyAssistViewModel
import com.blindnavai.app.ui.viewmodel.GlobalAssistantViewModel
import com.blindnavai.app.ui.viewmodel.HistoryViewModel
import com.blindnavai.app.ui.viewmodel.NavigationAssistViewModel
import com.blindnavai.app.ui.viewmodel.OfflineReadinessViewModel
import com.blindnavai.app.ui.viewmodel.PlacesCompassViewModel
import com.blindnavai.app.ui.viewmodel.ReadingAssistViewModel
import com.blindnavai.app.ui.viewmodel.SettingsViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlindNavNavHost(
    assistantViewModel: GlobalAssistantViewModel,
    viewModelFactory: BlindNavViewModelFactory,
    preferences: UserPreferences?,
    onRequestVoicePermissionAndListen: () -> Unit,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    val assistantState by assistantViewModel.assistantState.collectAsStateWithLifecycle()
    val wakeWordState by assistantViewModel.wakeWordState.collectAsStateWithLifecycle()
    val speechCapability by assistantViewModel.speechCapability.collectAsStateWithLifecycle()
    val isSpeaking by assistantViewModel.isSpeaking.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    var scanSignal by remember { mutableIntStateOf(0) }
    var galleryImportSignal by remember { mutableIntStateOf(0) }
    var saveReadingSignal by remember { mutableIntStateOf(0) }
    var readDocumentSignal by remember { mutableIntStateOf(0) }
    var torchSignal by remember { mutableIntStateOf(0) }
    var pendingTorchExplicit by remember { mutableStateOf<Boolean?>(null) }
    var savePlaceSignal by remember { mutableIntStateOf(0) }
    var pendingSavePlaceLabel by remember { mutableStateOf<String?>(null) }
    var startNavSignal by remember { mutableIntStateOf(0) }
    var stopNavSignal by remember { mutableIntStateOf(0) }
    var repeatObstacleSignal by remember { mutableIntStateOf(0) }
    var destinationSignal by remember { mutableIntStateOf(0) }
    var pendingDestinationQuery by remember { mutableStateOf<String?>(null) }
    var historySearchSignal by remember { mutableIntStateOf(0) }
    var pendingHistoryQuery by remember { mutableStateOf<String?>(null) }
    var replayLatestHistorySignal by remember { mutableIntStateOf(0) }

    fun navigateTo(route: BlindNavRoute, announce: Boolean = true) {
        navController.navigate(route.route) {
            launchSingleTop = true
        }
        assistantViewModel.onRouteChanged(route)
        if (announce) {
            assistantViewModel.speakScreenAnnouncement(
                "Opened ${route.spokenLabel}",
                SpeechPriority.SYSTEM
            )
        }
    }

    LaunchedEffect(Unit) {
        assistantViewModel.globalEvents.collect { event ->
            when (event) {
                is GlobalActionEvent.NavigateTo -> navigateTo(event.route, announce = false)
                GlobalActionEvent.NavigateBack -> {
                    if (navController.previousBackStackEntry != null) navController.popBackStack()
                }

                GlobalActionEvent.StartNavigation -> {
                    if (navController.currentDestination?.route != BlindNavRoute.Navigate.route) {
                        navigateTo(BlindNavRoute.Navigate, announce = false)
                    }
                    startNavSignal += 1
                }

                GlobalActionEvent.StopNavigation -> {
                    stopNavSignal += 1
                }

                GlobalActionEvent.RepeatLastObstacle -> {
                    repeatObstacleSignal += 1
                }

                GlobalActionEvent.TriggerScan -> {
                    if (navController.currentDestination?.route != BlindNavRoute.Read.route) {
                        navigateTo(BlindNavRoute.Read, announce = false)
                    }
                    scanSignal += 1
                }

                GlobalActionEvent.OpenGalleryImport -> {
                    if (navController.currentDestination?.route != BlindNavRoute.Read.route) {
                        navigateTo(BlindNavRoute.Read, announce = false)
                    }
                    galleryImportSignal += 1
                }

                GlobalActionEvent.SaveReadingToHistory -> {
                    saveReadingSignal += 1
                }

                GlobalActionEvent.ReadCurrentDocument -> {
                    readDocumentSignal += 1
                }

                is GlobalActionEvent.NavigateToDestination -> {
                    if (navController.currentDestination?.route != BlindNavRoute.Places.route) {
                        navigateTo(BlindNavRoute.Places, announce = false)
                    }
                    pendingDestinationQuery = event.destinationQuery
                    destinationSignal += 1
                }

                is GlobalActionEvent.ToggleTorch -> {
                    pendingTorchExplicit = event.explicitEnabled
                    torchSignal += 1
                }

                is GlobalActionEvent.SavePlace -> {
                    if (navController.currentDestination?.route != BlindNavRoute.Places.route) {
                        navigateTo(BlindNavRoute.Places, announce = false)
                    }
                    pendingSavePlaceLabel = event.label
                    savePlaceSignal += 1
                }

                is GlobalActionEvent.SearchHistory -> {
                    if (navController.currentDestination?.route != BlindNavRoute.History.route) {
                        navigateTo(BlindNavRoute.History, announce = false)
                    }
                    pendingHistoryQuery = event.query
                    historySearchSignal += 1
                }

                GlobalActionEvent.ReplayLatestHistory -> {
                    if (navController.currentDestination?.route != BlindNavRoute.History.route) {
                        navigateTo(BlindNavRoute.History, announce = false)
                    }
                    replayLatestHistorySignal += 1
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            NavHost(
                navController = navController,
                startDestination = BlindNavRoute.Splash.route,
                modifier = Modifier.fillMaxSize()
            ) {
                composable(BlindNavRoute.Splash.route) {
                    SplashScreen(
                        isOnboardingCompleted = preferences?.safetyDisclaimerAccepted,
                        onNavigateNext = { completed ->
                            val target = if (completed) {
                                BlindNavRoute.Navigate.route
                            } else {
                                BlindNavRoute.Onboarding.route
                            }
                            navController.navigate(target) {
                                popUpTo(BlindNavRoute.Splash.route) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable(BlindNavRoute.Onboarding.route) {
                    OnboardingScreen(
                        onReadDisclaimerAloud = assistantViewModel::readSafetyDisclaimerAloud,
                        onCompleteOnboarding = {
                            assistantViewModel.completeOnboarding()
                            navController.navigate(BlindNavRoute.Navigate.route) {
                                popUpTo(BlindNavRoute.Onboarding.route) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable(BlindNavRoute.Home.route) {
                    HomeScreen(
                        assistantState = assistantState,
                        wakeWordState = wakeWordState,
                        speechCapability = speechCapability,
                        isSpeaking = isSpeaking,
                        onMicrophoneClick = onRequestVoicePermissionAndListen,
                        onStopListening = assistantViewModel::stopListening,
                        onStopSpeaking = assistantViewModel::stopSpeaking,
                        onConfirmPrompt = assistantViewModel::confirmConversationPrompt,
                        onDenyPrompt = assistantViewModel::denyConversationPrompt,
                        onRunCommandDirectly = assistantViewModel::executeCommandDirectly,
                        onNavigate = { route -> navigateTo(route, announce = true) }
                    )
                }

                composable(BlindNavRoute.Navigate.route) {
                    LaunchedEffect(Unit) { assistantViewModel.onRouteChanged(BlindNavRoute.Navigate) }
                    val vm: NavigationAssistViewModel = viewModel(factory = viewModelFactory)
                    NavigationAssistScreen(
                        handsFreeEnabled = preferences?.wakeWordEnabled == true,
                        onVoicePermissionChanged = assistantViewModel::refreshHandsFreeListening,
                        mirrorPreview = preferences?.mirrorCameraPreview == true,
                        preferredCameraIndex = preferences?.preferredCameraIndex ?: -1,
                        viewModel = vm,
                        startNavSignal = startNavSignal,
                        stopNavSignal = stopNavSignal,
                        repeatObstacleSignal = repeatObstacleSignal,
                        torchSignal = torchSignal,
                        torchExplicitEnabled = pendingTorchExplicit,
                        onConsumeStartNavSignal = { startNavSignal = 0 },
                        onConsumeStopNavSignal = { stopNavSignal = 0 },
                        onConsumeRepeatObstacleSignal = { repeatObstacleSignal = 0 },
                        onConsumeTorchSignal = {
                            torchSignal = 0
                            pendingTorchExplicit = null
                        },
                        onOpenHome = { navigateTo(BlindNavRoute.Home) },
                        onVoiceCommand = onRequestVoicePermissionAndListen
                    )
                }

                composable(BlindNavRoute.Read.route) {
                    val vm: ReadingAssistViewModel = viewModel(factory = viewModelFactory)
                    ReadingAssistScreen(
                        mirrorPreview = preferences?.mirrorCameraPreview == true,
                        preferredCameraIndex = preferences?.preferredCameraIndex ?: -1,
                        viewModel = vm,
                        scanSignal = scanSignal,
                        galleryImportSignal = galleryImportSignal,
                        saveReadingSignal = saveReadingSignal,
                        readDocumentSignal = readDocumentSignal,
                        torchSignal = torchSignal,
                        torchExplicitEnabled = pendingTorchExplicit,
                        onConsumeScanSignal = { scanSignal = 0 },
                        onConsumeGalleryImportSignal = { galleryImportSignal = 0 },
                        onConsumeSaveReadingSignal = { saveReadingSignal = 0 },
                        onConsumeReadDocumentSignal = { readDocumentSignal = 0 },
                        onConsumeTorchSignal = {
                            torchSignal = 0
                            pendingTorchExplicit = null
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BlindNavRoute.Voice.route) {
                    VoiceCommandScreen(
                        assistantState = assistantState,
                        wakeWordState = wakeWordState,
                        speechCapability = speechCapability,
                        isSpeaking = isSpeaking,
                        onStartVoiceCommand = onRequestVoicePermissionAndListen,
                        onStopVoiceListening = assistantViewModel::stopListening,
                        onStopSpeaking = assistantViewModel::stopSpeaking,
                        onConfirmPrompt = assistantViewModel::confirmConversationPrompt,
                        onDenyPrompt = assistantViewModel::denyConversationPrompt,
                        onRunCommandDirectly = assistantViewModel::executeCommandDirectly,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BlindNavRoute.Places.route) {
                    val vm: PlacesCompassViewModel = viewModel(factory = viewModelFactory)
                    PlacesCompassScreen(
                        viewModel = vm,
                        savePlaceSignal = savePlaceSignal,
                        savePlaceLabel = pendingSavePlaceLabel,
                        destinationQuery = pendingDestinationQuery,
                        destinationSignal = destinationSignal,
                        stopNavSignal = stopNavSignal,
                        onConsumeSavePlaceSignal = {
                            savePlaceSignal = 0
                            pendingSavePlaceLabel = null
                        },
                        onConsumeDestinationSignal = {
                            destinationSignal = 0
                            pendingDestinationQuery = null
                        },
                        onConsumeStopNavSignal = {
                            stopNavSignal = 0
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BlindNavRoute.Emergency.route) {
                    val emergencyVm: EmergencyAssistViewModel = viewModel(factory = viewModelFactory)
                    EmergencyAssistScreen(
                        viewModel = emergencyVm,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BlindNavRoute.History.route) {
                    val vm: HistoryViewModel = viewModel(factory = viewModelFactory)
                    HistoryScreen(
                        viewModel = vm,
                        voiceSearchQuery = pendingHistoryQuery,
                        voiceSearchSignal = historySearchSignal,
                        replayLatestSignal = replayLatestHistorySignal,
                        onConsumeSearchSignal = {
                            historySearchSignal = 0
                            pendingHistoryQuery = null
                        },
                        onConsumeReplayLatestSignal = {
                            replayLatestHistorySignal = 0
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BlindNavRoute.Settings.route) {
                    val vm: SettingsViewModel = viewModel(factory = viewModelFactory)
                    SettingsScreen(
                        viewModel = vm,
                        onReplayOnboarding = {
                            navController.navigate(BlindNavRoute.Onboarding.route) {
                                launchSingleTop = true
                            }
                        },
                        onOpenOfflineReadiness = {
                            navigateTo(BlindNavRoute.OfflineReadiness, announce = true)
                        },
                        onOpenPrivacy = {
                            navigateTo(BlindNavRoute.Privacy, announce = true)
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BlindNavRoute.OfflineReadiness.route) {
                    val vm: OfflineReadinessViewModel = viewModel(factory = viewModelFactory)
                    OfflineReadinessScreen(
                        viewModel = vm,
                        onOpenTtsSettings = {
                            navigateTo(BlindNavRoute.Settings, announce = true)
                        },
                        onOpenVoiceFallback = {
                            navigateTo(BlindNavRoute.Voice, announce = true)
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BlindNavRoute.Privacy.route) {
                    val settingsVm: SettingsViewModel = viewModel(factory = viewModelFactory)
                    val context = LocalContext.current
                    PrivacyScreen(
                        onSpeakSummary = assistantViewModel::speakScreenAnnouncement,
                        onOpenOfflineReadiness = {
                            navigateTo(BlindNavRoute.OfflineReadiness, announce = true)
                        },
                        onClearAllLocalData = {
                            settingsVm.clearAllLocalData(context)
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BlindNavRoute.Help.route) {
                    HelpScreen(
                        onSpeakGuide = assistantViewModel::speakScreenAnnouncement,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }

        val imeVisible = WindowInsets.isImeVisible
        val showGlobalBar = currentRoute != null && currentRoute != BlindNavRoute.Navigate.route &&
            currentRoute != BlindNavRoute.Splash.route &&
            currentRoute != BlindNavRoute.Onboarding.route &&
            currentRoute != BlindNavRoute.Home.route &&
            currentRoute != BlindNavRoute.Voice.route

        if (showGlobalBar && !imeVisible) {
            GlobalVoiceControlBar(
                assistantState = assistantState,
                wakeWordState = wakeWordState,
                speechCapability = speechCapability,
                isSpeaking = isSpeaking,
                onMicrophoneClick = onRequestVoicePermissionAndListen,
                onStopListening = assistantViewModel::stopListening,
                onStopSpeaking = assistantViewModel::stopSpeaking,
                onConfirmPrompt = assistantViewModel::confirmConversationPrompt,
                onDenyPrompt = assistantViewModel::denyConversationPrompt
            )
        }

        val showBottomNav = currentRoute != null && currentRoute != BlindNavRoute.Navigate.route &&
            currentRoute != BlindNavRoute.Splash.route &&
            currentRoute != BlindNavRoute.Onboarding.route

        if (showBottomNav && !imeVisible) {
            BlindNavBottomNavBar(
                currentRoute = currentRoute,
                onNavigate = { targetRoute ->
                    if (currentRoute != targetRoute.route) {
                        navController.navigate(targetRoute.route) {
                            popUpTo(BlindNavRoute.Navigate.route) {
                                inclusive = false
                            }
                            launchSingleTop = true
                        }
                        assistantViewModel.onRouteChanged(targetRoute)
                        assistantViewModel.speakScreenAnnouncement(
                            "Opened ${targetRoute.spokenLabel}",
                            SpeechPriority.SYSTEM
                        )
                    }
                }
            )
        }
    }
}

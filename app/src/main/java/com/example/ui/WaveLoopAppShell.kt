package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.audio.BatterySaverPolicy
import com.example.audio.CaptureWorkflowMode
import com.example.audio.MicrophoneDescriptorHelper
import com.example.audio.RecordingStatus
import com.example.audio.openAirplaneModeSettings
import com.example.data.AudioMediaPermissionHelper
import com.example.ui.components.AirplaneModeTipOverlay
import com.example.ui.components.AuthorNoteLeftDialog
import com.example.ui.components.LocalMarqueePaused
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.screens.ArchiveScreen
import com.example.ui.screens.RecorderScreen
import com.example.ui.tour.LocalTourTargetRegistry
import com.example.ui.tour.SpotlightTourOverlay
import com.example.ui.tour.TourTargetRegistry
import com.example.util.Formatters

const val ROUTE_STUDIO = "studio"
const val ROUTE_ARCHIVE = "archive"

internal fun shouldShowAirplaneModeTipOnSessionStart(
    workflowMode: CaptureWorkflowMode,
    isTourActive: Boolean,
    isAirplaneModeOn: Boolean,
    isBluetoothMic: Boolean
): Boolean {
    return workflowMode != CaptureWorkflowMode.HANDHELD &&
        !isTourActive &&
        !isAirplaneModeOn &&
        !isBluetoothMic
}

@Composable
fun WaveLoopAppShell(
    viewModel: RecorderViewModel
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_STUDIO

    val recordingState by viewModel.recordingState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val audioCapabilities by viewModel.audioCapabilities.collectAsStateWithLifecycle()
    val batteryUsageEstimate by viewModel.batteryUsageEstimate.collectAsStateWithLifecycle()
    val storageUsageEstimate by viewModel.storageUsageEstimate.collectAsStateWithLifecycle()
    val archiveState by viewModel.archiveUiState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val playbackInspectorState by viewModel.playbackInspectorState.collectAsStateWithLifecycle()
    val transientMessage by viewModel.transientMessage.collectAsStateWithLifecycle()
    val updateUiState by viewModel.updateUiState.collectAsStateWithLifecycle()
    val uiTourState by viewModel.uiTourState.collectAsStateWithLifecycle()
    val pendingMediaConsent by viewModel.pendingMediaConsent.collectAsStateWithLifecycle()
    val shouldAutoPromptAudio by viewModel.shouldAutoPromptAudioPermission.collectAsStateWithLifecycle()

    val requiredAudioPermission = remember { AudioMediaPermissionHelper.requiredPermission() }
    var hasAudioReadPermission by remember {
        mutableStateOf(AudioMediaPermissionHelper.hasAudioReadPermission(context))
    }
    var audioBannerDismissed by rememberSaveable { mutableStateOf(false) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val nowHasPermission = granted || AudioMediaPermissionHelper.hasAudioReadPermission(context)
        hasAudioReadPermission = nowHasPermission
        viewModel.onAudioMediaPermissionChanged(nowHasPermission)
    }

    val mediaConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onMediaConsentResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(pendingMediaConsent) {
        val pending = pendingMediaConsent ?: return@LaunchedEffect
        runCatching {
            mediaConsentLauncher.launch(
                IntentSenderRequest.Builder(pending.intentSender).build()
            )
        }.onFailure {
            viewModel.onMediaConsentResult(false)
        }
    }

    LaunchedEffect(shouldAutoPromptAudio, uiTourState.isActive, hasAudioReadPermission) {
        if (shouldAutoPromptAudio &&
            !uiTourState.isActive &&
            requiredAudioPermission != null &&
            !hasAudioReadPermission
        ) {
            viewModel.consumeAutoPromptAudioPermission()
            audioPermissionLauncher.launch(requiredAudioPermission)
        }
    }

    var showAuthorNoteDialog by rememberSaveable { mutableStateOf(false) }
    var showAirplaneModeTip by remember { mutableStateOf(false) }
    var airplaneTipKey by remember { mutableIntStateOf(0) }
    var previousStatus by remember { mutableStateOf(recordingState.status) }
    val tourTargetRegistry = remember { TourTargetRegistry() }

    val snackbarHostState = remember { SnackbarHostState() }

    val activeMessage = transientMessage
        ?: recordingState.errorMessage
        ?: playbackState.errorMessage

    LaunchedEffect(activeMessage) {
        if (activeMessage != null) {
            snackbarHostState.showSnackbar(activeMessage)
            viewModel.clearTransientMessage()
        }
    }

    LaunchedEffect(recordingState.status) {
        val currentStatus = recordingState.status
        val justStartedSession = previousStatus == RecordingStatus.IDLE &&
            currentStatus != RecordingStatus.IDLE &&
            currentStatus != RecordingStatus.PAUSED_LOW_BATTERY
        previousStatus = currentStatus

        if (currentStatus == RecordingStatus.IDLE) {
            showAirplaneModeTip = false
        } else if (justStartedSession && !uiTourState.isActive) {
            val airplaneOn = viewModel.refreshAirplaneMode()
            val selectedMic = audioCapabilities.availableMicrophones.firstOrNull {
                it.stableKey == settings.selectedMicKey
            }
            val isBluetoothMic = selectedMic != null &&
                MicrophoneDescriptorHelper.isBluetoothType(selectedMic.deviceType)
            if (shouldShowAirplaneModeTipOnSessionStart(
                    workflowMode = recordingState.workflowMode,
                    isTourActive = uiTourState.isActive,
                    isAirplaneModeOn = airplaneOn,
                    isBluetoothMic = isBluetoothMic
                )
            ) {
                airplaneTipKey++
                showAirplaneModeTip = true
            }
        }
    }

    var wasInArchive by remember { mutableStateOf(false) }
    LaunchedEffect(currentRoute) {
        if (currentRoute == ROUTE_ARCHIVE) {
            wasInArchive = true
        } else if (wasInArchive) {
            wasInArchive = false
            viewModel.releaseArchiveMemoryCache()
        }
    }

    fun navigateTo(route: String) {
        if (route == ROUTE_ARCHIVE) {
            viewModel.refreshRecordings()
        } else if (currentRoute == ROUTE_ARCHIVE) {
            viewModel.releaseArchiveMemoryCache()
        }
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(uiTourState.isActive, uiTourState.currentStep?.route) {
        val targetRoute = uiTourState.currentStep?.route ?: return@LaunchedEffect
        if (uiTourState.isActive && currentRoute != targetRoute) {
            navigateTo(targetRoute)
        }
    }

    val isBatterySaverDimmed = recordingState.batterySaverUiDimmed &&
        !uiTourState.isActive &&
        !showAuthorNoteDialog &&
        !updateUiState.showUpdateDialog &&
        !showAirplaneModeTip

    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }
    var isAppResumed by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isAppResumed = true
                    viewModel.refreshBatteryTelemetry()
                    if (viewModel.refreshAirplaneMode()) {
                        showAirplaneModeTip = false
                    }
                    val permNow = AudioMediaPermissionHelper.hasAudioReadPermission(context)
                    if (permNow != hasAudioReadPermission) {
                        hasAudioReadPermission = permNow
                        if (permNow) {
                            viewModel.onAudioMediaPermissionChanged(true)
                        }
                    } else if (currentRoute == ROUTE_ARCHIVE) {
                        viewModel.refreshRecordings()
                    }
                }
                Lifecycle.Event.ON_PAUSE -> isAppResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val applyDimBrightness = isBatterySaverDimmed && isAppResumed
    DisposableEffect(activity, applyDimBrightness) {
        val window = activity?.window
        if (window != null) {
            val lp = window.attributes
            lp.screenBrightness = if (applyDimBrightness) {
                BatterySaverPolicy.DIMMED_SCREEN_BRIGHTNESS
            } else {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            window.attributes = lp
        }
        onDispose {
            val currentWindow = activity?.window
            if (currentWindow != null && applyDimBrightness) {
                val lp = currentWindow.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                currentWindow.attributes = lp
            }
        }
    }

    CompositionLocalProvider(
        LocalTourTargetRegistry provides tourTargetRegistry,
        LocalMarqueePaused provides recordingState.batterySaverUiDimmed
    ) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_STUDIO,
                            onClick = { navigateTo(ROUTE_STUDIO) },
                            icon = {
                                Icon(
                                    imageVector = if (currentRoute == ROUTE_STUDIO) {
                                        Icons.Rounded.GraphicEq
                                    } else {
                                        Icons.Outlined.GraphicEq
                                    },
                                    contentDescription = stringResource(R.string.nav_studio)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            modifier = Modifier.testTag("nav_studio_tab")
                        )

                        NavigationBarItem(
                            selected = currentRoute == ROUTE_ARCHIVE,
                            onClick = { navigateTo(ROUTE_ARCHIVE) },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (archiveState.totalFiles > 0) {
                                            Badge { Text("${archiveState.totalFiles}") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (currentRoute == ROUTE_ARCHIVE) {
                                            Icons.Rounded.LibraryMusic
                                        } else {
                                            Icons.Outlined.LibraryMusic
                                        },
                                        contentDescription = stringResource(R.string.nav_archive)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_archive)) },
                            modifier = Modifier.testTag("nav_archive_tab")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .statusBarsPadding()
                    ) {
                        NavigationRailItem(
                            selected = currentRoute == ROUTE_STUDIO,
                            onClick = { navigateTo(ROUTE_STUDIO) },
                            icon = {
                                Icon(
                                    imageVector = if (currentRoute == ROUTE_STUDIO) {
                                        Icons.Rounded.GraphicEq
                                    } else {
                                        Icons.Outlined.GraphicEq
                                    },
                                    contentDescription = stringResource(R.string.nav_studio)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            modifier = Modifier.testTag("nav_studio_rail")
                        )

                        NavigationRailItem(
                            selected = currentRoute == ROUTE_ARCHIVE,
                            onClick = { navigateTo(ROUTE_ARCHIVE) },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (archiveState.totalFiles > 0) {
                                            Badge { Text("${archiveState.totalFiles}") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (currentRoute == ROUTE_ARCHIVE) {
                                            Icons.Rounded.LibraryMusic
                                        } else {
                                            Icons.Outlined.LibraryMusic
                                        },
                                        contentDescription = stringResource(R.string.nav_archive)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_archive)) },
                            modifier = Modifier.testTag("nav_archive_rail")
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_STUDIO
                    ) {
                        composable(ROUTE_STUDIO) {
                            RecorderScreen(
                                recordingState = recordingState,
                                settings = settings,
                                audioCapabilities = audioCapabilities,
                                batteryUsageEstimate = batteryUsageEstimate,
                                storageUsageEstimate = storageUsageEstimate,
                                onProbeCapabilities = viewModel::probeAudioCapabilities,
                                onRefreshStorage = viewModel::refreshStorage,
                                onStartRecording = { viewModel.startRecording(context) },
                                onPauseRecording = { viewModel.pauseRecording(context) },
                                onResumeRecording = { viewModel.resumeRecording(context) },
                                onSplitSegmentNow = { viewModel.splitSegmentNow(context) },
                                onTriggerNextNow = { viewModel.triggerNextCycleNow(context) },
                                onStopRecording = { viewModel.stopRecording(context) },
                                onRecordingDurationChanged = viewModel::setRecordingDurationSeconds,
                                onIntervalChanged = viewModel::setIntervalSeconds,
                                onContinuousNoGapChanged = viewModel::setContinuousNoGap,
                                onSelectedMicChanged = viewModel::setSelectedMicKey,
                                onAudioInputSourceChanged = viewModel::setAudioInputSource,
                                onQualityChanged = viewModel::setAudioQuality,
                                onFileFormatChanged = viewModel::setFileFormat,
                                onVisualizerModeChanged = viewModel::setVisualizerMode,
                                onGpsTagModeChanged = viewModel::setGpsTagMode,
                                onLowCutFilterChanged = viewModel::setLowCutFilterHz,
                                onAcousticTriggerChanged = viewModel::setAcousticTriggerConfig,
                                onWorkflowModeChanged = viewModel::setWorkflowMode,
                                onHandheldRecordingDurationEnabledChanged = viewModel::setHandheldRecordingDurationEnabled,
                                onShowMessage = viewModel::showMessage,
                                onScheduleChanged = viewModel::setSchedule,
                                onBatteryProtectionChanged = viewModel::setBatteryProtectionEnabled,
                                onBatteryThresholdChanged = viewModel::setMinBatteryThresholdPercent,
                                updateUiState = updateUiState,
                                onOpenAuthorNote = { showAuthorNoteDialog = true },
                                onOpenUpdateDialog = viewModel::openUpdateDialog,
                                onOpenArchive = { navigateTo(ROUTE_ARCHIVE) },
                                activeTourTarget = uiTourState.currentStep?.targetId
                            )
                        }
                        composable(ROUTE_ARCHIVE) {
                            ArchiveScreen(
                                archiveState = archiveState,
                                playbackState = playbackState,
                                playbackInspectorState = playbackInspectorState,
                                storageUsageEstimate = storageUsageEstimate,
                                isRecordingActive = recordingState.status != RecordingStatus.IDLE,
                                showAudioAutoDetectPrompt = !archiveState.isCustomFolder &&
                                    requiredAudioPermission != null &&
                                    !hasAudioReadPermission &&
                                    !audioBannerDismissed,
                                onRequestAudioPermission = {
                                    requiredAudioPermission?.let { perm ->
                                        viewModel.markAudioPermissionPrompted()
                                        audioPermissionLauncher.launch(perm)
                                    }
                                },
                                onOpenAppSettings = {
                                    runCatching {
                                        val settingsIntent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null)
                                        )
                                        context.startActivity(settingsIntent)
                                    }.onFailure {
                                        viewModel.showMessage("Could not open app settings.")
                                    }
                                },
                                onDismissAudioAutoDetectPrompt = { audioBannerDismissed = true },
                                onRefresh = viewModel::refreshRecordings,
                                onSelectCustomFolder = { uri ->
                                    viewModel.selectCustomRecordingsFolder(context, uri)
                                },
                                onResetDefaultFolder = viewModel::resetRecordingsFolderToDefault,
                                onBlockedFolderChange = {
                                    viewModel.showMessage("Stop recording before changing the save folder.")
                                },
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onSortOrderChange = viewModel::updateSortOrder,
                                onInspectRecording = viewModel::inspectRecording,
                                onTimeRangeChanged = viewModel::updatePlaybackTimeRange,
                                onTogglePlay = viewModel::togglePlayback,
                                onSeekPlayback = viewModel::seekPlayback,
                                onStopPlayback = viewModel::stopPlayback,
                                onRenameRecording = viewModel::renameRecording,
                                onDeleteRecording = viewModel::deleteRecording,
                                onExportRecording = viewModel::exportRecording,
                                onGoToStudio = { navigateTo(ROUTE_STUDIO) },
                                activeTourTarget = uiTourState.currentStep?.targetId
                            )
                        }
                    }
                }
            }
        }

        AuthorNoteLeftDialog(
            visible = showAuthorNoteDialog,
            updateUiState = updateUiState,
            isRecordingActive = recordingState.status != RecordingStatus.IDLE,
            onDismiss = { showAuthorNoteDialog = false },
            onStartUiTour = {
                showAuthorNoteDialog = false
                viewModel.startUiTour()
            },
            onCheckUpdatesNow = viewModel::checkForUpdatesManual,
            onViewUpdatePopup = {
                showAuthorNoteDialog = false
                viewModel.openUpdateDialog()
            }
        )

        val availableUpdate = updateUiState.availableUpdate
        if (updateUiState.showUpdateDialog &&
            availableUpdate != null &&
            recordingState.status == RecordingStatus.IDLE
        ) {
            UpdateAvailableDialog(
                update = availableUpdate,
                installedVersion = updateUiState.installedVersion,
                onConfirmYesUpdate = {
                    val targetUrl = availableUpdate.preferredDownloadUrl
                    viewModel.dismissUpdateDialog()
                    if (targetUrl.isBlank()) {
                        viewModel.showMessage("No GitHub release download URL was found.")
                    } else {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            viewModel.showMessage("Could not open browser for APK download.")
                        }
                    }
                },
                onLater = viewModel::dismissUpdateDialog,
                onSkipVersion = { viewModel.skipUpdateVersion(availableUpdate.tagName) }
            )
        }

        AnimatedVisibility(
            visible = isBatterySaverDimmed,
            enter = fadeIn(tween(350)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.74f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { viewModel.wakeBatterySaverUi() }
                    )
                    .testTag("battery_saver_dim_overlay"),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 88.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.58f),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Battery Saver Active • ${Formatters.formatDurationHms(recordingState.totalSessionElapsedMs)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                        Text(
                            text = "Audio quality unchanged • Tap anywhere to wake",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.48f)
                        )
                    }
                }
            }
        }

        AirplaneModeTipOverlay(
            visible = showAirplaneModeTip && recordingState.workflowMode != CaptureWorkflowMode.HANDHELD,
            tipKey = airplaneTipKey,
            recordingState = recordingState,
            settings = settings,
            onOpenAirplaneSettings = {
                if (!openAirplaneModeSettings(context)) {
                    viewModel.showMessage("Could not open Airplane Mode settings.")
                }
            },
            onDismiss = { showAirplaneModeTip = false }
        )

        SpotlightTourOverlay(
            tourState = uiTourState,
            registry = tourTargetRegistry,
            onNext = viewModel::nextUiTourStep,
            onPrevious = viewModel::previousUiTourStep,
            onSkip = viewModel::finishOrSkipUiTour
        )
    }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

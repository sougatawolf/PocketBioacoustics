package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.PaddingValues
import com.example.R
import com.example.audio.AcousticTriggerConfig
import com.example.audio.AudioCapabilities
import com.example.audio.AudioInputSource
import com.example.audio.AudioQuality
import com.example.audio.BatteryUsageEstimate
import com.example.audio.BluetoothAudioRouteController
import com.example.audio.CaptureWorkflowMode
import com.example.audio.GpsTagMode
import com.example.audio.MicrophoneDescriptorHelper
import com.example.audio.RecordingFileFormat
import com.example.audio.RecordingState
import com.example.audio.RecordingStatus
import com.example.audio.StorageUsageEstimate
import com.example.audio.VisualizerMode
import com.example.data.RecorderSettings
import com.example.data.RecordingSchedule
import com.example.data.ScheduleMode
import com.example.ui.UpdateUiState
import com.example.ui.components.AcousticTriggerCard
import com.example.ui.components.AudioVisualizerPanel
import com.example.ui.components.BatteryIconGraphic
import com.example.ui.components.BatterySettingsCard
import com.example.ui.components.CompactTelemetryStorageStrip
import com.example.ui.components.IntervalSettingsCard
import com.example.ui.components.LowCutFilterButton
import com.example.ui.components.LowCutFilterCard
import com.example.ui.components.RecordingDurationCard
import com.example.ui.components.SampleRateSelectorCard
import com.example.ui.components.ScheduleSettingsCard
import com.example.ui.components.autoScrollMarquee
import com.example.ui.tour.LocalTourTargetRegistry
import com.example.ui.tour.TourTargetId
import com.example.ui.tour.tourTarget
import com.example.util.Formatters
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RecorderScreen(
    recordingState: RecordingState,
    settings: RecorderSettings,
    audioCapabilities: AudioCapabilities,
    batteryUsageEstimate: BatteryUsageEstimate,
    storageUsageEstimate: StorageUsageEstimate,
    onProbeCapabilities: () -> Unit,
    onRefreshStorage: () -> Unit,
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onSplitSegmentNow: () -> Unit,
    onTriggerNextNow: () -> Unit,
    onStopRecording: () -> Unit,
    onRecordingDurationChanged: (Int) -> Unit,
    onIntervalChanged: (Int) -> Unit,
    onContinuousNoGapChanged: (Boolean) -> Unit,
    onSelectedMicChanged: (String) -> Unit,
    onAudioInputSourceChanged: (AudioInputSource) -> Unit,
    onQualityChanged: (AudioQuality) -> Unit,
    onFileFormatChanged: (RecordingFileFormat) -> Unit,
    onVisualizerModeChanged: (VisualizerMode) -> Unit,
    onGpsTagModeChanged: (GpsTagMode) -> Unit,
    onLowCutFilterChanged: (Int) -> Unit,
    onAcousticTriggerChanged: (AcousticTriggerConfig) -> Unit,
    onWorkflowModeChanged: (CaptureWorkflowMode) -> Unit,
    onHandheldRecordingDurationEnabledChanged: (Boolean) -> Unit = {},
    onShowMessage: (String) -> Unit,
    onScheduleChanged: (RecordingSchedule) -> Unit,
    onBatteryProtectionChanged: (Boolean) -> Unit,
    onBatteryThresholdChanged: (Int) -> Unit,
    updateUiState: UpdateUiState,
    onOpenAuthorNote: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onOpenArchive: () -> Unit,
    activeTourTarget: TourTargetId? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    fun checkLocationGranted(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasLocationPermission by remember {
        mutableStateOf(checkLocationGranted())
    }
    var pendingGpsMode by remember { mutableStateOf<GpsTagMode?>(null) }
    var micPermissionRequestedOnce by remember { mutableStateOf(false) }
    var pendingRecordStartAfterBtPermission by remember { mutableStateOf(false) }

    fun isSelectedMicBluetooth(): Boolean {
        val option = audioCapabilities.availableMicrophones.firstOrNull {
            it.stableKey == settings.selectedMicKey
        } ?: return false
        return MicrophoneDescriptorHelper.isBluetoothType(option.deviceType)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                hasMicPermission = granted
                hasLocationPermission = checkLocationGranted()
                if (granted) {
                    onProbeCapabilities()
                }
                onRefreshStorage()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            checkLocationGranted()
        hasLocationPermission = granted
        val targetMode = pendingGpsMode
        pendingGpsMode = null
        if (granted && targetMode != null) {
            onGpsTagModeChanged(targetMode)
        } else if (!granted) {
            onShowMessage("Location permission is needed to geotag recordings.")
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onStartRecording()
    }

    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val shouldStartAfter = pendingRecordStartAfterBtPermission
        pendingRecordStartAfterBtPermission = false
        if (granted) {
            onProbeCapabilities()
            if (shouldStartAfter) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    onStartRecording()
                }
            }
        } else {
            onShowMessage("Nearby devices permission is needed to record from a Bluetooth mic.")
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        micPermissionRequestedOnce = true
        if (granted) {
            onProbeCapabilities()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                isSelectedMicBluetooth() &&
                !BluetoothAudioRouteController.hasBluetoothConnectPermission(context)
            ) {
                pendingRecordStartAfterBtPermission = true
                bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                return@rememberLauncherForActivityResult
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onStartRecording()
            }
        }
    }

    fun handleGpsModeSelected(mode: GpsTagMode) {
        if (mode == GpsTagMode.OFF || hasLocationPermission || checkLocationGranted()) {
            hasLocationPermission = checkLocationGranted()
            onGpsTagModeChanged(mode)
        } else {
            pendingGpsMode = mode
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    fun triggerStartFlow() {
        if (!hasMicPermission) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            isSelectedMicBluetooth() &&
            !BluetoothAudioRouteController.hasBluetoothConnectPermission(context)
        ) {
            pendingRecordStartAfterBtPermission = true
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onStartRecording()
        }
    }

    val studioScrollState = rememberScrollState()
    val tourRegistry = LocalTourTargetRegistry.current
    val density = LocalDensity.current
    var studioColumnTopInRoot by remember { mutableFloatStateOf(0f) }
    var studioViewportHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeTourTarget) {
        val target = activeTourTarget ?: return@LaunchedEffect
        if (target.name.startsWith("STUDIO_")) {
            var rect = tourRegistry?.getBounds(target)
            var attempts = 0
            while ((rect == null || studioViewportHeightPx <= 0 || studioScrollState.maxValue == Int.MAX_VALUE) &&
                attempts < 20
            ) {
                delay(25L)
                rect = tourRegistry?.getBounds(target)
                attempts++
            }
            if (rect != null && studioViewportHeightPx > 0 && studioScrollState.maxValue < Int.MAX_VALUE) {
                val topPaddingPx = with(density) { 12.dp.toPx() }
                val edgeMarginPx = with(density) { 8.dp.toPx() }
                val targetTopInScrollContent = topPaddingPx + (rect.top - studioColumnTopInRoot)
                val targetBottomInScrollContent = targetTopInScrollContent + rect.height
                val targetCenterInScrollContent = targetTopInScrollContent + rect.height * 0.5f

                var desiredScroll = (targetCenterInScrollContent - studioViewportHeightPx * 0.42f).toInt()
                if (rect.height <= studioViewportHeightPx) {
                    val margin = if (rect.height + 2f * edgeMarginPx <= studioViewportHeightPx) {
                        edgeMarginPx
                    } else {
                        0f
                    }
                    val maxScrollToKeepTopVisible =
                        (targetTopInScrollContent - margin).toInt().coerceAtLeast(0)
                    val minScrollToKeepBottomVisible =
                        (targetBottomInScrollContent + margin - studioViewportHeightPx).toInt().coerceAtLeast(0)
                    desiredScroll = if (minScrollToKeepBottomVisible <= maxScrollToKeepTopVisible) {
                        desiredScroll.coerceIn(minScrollToKeepBottomVisible, maxScrollToKeepTopVisible)
                    } else {
                        maxScrollToKeepTopVisible
                    }
                }
                desiredScroll = desiredScroll.coerceIn(0, studioScrollState.maxValue)
                studioScrollState.animateScrollTo(desiredScroll)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { studioViewportHeightPx = it.height }
            .verticalScroll(studioScrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        studioColumnTopInRoot = coords.positionInRoot().y
                    }
                },
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val isIdle = recordingState.status == RecordingStatus.IDLE
            val activeWorkflowMode = if (isIdle) settings.workflowMode else recordingState.workflowMode
            val isHandheld = activeWorkflowMode == CaptureWorkflowMode.HANDHELD
            val activeHandheldDurationEnabled = if (isIdle) {
                settings.handheldRecordingDurationEnabled
            } else {
                recordingState.handheldRecordingDurationEnabled
            }
            val isDurationLimited = !isHandheld || activeHandheldDurationEnabled
            val activeQuality = if (isIdle) settings.quality else recordingState.quality
            val activeFormat = if (isIdle) settings.fileFormat else recordingState.fileFormat
            val activeVisualizerMode = if (isIdle) settings.visualizerMode else recordingState.visualizerMode
            val activeGpsMode = if (isIdle) settings.gpsTagMode else recordingState.gpsTagMode
            val activeLowCutHz = if (isIdle) settings.lowCutFilterHz else recordingState.lowCutFilterHz
            val activeMicKey = if (isIdle) settings.selectedMicKey else recordingState.selectedMicKey
            val activeInputSource = if (isIdle) settings.audioInputSource else recordingState.audioInputSource
            val activeSchedule = if (isIdle) settings.schedule else recordingState.schedule
            val activeTriggerConfig = (if (isIdle) settings.acousticTrigger else recordingState.triggerConfig)
                .normalizedForSampleRate(activeQuality.sampleRateHz)
            val activeRecordingDurationSeconds = RecorderSettings.clampRecordingDurationForWorkflow(
                if (isIdle) settings.recordingDurationSeconds else recordingState.targetRecordingDurationSeconds,
                activeWorkflowMode
            )

            // App Brand & Live Status Pill
            StudioBrandHeader(
                recordingState = recordingState,
                batteryUsageEstimate = batteryUsageEstimate,
                onOpenAuthorNote = onOpenAuthorNote
            )

            // Prominent Handheld vs Field / Schedule (ARU) Quick Switcher
            WorkflowModeSwitchBar(
                selectedMode = activeWorkflowMode,
                isRecordingActive = !isIdle,
                onModeSelected = onWorkflowModeChanged
            )

            val pendingUpdate = updateUiState.availableUpdate
            AnimatedVisibility(visible = isIdle && pendingUpdate != null) {
                if (pendingUpdate != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenUpdateDialog)
                            .testTag("studio_update_available_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Update v${pendingUpdate.versionName} available on GitHub",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                    modifier = Modifier.autoScrollMarquee()
                                )
                            }
                            Text(
                                text = "Review",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }

            // Top Lossless Format Selector (FLAC, ALAC, WAV, AIFF) + GPS Selector beside it
            FormatAndGpsSelectorBar(
                selectedFormat = activeFormat,
                selectedGpsMode = activeGpsMode,
                isHandheldMode = isHandheld,
                isRecordingActive = !isIdle,
                onFormatSelected = onFileFormatChanged,
                onGpsModeSelected = ::handleGpsModeSelected,
                modifier = Modifier.tourTarget(TourTargetId.STUDIO_FORMAT_GPS)
            )

            if (!hasMicPermission) {
                MicrophonePermissionCard(
                    showSettingsHint = micPermissionRequestedOnce,
                    onRequestPermission = {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onOpenSettings = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        context.startActivity(intent)
                    }
                )
            }

            // Hero Telemetry + Live Waveform / Spectrogram + Compact Disk Usage beneath
            TelemetryCard(
                recordingState = recordingState,
                workflowMode = activeWorkflowMode,
                isDurationLimited = isDurationLimited,
                fileFormat = activeFormat,
                sampleRateHz = activeQuality.sampleRateHz,
                visualizerMode = activeVisualizerMode,
                gpsTagMode = activeGpsMode,
                triggerConfig = activeTriggerConfig,
                batteryUsageEstimate = batteryUsageEstimate,
                storageUsageEstimate = storageUsageEstimate,
                onVisualizerModeChanged = onVisualizerModeChanged,
                modifier = Modifier.tourTarget(TourTargetId.STUDIO_DISPLAY)
            )

            AnimatedVisibility(visible = !isHandheld) {
                RecordingScheduleMarqueeBanner(
                    schedule = activeSchedule,
                    status = recordingState.status,
                    nextCycleCountdownMs = recordingState.nextCycleCountdownMs,
                    pauseAnimation = recordingState.batterySaverUiDimmed
                )
            }

            AnimatedVisibility(visible = isHandheld && activeHandheldDurationEnabled) {
                HandheldFragmentWarningBanner(
                    fragmentDurationSeconds = activeRecordingDurationSeconds,
                    pauseAnimation = recordingState.batterySaverUiDimmed
                )
            }

            var showBatteryGuardDialog by remember { mutableStateOf(false) }
            var showLowCutDialog by remember { mutableStateOf(false) }

            // Centered Record/Stop button flanked by Low-Cut Filter (left) & Battery Guard (right)
            TransportDeck(
                recordingState = recordingState,
                lowCutFilterHz = activeLowCutHz,
                batteryUsageEstimate = batteryUsageEstimate,
                onLowCutClick = { showLowCutDialog = true },
                onBatteryGuardClick = { showBatteryGuardDialog = true },
                onRecordOrStop = {
                    if (recordingState.status == RecordingStatus.IDLE) {
                        triggerStartFlow()
                    } else {
                        onStopRecording()
                    }
                },
                onStopRecording = onStopRecording,
                onArmedSingleTapHint = {
                    onShowMessage("Double-tap Record or tap Capture to start recording.")
                },
                onPauseOrResume = {
                    if (recordingState.status == RecordingStatus.RECORDING) {
                        onPauseRecording()
                    } else if (recordingState.status == RecordingStatus.PAUSED) {
                        onResumeRecording()
                    }
                },
                onSplitNow = onSplitSegmentNow,
                onTriggerNextNow = onTriggerNextNow
            )

            if (showLowCutDialog) {
                Dialog(
                    onDismissRequest = { showLowCutDialog = false },
                    properties = DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 520.dp)
                            .padding(horizontal = 16.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        LowCutFilterCard(
                            cutoffHz = activeLowCutHz,
                            onCutoffChanged = onLowCutFilterChanged,
                            onDismiss = { showLowCutDialog = false }
                        )
                    }
                }
            }

            if (showBatteryGuardDialog) {
                Dialog(
                    onDismissRequest = { showBatteryGuardDialog = false },
                    properties = DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 520.dp)
                            .padding(horizontal = 16.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        BatterySettingsCard(
                            estimate = batteryUsageEstimate,
                            protectionEnabled = recordingState.batteryProtectionEnabled,
                            thresholdPercent = recordingState.minBatteryThresholdPercent,
                            onProtectionChanged = onBatteryProtectionChanged,
                            onThresholdChanged = onBatteryThresholdChanged,
                            batterySaverActive = recordingState.batterySaverActive,
                            batterySaverReasonLabel = recordingState.batterySaverReasonLabel,
                            onDismiss = { showBatteryGuardDialog = false }
                        )
                    }
                }
            }

            var showContinuousTurnedOnDialog by remember { mutableStateOf(false) }

            // Trigger & Pre-Recording Buffer controls
            AcousticTriggerCard(
                config = activeTriggerConfig,
                sampleRateHz = activeQuality.sampleRateHz,
                status = recordingState.status,
                liveBandLevelDb = recordingState.triggerBandLevelDb,
                preRecordBufferedMs = recordingState.triggerPreRecordBufferedMs,
                autoStopRemainingMs = recordingState.triggerAutoStopRemainingMs,
                targetRecordingDurationSeconds = activeRecordingDurationSeconds,
                isDurationLimited = isDurationLimited,
                lowCutFilterHz = activeLowCutHz,
                onConfigChanged = { newConfig ->
                    val justTurnedOn = !activeTriggerConfig.isArmedBufferMode && newConfig.isArmedBufferMode
                    onAcousticTriggerChanged(newConfig)
                    if (justTurnedOn && !isHandheld && !recordingState.continuousNoGap) {
                        showContinuousTurnedOnDialog = true
                    }
                },
                modifier = Modifier.tourTarget(TourTargetId.STUDIO_TRIGGER)
            )

            if (showContinuousTurnedOnDialog) {
                AlertDialog(
                    onDismissRequest = { showContinuousTurnedOnDialog = false },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Sensors,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    },
                    title = { Text("Continuous Mode Turned On") },
                    text = {
                        Text(
                            text = "Recording Interval has been turned off automatically and Continuous (No Interval Wait) is now ON so Trigger & Pre-Recording can stay armed continuously without waiting intervals.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = { showContinuousTurnedOnDialog = false },
                            modifier = Modifier.testTag("trigger_continuous_popup_ok")
                        ) {
                            Text("OK")
                        }
                    }
                )
            }

            // Setting 1: Recording Duration per audio file (30s..60m ARU; Off by default in Handheld with Custom 1m..60m)
            RecordingDurationCard(
                recordingDurationSeconds = activeRecordingDurationSeconds,
                quality = activeQuality,
                fileFormat = activeFormat,
                isRecordingActive = !isIdle,
                minDurationSeconds = RecorderSettings.minRecordingDurationSecondsFor(activeWorkflowMode),
                isHandheldMode = isHandheld,
                handheldDurationEnabled = activeHandheldDurationEnabled,
                onHandheldDurationEnabledChanged = onHandheldRecordingDurationEnabledChanged,
                onDurationSelected = onRecordingDurationChanged,
                modifier = Modifier.tourTarget(TourTargetId.STUDIO_DURATION)
            )

            // Setting 2 & 3 (Field / Schedule (ARU) mode only): Interval & Schedule cards
            AnimatedVisibility(visible = !isHandheld) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    IntervalSettingsCard(
                        intervalSeconds = recordingState.targetIntervalSeconds,
                        continuousNoGap = recordingState.continuousNoGap || activeTriggerConfig.isArmedBufferMode,
                        recordingDurationSeconds = activeRecordingDurationSeconds,
                        onIntervalSelected = onIntervalChanged,
                        onContinuousNoGapChanged = onContinuousNoGapChanged,
                        isTriggerActive = activeTriggerConfig.isArmedBufferMode,
                        modifier = Modifier.tourTarget(TourTargetId.STUDIO_INTERVAL)
                    )

                    ScheduleSettingsCard(
                        schedule = activeSchedule,
                        onScheduleChanged = onScheduleChanged,
                        onStartScheduledNow = { triggerStartFlow() },
                        modifier = Modifier.tourTarget(TourTargetId.STUDIO_SCHEDULE)
                    )
                }
            }

            // Verified Sampling Rate Options + Expandable Mic Input Selector
            SampleRateSelectorCard(
                capabilities = audioCapabilities,
                selectedQuality = activeQuality,
                selectedMicKey = activeMicKey,
                selectedInputSource = activeInputSource,
                fileFormat = activeFormat,
                intervalSeconds = activeRecordingDurationSeconds,
                isRecordingActive = !isIdle,
                onQualitySelected = onQualityChanged,
                onMicSelected = { micKey ->
                    onSelectedMicChanged(micKey)
                    val chosen = audioCapabilities.availableMicrophones.firstOrNull {
                        it.stableKey == micKey
                    }
                    if (chosen != null &&
                        MicrophoneDescriptorHelper.isBluetoothType(chosen.deviceType) &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        !BluetoothAudioRouteController.hasBluetoothConnectPermission(context)
                    ) {
                        pendingRecordStartAfterBtPermission = false
                        bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                },
                onInputSourceSelected = onAudioInputSourceChanged,
                onRefreshMicrophones = onProbeCapabilities,
                modifier = Modifier.tourTarget(TourTargetId.STUDIO_SAMPLING_MIC)
            )

            // Latest Completed Segment Toast Strip
            AnimatedVisibility(visible = recordingState.lastCompletedSegmentName != null) {
                recordingState.lastCompletedSegmentName?.let { fileName ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onOpenArchive)
                            .testTag("last_saved_segment_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Saved $fileName",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        maxLines = 1,
                                        modifier = Modifier.autoScrollMarquee()
                                    )
                                    Text(
                                        text = "Duration ${
                                            Formatters.formatDurationHms(
                                                recordingState.lastCompletedSegmentDurationMs
                                            )
                                        } • Tap to open archive",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun WorkflowModeSwitchBar(
    selectedMode: CaptureWorkflowMode,
    isRecordingActive: Boolean,
    onModeSelected: (CaptureWorkflowMode) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (isRecordingActive) 0.72f else 1f)
                .tourTarget(TourTargetId.STUDIO_WORKFLOW_MODE)
                .testTag("workflow_mode_switch_bar")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CaptureWorkflowMode.entries.forEach { mode ->
                    val selected = mode == selectedMode
                    val pillWeight = if (mode == CaptureWorkflowMode.HANDHELD) 0.86f else 1.34f
                    val tag = if (mode == CaptureWorkflowMode.HANDHELD) {
                        "workflow_mode_handheld"
                    } else {
                        "workflow_mode_field_aru"
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .weight(pillWeight)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onModeSelected(mode) }
                            .testTag(tag)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (mode == CaptureWorkflowMode.HANDHELD) {
                                    Icons.Rounded.Mic
                                } else {
                                    Icons.Rounded.Sensors
                                },
                                contentDescription = null,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                modifier = Modifier.autoScrollMarquee()
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = if (selectedMode == CaptureWorkflowMode.HANDHELD) {
                "Handheld mode • Continuous capture without schedule or wait intervals"
            } else {
                "Automatic Recording Unit (ARU) • Interval & schedule controls active"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .autoScrollMarquee()
        )
    }
}

@Composable
private fun StudioBrandHeader(
    recordingState: RecordingState,
    batteryUsageEstimate: BatteryUsageEstimate,
    onOpenAuthorNote: () -> Unit
) {
    val shouldAnimateDot = !recordingState.batterySaverUiDimmed &&
        (recordingState.status == RecordingStatus.RECORDING ||
            recordingState.status == RecordingStatus.ARMED_TRIGGER ||
            recordingState.status == RecordingStatus.ARMED_PRE_RECORD)
    val pulseAlpha = if (shouldAnimateDot) {
        val infiniteTransition = rememberInfiniteTransition(label = "rec_pulse")
        infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(700),
                repeatMode = RepeatMode.Reverse
            ),
            label = "rec_dot_alpha"
        ).value
    } else {
        1f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenAuthorNote)
                .padding(horizontal = 4.dp, vertical = 3.dp)
                .testTag("author_note_trigger"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_pocket_bioacoustics_icon),
                contentDescription = "Open Author's Note",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .testTag("app_brand_emblem")
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier
                        .autoScrollMarquee()
                        .testTag("app_brand_title")
                )
                Text(
                    text = stringResource(R.string.author_attribution),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    modifier = Modifier
                        .autoScrollMarquee()
                        .testTag("app_author_attribution")
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Live Session Status Pill
        val statusColor = when (recordingState.status) {
            RecordingStatus.ARMED_PRE_RECORD,
            RecordingStatus.ARMED_TRIGGER -> MaterialTheme.colorScheme.tertiary
            RecordingStatus.RECORDING -> MaterialTheme.colorScheme.primary
            RecordingStatus.PAUSED -> MaterialTheme.colorScheme.secondary
            RecordingStatus.PAUSED_LOW_BATTERY -> MaterialTheme.colorScheme.primary
            RecordingStatus.WAITING_INTERVAL -> MaterialTheme.colorScheme.tertiary
            RecordingStatus.WAITING_SCHEDULE -> MaterialTheme.colorScheme.secondary
            RecordingStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        val statusBg = when (recordingState.status) {
            RecordingStatus.ARMED_PRE_RECORD,
            RecordingStatus.ARMED_TRIGGER -> MaterialTheme.colorScheme.tertiaryContainer
            RecordingStatus.RECORDING -> MaterialTheme.colorScheme.primaryContainer
            RecordingStatus.PAUSED -> MaterialTheme.colorScheme.secondaryContainer
            RecordingStatus.PAUSED_LOW_BATTERY -> MaterialTheme.colorScheme.primaryContainer
            RecordingStatus.WAITING_INTERVAL -> MaterialTheme.colorScheme.tertiaryContainer
            RecordingStatus.WAITING_SCHEDULE -> MaterialTheme.colorScheme.secondaryContainer
            RecordingStatus.IDLE -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val statusText = when (recordingState.status) {
            RecordingStatus.ARMED_PRE_RECORD -> "ARMED • PRE-REC"
            RecordingStatus.ARMED_TRIGGER -> "ARMED • TRIGGER"
            RecordingStatus.RECORDING -> "REC • #${recordingState.segmentNumber}"
            RecordingStatus.PAUSED -> "PAUSED • #${recordingState.segmentNumber}"
            RecordingStatus.PAUSED_LOW_BATTERY ->
                "LOW BATT • ${batteryUsageEstimate.levelPercent}%"
            RecordingStatus.WAITING_INTERVAL -> "WAIT • NEXT #${recordingState.segmentNumber + 1}"
            RecordingStatus.WAITING_SCHEDULE -> "SCHEDULE WAIT"
            RecordingStatus.IDLE -> stringResource(R.string.status_standby)
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = statusBg,
            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (recordingState.status == RecordingStatus.RECORDING ||
                                recordingState.status == RecordingStatus.ARMED_TRIGGER ||
                                recordingState.status == RecordingStatus.ARMED_PRE_RECORD
                            ) {
                                statusColor.copy(alpha = pulseAlpha)
                            } else {
                                statusColor
                            }
                        )
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (recordingState.status == RecordingStatus.IDLE) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        statusColor
                    },
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatAndGpsSelectorBar(
    selectedFormat: RecordingFileFormat,
    selectedGpsMode: GpsTagMode,
    isHandheldMode: Boolean,
    isRecordingActive: Boolean,
    onFormatSelected: (RecordingFileFormat) -> Unit,
    onGpsModeSelected: (GpsTagMode) -> Unit,
    modifier: Modifier = Modifier
) {
    var gpsMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Top-left lossless format selector (FLAC, ALAC, WAV, AIFF only)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .weight(1f, fill = false)
                .alpha(if (isRecordingActive) 0.72f else 1f)
                .testTag("top_left_format_selector")
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RecordingFileFormat.entries.forEach { format ->
                    val selected = format == selectedFormat
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onFormatSelected(format) }
                            .testTag("format_button_${format.label}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = format.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onTertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Top-right 3-option GPS Tagging Button (Off, One-Time GPS, GPS Each File)
        val gpsEnabled = selectedGpsMode != GpsTagMode.OFF
        Box {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (gpsEnabled) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = BorderStroke(
                    1.dp,
                    if (gpsEnabled) {
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { gpsMenuExpanded = true }
                    .testTag("gps_mode_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (gpsEnabled) {
                            Icons.Rounded.GpsFixed
                        } else {
                            Icons.Rounded.LocationOff
                        },
                        contentDescription = "GPS tagging mode: ${selectedGpsMode.label}",
                        tint = if (gpsEnabled) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "GPS ${selectedGpsMode.buttonBadge}",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (gpsEnabled) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (gpsEnabled) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                        tint = if (gpsEnabled) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            DropdownMenu(
                expanded = gpsMenuExpanded,
                onDismissRequest = { gpsMenuExpanded = false },
                modifier = Modifier.widthIn(min = 276.dp, max = 340.dp)
            ) {
                GpsTagMode.entries.forEach { option ->
                    val isSelected = option == selectedGpsMode
                    val optionTag = when (option) {
                        GpsTagMode.OFF -> "gps_option_off"
                        GpsTagMode.ONE_TIME -> "gps_option_one_time"
                        GpsTagMode.EACH_FILE -> "gps_option_each_file"
                    }
                    DropdownMenuItem(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    )
                                    if (option == GpsTagMode.EACH_FILE && isHandheldMode) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            border = BorderStroke(
                                                1.dp,
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                            ),
                                            modifier = Modifier
                                                .align(Alignment.CenterVertically)
                                                .testTag("gps_each_file_recommended_badge")
                                        ) {
                                            Text(
                                                text = stringResource(R.string.gps_handheld_recommended_badge),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    lineHeight = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = option.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (option == GpsTagMode.OFF) {
                                    Icons.Rounded.LocationOff
                                } else {
                                    Icons.Rounded.GpsFixed
                                },
                                contentDescription = null,
                                tint = if (isSelected) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        },
                        trailingIcon = {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        },
                        onClick = {
                            gpsMenuExpanded = false
                            onGpsModeSelected(option)
                        },
                        modifier = Modifier.testTag(optionTag)
                    )
                }
            }
        }
    }
}

@Composable
private fun MicrophonePermissionCard(
    showSettingsHint: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.permission_mic_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = stringResource(R.string.permission_mic_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.testTag("grant_mic_button")
                ) {
                    Text(stringResource(R.string.permission_grant))
                }
                if (showSettingsHint) {
                    OutlinedButton(onClick = onOpenSettings) {
                        Text("Open Settings")
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryCard(
    recordingState: RecordingState,
    workflowMode: CaptureWorkflowMode,
    isDurationLimited: Boolean,
    fileFormat: RecordingFileFormat,
    sampleRateHz: Int,
    visualizerMode: VisualizerMode,
    gpsTagMode: GpsTagMode,
    triggerConfig: AcousticTriggerConfig,
    batteryUsageEstimate: BatteryUsageEstimate,
    storageUsageEstimate: StorageUsageEstimate,
    onVisualizerModeChanged: (VisualizerMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val isHandheld = workflowMode == CaptureWorkflowMode.HANDHELD
    val isActive = recordingState.status != RecordingStatus.IDLE
    val isArmedPreRec = recordingState.status == RecordingStatus.ARMED_PRE_RECORD
    val isArmedTrigger = recordingState.status == RecordingStatus.ARMED_TRIGGER
    val isArmedBuffer = isArmedPreRec || isArmedTrigger
    val isTriggeredRecording = recordingState.status == RecordingStatus.RECORDING && triggerConfig.enabled
    val isLowBatteryPaused = recordingState.status == RecordingStatus.PAUSED_LOW_BATTERY
    val isIntervalWaiting = recordingState.status == RecordingStatus.WAITING_INTERVAL
    val isScheduleWaiting = recordingState.status == RecordingStatus.WAITING_SCHEDULE
    val isWaiting = isIntervalWaiting || isScheduleWaiting
    val effectiveDurationSec = RecorderSettings.clampRecordingDurationForWorkflow(
        recordingState.targetRecordingDurationSeconds,
        workflowMode
    )
    val recDurationTargetMs = effectiveDurationSec.toLong() * 1000L
    val elapsedText = when {
        isScheduleWaiting && recordingState.nextCycleCountdownMs >= 24 * 3600_000L ->
            RecordingSchedule.formatCountdownCompact(recordingState.nextCycleCountdownMs)
        isWaiting -> Formatters.formatDurationHms(recordingState.nextCycleCountdownMs)
        isArmedBuffer -> Formatters.formatDurationHms(recordingState.triggerPreRecordBufferedMs)
        else -> Formatters.formatDurationHms(recordingState.currentSegmentElapsedMs)
    }
    val targetText = Formatters.formatDurationHms(recDurationTargetMs)
    val remainingText = Formatters.formatDurationHms(recordingState.remainingSegmentMs)

    var isSpectrogramExpanded by remember { mutableStateOf(false) }
    var spectrogramFreqRange by remember { mutableStateOf(0f..1f) }
    if (visualizerMode != VisualizerMode.SPECTROGRAM && isSpectrogramExpanded) {
        isSpectrogramExpanded = false
    }
    val expandedSpectrogramTab = visualizerMode == VisualizerMode.SPECTROGRAM && isSpectrogramExpanded

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (expandedSpectrogramTab) {
                // Compact single-line live recording header so the Spectrogram fills the whole TelemetryCard tab
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            isLowBatteryPaused ->
                                "LOW BATT (${batteryUsageEstimate.levelPercent}%)"
                            isScheduleWaiting -> "SCHEDULE • $elapsedText"
                            isArmedPreRec -> "ARMED • PRE-REC ${triggerConfig.preRecordSeconds}s"
                            isArmedTrigger -> "ARMED • ${triggerConfig.bandSummaryLabel(sampleRateHz)}"
                            isIntervalWaiting -> "NEXT IN $elapsedText"
                            isActive -> "${recordingState.currentFileName ?: "SEG #${recordingState.segmentNumber}"}"
                            else -> "STANDBY • ${fileFormat.label}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isArmedBuffer) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        modifier = Modifier
                            .weight(1f)
                            .autoScrollMarquee()
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            isArmedBuffer -> String.format(
                                Locale.US,
                                "PRE %.1f/%ds",
                                recordingState.triggerPreRecordBufferedMs / 1000.0,
                                triggerConfig.preRecordSeconds
                            )
                            !isDurationLimited -> "$elapsedText • Continuous"
                            else -> "$elapsedText / $targetText"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = when {
                            isArmedBuffer -> MaterialTheme.colorScheme.tertiary
                            isActive -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.testTag("expanded_tab_timer")
                    )
                }
            } else {
                // Main Timer & Target Readout
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isLowBatteryPaused ->
                                    "BATTERY GUARD (${batteryUsageEstimate.levelPercent}% < ${recordingState.minBatteryThresholdPercent}%)"
                                isScheduleWaiting -> "SCHEDULE WINDOW IN"
                                isArmedPreRec -> "ARMED • PRE-RECORD BUFFER"
                                isArmedTrigger -> "ARMED • PRE-REC BUFFER"
                                isIntervalWaiting -> "NEXT RECORDING IN"
                                isActive -> recordingState.currentFileName ?: "SEGMENT #${recordingState.segmentNumber}"
                                else -> "YYYYMMDD_HHMMSS.${fileFormat.extension}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isLowBatteryPaused -> MaterialTheme.colorScheme.primary
                                isArmedBuffer -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            modifier = Modifier.autoScrollMarquee()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = elapsedText,
                            style = MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("segment_elapsed_timer")
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = when {
                                isArmedPreRec -> "${triggerConfig.preRecordSeconds}s RING BUFFER"
                                isArmedTrigger -> "THRESH ≥ ${triggerConfig.amplitudeThresholdDb.roundToInt()} dB"
                                !isDurationLimited -> "NO TIME LIMIT"
                                else -> "FILE $targetText"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isArmedBuffer) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val intShort = Formatters.formatDurationShort(recordingState.targetIntervalSeconds)
                        val nextScheduleLabel = if (isScheduleWaiting) {
                            val secBucket = recordingState.nextCycleCountdownMs / 1000L
                            val scheduleCal = remember(recordingState.schedule, secBucket) {
                                Calendar.getInstance()
                            }
                            val nextEffectiveEpochMs =
                                recordingState.schedule.nextEffectiveStartEpochMs(scheduleCal)
                            val useDateLabel = nextEffectiveEpochMs != null &&
                                (recordingState.schedule.hasFutureStart() ||
                                    recordingState.nextCycleCountdownMs >= 24 * 3600_000L)
                            if (useDateLabel && nextEffectiveEpochMs != null) {
                                "Starts ${RecordingSchedule.formatScheduledDateTimeShort(nextEffectiveEpochMs)}"
                            } else {
                                val timeStr = recordingState.nextScheduleWindowStartMinute?.let {
                                    RecordingSchedule.formatTimeOfDay(it)
                                } ?: recordingState.schedule.summaryLabel()
                                "Starts at $timeStr"
                            }
                        } else {
                            ""
                        }
                        Text(
                            text = when {
                                isLowBatteryPaused -> "Charge or lower limit"
                                isScheduleWaiting -> nextScheduleLabel
                                isArmedPreRec -> if (isHandheld) {
                                    "Double-tap Record or tap Capture"
                                } else {
                                    "Tap Capture below to save tail"
                                }
                                isArmedTrigger -> if (triggerConfig.preRecordSeconds > 0) {
                                    "Pre-rec ${triggerConfig.preRecordSeconds}s • ${triggerConfig.bandSummaryLabel(sampleRateHz)}"
                                } else {
                                    "Listening ${triggerConfig.bandSummaryLabel(sampleRateHz)}"
                                }
                                isTriggeredRecording ->
                                    "Stop ${Formatters.formatDurationHms(recordingState.triggerAutoStopRemainingMs)} quiet"
                                isIntervalWaiting -> "Waiting $intShort interval"
                                isActive -> if (!isDurationLimited) {
                                    "Manual Stop / Split"
                                } else {
                                    "Split in $remainingText"
                                }
                                triggerConfig.preRecordOnly ->
                                    "Pre-Rec ${triggerConfig.preRecordSeconds}s • Manual capture"
                                triggerConfig.enabled ->
                                    "Trigger ≥${triggerConfig.amplitudeThresholdDb.roundToInt()}dB"
                                isHandheld -> "Handheld • Continuous"
                                recordingState.continuousNoGap -> "Continuous loop"
                                else -> "Then wait $intShort"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Segment, Pre-Rec Buffer, or Interval Wait progress bar
                val preRecProgress = if (triggerConfig.preRecordSeconds > 0) {
                    (recordingState.triggerPreRecordBufferedMs.toFloat() /
                        (triggerConfig.preRecordSeconds.toFloat() * 1000f)).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = {
                        when {
                            isLowBatteryPaused || isScheduleWaiting -> 0f
                            isArmedBuffer -> preRecProgress
                            isIntervalWaiting -> recordingState.intervalWaitProgress
                            isActive -> recordingState.segmentProgress
                            else -> 0f
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = when {
                        isLowBatteryPaused -> MaterialTheme.colorScheme.primary
                        isWaiting || isArmedBuffer -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.secondary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }

            // Live Oscilloscope Waveform or Real-Time FFT Spectrogram + Zoom & Expand
            AudioVisualizerPanel(
                visualizerMode = visualizerMode,
                amplitudes = recordingState.amplitudes,
                spectrogramColumns = recordingState.spectrogramColumns,
                peakFrequencyHz = recordingState.peakFrequencyHz,
                sampleRateHz = sampleRateHz,
                fileFormat = fileFormat,
                status = recordingState.status,
                currentLevelDb = recordingState.currentLevelDb,
                peakLevelDb = recordingState.peakLevelDb,
                batteryUsageEstimate = batteryUsageEstimate,
                onVisualizerModeChanged = onVisualizerModeChanged,
                isSpectrogramExpanded = isSpectrogramExpanded,
                onToggleSpectrogramExpanded = {
                    isSpectrogramExpanded = !isSpectrogramExpanded
                },
                freqRange = spectrogramFreqRange,
                onFreqRangeChanged = { spectrogramFreqRange = it },
                triggerConfig = triggerConfig
            )

            if (!expandedSpectrogramTab) {
                // Bottom Telemetry Metrics Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val modeOrIntervalLabel = when {
                        isHandheld -> "WORKFLOW"
                        recordingState.continuousNoGap || triggerConfig.isArmedBufferMode -> "MODE"
                        else -> "INTERVAL"
                    }
                    val modeOrIntervalValue = when {
                        isHandheld && triggerConfig.preRecordOnly -> "Pre-Rec ${triggerConfig.preRecordSeconds}s"
                        isHandheld -> "Handheld"
                        recordingState.continuousNoGap || triggerConfig.isArmedBufferMode -> "No Wait"
                        else -> Formatters.formatDurationShort(recordingState.targetIntervalSeconds)
                    }

                    TelemetryChip(
                        label = modeOrIntervalLabel,
                        value = modeOrIntervalValue
                    )
                    TelemetryChip(
                        label = "SAVED",
                        value = "${recordingState.completedSegmentsInSession} ${fileFormat.label}"
                    )
                    TelemetryChip(
                        label = "RECORDED",
                        value = Formatters.formatDurationHms(recordingState.totalSessionElapsedMs)
                    )
                }

            if (gpsTagMode != GpsTagMode.OFF || recordingState.currentGpsCoordinate != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("telemetry_gps_status_strip")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GpsFixed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(15.dp)
                        )
                        val gpsSummary = when {
                            recordingState.isAcquiringGps ->
                                "GPS (${gpsTagMode.label}) • Acquiring single fix..."
                            recordingState.currentGpsCoordinate != null ->
                                "GPS (${gpsTagMode.label}) • ${recordingState.currentGpsCoordinate.formatDetailed()}"
                            gpsTagMode == GpsTagMode.ONE_TIME ->
                                "One-Time GPS • Locks once when Record is pressed"
                            else ->
                                "GPS Each File • Locks once per segment start"
                        }
                        Text(
                            text = gpsSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier
                                .weight(1f)
                                .autoScrollMarquee()
                        )
                    }
                }
            }

                CompactTelemetryStorageStrip(
                    estimate = storageUsageEstimate,
                    fileFormat = fileFormat
                )
            }
        }
    }
}

@Composable
private fun TelemetryChip(
    label: String,
    value: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

internal fun isHandheldArmedStandby(recordingState: RecordingState): Boolean {
    val isArmedBuffer = recordingState.status == RecordingStatus.ARMED_PRE_RECORD ||
        recordingState.status == RecordingStatus.ARMED_TRIGGER
    return recordingState.workflowMode == CaptureWorkflowMode.HANDHELD && isArmedBuffer
}

internal fun shouldShowStopBesidePause(recordingState: RecordingState): Boolean {
    val isActive = recordingState.status != RecordingStatus.IDLE
    val isArmedBuffer = recordingState.status == RecordingStatus.ARMED_PRE_RECORD ||
        recordingState.status == RecordingStatus.ARMED_TRIGGER
    return isActive &&
        recordingState.workflowMode == CaptureWorkflowMode.HANDHELD &&
        (isArmedBuffer || recordingState.triggerConfig.isArmedBufferMode)
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun TransportDeck(
    recordingState: RecordingState,
    lowCutFilterHz: Int,
    batteryUsageEstimate: BatteryUsageEstimate,
    onLowCutClick: () -> Unit,
    onBatteryGuardClick: () -> Unit,
    onRecordOrStop: () -> Unit,
    onStopRecording: () -> Unit,
    onArmedSingleTapHint: () -> Unit,
    onPauseOrResume: () -> Unit,
    onSplitNow: () -> Unit,
    onTriggerNextNow: () -> Unit
) {
    val isActive = recordingState.status != RecordingStatus.IDLE
    val isArmedPreRec = recordingState.status == RecordingStatus.ARMED_PRE_RECORD
    val isArmedTrigger = recordingState.status == RecordingStatus.ARMED_TRIGGER
    val isArmedBuffer = isArmedPreRec || isArmedTrigger
    val isHandheldArmedStandby = isHandheldArmedStandby(recordingState)
    val showStopBesidePause = shouldShowStopBesidePause(recordingState)
    val isPaused = recordingState.status == RecordingStatus.PAUSED
    val isLowBatteryPaused = recordingState.status == RecordingStatus.PAUSED_LOW_BATTERY
    val isIntervalWaiting = recordingState.status == RecordingStatus.WAITING_INTERVAL
    val isScheduleWaiting = recordingState.status == RecordingStatus.WAITING_SCHEDULE

    val buttonScale by animateFloatAsState(
        targetValue = if (recordingState.status == RecordingStatus.RECORDING) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.6f),
        label = "record_btn_scale"
    )

    val keepCenterAsRecord = !isActive || isHandheldArmedStandby
    val buttonColor by animateColorAsState(
        targetValue = if (keepCenterAsRecord) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        label = "record_btn_color"
    )

    val ringColor = MaterialTheme.colorScheme.secondary
    val ringTrackColor = MaterialTheme.colorScheme.outlineVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Primary symmetrical row: [Low-Cut Filter] — [Centered Record/Stop] — [Battery Guard]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tourTarget(TourTargetId.STUDIO_WIND_BATTERY),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd
            ) {
                LowCutFilterButton(
                    cutoffHz = lowCutFilterHz,
                    onClick = onLowCutClick,
                    modifier = Modifier
                        .widthIn(max = 156.dp)
                        .fillMaxWidth()
                        .height(88.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Main Record / Stop Button fixed at horizontal center
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(96.dp)
                    .scale(buttonScale)
                    .tourTarget(TourTargetId.STUDIO_RECORD_BUTTON)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = ringTrackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    if (isArmedBuffer) {
                        val preFrac = if (recordingState.triggerConfig.preRecordSeconds > 0) {
                            (recordingState.triggerPreRecordBufferedMs.toFloat() /
                                (recordingState.triggerConfig.preRecordSeconds.toFloat() * 1000f))
                                .coerceIn(0.08f, 1f)
                        } else {
                            1f
                        }
                        drawArc(
                            color = ringColor.copy(alpha = 0.65f),
                            startAngle = -90f,
                            sweepAngle = 360f * preFrac,
                            useCenter = false,
                            style = stroke
                        )
                    } else if (isActive && !isIntervalWaiting && !isScheduleWaiting && !isLowBatteryPaused) {
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * recordingState.segmentProgress,
                            useCenter = false,
                            style = stroke
                        )
                    }
                }

                if (isHandheldArmedStandby) {
                    Surface(
                        shape = CircleShape,
                        color = buttonColor,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        border = BorderStroke(2.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = onArmedSingleTapHint,
                                onDoubleClick = onTriggerNextNow
                            )
                            .testTag("record_toggle_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.RadioButtonChecked,
                                contentDescription = "Double-tap to capture pre-recorded audio and start recording",
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                } else {
                    Button(
                        onClick = onRecordOrStop,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = buttonColor,
                            contentColor = if (isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onPrimary
                            }
                        ),
                        border = if (isActive) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                        modifier = Modifier
                            .size(76.dp)
                            .testTag("record_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (isActive) Icons.Rounded.Stop else Icons.Rounded.RadioButtonChecked,
                            contentDescription = if (isActive) {
                                stringResource(R.string.action_stop)
                            } else {
                                stringResource(R.string.action_record)
                            },
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                BatteryIconGraphic(
                    estimate = batteryUsageEstimate,
                    protectionEnabled = recordingState.batteryProtectionEnabled,
                    onClick = onBatteryGuardClick,
                    modifier = Modifier
                        .widthIn(max = 156.dp)
                        .fillMaxWidth()
                        .height(88.dp)
                )
            }
        }

        // Active session secondary controls (Pause/Resume, dedicated Stop when armed in Handheld, & Capture/Split)
        AnimatedVisibility(visible = isActive && !isLowBatteryPaused) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(
                    onClick = onPauseOrResume,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("pause_resume_button")
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (isPaused) {
                            stringResource(R.string.action_resume)
                        } else {
                            stringResource(R.string.action_pause)
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isPaused) "Resume" else "Pause",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (showStopBesidePause) {
                    FilledTonalButton(
                        onClick = onStopRecording,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("stop_beside_pause_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.action_stop),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Stop",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                val canForceRecordNow = isIntervalWaiting || isArmedBuffer
                if (!isScheduleWaiting) {
                    FilledTonalButton(
                        onClick = if (canForceRecordNow) onTriggerNextNow else onSplitNow,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isArmedPreRec) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (isArmedPreRec) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            }
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("split_now_button")
                    ) {
                        Icon(
                            imageVector = if (canForceRecordNow) {
                                Icons.Rounded.PlayArrow
                            } else {
                                Icons.AutoMirrored.Rounded.CallSplit
                            },
                            contentDescription = when {
                                isArmedPreRec -> "Capture pre-recorded audio and start recording"
                                canForceRecordNow -> "Start recording immediately"
                                else -> stringResource(R.string.action_split)
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                isArmedPreRec -> "Capture (+${recordingState.triggerConfig.preRecordSeconds}s)"
                                canForceRecordNow -> "Record Now"
                                else -> "Split Segment"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingScheduleMarqueeBanner(
    schedule: RecordingSchedule,
    status: RecordingStatus,
    nextCycleCountdownMs: Long,
    pauseAnimation: Boolean
) {
    val isWaitingSchedule = status == RecordingStatus.WAITING_SCHEDULE
    val countdownSec = nextCycleCountdownMs / 1000L
    val nowMs = remember(schedule, status, countdownSec) { System.currentTimeMillis() }
    val hasFutureStart = schedule.hasFutureStart(nowMs)
    val shouldShow = isWaitingSchedule || hasFutureStart || schedule.mode != ScheduleMode.ALWAYS

    AnimatedVisibility(visible = shouldShow) {
        val nextEffectiveEpochMs = if (isWaitingSchedule || hasFutureStart) {
            val cal = remember(nowMs, schedule) { Calendar.getInstance().apply { timeInMillis = nowMs } }
            schedule.nextEffectiveStartEpochMs(cal) ?: schedule.scheduledStartEpochMs
        } else {
            schedule.scheduledStartEpochMs
        }
        val tickerText = when {
            isWaitingSchedule && nextEffectiveEpochMs != null ->
                "SCHEDULE STANDBY • Recording begins ${RecordingSchedule.formatScheduledDayAndTime(nextEffectiveEpochMs)} (in ${
                    RecordingSchedule.formatCountdownCompact(nextCycleCountdownMs)
                }) • Window: ${schedule.mode.label} (${schedule.summaryLabel()})   "
            isWaitingSchedule ->
                "SCHEDULE STANDBY • Waiting for ${schedule.mode.label} (${schedule.summaryLabel()})   "
            hasFutureStart && nextEffectiveEpochMs != null ->
                "SCHEDULED FOR LATER • Starts ${RecordingSchedule.formatScheduledDayAndTime(nextEffectiveEpochMs)} • Goes idle on Record until start time • ${schedule.mode.label} (${schedule.summaryLabel()})   "
            else ->
                "RECORDING SCHEDULE • ${schedule.mode.label}: ${schedule.summaryLabel()} • Automatic schedule active   "
        }

        val accentColor = if (isWaitingSchedule || hasFutureStart) {
            MaterialTheme.colorScheme.secondary
        } else {
            MaterialTheme.colorScheme.tertiary
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("recording_schedule_marquee")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = "Active recording schedule",
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = tickerText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .autoScrollMarquee(paused = pauseAnimation)
                )
            }
        }
    }
}

internal fun buildHandheldFragmentWarningText(fragmentDurationSeconds: Int): String {
    val clamped = fragmentDurationSeconds.coerceIn(
        RecorderSettings.MIN_HANDHELD_RECORDING_DURATION_SECONDS,
        RecorderSettings.MAX_RECORDING_DURATION_SECONDS
    )
    val fragmentLabel = Formatters.formatRecordingDurationVerbose(clamped)
    return "HANDHELD • Minimum duration 1 min • Records continuously in $fragmentLabel fragments   "
}

@Composable
private fun HandheldFragmentWarningBanner(
    fragmentDurationSeconds: Int,
    pauseAnimation: Boolean
) {
    val accentColor = MaterialTheme.colorScheme.secondary
    val warningText = buildHandheldFragmentWarningText(fragmentDurationSeconds)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("handheld_fragment_warning_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = "Handheld minimum 1 min fragment warning",
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = warningText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .autoScrollMarquee(paused = pauseAnimation)
            )
        }
    }
}

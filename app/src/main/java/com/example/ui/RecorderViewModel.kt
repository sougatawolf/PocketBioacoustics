package com.example.ui

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.WaveLoopApplication
import com.example.audio.AcousticTriggerConfig
import com.example.audio.AirplaneModeObserver
import com.example.audio.AudioCapabilities
import com.example.audio.AudioCapabilityProber
import com.example.audio.AudioInputSource
import com.example.audio.AudioPlaybackManager
import com.example.audio.AudioQuality
import com.example.audio.BatteryDrainBucket
import com.example.audio.BatteryMonitor
import com.example.audio.BatteryPowerEstimator
import com.example.audio.BatterySnapshot
import com.example.audio.BatteryUsageEstimate
import com.example.audio.CaptureWorkflowMode
import com.example.audio.GpsTagMode
import com.example.audio.PlaybackState
import com.example.audio.RecordingEngine
import com.example.audio.RecordingFileFormat
import com.example.audio.RecordingState
import com.example.audio.RecordingStatus
import com.example.audio.RecordingVisualizationData
import com.example.audio.RecordingVisualizationExtractor
import com.example.audio.StorageEstimator
import com.example.audio.StorageMonitor
import com.example.audio.StorageUsageEstimate
import com.example.audio.TimeZoomMath
import com.example.audio.VisualizerMode
import com.example.data.RecorderPreferencesRepository
import com.example.data.RecorderSettings
import com.example.data.RecordingFile
import com.example.data.RecordingMutationResult
import com.example.data.RecordingRepository
import com.example.data.RecordingScanSummary
import com.example.data.RecordingSchedule
import com.example.data.RecordingsFolderNaming
import com.example.service.RecordingService
import com.example.ui.tour.TourTargetId
import com.example.ui.tour.UiTourCatalog
import com.example.ui.tour.UiTourNavigator
import com.example.ui.tour.UiTourState
import com.example.update.AppUpdateInfo
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckFrequency
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ArchiveSortOrder(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    LONGEST("Longest"),
    LARGEST("Largest")
}

data class ArchiveUiState(
    val recordings: List<RecordingFile> = emptyList(),
    val totalFiles: Int = 0,
    val totalDurationMs: Long = 0L,
    val totalSizeBytes: Long = 0L,
    val searchQuery: String = "",
    val sortOrder: ArchiveSortOrder = ArchiveSortOrder.NEWEST,
    val activeFolderDisplay: String = RecordingsFolderNaming.defaultDisplayFolder(),
    val isCustomFolder: Boolean = false,
    val pocketBioacousticsFilesCount: Int = 0,
    val subfolderCount: Int = 0
)

sealed class PendingMediaConsentAction {
    abstract val intentSender: IntentSender

    data class Rename(
        override val intentSender: IntentSender,
        val recording: RecordingFile,
        val newName: String
    ) : PendingMediaConsentAction()

    data class Delete(
        override val intentSender: IntentSender,
        val recording: RecordingFile,
        val systemCompletedAction: Boolean = false
    ) : PendingMediaConsentAction()
}

data class PlaybackInspectorState(
    val inspectedRecording: RecordingFile? = null,
    val previewPositionMs: Long = 0L,
    val timeRange: ClosedFloatingPointRange<Float> = 0f..1f,
    val visualization: RecordingVisualizationData? = null,
    val isLoadingVisualization: Boolean = false,
    val isRefiningTimeSlice: Boolean = false
)

private data class VisualizationMerge(
    val overview: RecordingVisualizationData?,
    val detailed: RecordingVisualizationData?,
    val loadingPath: String?,
    val refiningPath: String?,
    val timeRange: ClosedFloatingPointRange<Float>
)

private data class BatteryEstimateEngineSlice(
    val isIdle: Boolean,
    val workflowMode: CaptureWorkflowMode,
    val handheldRecordingDurationEnabled: Boolean,
    val continuousNoGap: Boolean,
    val schedule: RecordingSchedule,
    val batteryProtectionEnabled: Boolean,
    val minBatteryThresholdPercent: Int,
    val targetRecordingDurationSeconds: Int,
    val targetIntervalSeconds: Int,
    val quality: AudioQuality,
    val visualizerMode: VisualizerMode,
    val gpsTagMode: GpsTagMode,
    val triggerConfig: AcousticTriggerConfig
)

private data class StorageEstimateEngineSlice(
    val isIdle: Boolean,
    val workflowMode: CaptureWorkflowMode,
    val handheldRecordingDurationEnabled: Boolean,
    val continuousNoGap: Boolean,
    val schedule: RecordingSchedule,
    val targetRecordingDurationSeconds: Int,
    val targetIntervalSeconds: Int,
    val quality: AudioQuality,
    val fileFormat: RecordingFileFormat,
    val triggerConfig: AcousticTriggerConfig
)

data class UpdateUiState(
    val installedVersion: String = BuildConfig.VERSION_NAME,
    val installedVersionCode: Int = BuildConfig.VERSION_CODE,
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val showUpdateDialog: Boolean = false,
    val statusMessage: String? = null,
    val lastError: String? = null
)

class RecorderViewModel(
    private val preferencesRepository: RecorderPreferencesRepository,
    private val recordingRepository: RecordingRepository,
    private val capabilityProber: AudioCapabilityProber,
    private val batteryMonitor: BatteryMonitor,
    private val storageMonitor: StorageMonitor,
    private val recordingEngine: RecordingEngine,
    private val playbackManager: AudioPlaybackManager,
    private val updateChecker: GitHubUpdateChecker,
    private val airplaneModeObserver: AirplaneModeObserver
) : ViewModel() {

    val recordingState: StateFlow<RecordingState> = recordingEngine.state

    val audioCapabilities: StateFlow<AudioCapabilities> = capabilityProber.capabilities

    val batterySnapshot: StateFlow<BatterySnapshot> = batteryMonitor.snapshot

    val isAirplaneModeOn: StateFlow<Boolean> = airplaneModeObserver.isAirplaneModeOn

    val settings: StateFlow<RecorderSettings> = preferencesRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = RecorderSettings()
        )

    private val batteryEngineSlice = recordingEngine.state
        .map { recState ->
            BatteryEstimateEngineSlice(
                isIdle = recState.status == RecordingStatus.IDLE,
                workflowMode = recState.workflowMode,
                handheldRecordingDurationEnabled = recState.handheldRecordingDurationEnabled,
                continuousNoGap = recState.continuousNoGap,
                schedule = recState.schedule,
                batteryProtectionEnabled = recState.batteryProtectionEnabled,
                minBatteryThresholdPercent = recState.minBatteryThresholdPercent,
                targetRecordingDurationSeconds = recState.targetRecordingDurationSeconds,
                targetIntervalSeconds = recState.targetIntervalSeconds,
                quality = recState.quality,
                visualizerMode = recState.visualizerMode,
                gpsTagMode = recState.gpsTagMode,
                triggerConfig = recState.triggerConfig
            )
        }
        .distinctUntilChanged()

    private val storageEngineSlice = recordingEngine.state
        .map { recState ->
            StorageEstimateEngineSlice(
                isIdle = recState.status == RecordingStatus.IDLE,
                workflowMode = recState.workflowMode,
                handheldRecordingDurationEnabled = recState.handheldRecordingDurationEnabled,
                continuousNoGap = recState.continuousNoGap,
                schedule = recState.schedule,
                targetRecordingDurationSeconds = recState.targetRecordingDurationSeconds,
                targetIntervalSeconds = recState.targetIntervalSeconds,
                quality = recState.quality,
                fileFormat = recState.fileFormat,
                triggerConfig = recState.triggerConfig
            )
        }
        .distinctUntilChanged()

    val batteryUsageEstimate: StateFlow<BatteryUsageEstimate> = combine(
        batteryMonitor.snapshot,
        batteryEngineSlice,
        settings,
        airplaneModeObserver.isAirplaneModeOn,
        batteryMonitor.calibrationProfile
    ) { snapshot, recSlice, storedSettings, airplaneOn, calibrationProfile ->
        val isIdle = recSlice.isIdle
        val activeWorkflow = if (isIdle) storedSettings.workflowMode else recSlice.workflowMode
        val activeHandheldDurationEnabled = if (isIdle) {
            storedSettings.handheldRecordingDurationEnabled
        } else {
            recSlice.handheldRecordingDurationEnabled
        }
        val isDurationLimited = activeWorkflow != CaptureWorkflowMode.HANDHELD ||
            activeHandheldDurationEnabled
        val activeTrigger = if (isIdle) storedSettings.acousticTrigger else recSlice.triggerConfig
        val effectiveContinuous = activeWorkflow == CaptureWorkflowMode.HANDHELD ||
            recSlice.continuousNoGap ||
            activeTrigger.isArmedBufferMode
        val effectiveSchedule = if (activeWorkflow == CaptureWorkflowMode.HANDHELD) {
            RecordingSchedule()
        } else {
            recSlice.schedule
        }
        val activeQuality = if (isIdle) storedSettings.quality else recSlice.quality
        val activeVisualizerMode = if (isIdle) storedSettings.visualizerMode else recSlice.visualizerMode
        val activeGpsMode = if (isIdle) storedSettings.gpsTagMode else recSlice.gpsTagMode
        val estimateDurationSec = if (isDurationLimited) {
            RecorderSettings.clampRecordingDurationForWorkflow(
                recSlice.targetRecordingDurationSeconds,
                activeWorkflow
            )
        } else {
            RecorderSettings.MAX_RECORDING_DURATION_SECONDS
        }
        BatteryPowerEstimator.estimate(
            snapshot = snapshot,
            protectionEnabled = recSlice.batteryProtectionEnabled,
            thresholdPercent = recSlice.minBatteryThresholdPercent,
            recordingDurationSeconds = estimateDurationSec,
            intervalSeconds = recSlice.targetIntervalSeconds,
            continuousNoGap = effectiveContinuous,
            sampleRateHz = activeQuality.sampleRateHz,
            schedule = effectiveSchedule,
            visualizerMode = activeVisualizerMode,
            gpsTagMode = activeGpsMode,
            airplaneModeActive = airplaneOn,
            calibration = calibrationProfile
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = BatteryPowerEstimator.estimate(
            snapshot = batteryMonitor.snapshot.value,
            protectionEnabled = true,
            thresholdPercent = RecorderSettings.DEFAULT_BATTERY_THRESHOLD_PERCENT,
            recordingDurationSeconds = RecorderSettings.DEFAULT_RECORDING_DURATION_SECONDS,
            intervalSeconds = RecorderSettings.DEFAULT_INTERVAL_SECONDS,
            continuousNoGap = false,
            sampleRateHz = AudioQuality.CD_44K.sampleRateHz,
            schedule = RecordingSchedule(),
            airplaneModeActive = airplaneModeObserver.isAirplaneModeOn.value,
            calibration = batteryMonitor.calibrationProfile.value
        )
    )

    val storageUsageEstimate: StateFlow<StorageUsageEstimate> = combine(
        storageMonitor.snapshot,
        storageEngineSlice,
        settings
    ) { snapshot, recSlice, storedSettings ->
        val isIdle = recSlice.isIdle
        val activeWorkflow = if (isIdle) storedSettings.workflowMode else recSlice.workflowMode
        val activeTrigger = if (isIdle) storedSettings.acousticTrigger else recSlice.triggerConfig
        val effectiveContinuous = activeWorkflow == CaptureWorkflowMode.HANDHELD ||
            recSlice.continuousNoGap ||
            activeTrigger.isArmedBufferMode
        val effectiveSchedule = if (activeWorkflow == CaptureWorkflowMode.HANDHELD) {
            RecordingSchedule()
        } else {
            recSlice.schedule
        }
        val activeQuality = if (isIdle) storedSettings.quality else recSlice.quality
        val activeFormat = if (isIdle) storedSettings.fileFormat else recSlice.fileFormat
        StorageEstimator.estimate(
            snapshot = snapshot,
            bytesPerSecond = activeQuality.bytesPerSecondFor(activeFormat),
            recordingDurationSeconds = RecorderSettings.clampRecordingDurationForWorkflow(
                recSlice.targetRecordingDurationSeconds,
                activeWorkflow
            ),
            intervalSeconds = recSlice.targetIntervalSeconds,
            continuousNoGap = effectiveContinuous,
            schedule = effectiveSchedule
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = StorageEstimator.estimate(
            snapshot = storageMonitor.snapshot.value,
            bytesPerSecond = AudioQuality.CD_44K.bytesPerSecondFor(RecordingFileFormat.WAV),
            recordingDurationSeconds = RecorderSettings.DEFAULT_RECORDING_DURATION_SECONDS,
            intervalSeconds = RecorderSettings.DEFAULT_INTERVAL_SECONDS,
            continuousNoGap = false,
            schedule = RecordingSchedule()
        )
    )

    val playbackState: StateFlow<PlaybackState> = playbackManager.state

    private val searchQuery = MutableStateFlow("")
    private val sortOrder = MutableStateFlow(ArchiveSortOrder.NEWEST)
    private val _transientMessage = MutableStateFlow<String?>(null)
    val transientMessage: StateFlow<String?> = _transientMessage

    private val _pendingMediaConsent = MutableStateFlow<PendingMediaConsentAction?>(null)
    val pendingMediaConsent: StateFlow<PendingMediaConsentAction?> = _pendingMediaConsent.asStateFlow()

    private val _shouldAutoPromptAudioPermission = MutableStateFlow(false)
    val shouldAutoPromptAudioPermission: StateFlow<Boolean> =
        _shouldAutoPromptAudioPermission.asStateFlow()

    private val _updateUiState = MutableStateFlow(UpdateUiState())
    val updateUiState: StateFlow<UpdateUiState> = _updateUiState
    private val _uiTourState = MutableStateFlow(UiTourState())
    val uiTourState: StateFlow<UiTourState> = _uiTourState.asStateFlow()
    private var hasRunLaunchUpdateCheck = false

    private val inspectedFilePath = MutableStateFlow<String?>(null)
    private val previewPositionMs = MutableStateFlow(0L)
    private val playbackTimeRange = MutableStateFlow(0f..1f)
    private val activeVisualization = MutableStateFlow<RecordingVisualizationData?>(null)
    private val detailedSliceVisualization = MutableStateFlow<RecordingVisualizationData?>(null)
    private val loadingVisualizationPath = MutableStateFlow<String?>(null)
    private val refiningSlicePath = MutableStateFlow<String?>(null)
    private val visualizationCache = object : LinkedHashMap<String, RecordingVisualizationData>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RecordingVisualizationData>?): Boolean {
            return size > 8
        }
    }
    private var visualizationJob: Job? = null
    private var sliceExtractionJob: Job? = null

    val archiveUiState: StateFlow<ArchiveUiState> = combine(
        recordingRepository.recordings,
        searchQuery,
        sortOrder,
        settings,
        recordingRepository.lastScanSummary
    ) { allFiles, query, order, currentSettings, scanSummary ->
        val filtered = if (query.isBlank()) {
            allFiles
        } else {
            val q = query.trim().lowercase()
            allFiles.filter {
                it.displayName.lowercase().contains(q) ||
                    (it.relativeSubfolder?.lowercase()?.contains(q) == true)
            }
        }
        val sorted = when (order) {
            ArchiveSortOrder.NEWEST -> filtered.sortedByDescending { it.createdAtMs }
            ArchiveSortOrder.OLDEST -> filtered.sortedBy { it.createdAtMs }
            ArchiveSortOrder.LONGEST -> filtered.sortedByDescending { it.durationMs }
            ArchiveSortOrder.LARGEST -> filtered.sortedByDescending { it.sizeBytes }
        }
        val appFilesCount = allFiles.count { it.createdByPocketBioacoustics }
        val folderSubCount = scanSummary?.subfolderCount
            ?: allFiles.mapNotNull { it.relativeSubfolder }.distinct().size
        ArchiveUiState(
            recordings = sorted,
            totalFiles = allFiles.size,
            totalDurationMs = allFiles.sumOf { it.durationMs },
            totalSizeBytes = allFiles.sumOf { it.sizeBytes },
            searchQuery = query,
            sortOrder = order,
            activeFolderDisplay = RecordingsFolderNaming.formatDisplayPath(
                customTreeUri = currentSettings.customRecordingsTreeUri,
                customLabel = currentSettings.customRecordingsFolderLabel
            ),
            isCustomFolder = !currentSettings.customRecordingsTreeUri.isNullOrBlank(),
            pocketBioacousticsFilesCount = appFilesCount,
            subfolderCount = folderSubCount
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ArchiveUiState()
    )

    private val visualizationStateFlow = combine(
        activeVisualization,
        detailedSliceVisualization,
        loadingVisualizationPath,
        refiningSlicePath,
        playbackTimeRange
    ) { overview, detailed, loadingPath, refiningPath, timeRange ->
        VisualizationMerge(overview, detailed, loadingPath, refiningPath, timeRange)
    }

    val playbackInspectorState: StateFlow<PlaybackInspectorState> = combine(
        recordingRepository.recordings,
        playbackManager.state,
        inspectedFilePath,
        previewPositionMs,
        visualizationStateFlow
    ) { allFiles, playback, selectedPath, previewPos, vizMerge ->
        val activeRec = playback.activeFilePath?.let { p -> allFiles.firstOrNull { it.path == p } }
        val selectedRec = selectedPath?.let { p -> allFiles.firstOrNull { it.path == p } }
        val target = activeRec ?: selectedRec ?: allFiles.firstOrNull()
        val timeRange = vizMerge.timeRange
        val isZoomed = (timeRange.endInclusive - timeRange.start) < 0.995f
        val overview = vizMerge.overview?.takeIf { target != null && it.filePath == target.path }
        val detailed = vizMerge.detailed?.takeIf {
            target != null &&
                it.filePath == target.path &&
                isZoomed &&
                it.startFraction <= timeRange.start + 0.004f &&
                it.endFraction >= timeRange.endInclusive - 0.004f
        }
        val effectiveViz = detailed ?: overview
        PlaybackInspectorState(
            inspectedRecording = target,
            previewPositionMs = previewPos,
            timeRange = timeRange,
            visualization = effectiveViz,
            isLoadingVisualization = target != null && vizMerge.loadingPath == target.path && overview == null,
            isRefiningTimeSlice = target != null && vizMerge.refiningPath == target.path && isZoomed
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = PlaybackInspectorState()
    )

    private var intervalSaveJob: Job? = null
    private var durationSaveJob: Job? = null
    private var scheduleSaveJob: Job? = null
    private var batteryThresholdSaveJob: Job? = null
    private var triggerSaveJob: Job? = null

    init {
        viewModelScope.launch {
            val initialSettings = preferencesRepository.settingsFlow.first()
            recordingRepository.setDestinationConfig(
                treeUri = initialSettings.customRecordingsTreeUri,
                folderLabel = initialSettings.customRecordingsFolderLabel
            )
            recordingEngine.syncIdleSettings(initialSettings)
            recordingRepository.refresh()
            storageMonitor.refresh()
            if (!initialSettings.hasPromptedAudioReadPermission &&
                initialSettings.customRecordingsTreeUri.isNullOrBlank()
            ) {
                _shouldAutoPromptAudioPermission.value = true
            }
            if (!initialSettings.hasCompletedUiTour &&
                recordingEngine.state.value.status == RecordingStatus.IDLE
            ) {
                _uiTourState.value = UiTourNavigator.start(
                    UiTourCatalog.stepsForWorkflow(initialSettings.workflowMode)
                )
            }
            runLaunchUpdateCheckOnce(initialSettings)
        }
        viewModelScope.launch {
            recordingEngine.state
                .map { it.status != RecordingStatus.IDLE }
                .distinctUntilChanged()
                .collect { active ->
                    if (active && _updateUiState.value.showUpdateDialog) {
                        _updateUiState.value = _updateUiState.value.copy(showUpdateDialog = false)
                    }
                    if (active && _uiTourState.value.isActive) {
                        _uiTourState.value = UiTourNavigator.skip(_uiTourState.value)
                    }
                }
        }
        viewModelScope.launch {
            recordingRepository.recordings.collect {
                storageMonitor.refresh()
            }
        }
        viewModelScope.launch {
            recordingEngine.state
                .map { it.status == RecordingStatus.RECORDING }
                .distinctUntilChanged()
                .collect { isRecording ->
                    storageMonitor.refresh()
                    while (isRecording && isActive) {
                        delay(5000L)
                        if (recordingEngine.state.value.status != RecordingStatus.RECORDING) {
                            break
                        }
                        storageMonitor.refresh()
                    }
                }
        }
        viewModelScope.launch {
            playbackInspectorState
                .map { it.inspectedRecording }
                .distinctUntilChanged { old, new ->
                    old?.path == new?.path && old?.sizeBytes == new?.sizeBytes
                }
                .collect { target ->
                    playbackTimeRange.value = 0f..1f
                    detailedSliceVisualization.value = null
                    sliceExtractionJob?.cancel()
                    refiningSlicePath.value = null
                    if (target != null) {
                        ensureVisualizationLoaded(target)
                    } else {
                        activeVisualization.value = null
                    }
                }
        }
        viewModelScope.launch {
            capabilityProber.deviceChanges.collectLatest {
                delay(250L)
                if (recordingEngine.state.value.status == RecordingStatus.IDLE) {
                    probeAudioCapabilities(announceRateAdjustment = true)
                }
            }
        }
        viewModelScope.launch {
            combine(
                recordingEngine.state.map { state ->
                    Triple(state.status, state.quality.sampleRateHz, state.visualizerMode)
                }.distinctUntilChanged(),
                settings.map { s ->
                    Pair(s.quality.sampleRateHz, s.visualizerMode)
                }.distinctUntilChanged(),
                airplaneModeObserver.isAirplaneModeOn
            ) { recTuple, idlePair, airplaneOn ->
                val (status, recRate, recViz) = recTuple
                val (idleRate, idleViz) = idlePair
                val activeRate = if (status == RecordingStatus.IDLE) idleRate else recRate
                val activeViz = if (status == RecordingStatus.IDLE) idleViz else recViz
                val bucket = when (status) {
                    RecordingStatus.RECORDING,
                    RecordingStatus.ARMED_TRIGGER,
                    RecordingStatus.ARMED_PRE_RECORD -> BatteryDrainBucket.ACTIVE_RECORDING
                    RecordingStatus.WAITING_INTERVAL,
                    RecordingStatus.WAITING_SCHEDULE,
                    RecordingStatus.PAUSED,
                    RecordingStatus.PAUSED_LOW_BATTERY -> BatteryDrainBucket.STANDBY_WAIT
                    RecordingStatus.IDLE -> BatteryDrainBucket.IDLE_BACKGROUND
                }
                val expectedMa = BatteryPowerEstimator.expectedModelDrawMa(
                    bucket = bucket,
                    sampleRateHz = activeRate,
                    visualizerMode = activeViz,
                    airplaneModeActive = airplaneOn
                )
                Triple(bucket, expectedMa, airplaneOn)
            }
                .distinctUntilChanged()
                .collect { (bucket, expectedMa, airplaneOn) ->
                    batteryMonitor.updateDrainContext(
                        bucket = bucket,
                        expectedModelMa = expectedMa,
                        isAirplaneModeOn = airplaneOn
                    )
                }
        }
        probeAudioCapabilities()
    }

    private fun ensureVisualizationLoaded(recording: RecordingFile) {
        val cacheKey = "${recording.path}|${recording.sizeBytes}|${recording.createdAtMs}"
        val cached = synchronized(visualizationCache) { visualizationCache[cacheKey] }
        if (cached != null) {
            activeVisualization.value = cached
            loadingVisualizationPath.value = null
            return
        }
        visualizationJob?.cancel()
        loadingVisualizationPath.value = recording.path
        visualizationJob = viewModelScope.launch {
            val extracted = withContext(Dispatchers.IO) {
                RecordingVisualizationExtractor.extract(recording.file)?.copy(filePath = recording.path)
            }
            if (extracted != null) {
                synchronized(visualizationCache) {
                    visualizationCache[cacheKey] = extracted
                }
                if (inspectedFilePath.value == null ||
                    inspectedFilePath.value == recording.path ||
                    playbackManager.state.value.activeFilePath == recording.path ||
                    recordingRepository.recordings.value.firstOrNull()?.path == recording.path
                ) {
                    activeVisualization.value = extracted
                }
            }
            if (loadingVisualizationPath.value == recording.path) {
                loadingVisualizationPath.value = null
            }
        }
    }

    fun probeAudioCapabilities(announceRateAdjustment: Boolean = false) {
        viewModelScope.launch {
            val isActive = recordingEngine.state.value.status != RecordingStatus.IDLE
            val currentSettings = preferencesRepository.settingsFlow.first()
            val caps = capabilityProber.probe(
                selectedMicKey = currentSettings.selectedMicKey,
                inputSource = currentSettings.audioInputSource,
                isRecordingActive = isActive
            )
            val supportedMatch = caps.supportedRates.any {
                it.sampleRateHz == currentSettings.quality.sampleRateHz
            }
            if (!supportedMatch && recordingEngine.state.value.status == RecordingStatus.IDLE) {
                val fallback = caps.closestSupported(currentSettings.quality.sampleRateHz)
                preferencesRepository.setAudioQuality(fallback)
                recordingEngine.syncIdleSettings(preferencesRepository.settingsFlow.first())
                if (announceRateAdjustment) {
                    val micName = caps.inputDeviceLabel ?: "selected mic"
                    _transientMessage.value =
                        "Sampling rate adjusted to ${fallback.shortLabel} for $micName."
                }
            }
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            recordingRepository.refresh()
            storageMonitor.refresh()
        }
    }

    fun markAudioPermissionPrompted() {
        _shouldAutoPromptAudioPermission.value = false
        viewModelScope.launch {
            preferencesRepository.setHasPromptedAudioReadPermission(true)
        }
    }

    fun consumeAutoPromptAudioPermission() {
        _shouldAutoPromptAudioPermission.value = false
        viewModelScope.launch {
            preferencesRepository.setHasPromptedAudioReadPermission(true)
        }
    }

    fun onAudioMediaPermissionChanged(granted: Boolean) {
        _shouldAutoPromptAudioPermission.value = false
        viewModelScope.launch {
            preferencesRepository.setHasPromptedAudioReadPermission(true)
            val summary = recordingRepository.refresh()
            storageMonitor.refresh()
            if (granted && !summary.isCustomFolder && summary.totalFiles > 0) {
                val countLabel = if (summary.totalFiles == 1) "1 existing recording" else "${summary.totalFiles} existing recordings"
                _transientMessage.value = "Detected $countLabel."
            }
        }
    }

    fun refreshStorage() {
        storageMonitor.refresh()
    }

    fun releaseArchiveMemoryCache() {
        RecordingVisualizationExtractor.clearDecodedCache()
        if (playbackManager.state.value.activeFilePath == null) {
            detailedSliceVisualization.value = null
        }
    }

    fun startRecording(context: Context) {
        val recState = recordingEngine.state.value
        if (batteryMonitor.isBelowThreshold(
                recState.batteryProtectionEnabled,
                recState.minBatteryThresholdPercent
            )
        ) {
            val level = batteryMonitor.snapshot.value.levelPercent
            _transientMessage.value =
                "Recording blocked: Battery at $level% is below ${recState.minBatteryThresholdPercent}% limit."
            return
        }
        playbackManager.stop()
        releaseArchiveMemoryCache()
        RecordingService.start(context)
    }

    fun pauseRecording(context: Context) {
        RecordingService.sendAction(context, RecordingService.ACTION_PAUSE)
    }

    fun resumeRecording(context: Context) {
        RecordingService.sendAction(context, RecordingService.ACTION_RESUME)
    }

    fun splitSegmentNow(context: Context) {
        RecordingService.sendAction(context, RecordingService.ACTION_SPLIT)
    }

    fun triggerNextCycleNow(context: Context) {
        RecordingService.sendAction(context, RecordingService.ACTION_TRIGGER_NOW)
    }

    fun stopRecording(context: Context) {
        RecordingService.sendAction(context, RecordingService.ACTION_STOP)
    }

    fun setIntervalSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(
            RecorderSettings.MIN_INTERVAL_SECONDS,
            RecorderSettings.MAX_INTERVAL_SECONDS
        )
        recordingEngine.updateIntervalLive(clamped)
        intervalSaveJob?.cancel()
        intervalSaveJob = viewModelScope.launch {
            preferencesRepository.setIntervalSeconds(clamped)
        }
    }

    fun setRecordingDurationSeconds(seconds: Int) {
        val activeWorkflow = if (recordingEngine.state.value.status == RecordingStatus.IDLE) {
            settings.value.workflowMode
        } else {
            recordingEngine.state.value.workflowMode
        }
        val clamped = RecorderSettings.clampRecordingDurationForWorkflow(seconds, activeWorkflow)
        recordingEngine.updateRecordingDurationLive(clamped)
        durationSaveJob?.cancel()
        durationSaveJob = viewModelScope.launch {
            preferencesRepository.setRecordingDurationSeconds(clamped)
        }
    }

    fun setContinuousNoGap(enabled: Boolean) {
        val armedBufferActive = recordingEngine.state.value.triggerConfig.isArmedBufferMode ||
            settings.value.acousticTrigger.isArmedBufferMode
        if (!enabled && armedBufferActive) {
            _transientMessage.value =
                "Continuous (No Interval Wait) stays ON while Trigger or Pre-Record mode is enabled."
            return
        }
        recordingEngine.updateContinuousNoGapLive(enabled)
        viewModelScope.launch {
            preferencesRepository.setContinuousNoGap(enabled)
        }
    }

    fun setWorkflowMode(mode: CaptureWorkflowMode) {
        if (recordingEngine.state.value.status != RecordingStatus.IDLE) {
            _transientMessage.value = "Stop active session before switching mode."
            return
        }
        recordingEngine.updateWorkflowModeLive(mode)
        viewModelScope.launch {
            preferencesRepository.setWorkflowMode(mode)
        }
    }

    fun setHandheldRecordingDurationEnabled(enabled: Boolean) {
        recordingEngine.updateHandheldRecordingDurationEnabledLive(enabled)
        viewModelScope.launch {
            preferencesRepository.setHandheldRecordingDurationEnabled(enabled)
        }
    }

    fun setAudioQuality(quality: AudioQuality) {
        if (recordingEngine.state.value.status != RecordingStatus.IDLE) {
            _transientMessage.value = "Stop recording to change sample rate."
            return
        }
        viewModelScope.launch {
            preferencesRepository.setAudioQuality(quality)
            recordingEngine.syncIdleSettings(preferencesRepository.settingsFlow.first())
        }
    }

    fun setSelectedMicKey(micKey: String) {
        if (recordingEngine.state.value.status != RecordingStatus.IDLE) {
            _transientMessage.value = "Stop recording to switch microphone."
            return
        }
        viewModelScope.launch {
            preferencesRepository.setSelectedMicKey(micKey)
            recordingEngine.syncIdleSettings(preferencesRepository.settingsFlow.first())
            probeAudioCapabilities(announceRateAdjustment = true)
        }
    }

    fun setAudioInputSource(source: AudioInputSource) {
        if (recordingEngine.state.value.status != RecordingStatus.IDLE) {
            _transientMessage.value = "Stop recording to change input processing mode."
            return
        }
        viewModelScope.launch {
            preferencesRepository.setAudioInputSource(source)
            recordingEngine.syncIdleSettings(preferencesRepository.settingsFlow.first())
            probeAudioCapabilities(announceRateAdjustment = true)
        }
    }

    fun setFileFormat(format: RecordingFileFormat) {
        if (recordingEngine.state.value.status != RecordingStatus.IDLE) {
            _transientMessage.value = "Stop recording to change audio format."
            return
        }
        viewModelScope.launch {
            preferencesRepository.setFileFormat(format)
            recordingEngine.syncIdleSettings(preferencesRepository.settingsFlow.first())
        }
    }

    fun setVisualizerMode(mode: VisualizerMode) {
        recordingEngine.updateVisualizerModeLive(mode)
        viewModelScope.launch {
            preferencesRepository.setVisualizerMode(mode)
        }
    }

    fun setGpsTagMode(mode: GpsTagMode) {
        recordingEngine.updateGpsTagModeLive(mode)
        viewModelScope.launch {
            preferencesRepository.setGpsTagMode(mode)
        }
    }

    fun setLowCutFilterHz(hz: Int) {
        recordingEngine.updateLowCutFilterLive(hz)
        viewModelScope.launch {
            preferencesRepository.setLowCutFilterHz(hz)
        }
    }

    fun setAcousticTriggerConfig(config: AcousticTriggerConfig) {
        recordingEngine.updateAcousticTriggerLive(config)
        triggerSaveJob?.cancel()
        triggerSaveJob = viewModelScope.launch {
            preferencesRepository.setAcousticTriggerConfig(config)
        }
    }

    fun showMessage(message: String) {
        _transientMessage.value = message
    }

    fun setSchedule(schedule: RecordingSchedule) {
        recordingEngine.updateScheduleLive(schedule)
        scheduleSaveJob?.cancel()
        scheduleSaveJob = viewModelScope.launch {
            preferencesRepository.setSchedule(schedule)
        }
    }

    fun setBatteryProtectionEnabled(enabled: Boolean) {
        recordingEngine.updateBatteryProtectionLive(enabled)
        viewModelScope.launch {
            preferencesRepository.setBatteryProtectionEnabled(enabled)
        }
    }

    fun setMinBatteryThresholdPercent(percent: Int) {
        val clamped = percent.coerceIn(
            RecorderSettings.MIN_BATTERY_THRESHOLD_PERCENT,
            RecorderSettings.MAX_BATTERY_THRESHOLD_PERCENT
        )
        recordingEngine.updateMinBatteryThresholdLive(clamped)
        batteryThresholdSaveJob?.cancel()
        batteryThresholdSaveJob = viewModelScope.launch {
            preferencesRepository.setMinBatteryThresholdPercent(clamped)
        }
    }

    fun inspectRecording(recording: RecordingFile) {
        val previousPath = inspectedFilePath.value
        inspectedFilePath.value = recording.path
        if (previousPath != recording.path) {
            playbackTimeRange.value = 0f..1f
            detailedSliceVisualization.value = null
            sliceExtractionJob?.cancel()
            refiningSlicePath.value = null
            if (playbackManager.state.value.activeFilePath != recording.path) {
                previewPositionMs.value = 0L
            }
        }
        ensureVisualizationLoaded(recording)
    }

    fun updatePlaybackTimeRange(range: ClosedFloatingPointRange<Float>) {
        val target = playbackInspectorState.value.inspectedRecording
        val durationMs = target?.durationMs ?: 0L
        val minSpan = TimeZoomMath.minSpanForDuration(durationMs)
        val clampedStart = range.start.coerceIn(0f, (1f - minSpan).coerceAtLeast(0f))
        val clampedEnd = range.endInclusive.coerceIn((clampedStart + minSpan).coerceAtMost(1f), 1f)
        val isFullRange = clampedStart <= 0.002f && clampedEnd >= 0.998f
        val normalized = if (isFullRange) 0f..1f else clampedStart..clampedEnd

        playbackTimeRange.value = normalized
        if (isFullRange || target == null) {
            sliceExtractionJob?.cancel()
            detailedSliceVisualization.value = null
            refiningSlicePath.value = null
            return
        }

        val currentSlice = detailedSliceVisualization.value
        val alreadyExact = currentSlice != null &&
            currentSlice.filePath == target.path &&
            kotlin.math.abs(currentSlice.startFraction - normalized.start) < 0.005f &&
            kotlin.math.abs(currentSlice.endFraction - normalized.endInclusive) < 0.005f
        if (alreadyExact) return

        sliceExtractionJob?.cancel()
        refiningSlicePath.value = target.path
        sliceExtractionJob = viewModelScope.launch {
            delay(110L)
            val extracted = withContext(Dispatchers.IO) {
                RecordingVisualizationExtractor.extract(
                    file = target.file,
                    startFraction = normalized.start,
                    endFraction = normalized.endInclusive
                )?.copy(filePath = target.path)
            }
            if (extracted != null && playbackInspectorState.value.inspectedRecording?.path == target.path) {
                detailedSliceVisualization.value = extracted
            }
            if (refiningSlicePath.value == target.path) {
                refiningSlicePath.value = null
            }
        }
    }

    fun togglePlayback(recording: RecordingFile) {
        if (recordingEngine.state.value.status == RecordingStatus.RECORDING) {
            _transientMessage.value = "Pause or stop recording before playing an audio file."
            return
        }
        val previousPath = inspectedFilePath.value
        val startPos = if (previousPath == recording.path) {
            previewPositionMs.value.coerceIn(0L, recording.durationMs.coerceAtLeast(0L))
        } else {
            0L
        }
        if (previousPath != recording.path) {
            playbackTimeRange.value = 0f..1f
            detailedSliceVisualization.value = null
            sliceExtractionJob?.cancel()
            refiningSlicePath.value = null
        }
        inspectedFilePath.value = recording.path
        ensureVisualizationLoaded(recording)
        playbackManager.togglePlay(recording, startPositionMs = startPos)
    }

    fun seekPlayback(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        previewPositionMs.value = clamped
        if (playbackManager.state.value.activeFilePath != null) {
            playbackManager.seekTo(clamped)
        }
    }

    fun stopPlayback() {
        previewPositionMs.value = 0L
        playbackManager.stop()
    }

    fun renameRecording(recording: RecordingFile, newName: String) {
        viewModelScope.launch {
            if (playbackManager.state.value.activeFilePath == recording.path) {
                playbackManager.stop()
            }
            val ext = recording.fileExtension.ifEmpty { recording.format.extension }
            val clean = RecordingsFolderNaming.sanitizeRecordingBaseName(newName)
            when (val res = recordingRepository.renameRecordingWithResult(recording, newName)) {
                RecordingMutationResult.Success -> {
                    _transientMessage.value = "Renamed to $clean.$ext"
                }
                RecordingMutationResult.Failed -> {
                    _transientMessage.value = "Could not rename file."
                }
                is RecordingMutationResult.RecoverableConsentRequired -> {
                    _pendingMediaConsent.value = PendingMediaConsentAction.Rename(
                        intentSender = res.intentSender,
                        recording = recording,
                        newName = newName
                    )
                }
            }
        }
    }

    fun deleteRecording(recording: RecordingFile) {
        viewModelScope.launch {
            if (playbackManager.state.value.activeFilePath == recording.path) {
                playbackManager.stop()
            }
            val ext = recording.fileExtension.ifEmpty { recording.format.extension }
            when (val res = recordingRepository.deleteRecordingWithResult(recording)) {
                RecordingMutationResult.Success -> {
                    storageMonitor.refresh()
                    _transientMessage.value = "Deleted ${recording.displayName}.$ext"
                }
                RecordingMutationResult.Failed -> {
                    _transientMessage.value = "Could not delete file."
                }
                is RecordingMutationResult.RecoverableConsentRequired -> {
                    _pendingMediaConsent.value = PendingMediaConsentAction.Delete(
                        intentSender = res.intentSender,
                        recording = recording,
                        systemCompletedAction = res.systemCompletedAction
                    )
                }
            }
        }
    }

    fun onMediaConsentResult(granted: Boolean) {
        val pending = _pendingMediaConsent.value ?: return
        _pendingMediaConsent.value = null
        if (!granted) {
            _transientMessage.value = "Permission needed to modify this pre-reinstall file."
            return
        }
        when (pending) {
            is PendingMediaConsentAction.Rename -> renameRecording(pending.recording, pending.newName)
            is PendingMediaConsentAction.Delete -> {
                if (pending.systemCompletedAction) {
                    viewModelScope.launch {
                        recordingRepository.finalizeExternalDelete(pending.recording)
                        storageMonitor.refresh()
                        val ext = pending.recording.fileExtension.ifEmpty { pending.recording.format.extension }
                        _transientMessage.value = "Deleted ${pending.recording.displayName}.$ext"
                    }
                } else {
                    deleteRecording(pending.recording)
                }
            }
        }
    }

    fun exportRecording(recording: RecordingFile, destinationUri: Uri) {
        viewModelScope.launch {
            val ext = recording.fileExtension.ifEmpty { recording.format.extension }
            val ok = recordingRepository.copyToUri(recording, destinationUri)
            _transientMessage.value = if (ok) {
                "Saved ${recording.displayName}.$ext"
            } else {
                "Failed to save copy."
            }
        }
    }

    fun selectCustomRecordingsFolder(context: Context, treeUri: Uri) {
        if (recordingEngine.state.value.status != RecordingStatus.IDLE) {
            _transientMessage.value = "Stop recording before changing the save folder."
            return
        }
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            _transientMessage.value = "Could not obtain persistent folder permission."
            return
        }
        val label = recordingRepository.resolveTreeDisplayLabel(treeUri)
        viewModelScope.launch {
            preferencesRepository.setCustomRecordingsFolder(treeUri.toString(), label)
            recordingRepository.setDestinationConfig(treeUri.toString(), label)
            val summary = recordingRepository.refresh()
            storageMonitor.refresh()
            _transientMessage.value = buildFolderScanMessage(label, summary)
        }
    }

    fun resetRecordingsFolderToDefault() {
        if (recordingEngine.state.value.status != RecordingStatus.IDLE) {
            _transientMessage.value = "Stop recording before changing the save folder."
            return
        }
        viewModelScope.launch {
            preferencesRepository.setCustomRecordingsFolder(null, null)
            recordingRepository.setDestinationConfig(null, null)
            val summary = recordingRepository.refresh()
            storageMonitor.refresh()
            val folderLabel = recordingRepository.activeFolderDisplayPath()
            _transientMessage.value = if (summary.totalFiles > 0) {
                "Save folder reset to $folderLabel (${summary.totalFiles} file(s) found)"
            } else {
                "Save folder reset to $folderLabel"
            }
        }
    }

    private fun buildFolderScanMessage(label: String, summary: RecordingScanSummary): String {
        return when {
            summary.totalFiles == 0 ->
                "Save folder set to $label — no supported audio files found"
            summary.pocketBioacousticsFiles > 0 ->
                "Save folder set to $label — ${summary.totalFiles} recording(s) (${summary.pocketBioacousticsFiles} by PocketBioacoustics)"
            else ->
                "Save folder set to $label — ${summary.totalFiles} audio file(s) found"
        }
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun updateSortOrder(order: ArchiveSortOrder) {
        sortOrder.value = order
    }

    private fun isSessionActiveForUpdate(): Boolean {
        return recordingEngine.state.value.status != RecordingStatus.IDLE
    }

    private suspend fun runLaunchUpdateCheckOnce(initialSettings: RecorderSettings) {
        if (hasRunLaunchUpdateCheck) return
        hasRunLaunchUpdateCheck = true
        if (isSessionActiveForUpdate()) return
        if (initialSettings.githubUpdateRepo.isBlank()) return

        when (
            val result = updateChecker.checkLatestRelease(
                repoInput = initialSettings.githubUpdateRepo,
                installedVersion = BuildConfig.VERSION_NAME,
                skippedTag = initialSettings.skippedUpdateTag,
                frequency = UpdateCheckFrequency.THREE_DAYS,
                lastCheckMs = initialSettings.lastUpdateCheckMs,
                force = false
            )
        ) {
            is UpdateCheckResult.UpdateAvailable -> {
                preferencesRepository.setLastUpdateCheckMs(result.checkedAtMs)
                if (!result.isSkipped) {
                    val canShowPopup = !isSessionActiveForUpdate() && !_uiTourState.value.isActive
                    _updateUiState.value = _updateUiState.value.copy(
                        availableUpdate = result.update,
                        showUpdateDialog = canShowPopup,
                        statusMessage = "Update v${result.update.versionName} available",
                        lastError = null
                    )
                }
            }

            is UpdateCheckResult.UpToDate -> {
                preferencesRepository.setLastUpdateCheckMs(result.checkedAtMs)
            }

            UpdateCheckResult.NoInternet,
            UpdateCheckResult.CooldownNotElapsed,
            UpdateCheckResult.NotConfigured,
            is UpdateCheckResult.Error -> Unit
        }
    }

    fun checkForUpdatesManual() {
        if (isSessionActiveForUpdate()) {
            _transientMessage.value = "Stop recording before checking for updates."
            return
        }
        viewModelScope.launch {
            val currentSettings = preferencesRepository.settingsFlow.first()
            _updateUiState.value = _updateUiState.value.copy(
                isChecking = true,
                lastError = null,
                statusMessage = null
            )
            when (
                val result = updateChecker.checkLatestRelease(
                    repoInput = currentSettings.githubUpdateRepo,
                    installedVersion = BuildConfig.VERSION_NAME,
                    skippedTag = currentSettings.skippedUpdateTag,
                    frequency = UpdateCheckFrequency.THREE_DAYS,
                    lastCheckMs = currentSettings.lastUpdateCheckMs,
                    force = true
                )
            ) {
                is UpdateCheckResult.UpdateAvailable -> {
                    preferencesRepository.setLastUpdateCheckMs(result.checkedAtMs)
                    val canShowPopup = !isSessionActiveForUpdate()
                    _updateUiState.value = _updateUiState.value.copy(
                        isChecking = false,
                        availableUpdate = result.update,
                        showUpdateDialog = canShowPopup,
                        statusMessage = "Update v${result.update.versionName} available",
                        lastError = null
                    )
                }

                is UpdateCheckResult.UpToDate -> {
                    preferencesRepository.setLastUpdateCheckMs(result.checkedAtMs)
                    val msg = "You're on the latest version (v${result.currentVersion})."
                    _updateUiState.value = _updateUiState.value.copy(
                        isChecking = false,
                        availableUpdate = null,
                        showUpdateDialog = false,
                        statusMessage = msg,
                        lastError = null
                    )
                    _transientMessage.value = msg
                }

                UpdateCheckResult.NoInternet -> {
                    val msg = "No active internet connection."
                    _updateUiState.value = _updateUiState.value.copy(
                        isChecking = false,
                        lastError = msg,
                        statusMessage = null
                    )
                    _transientMessage.value = msg
                }

                UpdateCheckResult.NotConfigured -> {
                    _updateUiState.value = _updateUiState.value.copy(isChecking = false)
                }

                UpdateCheckResult.CooldownNotElapsed -> {
                    _updateUiState.value = _updateUiState.value.copy(isChecking = false)
                }

                is UpdateCheckResult.Error -> {
                    _updateUiState.value = _updateUiState.value.copy(
                        isChecking = false,
                        lastError = result.message,
                        statusMessage = null
                    )
                    _transientMessage.value = result.message
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateUiState.value = _updateUiState.value.copy(showUpdateDialog = false)
    }

    fun openUpdateDialog() {
        if (isSessionActiveForUpdate()) {
            _transientMessage.value = "Stop recording before opening the update installer."
            return
        }
        if (_updateUiState.value.availableUpdate != null) {
            _updateUiState.value = _updateUiState.value.copy(showUpdateDialog = true)
        }
    }

    fun skipUpdateVersion(tagName: String) {
        viewModelScope.launch {
            preferencesRepository.setSkippedUpdateTag(tagName)
        }
        _updateUiState.value = _updateUiState.value.copy(
            showUpdateDialog = false,
            availableUpdate = null,
            statusMessage = "Skipped $tagName"
        )
    }

    fun startUiTour() {
        if (_updateUiState.value.showUpdateDialog) {
            _updateUiState.value = _updateUiState.value.copy(showUpdateDialog = false)
        }
        val activeWorkflow = if (recordingEngine.state.value.status == RecordingStatus.IDLE) {
            settings.value.workflowMode
        } else {
            recordingEngine.state.value.workflowMode
        }
        _uiTourState.value = UiTourNavigator.start(UiTourCatalog.stepsForWorkflow(activeWorkflow))
    }

    fun nextUiTourStep() {
        val updated = UiTourNavigator.next(_uiTourState.value)
        _uiTourState.value = updated
        if (!updated.isActive) {
            viewModelScope.launch {
                preferencesRepository.setHasCompletedUiTour(true)
            }
        }
    }

    fun previousUiTourStep() {
        _uiTourState.value = UiTourNavigator.previous(_uiTourState.value)
    }

    fun finishOrSkipUiTour() {
        _uiTourState.value = UiTourNavigator.skip(_uiTourState.value)
        viewModelScope.launch {
            preferencesRepository.setHasCompletedUiTour(true)
        }
    }

    fun wakeBatterySaverUi() {
        recordingEngine.notifyUserInteractionWake()
    }

    fun refreshAirplaneMode(): Boolean = airplaneModeObserver.isAirplaneModeOnNow()

    fun refreshBatteryTelemetry() {
        batteryMonitor.refreshSnapshot()
    }

    fun clearTransientMessage() {
        _transientMessage.value = null
        recordingEngine.clearError()
        playbackManager.clearError()
    }

    class Factory(private val app: WaveLoopApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return RecorderViewModel(
                preferencesRepository = app.preferencesRepository,
                recordingRepository = app.recordingRepository,
                capabilityProber = app.capabilityProber,
                batteryMonitor = app.batteryMonitor,
                storageMonitor = app.storageMonitor,
                recordingEngine = app.recordingEngine,
                playbackManager = app.playbackManager,
                updateChecker = app.updateChecker,
                airplaneModeObserver = app.airplaneModeObserver
            ) as T
        }
    }
}

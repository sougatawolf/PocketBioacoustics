package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import android.os.SystemClock
import com.example.data.RecorderSettings
import com.example.data.RecordingRepository
import com.example.data.RecordingSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar
import kotlin.math.log10
import kotlin.math.sqrt

enum class RecordingStatus {
    IDLE,
    ARMED_PRE_RECORD,
    ARMED_TRIGGER,
    RECORDING,
    PAUSED,
    PAUSED_LOW_BATTERY,
    WAITING_INTERVAL,
    WAITING_SCHEDULE
}

data class RecordingState(
    val status: RecordingStatus = RecordingStatus.IDLE,
    val workflowMode: CaptureWorkflowMode = CaptureWorkflowMode.FIELD_ARU,
    val handheldRecordingDurationEnabled: Boolean = false,
    val continuousNoGap: Boolean = false,
    val schedule: RecordingSchedule = RecordingSchedule(),
    val nextScheduleWindowStartMinute: Int? = null,
    val batteryProtectionEnabled: Boolean = true,
    val minBatteryThresholdPercent: Int = RecorderSettings.DEFAULT_BATTERY_THRESHOLD_PERCENT,
    val segmentNumber: Int = 1,
    val completedSegmentsInSession: Int = 0,
    val currentSegmentElapsedMs: Long = 0L,
    val totalSessionElapsedMs: Long = 0L,
    val nextCycleCountdownMs: Long = 0L,
    val targetRecordingDurationSeconds: Int = RecorderSettings.DEFAULT_RECORDING_DURATION_SECONDS,
    val targetIntervalSeconds: Int = RecorderSettings.DEFAULT_INTERVAL_SECONDS,
    val quality: AudioQuality = AudioQuality.CD_44K,
    val fileFormat: RecordingFileFormat = RecordingFileFormat.WAV,
    val currentFileName: String? = null,
    val currentFileBytes: Long = 0L,
    val lastCompletedSegmentName: String? = null,
    val lastCompletedSegmentDurationMs: Long = 0L,
    val amplitudes: List<Float> = List(WAVEFORM_BAR_COUNT) { 0f },
    val visualizerMode: VisualizerMode = VisualizerMode.WAVEFORM,
    val spectrogramColumns: List<List<Float>> = emptyList(),
    val peakFrequencyHz: Int = 0,
    val currentLevelDb: Float = MIN_DB,
    val peakLevelDb: Float = MIN_DB,
    val gpsTagMode: GpsTagMode = GpsTagMode.OFF,
    val currentGpsCoordinate: GpsCoordinate? = null,
    val isAcquiringGps: Boolean = false,
    val lowCutFilterHz: Int = RecorderSettings.DEFAULT_LOW_CUT_FILTER_HZ,
    val triggerConfig: AcousticTriggerConfig = AcousticTriggerConfig(),
    val triggerBandLevelDb: Float = MIN_DB,
    val triggerSilenceElapsedMs: Long = 0L,
    val triggerPreRecordBufferedMs: Long = 0L,
    val selectedMicKey: String = MicrophoneOption.KEY_AUTO,
    val selectedMicLabel: String? = null,
    val audioInputSource: AudioInputSource = AudioInputSource.MIC,
    val batterySaverActive: Boolean = false,
    val batterySaverUiDimmed: Boolean = false,
    val batterySaverReasonLabel: String? = null,
    val continuousRecordingElapsedMs: Long = 0L,
    val errorMessage: String? = null
) {
    val effectiveContinuousNoGap: Boolean
        get() = workflowMode == CaptureWorkflowMode.HANDHELD ||
            continuousNoGap ||
            triggerConfig.isArmedBufferMode

    val effectiveSchedule: RecordingSchedule
        get() = if (workflowMode == CaptureWorkflowMode.HANDHELD) {
            RecordingSchedule()
        } else {
            schedule
        }

    val isRecordingDurationLimited: Boolean
        get() = workflowMode != CaptureWorkflowMode.HANDHELD || handheldRecordingDurationEnabled

    val triggerAutoStopRemainingMs: Long
        get() = (triggerConfig.autoStopSilenceMinutes.toLong() * 60_000L - triggerSilenceElapsedMs)
            .coerceAtLeast(0L)
    val segmentProgress: Float
        get() {
            if (!isRecordingDurationLimited) return 0f
            val targetMs = targetRecordingDurationSeconds.toLong() * 1000L
            return if (targetMs > 0L) {
                (currentSegmentElapsedMs.toFloat() / targetMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        }

    val remainingSegmentMs: Long
        get() {
            if (!isRecordingDurationLimited) return 0L
            val targetMs = targetRecordingDurationSeconds.toLong() * 1000L
            return (targetMs - currentSegmentElapsedMs).coerceAtLeast(0L)
        }

    val intervalWaitProgress: Float
        get() {
            val targetMs = targetIntervalSeconds.toLong() * 1000L
            return if (targetMs > 0L) {
                (1f - (nextCycleCountdownMs.toFloat() / targetMs.toFloat())).coerceIn(0f, 1f)
            } else {
                1f
            }
        }

    companion object {
        const val WAVEFORM_BAR_COUNT = 72
        const val MIN_DB = -60f
    }
}

class RecordingEngine(
    private val recordingRepository: RecordingRepository,
    private val batteryMonitor: BatteryMonitor,
    private val gpsTagManager: GpsTagManager,
    private val capabilityProber: AudioCapabilityProber,
    private val bluetoothRouteController: BluetoothAudioRouteController,
    private val screenStateObserver: ScreenStateObserver
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    @Volatile
    private var captureRunning = false

    @Volatile
    private var paused = false

    @Volatile
    private var manualSplitRequested = false

    @Volatile
    private var triggerNextNowRequested = false

    @Volatile
    private var wakeUntilElapsedMs = 0L

    @Volatile
    private var forceImmediateUiEmit = false

    private val waitWakeLock = Object()

    @Volatile
    private var liveIntervalSeconds = RecorderSettings.DEFAULT_INTERVAL_SECONDS

    @Volatile
    private var liveRecordingDurationSeconds = RecorderSettings.DEFAULT_RECORDING_DURATION_SECONDS

    @Volatile
    private var liveContinuousNoGap = false

    @Volatile
    private var liveWorkflowMode = CaptureWorkflowMode.FIELD_ARU

    @Volatile
    private var liveHandheldRecordingDurationEnabled = false

    @Volatile
    private var liveSchedule = RecordingSchedule()

    @Volatile
    private var liveBatteryProtectionEnabled = true

    @Volatile
    private var liveMinBatteryThresholdPercent = RecorderSettings.DEFAULT_BATTERY_THRESHOLD_PERCENT

    @Volatile
    private var activeQuality = AudioQuality.CD_44K

    @Volatile
    private var activeFileFormat = RecordingFileFormat.WAV

    @Volatile
    private var liveVisualizerMode = VisualizerMode.WAVEFORM

    @Volatile
    private var liveGpsTagMode = GpsTagMode.OFF

    @Volatile
    private var liveLowCutFilterHz = RecorderSettings.DEFAULT_LOW_CUT_FILTER_HZ

    @Volatile
    private var liveTriggerConfig = AcousticTriggerConfig()

    @Volatile
    private var liveSelectedMicKey = MicrophoneOption.KEY_AUTO

    @Volatile
    private var liveAudioInputSource = AudioInputSource.MIC

    @Volatile
    private var sessionGpsCoordinate: GpsCoordinate? = null

    private val sessionGpsLock = Any()
    private val pendingOneTimeTaggedFiles = mutableListOf<File>()

    @Volatile
    private var hasLiveOverrides = false

    private var captureThread: Thread? = null
    private val stateLock = Any()

    init {
        screenStateObserver.setOnScreenStateChangedListener { isScreenOn ->
            if (!captureRunning) return@setOnScreenStateChangedListener
            forceImmediateUiEmit = true
            if (!isScreenOn) {
                wakeUntilElapsedMs = 0L
                _state.value = _state.value.copy(
                    batterySaverActive = true,
                    batterySaverUiDimmed = false,
                    batterySaverReasonLabel = BatterySaverEvaluation(
                        isActive = true,
                        reason = BatterySaverReason.SCREEN_OFF
                    ).reasonLabel
                )
            } else {
                val nowElapsed = SystemClock.elapsedRealtime()
                val eval = BatterySaverPolicy.evaluate(
                    isSessionActive = true,
                    isScreenOn = true,
                    continuousRecordingElapsedMs = _state.value.continuousRecordingElapsedMs,
                    isTemporarilyAwake = nowElapsed < wakeUntilElapsedMs,
                    isPaused = paused
                )
                _state.value = _state.value.copy(
                    batterySaverActive = eval.isActive,
                    batterySaverUiDimmed = eval.shouldDimUi,
                    batterySaverReasonLabel = eval.reasonLabel
                )
            }
            wakeCaptureWaiters()
        }
    }

    private fun wakeCaptureWaiters() {
        synchronized(waitWakeLock) {
            waitWakeLock.notifyAll()
        }
    }

    private fun sleepInterruptibly(ms: Long) {
        if (ms <= 0L || !captureRunning) return
        synchronized(waitWakeLock) {
            try {
                waitWakeLock.wait(ms)
            } catch (_: InterruptedException) {
            }
        }
    }

    fun notifyUserInteractionWake(durationMs: Long = BatterySaverPolicy.TAP_TO_WAKE_DURATION_MS) {
        if (!captureRunning) return
        wakeUntilElapsedMs = SystemClock.elapsedRealtime() + durationMs.coerceAtLeast(1000L)
        forceImmediateUiEmit = true
        if (_state.value.batterySaverUiDimmed || _state.value.batterySaverActive) {
            _state.value = _state.value.copy(
                batterySaverActive = false,
                batterySaverUiDimmed = false,
                batterySaverReasonLabel = null
            )
        }
        wakeCaptureWaiters()
    }

    private fun effectiveSessionSchedule(): RecordingSchedule {
        return if (liveWorkflowMode == CaptureWorkflowMode.HANDHELD) {
            RecordingSchedule()
        } else {
            liveSchedule
        }
    }

    private fun effectiveSessionContinuousNoGap(): Boolean {
        return liveWorkflowMode == CaptureWorkflowMode.HANDHELD ||
            liveContinuousNoGap ||
            liveTriggerConfig.isArmedBufferMode
    }

    private fun effectiveSessionRecordingDurationSeconds(): Int {
        return RecorderSettings.clampRecordingDurationForWorkflow(
            liveRecordingDurationSeconds,
            liveWorkflowMode
        )
    }

    private fun isSessionRecordingDurationLimited(): Boolean {
        return liveWorkflowMode != CaptureWorkflowMode.HANDHELD || liveHandheldRecordingDurationEnabled
    }

    private fun armedStatusFor(cfg: AcousticTriggerConfig): RecordingStatus {
        return if (cfg.enabled) {
            RecordingStatus.ARMED_TRIGGER
        } else {
            RecordingStatus.ARMED_PRE_RECORD
        }
    }

    fun syncIdleSettings(settings: RecorderSettings) {
        liveWorkflowMode = settings.workflowMode
        liveHandheldRecordingDurationEnabled = settings.handheldRecordingDurationEnabled
        liveIntervalSeconds = settings.intervalSeconds
        liveRecordingDurationSeconds = settings.recordingDurationSeconds
        liveContinuousNoGap = settings.continuousNoGap
        liveSchedule = settings.schedule
        liveBatteryProtectionEnabled = settings.batteryProtectionEnabled
        liveMinBatteryThresholdPercent = settings.minBatteryThresholdPercent
        activeQuality = settings.quality
        activeFileFormat = settings.fileFormat
        liveVisualizerMode = settings.visualizerMode
        liveGpsTagMode = settings.gpsTagMode
        liveLowCutFilterHz = settings.lowCutFilterHz
        liveTriggerConfig = settings.acousticTrigger.normalizedForSampleRate(settings.quality.sampleRateHz)
        liveSelectedMicKey = settings.selectedMicKey
        liveAudioInputSource = settings.audioInputSource
        hasLiveOverrides = true
        if (_state.value.status == RecordingStatus.IDLE) {
            _state.value = _state.value.copy(
                workflowMode = settings.workflowMode,
                handheldRecordingDurationEnabled = settings.handheldRecordingDurationEnabled,
                continuousNoGap = settings.continuousNoGap,
                schedule = settings.schedule,
                batteryProtectionEnabled = settings.batteryProtectionEnabled,
                minBatteryThresholdPercent = settings.minBatteryThresholdPercent,
                targetRecordingDurationSeconds = settings.effectiveRecordingDurationSeconds,
                targetIntervalSeconds = settings.intervalSeconds,
                quality = settings.quality,
                fileFormat = settings.fileFormat,
                visualizerMode = settings.visualizerMode,
                gpsTagMode = settings.gpsTagMode,
                lowCutFilterHz = settings.lowCutFilterHz,
                triggerConfig = liveTriggerConfig,
                selectedMicKey = settings.selectedMicKey,
                selectedMicLabel = capabilityProber.resolveMicDisplayLabel(settings.selectedMicKey),
                audioInputSource = settings.audioInputSource
            )
        } else {
            _state.value = _state.value.copy(
                workflowMode = settings.workflowMode,
                handheldRecordingDurationEnabled = settings.handheldRecordingDurationEnabled,
                continuousNoGap = settings.continuousNoGap,
                schedule = settings.schedule,
                batteryProtectionEnabled = settings.batteryProtectionEnabled,
                minBatteryThresholdPercent = settings.minBatteryThresholdPercent,
                targetRecordingDurationSeconds = settings.effectiveRecordingDurationSeconds,
                targetIntervalSeconds = settings.intervalSeconds,
                visualizerMode = settings.visualizerMode,
                gpsTagMode = settings.gpsTagMode,
                lowCutFilterHz = settings.lowCutFilterHz,
                triggerConfig = liveTriggerConfig
            )
        }
    }

    fun updateWorkflowModeLive(mode: CaptureWorkflowMode) {
        if (_state.value.status != RecordingStatus.IDLE) return
        liveWorkflowMode = mode
        hasLiveOverrides = true
        _state.value = _state.value.copy(
            workflowMode = mode,
            handheldRecordingDurationEnabled = liveHandheldRecordingDurationEnabled,
            targetRecordingDurationSeconds = effectiveSessionRecordingDurationSeconds()
        )
    }

    fun updateHandheldRecordingDurationEnabledLive(enabled: Boolean) {
        liveHandheldRecordingDurationEnabled = enabled
        hasLiveOverrides = true
        _state.value = _state.value.copy(
            handheldRecordingDurationEnabled = enabled,
            targetRecordingDurationSeconds = effectiveSessionRecordingDurationSeconds()
        )
    }

    fun updateGpsTagModeLive(mode: GpsTagMode) {
        liveGpsTagMode = mode
        hasLiveOverrides = true
        _state.value = _state.value.copy(gpsTagMode = mode)
    }

    fun updateLowCutFilterLive(hz: Int) {
        val normalized = LowCutFilter.normalizeCutoffHz(hz)
        liveLowCutFilterHz = normalized
        hasLiveOverrides = true
        _state.value = _state.value.copy(lowCutFilterHz = normalized)
    }

    fun updateAcousticTriggerLive(config: AcousticTriggerConfig) {
        val normalized = config.normalizedForSampleRate(activeQuality.sampleRateHz)
        liveTriggerConfig = normalized
        hasLiveOverrides = true
        if (normalized.isArmedBufferMode && !liveContinuousNoGap) {
            liveContinuousNoGap = true
        }
        _state.value = _state.value.copy(
            triggerConfig = normalized,
            continuousNoGap = liveContinuousNoGap
        )
    }

    fun updateVisualizerModeLive(mode: VisualizerMode) {
        liveVisualizerMode = mode
        hasLiveOverrides = true
        _state.value = if (mode == VisualizerMode.WAVEFORM) {
            _state.value.copy(
                visualizerMode = mode,
                spectrogramColumns = emptyList(),
                peakFrequencyHz = 0
            )
        } else {
            _state.value.copy(visualizerMode = mode)
        }
    }

    fun updateIntervalLive(seconds: Int) {
        val clamped = seconds.coerceIn(
            RecorderSettings.MIN_INTERVAL_SECONDS,
            RecorderSettings.MAX_INTERVAL_SECONDS
        )
        liveIntervalSeconds = clamped
        hasLiveOverrides = true
        _state.value = _state.value.copy(targetIntervalSeconds = clamped)
    }

    fun updateRecordingDurationLive(seconds: Int) {
        val clamped = RecorderSettings.clampRecordingDurationForWorkflow(seconds, liveWorkflowMode)
        liveRecordingDurationSeconds = clamped
        hasLiveOverrides = true
        _state.value = _state.value.copy(targetRecordingDurationSeconds = clamped)
    }

    fun updateContinuousNoGapLive(enabled: Boolean) {
        if (!enabled && liveTriggerConfig.isArmedBufferMode) {
            return
        }
        liveContinuousNoGap = enabled
        hasLiveOverrides = true
        _state.value = _state.value.copy(continuousNoGap = enabled)
    }

    fun updateScheduleLive(schedule: RecordingSchedule) {
        liveSchedule = schedule
        hasLiveOverrides = true
        _state.value = _state.value.copy(schedule = schedule)
    }

    fun updateBatteryProtectionLive(enabled: Boolean) {
        liveBatteryProtectionEnabled = enabled
        hasLiveOverrides = true
        _state.value = _state.value.copy(batteryProtectionEnabled = enabled)
    }

    fun updateMinBatteryThresholdLive(percent: Int) {
        val clamped = percent.coerceIn(
            RecorderSettings.MIN_BATTERY_THRESHOLD_PERCENT,
            RecorderSettings.MAX_BATTERY_THRESHOLD_PERCENT
        )
        liveMinBatteryThresholdPercent = clamped
        hasLiveOverrides = true
        _state.value = _state.value.copy(minBatteryThresholdPercent = clamped)
    }

    fun startSession(settings: RecorderSettings): Boolean {
        synchronized(stateLock) {
            if (captureRunning) return true
            if (!hasLiveOverrides) {
                liveWorkflowMode = settings.workflowMode
                liveHandheldRecordingDurationEnabled = settings.handheldRecordingDurationEnabled
                liveIntervalSeconds = settings.intervalSeconds
                liveRecordingDurationSeconds = settings.recordingDurationSeconds
                liveContinuousNoGap = settings.continuousNoGap
                liveSchedule = settings.schedule
                liveBatteryProtectionEnabled = settings.batteryProtectionEnabled
                liveMinBatteryThresholdPercent = settings.minBatteryThresholdPercent
                activeQuality = settings.quality
                activeFileFormat = settings.fileFormat
                liveVisualizerMode = settings.visualizerMode
                liveGpsTagMode = settings.gpsTagMode
                liveLowCutFilterHz = settings.lowCutFilterHz
                liveTriggerConfig = settings.acousticTrigger.normalizedForSampleRate(settings.quality.sampleRateHz)
                liveSelectedMicKey = settings.selectedMicKey
                liveAudioInputSource = settings.audioInputSource
                hasLiveOverrides = true
            }

            if (batteryMonitor.isBelowThreshold(
                    liveBatteryProtectionEnabled,
                    liveMinBatteryThresholdPercent
                )
            ) {
                val snap = batteryMonitor.snapshot.value
                _state.value = _state.value.copy(
                    errorMessage = "Battery at ${snap.levelPercent}% (below ${liveMinBatteryThresholdPercent}% guard). Charge device or lower threshold."
                )
                return false
            }

            val sessionQuality = activeQuality
            val sessionFormat = activeFileFormat
            val sessionGpsMode = liveGpsTagMode
            val sessionMicKey = liveSelectedMicKey
            val sessionInputSource = liveAudioInputSource
            val sessionMicLabel = capabilityProber.resolveMicDisplayLabel(sessionMicKey)
            val sessionTriggerCfg = liveTriggerConfig.normalizedForSampleRate(sessionQuality.sampleRateHz)
            liveTriggerConfig = sessionTriggerCfg
            if (sessionTriggerCfg.isArmedBufferMode) {
                liveContinuousNoGap = true
            }
            val effectiveSchedule = effectiveSessionSchedule()
            val scheduleActiveNow = effectiveSchedule.isActiveAt(Calendar.getInstance())
            synchronized(sessionGpsLock) {
                sessionGpsCoordinate = null
                pendingOneTimeTaggedFiles.clear()
            }
            recordingRepository.clearSessionStagingMappings()
            RecordingVisualizationExtractor.clearDecodedCache()
            batteryMonitor.markSessionStart()
            paused = false
            manualSplitRequested = false
            triggerNextNowRequested = false
            wakeUntilElapsedMs = 0L
            forceImmediateUiEmit = true
            captureRunning = true

            val initialScreenOn = screenStateObserver.isScreenOnNow()
            val initialSaverEval = BatterySaverPolicy.evaluate(
                isSessionActive = true,
                isScreenOn = initialScreenOn,
                continuousRecordingElapsedMs = 0L,
                isTemporarilyAwake = false,
                isPaused = false
            )

            _state.value = RecordingState(
                status = when {
                    !scheduleActiveNow -> RecordingStatus.WAITING_SCHEDULE
                    sessionTriggerCfg.isArmedBufferMode -> armedStatusFor(sessionTriggerCfg)
                    else -> RecordingStatus.RECORDING
                },
                workflowMode = liveWorkflowMode,
                handheldRecordingDurationEnabled = liveHandheldRecordingDurationEnabled,
                continuousNoGap = liveContinuousNoGap,
                schedule = liveSchedule,
                batteryProtectionEnabled = liveBatteryProtectionEnabled,
                minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                nextScheduleWindowStartMinute = if (scheduleActiveNow) {
                    null
                } else {
                    effectiveSchedule.nextWindowStartMinute(Calendar.getInstance())
                },
                nextCycleCountdownMs = if (scheduleActiveNow) {
                    0L
                } else {
                    effectiveSchedule.millisUntilNextWindow(Calendar.getInstance())
                },
                segmentNumber = 1,
                completedSegmentsInSession = 0,
                targetRecordingDurationSeconds = effectiveSessionRecordingDurationSeconds(),
                targetIntervalSeconds = liveIntervalSeconds,
                quality = sessionQuality,
                fileFormat = sessionFormat,
                visualizerMode = liveVisualizerMode,
                gpsTagMode = sessionGpsMode,
                isAcquiringGps = sessionGpsMode == GpsTagMode.ONE_TIME && !sessionTriggerCfg.isArmedBufferMode,
                lowCutFilterHz = liveLowCutFilterHz,
                triggerConfig = sessionTriggerCfg,
                selectedMicKey = sessionMicKey,
                selectedMicLabel = sessionMicLabel,
                audioInputSource = sessionInputSource,
                batterySaverActive = initialSaverEval.isActive,
                batterySaverUiDimmed = initialSaverEval.shouldDimUi,
                batterySaverReasonLabel = initialSaverEval.reasonLabel,
                continuousRecordingElapsedMs = 0L
            )

            if (sessionGpsMode == GpsTagMode.ONE_TIME) {
                triggerOneTimeSessionGpsFix()
            }

            val thread = Thread({
                runCaptureLoop(sessionQuality, sessionFormat, sessionMicKey, sessionInputSource)
            }, "WaveLoop-AudioCapture")
            captureThread = thread
            thread.start()
            return true
        }
    }

    private fun triggerOneTimeSessionGpsFix() {
        scope.launch {
            _state.value = _state.value.copy(isAcquiringGps = true)
            val fix = gpsTagManager.acquireSingleFix()
            val filesToTag: List<File>
            synchronized(sessionGpsLock) {
                sessionGpsCoordinate = fix
                filesToTag = pendingOneTimeTaggedFiles.toList()
                pendingOneTimeTaggedFiles.clear()
            }
            if (fix != null) {
                filesToTag.forEach { file ->
                    recordingRepository.saveGpsTagForFile(file, fix)
                }
            }
            _state.value = _state.value.copy(
                currentGpsCoordinate = fix,
                isAcquiringGps = false
            )
        }
    }

    private fun createSegmentAndTagGps(fileFormat: RecordingFileFormat): File {
        val file = recordingRepository.createSegmentFile(fileFormat)
        when (liveGpsTagMode) {
            GpsTagMode.OFF -> Unit
            GpsTagMode.ONE_TIME -> {
                val existingFix = synchronized(sessionGpsLock) {
                    val fix = sessionGpsCoordinate
                    if (fix == null) {
                        pendingOneTimeTaggedFiles.add(file)
                    }
                    fix
                }
                if (existingFix != null) {
                    recordingRepository.saveGpsTagForFile(file, existingFix)
                }
            }
            GpsTagMode.EACH_FILE -> {
                scope.launch {
                    _state.value = _state.value.copy(isAcquiringGps = true)
                    val fix = gpsTagManager.acquireSingleFix()
                    if (fix != null) {
                        recordingRepository.saveGpsTagForFile(file, fix)
                    }
                    _state.value = _state.value.copy(
                        currentGpsCoordinate = fix ?: _state.value.currentGpsCoordinate,
                        isAcquiringGps = false
                    )
                }
            }
        }
        return file
    }

    fun pauseSession() {
        if (!captureRunning) return
        paused = true
        forceImmediateUiEmit = true
        if (_state.value.status != RecordingStatus.PAUSED_LOW_BATTERY) {
            _state.value = _state.value.copy(
                status = RecordingStatus.PAUSED,
                currentLevelDb = RecordingState.MIN_DB,
                batterySaverUiDimmed = false
            )
        }
        wakeCaptureWaiters()
    }

    fun resumeSession() {
        if (!captureRunning) return
        if (batteryMonitor.isBelowThreshold(
                liveBatteryProtectionEnabled,
                liveMinBatteryThresholdPercent
            )
        ) {
            val snap = batteryMonitor.snapshot.value
            _state.value = _state.value.copy(
                errorMessage = "Battery at ${snap.levelPercent}% is still below ${liveMinBatteryThresholdPercent}% limit."
            )
            return
        }
        paused = false
        forceImmediateUiEmit = true
        val current = _state.value
        val currentStatus = when {
            current.currentFileName == null && current.nextScheduleWindowStartMinute != null ->
                RecordingStatus.WAITING_SCHEDULE
            current.currentFileName == null && current.nextCycleCountdownMs > 0L ->
                RecordingStatus.WAITING_INTERVAL
            current.currentFileName == null && liveTriggerConfig.isArmedBufferMode ->
                armedStatusFor(liveTriggerConfig)
            else -> RecordingStatus.RECORDING
        }
        _state.value = current.copy(status = currentStatus)
        wakeCaptureWaiters()
    }

    fun requestManualSplit() {
        if (!captureRunning) return
        manualSplitRequested = true
        wakeCaptureWaiters()
    }

    fun triggerNextCycleNow() {
        if (!captureRunning) return
        triggerNextNowRequested = true
        forceImmediateUiEmit = true
        wakeCaptureWaiters()
    }

    fun stopSession() {
        val threadToJoin: Thread?
        synchronized(stateLock) {
            if (!captureRunning) return
            captureRunning = false
            paused = false
            threadToJoin = captureThread
        }
        wakeCaptureWaiters()
        try {
            threadToJoin?.join(2000L)
        } catch (_: InterruptedException) {
        }
        captureThread = null
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    private data class StartedAudioCapture(
        val audioRecord: AudioRecord,
        val preferredDevice: AudioDeviceInfo?
    )

    @SuppressLint("MissingPermission")
    private fun createAndStartAudioRecord(
        quality: AudioQuality,
        bufferSizeBytes: Int,
        micKey: String,
        inputSource: AudioInputSource
    ): Result<StartedAudioCapture> {
        val preferredDevice = capabilityProber.findPreferredInputDevice(micKey)
        if (preferredDevice != null && MicrophoneDescriptorHelper.isBluetoothScoType(preferredDevice.type)) {
            when (
                val routeResult = bluetoothRouteController.activateRoute(
                    targetInputDevice = preferredDevice,
                    shouldContinue = { captureRunning }
                )
            ) {
                is BluetoothRouteResult.Failed -> {
                    return Result.failure(IllegalStateException(routeResult.userMessage))
                }
                BluetoothRouteResult.Connected,
                BluetoothRouteResult.NotNeeded -> Unit
            }
        }

        val primarySource = capabilityProber.resolveEffectiveAudioSource(inputSource)

        fun tryOpenAndStart(
            candidateSources: List<Int>,
            device: AudioDeviceInfo?,
            requireDeviceMatch: Boolean
        ): AudioRecord? {
            var fallbackWorking: AudioRecord? = null
            for (source in candidateSources) {
                var candidate: AudioRecord? = null
                try {
                    candidate = AudioRecord(
                        source,
                        quality.sampleRateHz,
                        quality.channelConfig,
                        quality.audioEncoding,
                        bufferSizeBytes
                    )
                    if (device != null) {
                        candidate.setPreferredDevice(device)
                    }
                    if (candidate.state != AudioRecord.STATE_INITIALIZED) {
                        candidate.release()
                        continue
                    }
                    candidate.startRecording()
                    if (candidate.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                        candidate.release()
                        continue
                    }
                    if (requireDeviceMatch && device != null) {
                        val routed = candidate.routedDevice
                        if (routed != null && routed.type != device.type) {
                            if (fallbackWorking == null) {
                                fallbackWorking = candidate
                            } else {
                                candidate.release()
                            }
                            continue
                        }
                    }
                    fallbackWorking?.let {
                        try {
                            it.stop()
                        } catch (_: Exception) {
                        }
                        try {
                            it.release()
                        } catch (_: Exception) {
                        }
                    }
                    return candidate
                } catch (_: Exception) {
                    try {
                        candidate?.release()
                    } catch (_: Exception) {
                    }
                }
            }
            return fallbackWorking
        }

        val isBtSco = preferredDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        val isBleHeadset = preferredDevice?.type == AudioDeviceInfo.TYPE_BLE_HEADSET

        val initialSources = when {
            isBtSco -> {
                if (primarySource == MediaRecorder.AudioSource.VOICE_RECOGNITION) {
                    listOf(
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        MediaRecorder.AudioSource.MIC,
                        MediaRecorder.AudioSource.VOICE_RECOGNITION
                    )
                } else {
                    listOf(
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        MediaRecorder.AudioSource.MIC
                    )
                }
            }
            isBleHeadset -> listOf(
                primarySource,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_COMMUNICATION
            ).distinct()
            primarySource == MediaRecorder.AudioSource.UNPROCESSED -> listOf(
                MediaRecorder.AudioSource.UNPROCESSED,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC
            )
            else -> listOf(primarySource, MediaRecorder.AudioSource.MIC).distinct()
        }

        var started = tryOpenAndStart(
            candidateSources = initialSources,
            device = preferredDevice,
            requireDeviceMatch = preferredDevice != null && MicrophoneDescriptorHelper.isBluetoothType(preferredDevice.type)
        )

        // If a BLE Audio headset refused direct AudioRecord routing (routed elsewhere), switch to
        // communication routing + VOICE_COMMUNICATION / MIC fallback.
        if (isBleHeadset && started != null) {
            val routedType = started.routedDevice?.type
            if (routedType != null && routedType != AudioDeviceInfo.TYPE_BLE_HEADSET) {
                val commResult = bluetoothRouteController.activateRoute(
                    targetInputDevice = preferredDevice,
                    forceCommunicationForBle = true,
                    shouldContinue = { captureRunning }
                )
                if (commResult is BluetoothRouteResult.Connected) {
                    val commAttempt = tryOpenAndStart(
                        candidateSources = listOf(
                            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                            MediaRecorder.AudioSource.MIC
                        ),
                        device = preferredDevice,
                        requireDeviceMatch = true
                    )
                    if (commAttempt != null) {
                        try {
                            started.stop()
                        } catch (_: Exception) {
                        }
                        try {
                            started.release()
                        } catch (_: Exception) {
                        }
                        started = commAttempt
                    }
                }
            }
        }

        return if (started != null) {
            Result.success(StartedAudioCapture(started, preferredDevice))
        } else {
            bluetoothRouteController.releaseRoute()
            val errorText = if (preferredDevice != null &&
                MicrophoneDescriptorHelper.isBluetoothType(preferredDevice.type)
            ) {
                "Could not start audio capture on Bluetooth mic (${quality.shortLabel}). Try 16 kHz or reconnect your headset."
            } else {
                "Could not initialize selected microphone hardware."
            }
            Result.failure(IllegalStateException(errorText))
        }
    }

    @SuppressLint("MissingPermission")
    private fun runCaptureLoop(
        quality: AudioQuality,
        fileFormat: RecordingFileFormat,
        micKey: String,
        inputSource: AudioInputSource
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)

        val minBuf = AudioRecord.getMinBufferSize(
            quality.sampleRateHz,
            quality.channelConfig,
            quality.audioEncoding
        )
        if (minBuf <= 0) {
            captureRunning = false
            _state.value = _state.value.copy(
                status = RecordingStatus.IDLE,
                errorMessage = "Audio input format (${quality.shortLabel}) is not supported on this device."
            )
            return
        }

        val frameAlign = quality.bytesPerSampleFrame.coerceAtLeast(2)
        val chunkBytes = ((quality.bytesPerSecond / 20L).toInt() / frameAlign) * frameAlign
        val readBufferSize = maxOf(chunkBytes, frameAlign * 256)
        val audioRecordBufferSize = maxOf(minBuf * 2, readBufferSize * 4)

        var audioRecord: AudioRecord? = null
        var activePreferredDevice: AudioDeviceInfo? = null
        var writer: AudioSegmentWriter? = null
        var sessionErrorMessage: String? = null

        try {
            var segmentNumber = 1
            var completedSegments = 0
            var totalSessionPcmBytes = 0L
            var continuousActivePcmBytes = 0L
            val buffer = ByteArray(readBufferSize)
            val waveform = FloatArray(RecordingState.WAVEFORM_BAR_COUNT)
            val spectrogramHistory = ArrayDeque<List<Float>>(SpectrogramAnalyzer.SPECTROGRAM_COLUMN_COUNT)
            val fftScratch = SpectrogramScratch()
            val lowCutFilter = LowCutFilter()
            var peakFreqHz = 0
            var peakDb = RecordingState.MIN_DB
            var lastUiEmitElapsedMs = 0L
            var isHardwareRecording = false
            var consecutiveErrorReads = 0
            var firstZeroReadElapsedMs = 0L

            fun stopHardwareIfRecording() {
                if (isHardwareRecording) {
                    try {
                        if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            audioRecord?.stop()
                        }
                    } catch (_: Exception) {
                    }
                    try {
                        audioRecord?.release()
                    } catch (_: Exception) {
                    }
                    audioRecord = null
                    activePreferredDevice = null
                    isHardwareRecording = false
                    lowCutFilter.resetState()
                }
                bluetoothRouteController.releaseRoute()
            }

            fun startHardwareRecordingOrThrow(): AudioRecord {
                audioRecord?.let { existing ->
                    if (isHardwareRecording && existing.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        return existing
                    }
                    try {
                        existing.release()
                    } catch (_: Exception) {
                    }
                    audioRecord = null
                }
                val result = createAndStartAudioRecord(
                    quality = quality,
                    bufferSizeBytes = audioRecordBufferSize,
                    micKey = micKey,
                    inputSource = inputSource
                )
                val started = result.getOrElse { err ->
                    throw IllegalStateException(
                        err.message ?: "Could not start microphone hardware.",
                        err
                    )
                }
                audioRecord = started.audioRecord
                activePreferredDevice = started.preferredDevice
                isHardwareRecording = true
                consecutiveErrorReads = 0
                firstZeroReadElapsedMs = 0L
                return started.audioRecord
            }

            fun finalizeCurrentWriter(): Boolean {
                val activeWriter = writer ?: return false
                writer = null
                val finishedFile = activeWriter.file
                val finishedFormat = activeWriter.format
                val finishedBytes = activeWriter.pcmBytesWritten
                activeWriter.close()
                return if (finishedBytes > 0L) {
                    completedSegments++
                    val finishedDurationMs = (finishedBytes * 1000L) / quality.bytesPerSecond
                    onSegmentCompleted(finishedFile, finishedFormat, finishedDurationMs)
                    true
                } else {
                    try {
                        finishedFile.delete()
                    } catch (_: Exception) {
                    }
                    false
                }
            }

            var lastBatteryRefreshMs = 0L

            fun evaluateSaverNow(): BatterySaverEvaluation {
                val nowElapsed = SystemClock.elapsedRealtime()
                val continuousMs = (continuousActivePcmBytes * 1000L) /
                    quality.bytesPerSecond.coerceAtLeast(1L)
                return BatterySaverPolicy.evaluate(
                    isSessionActive = captureRunning,
                    isScreenOn = screenStateObserver.isScreenOnFast(),
                    continuousRecordingElapsedMs = continuousMs,
                    isTemporarilyAwake = nowElapsed < wakeUntilElapsedMs,
                    isPaused = paused
                )
            }

            fun checkLowBattery(refreshIntervalMs: Long = BatterySaverPolicy.NORMAL_BATTERY_REFRESH_INTERVAL_MS): Boolean {
                val nowElapsed = SystemClock.elapsedRealtime()
                val snap = if (nowElapsed - lastBatteryRefreshMs >= refreshIntervalMs) {
                    lastBatteryRefreshMs = nowElapsed
                    batteryMonitor.refreshSnapshot()
                } else {
                    batteryMonitor.snapshot.value
                }
                return BatteryPowerEstimator.isBelowThreshold(
                    snapshot = snap,
                    protectionEnabled = liveBatteryProtectionEnabled,
                    thresholdPercent = liveMinBatteryThresholdPercent
                )
            }

            fun waitWhileLowBattery() {
                while (captureRunning) {
                    val saverEval = evaluateSaverNow()
                    val lowBattery = checkLowBattery(saverEval.batteryRefreshIntervalMs)
                    if (!lowBattery && !paused) {
                        return
                    }
                    stopHardwareIfRecording()
                    batteryMonitor.updateDrainBucket(BatteryDrainBucket.STANDBY_WAIT)
                    waveform.fill(0f)
                    val continuousMs = (continuousActivePcmBytes * 1000L) /
                        quality.bytesPerSecond.coerceAtLeast(1L)
                    _state.value = _state.value.copy(
                        status = if (lowBattery) {
                            RecordingStatus.PAUSED_LOW_BATTERY
                        } else {
                            RecordingStatus.PAUSED
                        },
                        continuousNoGap = liveContinuousNoGap,
                        schedule = liveSchedule,
                        batteryProtectionEnabled = liveBatteryProtectionEnabled,
                        minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                        nextScheduleWindowStartMinute = null,
                        segmentNumber = segmentNumber,
                        completedSegmentsInSession = completedSegments,
                        currentSegmentElapsedMs = 0L,
                        totalSessionElapsedMs = (totalSessionPcmBytes * 1000L) / quality.bytesPerSecond,
                        nextCycleCountdownMs = 0L,
                        targetRecordingDurationSeconds = effectiveSessionRecordingDurationSeconds(),
                        handheldRecordingDurationEnabled = liveHandheldRecordingDurationEnabled,
                        targetIntervalSeconds = liveIntervalSeconds,
                        quality = quality,
                        currentFileName = null,
                        currentFileBytes = 0L,
                        amplitudes = waveform.toList(),
                        currentLevelDb = RecordingState.MIN_DB,
                        batterySaverActive = saverEval.isActive,
                        batterySaverUiDimmed = saverEval.shouldDimUi,
                        batterySaverReasonLabel = saverEval.reasonLabel,
                        continuousRecordingElapsedMs = continuousMs
                    )
                    sleepInterruptibly(
                        if (saverEval.isActive) {
                            BatterySaverPolicy.SAVER_LOW_BATTERY_SLEEP_MS
                        } else {
                            400L
                        }
                    )
                }
            }

            fun waitUntilScheduleActive() {
                while (captureRunning) {
                    val saverEval = evaluateSaverNow()
                    if (checkLowBattery(saverEval.batteryRefreshIntervalMs)) {
                        waitWhileLowBattery()
                        if (!captureRunning) return
                    }
                    val cal = Calendar.getInstance()
                    val schedule = effectiveSessionSchedule()
                    val activeNow = schedule.isActiveAt(cal)
                    if (activeNow && !paused) {
                        return
                    }
                    stopHardwareIfRecording()
                    batteryMonitor.updateDrainBucket(BatteryDrainBucket.STANDBY_WAIT)
                    waveform.fill(0f)
                    val waitMs = if (activeNow) 0L else schedule.millisUntilNextWindow(cal)
                    val nextStartMin = if (activeNow) null else schedule.nextWindowStartMinute(cal)
                    val continuousMs = (continuousActivePcmBytes * 1000L) /
                        quality.bytesPerSecond.coerceAtLeast(1L)
                    _state.value = _state.value.copy(
                        status = if (paused) {
                            RecordingStatus.PAUSED
                        } else {
                            RecordingStatus.WAITING_SCHEDULE
                        },
                        continuousNoGap = liveContinuousNoGap,
                        schedule = schedule,
                        batteryProtectionEnabled = liveBatteryProtectionEnabled,
                        minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                        nextScheduleWindowStartMinute = nextStartMin,
                        segmentNumber = segmentNumber,
                        completedSegmentsInSession = completedSegments,
                        currentSegmentElapsedMs = 0L,
                        totalSessionElapsedMs = (totalSessionPcmBytes * 1000L) / quality.bytesPerSecond,
                        nextCycleCountdownMs = waitMs,
                        targetRecordingDurationSeconds = effectiveSessionRecordingDurationSeconds(),
                        handheldRecordingDurationEnabled = liveHandheldRecordingDurationEnabled,
                        targetIntervalSeconds = liveIntervalSeconds,
                        quality = quality,
                        currentFileName = null,
                        currentFileBytes = 0L,
                        amplitudes = waveform.toList(),
                        currentLevelDb = RecordingState.MIN_DB,
                        batterySaverActive = saverEval.isActive,
                        batterySaverUiDimmed = saverEval.shouldDimUi,
                        batterySaverReasonLabel = saverEval.reasonLabel,
                        continuousRecordingElapsedMs = continuousMs
                    )
                    sleepInterruptibly(
                        if (saverEval.isActive) {
                            saverEval.waitLoopSleepMs
                        } else {
                            200L
                        }
                    )
                }
            }

            // Wait if session started outside the selected schedule window or low battery
            waitUntilScheduleActive()
            if (!captureRunning) return

            var currentFile: File? = null
            var ringBufferPreSec = if (liveTriggerConfig.preRecordOnly) {
                liveTriggerConfig.preRecordSeconds.coerceIn(
                    AcousticTriggerConfig.MIN_PRE_RECORD_ONLY_SECONDS,
                    AcousticTriggerConfig.MAX_PRE_RECORD_SECONDS
                )
            } else {
                liveTriggerConfig.preRecordSeconds.coerceIn(
                    0,
                    AcousticTriggerConfig.MAX_PRE_RECORD_SECONDS
                )
            }
            var ringBuffer = PcmRingBuffer(
                capacityBytes = (ringBufferPreSec.toLong() * quality.bytesPerSecond).toInt(),
                frameAlignmentBytes = frameAlign
            )
            var silenceElapsedMs = 0L

            fun openNextWriter(): Boolean {
                val file = createSegmentAndTagGps(fileFormat)
                currentFile = file
                writer = AudioSegmentWriterFactory.create(file, quality, fileFormat)
                return true
            }

            fun writePcmWithSegmentPolicy(
                pcmBytes: ByteArray,
                byteCount: Int,
                armedModeActive: Boolean
            ): Boolean {
                val durationLimited = isSessionRecordingDurationLimited()
                val clampedDurationSec = effectiveSessionRecordingDurationSeconds()
                val targetSegmentBytes = clampedDurationSec.toLong() * quality.bytesPerSecond
                var offset = 0
                var remaining = byteCount

                while (remaining > 0 && captureRunning) {
                    val activeWriter = writer ?: break
                    val bytesWrittenSoFar = activeWriter.pcmBytesWritten
                    val roomInSegment = if (durationLimited) {
                        (targetSegmentBytes - bytesWrittenSoFar).coerceAtLeast(0L)
                    } else {
                        remaining.toLong()
                    }

                    val durationReached = durationLimited && roomInSegment < frameAlign
                    val triggeredManualSplit = manualSplitRequested

                    if (triggeredManualSplit || durationReached) {
                        manualSplitRequested = false
                        finalizeCurrentWriter()
                        currentFile = null

                        // In Trigger/Pre-Rec Only modes or Handheld mode, roll over cleanly without interval wait
                        val shouldWaitInterval = !armedModeActive && !triggeredManualSplit && !effectiveSessionContinuousNoGap()
                        if (shouldWaitInterval) {
                            stopHardwareIfRecording()
                            batteryMonitor.updateDrainBucket(BatteryDrainBucket.STANDBY_WAIT)
                            waveform.fill(0f)
                            triggerNextNowRequested = false
                            continuousActivePcmBytes = 0L

                            var waitElapsedMs = 0L
                            var lastTickMs = SystemClock.elapsedRealtime()
                            var lastWaitUiEmitMs = 0L

                            while (captureRunning && !triggerNextNowRequested && !effectiveSessionContinuousNoGap()) {
                                val waitSaverEval = evaluateSaverNow()
                                if (checkLowBattery(waitSaverEval.batteryRefreshIntervalMs)) {
                                    waitWhileLowBattery()
                                    lastTickMs = SystemClock.elapsedRealtime()
                                    if (!captureRunning) break
                                }

                                val nowTickMs = SystemClock.elapsedRealtime()
                                val deltaMs = (nowTickMs - lastTickMs).coerceAtLeast(0L)
                                lastTickMs = nowTickMs

                                if (!paused) {
                                    waitElapsedMs += deltaMs
                                }

                                val intervalTargetMs = liveIntervalSeconds.toLong() * 1000L
                                val waitRemaining = (intervalTargetMs - waitElapsedMs).coerceAtLeast(0L)

                                if (forceImmediateUiEmit ||
                                    waitRemaining == 0L ||
                                    (nowTickMs - lastWaitUiEmitMs >= waitSaverEval.uiEmitIntervalMs)
                                ) {
                                    forceImmediateUiEmit = false
                                    lastWaitUiEmitMs = nowTickMs
                                    _state.value = _state.value.copy(
                                        status = if (paused) RecordingStatus.PAUSED else RecordingStatus.WAITING_INTERVAL,
                                        continuousNoGap = liveContinuousNoGap,
                                        schedule = liveSchedule,
                                        batteryProtectionEnabled = liveBatteryProtectionEnabled,
                                        minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                                        nextScheduleWindowStartMinute = null,
                                        segmentNumber = segmentNumber,
                                        completedSegmentsInSession = completedSegments,
                                        currentSegmentElapsedMs = 0L,
                                        totalSessionElapsedMs = (totalSessionPcmBytes * 1000L) / quality.bytesPerSecond,
                                        nextCycleCountdownMs = waitRemaining,
                                        targetRecordingDurationSeconds = effectiveSessionRecordingDurationSeconds(),
                                        handheldRecordingDurationEnabled = liveHandheldRecordingDurationEnabled,
                                        targetIntervalSeconds = liveIntervalSeconds,
                                        currentFileName = null,
                                        currentFileBytes = 0L,
                                        amplitudes = waveform.toList(),
                                        currentLevelDb = RecordingState.MIN_DB,
                                        triggerConfig = liveTriggerConfig.normalizedForSampleRate(quality.sampleRateHz),
                                        triggerBandLevelDb = RecordingState.MIN_DB,
                                        triggerSilenceElapsedMs = 0L,
                                        triggerPreRecordBufferedMs = 0L,
                                        batterySaverActive = waitSaverEval.isActive,
                                        batterySaverUiDimmed = waitSaverEval.shouldDimUi,
                                        batterySaverReasonLabel = waitSaverEval.reasonLabel,
                                        continuousRecordingElapsedMs = 0L
                                    )
                                }

                                if (waitRemaining == 0L) break
                                sleepInterruptibly(minOf(waitSaverEval.waitLoopSleepMs, waitRemaining))
                            }

                            if (!captureRunning) break
                            triggerNextNowRequested = false
                        }

                        val postSegmentSaverEval = evaluateSaverNow()
                        if (checkLowBattery(postSegmentSaverEval.batteryRefreshIntervalMs)) {
                            stopHardwareIfRecording()
                            ringBuffer.clear()
                            silenceElapsedMs = 0L
                            continuousActivePcmBytes = 0L
                            waitWhileLowBattery()
                            if (!captureRunning) break
                        }

                        if (!effectiveSessionSchedule().isActiveAt(Calendar.getInstance())) {
                            stopHardwareIfRecording()
                            ringBuffer.clear()
                            silenceElapsedMs = 0L
                            continuousActivePcmBytes = 0L
                            waitUntilScheduleActive()
                            if (!captureRunning) break
                        }

                        if (!isHardwareRecording) {
                            startHardwareRecordingOrThrow()
                        }

                        segmentNumber++
                        openNextWriter()
                        if (shouldWaitInterval) {
                            return false
                        }
                        continue
                    }

                    val toWrite = minOf(remaining.toLong(), roomInSegment).toInt()
                    val alignedToWrite = (toWrite / frameAlign) * frameAlign
                    if (alignedToWrite > 0) {
                        if (offset == 0 && alignedToWrite == pcmBytes.size) {
                            activeWriter.writePcm(pcmBytes, alignedToWrite)
                        } else if (offset == 0) {
                            activeWriter.writePcm(pcmBytes, alignedToWrite)
                        } else {
                            activeWriter.writePcm(
                                pcmBytes.copyOfRange(offset, offset + alignedToWrite),
                                alignedToWrite
                            )
                        }
                        totalSessionPcmBytes += alignedToWrite
                        offset += alignedToWrite
                        remaining -= alignedToWrite
                    }
                }
                return true
            }

            if (!liveTriggerConfig.isArmedBufferMode) {
                openNextWriter()
            }

            _state.value = _state.value.copy(
                status = if (liveTriggerConfig.isArmedBufferMode) {
                    armedStatusFor(liveTriggerConfig)
                } else {
                    RecordingStatus.RECORDING
                },
                continuousNoGap = liveContinuousNoGap,
                schedule = liveSchedule,
                batteryProtectionEnabled = liveBatteryProtectionEnabled,
                minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                nextScheduleWindowStartMinute = null,
                nextCycleCountdownMs = 0L,
                segmentNumber = segmentNumber,
                fileFormat = fileFormat,
                currentFileName = currentFile?.name,
                currentFileBytes = writer?.estimatedFileBytes ?: 0L,
                triggerConfig = liveTriggerConfig.normalizedForSampleRate(quality.sampleRateHz),
                triggerSilenceElapsedMs = 0L,
                triggerPreRecordBufferedMs = 0L
            )

            startHardwareRecordingOrThrow()
            batteryMonitor.updateDrainBucket(BatteryDrainBucket.ACTIVE_RECORDING)

            while (captureRunning) {
                val loopSaverEval = evaluateSaverNow()
                if (checkLowBattery(loopSaverEval.batteryRefreshIntervalMs)) {
                    stopHardwareIfRecording()
                    val savedSomething = finalizeCurrentWriter()
                    currentFile = null
                    ringBuffer.clear()
                    silenceElapsedMs = 0L
                    continuousActivePcmBytes = 0L
                    waitWhileLowBattery()
                    if (!captureRunning) break
                    waitUntilScheduleActive()
                    if (!captureRunning) break
                    if (savedSomething) {
                        segmentNumber++
                    }
                    if (!liveTriggerConfig.isArmedBufferMode) {
                        openNextWriter()
                    }
                    startHardwareRecordingOrThrow()
                    val resumedEval = evaluateSaverNow()
                    _state.value = _state.value.copy(
                        status = if (liveTriggerConfig.isArmedBufferMode) {
                            armedStatusFor(liveTriggerConfig)
                        } else {
                            RecordingStatus.RECORDING
                        },
                        continuousNoGap = liveContinuousNoGap,
                        schedule = liveSchedule,
                        batteryProtectionEnabled = liveBatteryProtectionEnabled,
                        minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                        nextScheduleWindowStartMinute = null,
                        nextCycleCountdownMs = 0L,
                        segmentNumber = segmentNumber,
                        fileFormat = fileFormat,
                        currentFileName = currentFile?.name,
                        currentFileBytes = writer?.estimatedFileBytes ?: 0L,
                        triggerConfig = liveTriggerConfig.normalizedForSampleRate(quality.sampleRateHz),
                        triggerSilenceElapsedMs = 0L,
                        triggerPreRecordBufferedMs = 0L,
                        batterySaverActive = resumedEval.isActive,
                        batterySaverUiDimmed = resumedEval.shouldDimUi,
                        batterySaverReasonLabel = resumedEval.reasonLabel,
                        continuousRecordingElapsedMs = 0L
                    )
                    continue
                }

                if (paused) {
                    stopHardwareIfRecording()
                    batteryMonitor.updateDrainBucket(BatteryDrainBucket.STANDBY_WAIT)
                    sleepInterruptibly(
                        if (loopSaverEval.isActive) 300L else 60L
                    )
                    continue
                }

                if (!effectiveSessionSchedule().isActiveAt(Calendar.getInstance())) {
                    stopHardwareIfRecording()
                    val savedSomething = finalizeCurrentWriter()
                    currentFile = null
                    ringBuffer.clear()
                    silenceElapsedMs = 0L
                    continuousActivePcmBytes = 0L
                    waitUntilScheduleActive()
                    if (!captureRunning) break
                    if (savedSomething) {
                        segmentNumber++
                    }
                    if (!liveTriggerConfig.isArmedBufferMode) {
                        openNextWriter()
                    }
                    startHardwareRecordingOrThrow()
                    val resumedEval = evaluateSaverNow()
                    _state.value = _state.value.copy(
                        status = if (liveTriggerConfig.isArmedBufferMode) {
                            armedStatusFor(liveTriggerConfig)
                        } else {
                            RecordingStatus.RECORDING
                        },
                        continuousNoGap = liveContinuousNoGap,
                        schedule = liveSchedule,
                        batteryProtectionEnabled = liveBatteryProtectionEnabled,
                        minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                        nextScheduleWindowStartMinute = null,
                        nextCycleCountdownMs = 0L,
                        segmentNumber = segmentNumber,
                        fileFormat = fileFormat,
                        currentFileName = currentFile?.name,
                        currentFileBytes = writer?.estimatedFileBytes ?: 0L,
                        triggerConfig = liveTriggerConfig.normalizedForSampleRate(quality.sampleRateHz),
                        triggerSilenceElapsedMs = 0L,
                        triggerPreRecordBufferedMs = 0L,
                        batterySaverActive = resumedEval.isActive,
                        batterySaverUiDimmed = resumedEval.shouldDimUi,
                        batterySaverReasonLabel = resumedEval.reasonLabel,
                        continuousRecordingElapsedMs = 0L
                    )
                    continue
                }

                val activeRecorder = if (!isHardwareRecording || audioRecord == null) {
                    val started = startHardwareRecordingOrThrow()
                    batteryMonitor.updateDrainBucket(BatteryDrainBucket.ACTIVE_RECORDING)
                    started
                } else {
                    batteryMonitor.updateDrainBucket(BatteryDrainBucket.ACTIVE_RECORDING)
                    audioRecord!!
                }

                val bytesRead = activeRecorder.read(buffer, 0, buffer.size)
                if (bytesRead <= 0) {
                    if (bytesRead < 0) {
                        consecutiveErrorReads++
                        Thread.sleep(20L)
                        if (consecutiveErrorReads >= 50) {
                            throw IllegalStateException(
                                if (activePreferredDevice != null &&
                                    MicrophoneDescriptorHelper.isBluetoothType(activePreferredDevice!!.type)
                                ) {
                                    "Bluetooth microphone audio stream stopped responding."
                                } else {
                                    "Microphone audio read failed (code $bytesRead)."
                                }
                            )
                        }
                    } else {
                        val nowElapsed = SystemClock.elapsedRealtime()
                        if (firstZeroReadElapsedMs == 0L) {
                            firstZeroReadElapsedMs = nowElapsed
                        } else if (nowElapsed - firstZeroReadElapsedMs >= 3500L) {
                            throw IllegalStateException(
                                if (activePreferredDevice != null &&
                                    MicrophoneDescriptorHelper.isBluetoothType(activePreferredDevice!!.type)
                                ) {
                                    "No audio received from Bluetooth microphone. Check headset connection and try 16 kHz."
                                } else {
                                    "No audio samples received from selected microphone."
                                }
                            )
                        }
                        Thread.sleep(15L)
                    }
                    continue
                }
                consecutiveErrorReads = 0
                firstZeroReadElapsedMs = 0L

                val alignedBytesRead = (bytesRead / frameAlign) * frameAlign
                if (alignedBytesRead <= 0) continue

                val activeLowCutHz = liveLowCutFilterHz
                lowCutFilter.configure(activeLowCutHz, quality.sampleRateHz)
                lowCutFilter.processPcm16LeInPlace(buffer, alignedBytesRead)

                val triggerCfgNow = liveTriggerConfig.normalizedForSampleRate(quality.sampleRateHz)
                val targetPreSec = if (triggerCfgNow.preRecordOnly) {
                    triggerCfgNow.preRecordSeconds.coerceAtLeast(
                        AcousticTriggerConfig.MIN_PRE_RECORD_ONLY_SECONDS
                    )
                } else {
                    triggerCfgNow.preRecordSeconds
                }
                if (targetPreSec != ringBufferPreSec) {
                    ringBufferPreSec = targetPreSec
                    ringBuffer = PcmRingBuffer(
                        capacityBytes = (ringBufferPreSec.toLong() * quality.bytesPerSecond).toInt(),
                        frameAlignmentBytes = frameAlign
                    )
                }

                val db = computeRmsDb(buffer, alignedBytesRead)
                val nowElapsedPre = SystemClock.elapsedRealtime()
                val isScreenOnFast = screenStateObserver.isScreenOnFast()
                val projectedContinuousMs = ((continuousActivePcmBytes + alignedBytesRead) * 1000L) /
                    quality.bytesPerSecond.coerceAtLeast(1L)
                val activeSaverEval = BatterySaverPolicy.evaluate(
                    isSessionActive = captureRunning,
                    isScreenOn = isScreenOnFast,
                    continuousRecordingElapsedMs = projectedContinuousMs,
                    isTemporarilyAwake = nowElapsedPre < wakeUntilElapsedMs,
                    isPaused = paused
                )
                val shouldEmitUi = forceImmediateUiEmit ||
                    (nowElapsedPre - lastUiEmitElapsedMs >= activeSaverEval.uiEmitIntervalMs)
                val modeNow = liveVisualizerMode
                val shouldAnalyzeDisplaySpectrum = modeNow == VisualizerMode.SPECTROGRAM &&
                    (activeSaverEval.analyzeSpectrogramEveryChunk || (isScreenOnFast && shouldEmitUi))

                val triggerEval = if (triggerCfgNow.enabled) {
                    AcousticTriggerEvaluator.evaluate(
                        pcmBytes = buffer,
                        lengthBytes = alignedBytesRead,
                        sampleRateHz = quality.sampleRateHz,
                        config = triggerCfgNow,
                        precomputedFullRmsDb = db,
                        scratch = fftScratch,
                        captureTailSpectrum = shouldAnalyzeDisplaySpectrum
                    )
                } else {
                    null
                }

                if (writer == null) {
                    // Armed background buffer standby (Trigger or Pre-Record Only)
                    if (!triggerCfgNow.isArmedBufferMode) {
                        triggerNextNowRequested = false
                        silenceElapsedMs = 0L
                        ringBuffer.clear()
                        openNextWriter()
                        writePcmWithSegmentPolicy(buffer, alignedBytesRead, armedModeActive = false)
                    } else if ((triggerCfgNow.enabled && triggerEval?.isTriggered == true) ||
                        triggerNextNowRequested
                    ) {
                        triggerNextNowRequested = false
                        silenceElapsedMs = 0L
                        openNextWriter()
                        val preRecordPcm = ringBuffer.drainChronological()
                        if (preRecordPcm.isNotEmpty()) {
                            writePcmWithSegmentPolicy(
                                preRecordPcm,
                                preRecordPcm.size,
                                armedModeActive = true
                            )
                        }
                        if (captureRunning && writer != null) {
                            writePcmWithSegmentPolicy(
                                buffer,
                                alignedBytesRead,
                                armedModeActive = true
                            )
                        }
                    } else {
                        ringBuffer.write(buffer, alignedBytesRead)
                    }
                } else {
                    // Actively writing triggered, pre-rec captured, or continuous/interval segment
                    val wroteCleanly = writePcmWithSegmentPolicy(
                        pcmBytes = buffer,
                        byteCount = alignedBytesRead,
                        armedModeActive = triggerCfgNow.isArmedBufferMode
                    )
                    if (wroteCleanly && triggerCfgNow.enabled && writer != null) {
                        val chunkDurationMs = (alignedBytesRead.toLong() * 1000L) /
                            quality.bytesPerSecond.coerceAtLeast(1L)
                        if (triggerEval?.isTriggered == true) {
                            silenceElapsedMs = 0L
                        } else {
                            silenceElapsedMs += chunkDurationMs
                        }
                        val autoStopTimeoutMs = triggerCfgNow.autoStopSilenceMinutes.toLong() * 60_000L
                        if (silenceElapsedMs >= autoStopTimeoutMs) {
                            val savedSomething = finalizeCurrentWriter()
                            currentFile = null
                            if (savedSomething) {
                                segmentNumber++
                            }
                            silenceElapsedMs = 0L
                            ringBuffer.clear()
                        }
                    } else if (!triggerCfgNow.enabled) {
                        silenceElapsedMs = 0L
                    }
                }

                if (!captureRunning) break

                if (isHardwareRecording) {
                    continuousActivePcmBytes += alignedBytesRead
                    val continuousElapsedMs = projectedContinuousMs
                    val nowElapsed = nowElapsedPre

                    if (db > peakDb) peakDb = db
                    val normalized = ((db - RecordingState.MIN_DB) / (0f - RecordingState.MIN_DB))
                        .coerceIn(0.02f, 1f)

                    System.arraycopy(waveform, 1, waveform, 0, waveform.size - 1)
                    waveform[waveform.size - 1] = normalized

                    if (modeNow == VisualizerMode.SPECTROGRAM) {
                        if (shouldAnalyzeDisplaySpectrum) {
                            val specCol = triggerEval?.tailSpectrum ?: SpectrogramAnalyzer.analyzePcmChunk(
                                pcmBytes = buffer,
                                lengthBytes = alignedBytesRead,
                                sampleRateHz = quality.sampleRateHz,
                                scratch = fftScratch
                            )
                            if (spectrogramHistory.size >= SpectrogramAnalyzer.SPECTROGRAM_COLUMN_COUNT) {
                                spectrogramHistory.removeFirst()
                            }
                            spectrogramHistory.addLast(specCol.bins)
                            peakFreqHz = specCol.peakFrequencyHz
                        }
                    } else {
                        if (spectrogramHistory.isNotEmpty()) {
                            spectrogramHistory.clear()
                        }
                        peakFreqHz = 0
                    }

                    if (shouldEmitUi) {
                        forceImmediateUiEmit = false
                        lastUiEmitElapsedMs = nowElapsed
                        val segPcmBytes = writer?.pcmBytesWritten ?: 0L
                        val segFileBytes = writer?.estimatedFileBytes ?: 0L
                        val segElapsedMs = (segPcmBytes * 1000L) / quality.bytesPerSecond
                        val totalElapsedMs = (totalSessionPcmBytes * 1000L) / quality.bytesPerSecond
                        val activeStatus = when {
                            paused -> RecordingStatus.PAUSED
                            writer == null && triggerCfgNow.isArmedBufferMode -> armedStatusFor(triggerCfgNow)
                            else -> RecordingStatus.RECORDING
                        }
                        _state.value = _state.value.copy(
                            status = activeStatus,
                            workflowMode = liveWorkflowMode,
                            continuousNoGap = liveContinuousNoGap,
                            schedule = liveSchedule,
                            batteryProtectionEnabled = liveBatteryProtectionEnabled,
                            minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                            nextScheduleWindowStartMinute = null,
                            segmentNumber = segmentNumber,
                            completedSegmentsInSession = completedSegments,
                            currentSegmentElapsedMs = segElapsedMs,
                            totalSessionElapsedMs = totalElapsedMs,
                            nextCycleCountdownMs = 0L,
                            targetRecordingDurationSeconds = effectiveSessionRecordingDurationSeconds(),
                            handheldRecordingDurationEnabled = liveHandheldRecordingDurationEnabled,
                            targetIntervalSeconds = liveIntervalSeconds,
                            quality = quality,
                            fileFormat = fileFormat,
                            visualizerMode = modeNow,
                            currentFileName = currentFile?.name,
                            currentFileBytes = segFileBytes,
                            amplitudes = waveform.toList(),
                            spectrogramColumns = if (modeNow == VisualizerMode.SPECTROGRAM) {
                                spectrogramHistory.toList()
                            } else {
                                emptyList()
                            },
                            peakFrequencyHz = peakFreqHz,
                            currentLevelDb = db,
                            peakLevelDb = peakDb,
                            lowCutFilterHz = activeLowCutHz,
                            triggerConfig = triggerCfgNow,
                            triggerBandLevelDb = triggerEval?.bandLevelDb ?: db,
                            triggerSilenceElapsedMs = if (writer != null && triggerCfgNow.enabled) {
                                silenceElapsedMs
                            } else {
                                0L
                            },
                            triggerPreRecordBufferedMs = if (writer == null && triggerCfgNow.isArmedBufferMode) {
                                ringBuffer.bufferedDurationMs(quality.bytesPerSecond)
                            } else {
                                0L
                            },
                            batterySaverActive = activeSaverEval.isActive,
                            batterySaverUiDimmed = activeSaverEval.shouldDimUi,
                            batterySaverReasonLabel = activeSaverEval.reasonLabel,
                            continuousRecordingElapsedMs = continuousElapsedMs
                        )
                    }
                }
            }

            finalizeCurrentWriter()
            currentFile = null
        } catch (e: Exception) {
            sessionErrorMessage = e.localizedMessage ?: "Recording stopped unexpectedly."
        } finally {
            captureRunning = false
            paused = false
            manualSplitRequested = false
            triggerNextNowRequested = false
            synchronized(sessionGpsLock) {
                sessionGpsCoordinate = null
                pendingOneTimeTaggedFiles.clear()
            }
            batteryMonitor.updateDrainBucket(BatteryDrainBucket.IDLE_BACKGROUND)
            batteryMonitor.clearSessionStart()

            val lingeringWriter = writer
            writer = null
            if (lingeringWriter != null) {
                try {
                    lingeringWriter.close()
                } catch (_: Exception) {
                }
                if (lingeringWriter.pcmBytesWritten > 0L) {
                    val lingeringDur = (lingeringWriter.pcmBytesWritten * 1000L) / quality.bytesPerSecond
                    onSegmentCompleted(lingeringWriter.file, lingeringWriter.format, lingeringDur)
                } else {
                    try {
                        lingeringWriter.file.delete()
                    } catch (_: Exception) {
                    }
                }
            }

            try {
                if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord?.stop()
                }
            } catch (_: Exception) {
            }
            try {
                audioRecord?.release()
            } catch (_: Exception) {
            }
            bluetoothRouteController.releaseRoute()

            scope.launch {
                recordingRepository.refresh()
            }

            val lastCompletedName = _state.value.lastCompletedSegmentName
            val lastCompletedDur = _state.value.lastCompletedSegmentDurationMs
            val terminalError = sessionErrorMessage ?: _state.value.errorMessage
            _state.value = RecordingState(
                status = RecordingStatus.IDLE,
                workflowMode = liveWorkflowMode,
                handheldRecordingDurationEnabled = liveHandheldRecordingDurationEnabled,
                continuousNoGap = liveContinuousNoGap,
                schedule = liveSchedule,
                batteryProtectionEnabled = liveBatteryProtectionEnabled,
                minBatteryThresholdPercent = liveMinBatteryThresholdPercent,
                targetRecordingDurationSeconds = effectiveSessionRecordingDurationSeconds(),
                targetIntervalSeconds = liveIntervalSeconds,
                quality = activeQuality,
                fileFormat = activeFileFormat,
                visualizerMode = liveVisualizerMode,
                gpsTagMode = liveGpsTagMode,
                lowCutFilterHz = liveLowCutFilterHz,
                triggerConfig = liveTriggerConfig.normalizedForSampleRate(activeQuality.sampleRateHz),
                selectedMicKey = liveSelectedMicKey,
                selectedMicLabel = capabilityProber.resolveMicDisplayLabel(liveSelectedMicKey),
                audioInputSource = liveAudioInputSource,
                lastCompletedSegmentName = lastCompletedName,
                lastCompletedSegmentDurationMs = lastCompletedDur,
                errorMessage = terminalError
            )
        }
    }

    private fun onSegmentCompleted(
        stagingFile: File,
        format: RecordingFileFormat,
        durationMs: Long
    ) {
        _state.value = _state.value.copy(
            lastCompletedSegmentName = stagingFile.name,
            lastCompletedSegmentDurationMs = durationMs
        )
        recordingRepository.enqueuePublishCompletedSegment(stagingFile, format) { result ->
            _state.value = _state.value.copy(
                lastCompletedSegmentName = result.fileName,
                errorMessage = result.fallbackNotice ?: _state.value.errorMessage
            )
        }
    }

    private fun computeRmsDb(buffer: ByteArray, length: Int): Float {
        if (length < 2) return RecordingState.MIN_DB
        var sumSquares = 0.0
        var sampleCount = 0
        var i = 0
        while (i + 1 < length) {
            val low = buffer[i].toInt() and 0xFF
            val high = buffer[i + 1].toInt()
            val sample = ((high shl 8) or low).toShort().toDouble()
            val norm = sample / 32768.0
            sumSquares += norm * norm
            sampleCount++
            i += 2
        }
        if (sampleCount == 0) return RecordingState.MIN_DB
        val rms = sqrt(sumSquares / sampleCount)
        if (rms <= 1e-6) return RecordingState.MIN_DB
        val db = (20.0 * log10(rms)).toFloat()
        return db.coerceIn(RecordingState.MIN_DB, 0f)
    }
}

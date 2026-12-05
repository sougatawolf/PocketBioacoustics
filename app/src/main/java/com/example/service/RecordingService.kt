package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.WaveLoopApplication
import com.example.audio.CaptureTriggerMode
import com.example.audio.GpsTagMode
import com.example.audio.RecordingState
import com.example.audio.RecordingStatus
import com.example.data.RecordingSchedule
import com.example.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class RecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateObserverJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var notificationManager: NotificationManager? = null
    private var lastNotificationPostMs: Long = 0L
    private var lastNotificationStatus: RecordingStatus? = null
    private var lastNotificationSegment: Int = -1
    private var lastNotificationSaver: Boolean? = null
    private var lastNotificationTriggerMode: CaptureTriggerMode? = null
    private var lastNotificationFileName: String? = null

    private val openAppPendingIntent: PendingIntent by lazy {
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
    private val resumePendingIntent by lazy { servicePendingIntent(ACTION_RESUME, 1) }
    private val pausePendingIntent by lazy { servicePendingIntent(ACTION_PAUSE, 2) }
    private val triggerNowPendingIntent by lazy { servicePendingIntent(ACTION_TRIGGER_NOW, 3) }
    private val splitPendingIntent by lazy { servicePendingIntent(ACTION_SPLIT, 3) }
    private val stopPendingIntent by lazy { servicePendingIntent(ACTION_STOP, 4) }

    private val app: WaveLoopApplication
        get() = application as WaveLoopApplication

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                promoteToForeground(app.recordingEngine.state.value)
                acquireWakeLock()
                serviceScope.launch {
                    val settings = app.preferencesRepository.settingsFlow.first()
                    app.recordingRepository.setDestinationConfig(
                        treeUri = settings.customRecordingsTreeUri,
                        folderLabel = settings.customRecordingsFolderLabel
                    )
                    val started = app.recordingEngine.startSession(settings)
                    if (started) {
                        if (settings.gpsTagMode != GpsTagMode.OFF && app.gpsTagManager.hasLocationPermission()) {
                            promoteToForeground(app.recordingEngine.state.value)
                        }
                        observeEngineState()
                    } else {
                        releaseWakeLock()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
            ACTION_PAUSE -> {
                app.recordingEngine.pauseSession()
            }
            ACTION_RESUME -> {
                app.recordingEngine.resumeSession()
            }
            ACTION_SPLIT -> {
                app.recordingEngine.requestManualSplit()
            }
            ACTION_TRIGGER_NOW -> {
                app.recordingEngine.triggerNextCycleNow()
            }
            ACTION_STOP -> {
                app.recordingEngine.stopSession()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun observeEngineState() {
        if (stateObserverJob != null) return
        stateObserverJob = serviceScope.launch {
            var sawActive = false
            app.recordingEngine.state.collect { recState ->
                if (recState.status != RecordingStatus.IDLE) {
                    sawActive = true
                    updateNotification(recState)
                } else if (sawActive) {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun promoteToForeground(state: RecordingState) {
        val notification = buildNotification(state)
        recordNotificationPosted(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val includeLocation = state.gpsTagMode != GpsTagMode.OFF &&
                app.gpsTagManager.hasLocationPermission()
            val fgType = if (includeLocation) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                fgType
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun recordNotificationPosted(state: RecordingState) {
        lastNotificationPostMs = SystemClock.elapsedRealtime()
        lastNotificationStatus = state.status
        lastNotificationSegment = state.segmentNumber
        lastNotificationSaver = state.batterySaverActive
        lastNotificationTriggerMode = state.triggerConfig.effectiveMode
        lastNotificationFileName = state.currentFileName
    }

    private fun updateNotification(state: RecordingState) {
        val now = SystemClock.elapsedRealtime()
        val triggerMode = state.triggerConfig.effectiveMode
        val discreteChanged = state.status != lastNotificationStatus ||
            state.segmentNumber != lastNotificationSegment ||
            state.batterySaverActive != lastNotificationSaver ||
            triggerMode != lastNotificationTriggerMode ||
            state.currentFileName != lastNotificationFileName
        if (!discreteChanged && (now - lastNotificationPostMs) < NOTIFICATION_UPDATE_INTERVAL_MS) {
            return
        }
        val manager = notificationManager
            ?: (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).also {
                notificationManager = it
            }
        recordNotificationPosted(state)
        manager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: RecordingState): Notification {
        val openAppIntent = openAppPendingIntent

        val isPaused = state.status == RecordingStatus.PAUSED
        val isLowBatteryPaused = state.status == RecordingStatus.PAUSED_LOW_BATTERY
        val isIntervalWaiting = state.status == RecordingStatus.WAITING_INTERVAL
        val isScheduleWaiting = state.status == RecordingStatus.WAITING_SCHEDULE
        val isArmedPreRec = state.status == RecordingStatus.ARMED_PRE_RECORD
        val isArmedTrigger = state.status == RecordingStatus.ARMED_TRIGGER
        val isTriggeredRecording = state.status == RecordingStatus.RECORDING && state.triggerConfig.enabled
        val segElapsed = Formatters.formatDurationHms(state.currentSegmentElapsedMs)
        val recDurationText = if (state.isRecordingDurationLimited) {
            Formatters.formatDurationShort(state.targetRecordingDurationSeconds)
        } else {
            "Unlimited"
        }
        val intervalText = Formatters.formatDurationShort(state.targetIntervalSeconds)
        val batteryLevel = app.batteryMonitor.snapshot.value.levelPercent

        val title = when {
            isLowBatteryPaused -> "Low Battery Guard • Paused"
            isPaused -> "Paused • Segment #${state.segmentNumber}"
            isScheduleWaiting -> "Schedule Wait • ${state.effectiveSchedule.mode.label}"
            isArmedPreRec -> "Armed • Pre-Record Buffer"
            isArmedTrigger -> "Armed • Trigger Monitoring"
            isIntervalWaiting -> "Interval Wait • Next Seg #${state.segmentNumber + 1}"
            isTriggeredRecording -> "Triggered REC • Segment #${state.segmentNumber}"
            else -> "Recording ${state.fileFormat.label} • Segment #${state.segmentNumber}"
        }

        val baseBody = when {
            isLowBatteryPaused ->
                "Battery at $batteryLevel% (< ${state.minBatteryThresholdPercent}% limit). Audio saved safely."
            isScheduleWaiting -> {
                val sched = state.effectiveSchedule
                val nowCal = java.util.Calendar.getInstance()
                val nextEpochMs = sched.nextEffectiveStartEpochMs(nowCal)
                if (nextEpochMs != null &&
                    (sched.hasFutureStart(nowCal.timeInMillis) ||
                        state.nextCycleCountdownMs >= 24 * 60 * 60 * 1000L)
                ) {
                    "Starts ${RecordingSchedule.formatScheduledDateTimeShort(nextEpochMs)} (in ${
                        RecordingSchedule.formatCountdownCompact(state.nextCycleCountdownMs)
                    })"
                } else {
                    val startText = state.nextScheduleWindowStartMinute?.let {
                        RecordingSchedule.formatTimeOfDayFull(it)
                    } ?: sched.summaryLabel()
                    "Starts $startText (in ${Formatters.formatDurationHms(state.nextCycleCountdownMs)})"
                }
            }
            isArmedPreRec -> {
                val bufferedSec = state.triggerPreRecordBufferedMs / 1000.0
                String.format(
                    java.util.Locale.US,
                    "Pre %.1f/%ds ready • Tap Capture to save",
                    bufferedSec,
                    state.triggerConfig.preRecordSeconds
                )
            }
            isArmedTrigger -> {
                val band = state.triggerConfig.bandSummaryLabel(state.quality.sampleRateHz)
                val thresh = "${state.triggerConfig.amplitudeThresholdDb.toInt()} dBFS"
                val pre = if (state.triggerConfig.preRecordSeconds > 0) {
                    val bufferedSec = state.triggerPreRecordBufferedMs / 1000.0
                    String.format(
                        java.util.Locale.US,
                        "Pre %.1f/%ds",
                        bufferedSec,
                        state.triggerConfig.preRecordSeconds
                    )
                } else {
                    "No pre-rec"
                }
                "$band ≥ $thresh • $pre"
            }
            isIntervalWaiting -> "Next $recDurationText ${state.fileFormat.label} in ${
                Formatters.formatDurationHms(state.nextCycleCountdownMs)
            }"
            isTriggeredRecording ->
                "$segElapsed • Auto-stop in ${
                    Formatters.formatDurationHms(state.triggerAutoStopRemainingMs)
                } if silent"
            state.effectiveContinuousNoGap ->
                if (state.isRecordingDurationLimited) {
                    "$segElapsed / $recDurationText • Continuous ${state.fileFormat.label} loop"
                } else {
                    "$segElapsed • Continuous ${state.fileFormat.label} (no time limit)"
                }
            else -> "$segElapsed / $recDurationText • Then wait $intervalText"
        }
        val body = if (state.batterySaverActive && !isLowBatteryPaused) {
            "$baseBody • Battery Saver"
        } else {
            baseBody
        }

        val pauseResumeAction = when {
            isLowBatteryPaused -> null
            isPaused -> NotificationCompat.Action(
                android.R.drawable.ic_media_play,
                "Resume",
                resumePendingIntent
            )
            else -> NotificationCompat.Action(
                android.R.drawable.ic_media_pause,
                "Pause",
                pausePendingIntent
            )
        }

        val secondaryAction = when {
            isLowBatteryPaused || isScheduleWaiting -> null
            isArmedPreRec -> NotificationCompat.Action(
                android.R.drawable.ic_media_play,
                "Capture",
                triggerNowPendingIntent
            )
            isIntervalWaiting || isArmedTrigger -> NotificationCompat.Action(
                android.R.drawable.ic_media_play,
                "Record Now",
                triggerNowPendingIntent
            )
            else -> NotificationCompat.Action(
                android.R.drawable.ic_menu_add,
                "Split",
                splitPendingIntent
            )
        }

        val stopAction = NotificationCompat.Action(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Stop",
            stopPendingIntent
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)

        if (pauseResumeAction != null) {
            builder.addAction(pauseResumeAction)
        }

        if (secondaryAction != null) {
            builder.addAction(secondaryAction)
        }

        return builder
            .addAction(stopAction)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, RecordingService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "WaveLoop::ContinuousRecordingWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(24 * 60 * 60 * 1000L + 10 * 60 * 1000L) // up to 24h+ safety cap
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "waveloop_recording_channel"
        private const val NOTIFICATION_ID = 4101
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = 1000L

        const val ACTION_START = "com.example.waveloop.ACTION_START"
        const val ACTION_PAUSE = "com.example.waveloop.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.waveloop.ACTION_RESUME"
        const val ACTION_SPLIT = "com.example.waveloop.ACTION_SPLIT"
        const val ACTION_TRIGGER_NOW = "com.example.waveloop.ACTION_TRIGGER_NOW"
        const val ACTION_STOP = "com.example.waveloop.ACTION_STOP"

        fun start(context: Context) {
            val intent = Intent(context, RecordingService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, RecordingService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }
    }
}

package com.example

import android.app.Application
import com.example.audio.AirplaneModeObserver
import com.example.audio.AudioCapabilityProber
import com.example.audio.AudioPlaybackManager
import com.example.audio.BatteryMonitor
import com.example.audio.BluetoothAudioRouteController
import com.example.audio.GpsTagManager
import com.example.audio.RecordingEngine
import com.example.audio.RecordingVisualizationExtractor
import com.example.audio.ScreenStateObserver
import com.example.audio.StorageMonitor
import com.example.data.RecorderPreferencesRepository
import com.example.data.RecordingRepository
import com.example.update.GitHubUpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class WaveLoopApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var preferencesRepository: RecorderPreferencesRepository
        private set

    lateinit var recordingRepository: RecordingRepository
        private set

    lateinit var capabilityProber: AudioCapabilityProber
        private set

    lateinit var bluetoothAudioRouteController: BluetoothAudioRouteController
        private set

    lateinit var batteryMonitor: BatteryMonitor
        private set

    lateinit var screenStateObserver: ScreenStateObserver
        private set

    lateinit var airplaneModeObserver: AirplaneModeObserver
        private set

    lateinit var storageMonitor: StorageMonitor
        private set

    lateinit var gpsTagManager: GpsTagManager
        private set

    lateinit var recordingEngine: RecordingEngine
        private set

    lateinit var playbackManager: AudioPlaybackManager
        private set

    lateinit var updateChecker: GitHubUpdateChecker
        private set

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        preferencesRepository = RecorderPreferencesRepository(this)
        recordingRepository = RecordingRepository(this)
        capabilityProber = AudioCapabilityProber(this)
        bluetoothAudioRouteController = BluetoothAudioRouteController(this)
        batteryMonitor = BatteryMonitor(this)
        screenStateObserver = ScreenStateObserver(this)
        airplaneModeObserver = AirplaneModeObserver(this)
        storageMonitor = StorageMonitor(recordingRepository)
        gpsTagManager = GpsTagManager(this)
        recordingEngine = RecordingEngine(
            recordingRepository,
            batteryMonitor,
            gpsTagManager,
            capabilityProber,
            bluetoothAudioRouteController,
            screenStateObserver
        )
        playbackManager = AudioPlaybackManager(this)
        updateChecker = GitHubUpdateChecker(this)

        appScope.launch {
            try {
                val savedCalibration = preferencesRepository.batteryCalibrationFlow.first()
                batteryMonitor.restoreCalibration(savedCalibration)
            } catch (_: Exception) {
            }
            batteryMonitor.calibrationProfile
                .debounce(15_000L)
                .collect { profile ->
                    if (profile.hasAnyCalibration) {
                        try {
                            preferencesRepository.saveBatteryCalibration(profile)
                        } catch (_: Exception) {
                        }
                    }
                }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= 20) {
            RecordingVisualizationExtractor.clearDecodedCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        RecordingVisualizationExtractor.clearDecodedCache()
    }
}

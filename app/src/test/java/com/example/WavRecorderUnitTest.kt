package com.example

import android.media.AudioDeviceInfo
import com.example.audio.AcousticTriggerConfig
import com.example.audio.AcousticTriggerEvaluator
import com.example.audio.AiffFileWriter
import com.example.audio.AiffFormat
import com.example.audio.AlacFileWriter
import com.example.audio.AlacFormat
import com.example.audio.AudioCapabilities
import com.example.audio.AudioInputSource
import com.example.audio.AudioMetadataParser
import com.example.audio.AudioQuality
import com.example.audio.AudioSegmentWriterFactory
import com.example.audio.BatteryCalibrationProfile
import com.example.audio.BatteryDrainBucket
import com.example.audio.BatteryDrainCalibrator
import com.example.audio.BatteryPowerEstimator
import com.example.audio.BatterySaverPolicy
import com.example.audio.BatterySaverReason
import com.example.audio.BatterySnapshot
import com.example.audio.CaptureTriggerMode
import com.example.audio.CaptureWorkflowMode
import com.example.audio.FlacFileWriter
import com.example.audio.FlacFormat
import com.example.audio.GpsCoordinate
import com.example.audio.GpsTagMode
import com.example.audio.LowCutFilter
import com.example.audio.MicrophoneDescriptorHelper
import com.example.audio.MicrophoneOption
import com.example.audio.ParsedAudioMetadata
import com.example.audio.PcmRingBuffer
import com.example.audio.RecordingFileFormat
import com.example.audio.RecordingProvenance
import com.example.audio.RecordingState
import com.example.audio.RecordingStatus
import com.example.audio.RecordingVisualizationExtractor
import com.example.audio.SpectrogramAnalyzer
import com.example.audio.SpectrogramScratch
import com.example.audio.SpectrogramZoomMath
import com.example.audio.StorageEstimator
import com.example.audio.StorageHealth
import com.example.audio.StorageSnapshot
import com.example.audio.TimeZoomMath
import com.example.audio.VisualizerMode
import com.example.audio.WavFileWriter
import com.example.audio.WavHeader
import com.example.data.AudioMediaPermissionHelper
import com.example.data.RecorderSettings
import com.example.data.RecordingSchedule
import com.example.data.RecordingsFolderNaming
import com.example.data.ScheduleMode
import com.example.ui.screens.buildHandheldFragmentWarningText
import com.example.ui.screens.isHandheldArmedStandby
import com.example.ui.screens.isWideArchiveLayout
import com.example.ui.screens.shouldShowStopBesidePause
import com.example.ui.shouldShowAirplaneModeTipOnSessionStart
import com.example.ui.tour.TourTargetId
import com.example.ui.tour.TourTier
import com.example.ui.tour.UiTourCatalog
import com.example.ui.tour.UiTourNavigator
import com.example.update.GitHubReleaseParser
import com.example.update.UpdateCheckFrequency
import com.example.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar

class WavRecorderUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun wavFileWriter_writesValidRiffHeaderAndDuration() {
        val wavFile = File(tempFolder.root, "test_segment.wav")
        val quality = AudioQuality.CD_44K // 44100 Hz, 1 ch, 16-bit => 88200 bytes/sec

        val writer = WavFileWriter(wavFile, quality)
        val twoSecondsBytes = ByteArray(88200 * 2) { 0x1A }
        writer.writePcm(twoSecondsBytes, twoSecondsBytes.size)
        writer.close()

        assertTrue(wavFile.exists())
        val expectedLength = 44L + twoSecondsBytes.size.toLong() +
            WavHeader.createPocketBioacousticsInfoChunk().size.toLong()
        assertEquals(expectedLength, wavFile.length())

        val parsed = WavHeader.parse(wavFile)
        assertNotNull(parsed)
        parsed!!
        assertEquals(44100, parsed.sampleRateHz)
        assertEquals(1, parsed.channels)
        assertEquals(16, parsed.bitsPerSample)
        assertEquals(twoSecondsBytes.size.toLong(), parsed.dataBytes)
        assertEquals(2000L, parsed.durationMs)
        assertTrue(parsed.createdByApp)
    }

    @Test
    fun formatters_recordingDurationMappingStaysWithin30sTo60m() {
        assertEquals(30, Formatters.durationSliderFractionToSeconds(0f))
        assertEquals(3600, Formatters.durationSliderFractionToSeconds(1f))

        listOf(30, 60, 300, 900, 1800, 3600).forEach { seconds ->
            val fraction = Formatters.durationSecondsToSliderFraction(seconds)
            val roundTrip = Formatters.durationSliderFractionToSeconds(fraction)
            assertEquals("Recording duration round-trip failed for $seconds", seconds, roundTrip)
        }
    }

    @Test
    fun formatters_intervalMappingStaysWithin5mTo24h() {
        assertEquals(300, Formatters.intervalSliderFractionToSeconds(0f))
        assertEquals(86400, Formatters.intervalSliderFractionToSeconds(1f))

        listOf(300, 900, 1800, 3600, 14400, 43200, 86400).forEach { seconds ->
            val fraction = Formatters.intervalSecondsToSliderFraction(seconds)
            val roundTrip = Formatters.intervalSliderFractionToSeconds(fraction)
            assertEquals("Interval round-trip failed for $seconds", seconds, roundTrip)
        }
    }

    @Test
    fun recorderSettings_cycleDurationMatchesDurationPlusInterval() {
        // 15 min recording + 15 min interval = 30 min (half an hour) cycle
        val halfHourCycle = RecorderSettings(
            recordingDurationSeconds = 15 * 60,
            intervalSeconds = 15 * 60,
            continuousNoGap = false
        )
        assertEquals(30 * 60, halfHourCycle.totalCycleSeconds)

        // 5 min recording + 30 min interval = 35 min cycle
        val fiveInThirtyFive = RecorderSettings(
            recordingDurationSeconds = 5 * 60,
            intervalSeconds = 30 * 60,
            continuousNoGap = false
        )
        assertEquals(35 * 60, fiveInThirtyFive.totalCycleSeconds)

        // Continuous no-gap ignores wait interval
        val noGap = RecorderSettings(
            recordingDurationSeconds = 15 * 60,
            intervalSeconds = 15 * 60,
            continuousNoGap = true
        )
        assertEquals(15 * 60, noGap.totalCycleSeconds)
    }

    @Test
    fun formatters_durationAndIntervalLabels() {
        assertEquals("00:30", Formatters.formatDurationHms(30_000L))
        assertEquals("05:00", Formatters.formatDurationHms(300_000L))
        assertEquals("01:00:00", Formatters.formatDurationHms(3_600_000L))
        assertEquals("30 sec", Formatters.formatRecordingDurationVerbose(30))
        assertEquals("60 min", Formatters.formatRecordingDurationVerbose(3600))
        assertEquals("5 min", Formatters.formatIntervalVerbose(300))
        assertEquals("24 hr", Formatters.formatIntervalVerbose(86400))
    }

    @Test
    fun audioCapabilities_enforcesNineBioacousticClassesAndHardwareBounds() {
        assertEquals(
            listOf(8000, 12000, 16000, 24000, 44100, 48000, 96000, 192000, 320000),
            AudioQuality.STANDARD_CANDIDATE_RATES
        )

        val caps = AudioCapabilities(
            supportedRates = listOf(
                AudioQuality(8000),
                AudioQuality(12000),
                AudioQuality(16000),
                AudioQuality(24000)
            ),
            maxSampleRateHz = 24000,
            isHardwareVerified = true,
            isProbing = false
        )
        assertEquals(24000, caps.closestSupported(48000).sampleRateHz)
        assertEquals(16000, caps.closestSupported(16000).sampleRateHz)
        assertEquals(8000, caps.closestSupported(8000).sampleRateHz)
        assertTrue(caps.isRateSupported(24000))
        assertFalse(caps.isRateSupported(192000))
        assertFalse(caps.isRateSupported(320000))
        assertEquals(
            AudioQuality.STANDARD_CANDIDATE_RATES,
            caps.displayCandidateRates().map { it.sampleRateHz }
        )

        // Legacy sample rates snap onto the 9 defined classes
        assertEquals(24000, AudioQuality.fromSampleRate(22050).sampleRateHz)
        assertEquals(320000, AudioQuality.fromSampleRate(384000).sampleRateHz)

        // Check cumulative bioacoustic coverage at 16 kHz includes baseline (8k) + 12k + 16k
        val cov16 = AudioQuality.cumulativeCoverageFor(16000)
        assertEquals(8000, cov16.baselineSpec.sampleRateHz)
        assertEquals(listOf(12000, 16000), cov16.addedTiers.map { it.sampleRateHz })
        assertTrue(cov16.addedTiers.first().animalGroupsAdded.contains("Mid-high songbirds"))
        assertEquals("~50 Hz – 7.2 kHz", cov16.selectedSpec.usableFreqRange)
        assertEquals("~1.92 MB/min (~115 MB/hr)", cov16.selectedSpec.wavSizeSummary)
        assertEquals("Negligible (+1–4%)", cov16.selectedSpec.extraBatteryCost)

        // Check 320 kHz metadata
        val cov320 = AudioQuality.cumulativeCoverageFor(320000)
        assertEquals(8, cov320.addedTiers.size)
        assertEquals("~50 Hz – 144.0 kHz**", cov320.selectedSpec.usableFreqRange)
        assertEquals("Very High (+30–50%+)", cov320.selectedSpec.extraBatteryCost)
    }

    @Test
    fun recordingSchedule_evaluatesDayOnlySunriseSunsetAndCustomWindows() {
        val always = RecordingSchedule(mode = ScheduleMode.ALWAYS)
        assertTrue(always.isActiveAtMinute(0))
        assertTrue(always.isActiveAtMinute(13 * 60))

        // Day Only: 6:00 AM (360) to 6:00 PM (1080)
        val dayOnly = RecordingSchedule(mode = ScheduleMode.DAY_ONLY)
        assertFalse(dayOnly.isActiveAtMinute(5 * 60 + 59))
        assertTrue(dayOnly.isActiveAtMinute(6 * 60))
        assertTrue(dayOnly.isActiveAtMinute(12 * 60))
        assertFalse(dayOnly.isActiveAtMinute(18 * 60))

        // Sunrise & Sunset: 5:30-7:30 AM and 5:30-7:30 PM
        val sun = RecordingSchedule(mode = ScheduleMode.SUNRISE_SUNSET)
        assertTrue(sun.isActiveAtMinute(6 * 60))
        assertFalse(sun.isActiveAtMinute(12 * 60))
        assertTrue(sun.isActiveAtMinute(18 * 60))
        assertFalse(sun.isActiveAtMinute(22 * 60))

        // Specific Time: 12:00 PM (720) to 2:00 PM (840)
        val noonToTwo = RecordingSchedule(
            mode = ScheduleMode.CUSTOM_WINDOW,
            customStartMinuteOfDay = 12 * 60,
            customEndMinuteOfDay = 14 * 60
        )
        assertFalse(noonToTwo.isActiveAtMinute(11 * 60 + 59))
        assertTrue(noonToTwo.isActiveAtMinute(12 * 60))
        assertTrue(noonToTwo.isActiveAtMinute(13 * 60 + 30))
        assertFalse(noonToTwo.isActiveAtMinute(14 * 60))

        // Overnight wrap: 10:00 PM (1320) to 6:00 AM (360)
        val overnight = RecordingSchedule(
            mode = ScheduleMode.CUSTOM_WINDOW,
            customStartMinuteOfDay = 22 * 60,
            customEndMinuteOfDay = 6 * 60
        )
        assertTrue(overnight.isActiveAtMinute(23 * 60))
        assertTrue(overnight.isActiveAtMinute(2 * 60))
        assertFalse(overnight.isActiveAtMinute(12 * 60))

        // Verify countdown from 11:30 AM to 12:00 PM window
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 11)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(30 * 60_000L, noonToTwo.millisUntilNextWindow(cal))
        assertEquals(12 * 60, noonToTwo.nextWindowStartMinute(cal))
    }

    @Test
    fun batteryPowerEstimator_enforcesThresholdAndCalculatesSettingsRuntime() {
        val lowSnap = BatterySnapshot(levelPercent = 14, isCharging = false, chargeCounterMah = 630)
        assertTrue(BatteryPowerEstimator.isBelowThreshold(lowSnap, protectionEnabled = true, thresholdPercent = 15))
        assertFalse(BatteryPowerEstimator.isBelowThreshold(lowSnap, protectionEnabled = false, thresholdPercent = 15))
        assertFalse(
            BatteryPowerEstimator.isBelowThreshold(
                lowSnap.copy(isCharging = true),
                protectionEnabled = true,
                thresholdPercent = 15
            )
        )

        val healthySnap = BatterySnapshot(levelPercent = 80, isCharging = false, chargeCounterMah = 3600)

        val continuousEstimate = BatteryPowerEstimator.estimate(
            snapshot = healthySnap,
            protectionEnabled = true,
            thresholdPercent = 20,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = true,
            sampleRateHz = 44100,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS)
        )
        assertEquals(60, continuousEstimate.usablePercent)
        assertEquals(100, continuousEstimate.dutyCyclePercent)

        val intervalEstimate = BatteryPowerEstimator.estimate(
            snapshot = healthySnap,
            protectionEnabled = true,
            thresholdPercent = 20,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = 44100,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS)
        )
        // Interval waiting must yield significantly longer field runtime than continuous recording
        assertTrue(intervalEstimate.estimatedMinutesRemaining > continuousEstimate.estimatedMinutesRemaining * 2)

        val twoHourWindowEstimate = BatteryPowerEstimator.estimate(
            snapshot = healthySnap,
            protectionEnabled = true,
            thresholdPercent = 20,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = 44100,
            schedule = RecordingSchedule(
                mode = ScheduleMode.CUSTOM_WINDOW,
                customStartMinuteOfDay = 12 * 60,
                customEndMinuteOfDay = 14 * 60
            )
        )
        assertTrue(twoHourWindowEstimate.estimatedMinutesRemaining > intervalEstimate.estimatedMinutesRemaining)
    }

    @Test
    fun storageEstimator_computesRemainingCapacityFieldSpanAndHealthThresholds() {
        val cdBps = AudioQuality.CD_44K.bytesPerSecond // 88,200 B/s (~317.5 MB/hr)

        // Healthy: 10 GB free
        val healthySnap = StorageSnapshot(
            availableBytes = 10L * 1024L * 1024L * 1024L,
            totalBytes = 64L * 1024L * 1024L * 1024L,
            recordingsUsedBytes = 512L * 1024L * 1024L,
            recordingsCount = 4
        )
        val continuousEst = StorageEstimator.estimate(
            snapshot = healthySnap,
            bytesPerSecond = cdBps,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = true,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS)
        )
        assertEquals(StorageHealth.HEALTHY, continuousEst.health)
        assertEquals(cdBps * 3600L, continuousEst.bytesPerHourActive)
        assertEquals(continuousEst.audioMinutesAvailable, continuousEst.deploymentMinutesUntilFull)
        assertTrue(continuousEst.audioMinutesAvailable > 1800L)

        // Interval recording extends deploymentMinutesUntilFull significantly
        val intervalEst = StorageEstimator.estimate(
            snapshot = healthySnap,
            bytesPerSecond = cdBps,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS)
        )
        assertEquals(continuousEst.audioMinutesAvailable, intervalEst.audioMinutesAvailable)
        assertTrue(intervalEst.deploymentMinutesUntilFull > continuousEst.deploymentMinutesUntilFull * 5)

        // Low: 500 MB free (< 1 GB threshold)
        val lowSnap = StorageSnapshot(
            availableBytes = 500L * 1024L * 1024L,
            totalBytes = 32L * 1024L * 1024L * 1024L
        )
        val lowEst = StorageEstimator.estimate(
            snapshot = lowSnap,
            bytesPerSecond = cdBps,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = true,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS)
        )
        assertEquals(StorageHealth.LOW, lowEst.health)

        // Critical: 100 MB free (< 200 MB threshold)
        val criticalSnap = StorageSnapshot(
            availableBytes = 100L * 1024L * 1024L,
            totalBytes = 32L * 1024L * 1024L * 1024L
        )
        val criticalEst = StorageEstimator.estimate(
            snapshot = criticalSnap,
            bytesPerSecond = cdBps,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = true,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS)
        )
        assertEquals(StorageHealth.CRITICAL, criticalEst.health)
    }

    @Test
    fun losslessWriters_flacAlacWavAiffRoundTripBitExactAndParseMetadata() {
        val quality = AudioQuality(sampleRateHz = 96000)
        // Generate 5000 samples (spans >1 full 4096-sample block + 904-sample partial block)
        val totalSamples = 5000
        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val sample = (kotlin.math.sin(i * 0.08) * 12000.0).toInt().toShort()
            pcm[i * 2] = (sample.toInt() and 0xFF).toByte()
            pcm[i * 2 + 1] = ((sample.toInt() ushr 8) and 0xFF).toByte()
        }

        // 1. AIFF round-trip
        val aiffFile = File(tempFolder.root, "sample.aiff")
        AudioSegmentWriterFactory.create(aiffFile, quality, RecordingFileFormat.AIFF).use { w ->
            w.writePcm(pcm, pcm.size)
        }
        val aiffMeta = AudioMetadataParser.parse(aiffFile)
        assertNotNull(aiffMeta)
        assertEquals(RecordingFileFormat.AIFF, aiffMeta!!.format)
        assertEquals(96000, aiffMeta.sampleRateHz)
        assertEquals(1, aiffMeta.channels)
        assertEquals(16, aiffMeta.bitsPerSample)
        val aiffDecoded = AiffFormat.decodeToLittleEndianPcm(aiffFile)
        assertNotNull(aiffDecoded)
        assertTrue(pcm.contentEquals(aiffDecoded!!.pcmLittleEndian))

        // 2. FLAC round-trip (verifies compression + Rice/Fixed-1 bit-exact reconstruction)
        val flacFile = File(tempFolder.root, "sample.flac")
        AudioSegmentWriterFactory.create(flacFile, quality, RecordingFileFormat.FLAC).use { w ->
            w.writePcm(pcm, pcm.size)
        }
        val flacMeta = AudioMetadataParser.parse(flacFile)
        assertNotNull(flacMeta)
        assertEquals(RecordingFileFormat.FLAC, flacMeta!!.format)
        assertEquals(96000, flacMeta.sampleRateHz)
        assertEquals(1, flacMeta.channels)
        assertEquals(16, flacMeta.bitsPerSample)
        assertTrue("FLAC should compress smooth sine wave smaller than raw PCM", flacFile.length() < pcm.size)
        val flacDecoded = FlacFormat.decodeToLittleEndianPcm(flacFile)
        assertNotNull(flacDecoded)
        assertTrue(pcm.contentEquals(flacDecoded!!.pcmLittleEndian))

        // 3. ALAC (.m4a) round-trip
        val alacFile = File(tempFolder.root, "sample.m4a")
        AudioSegmentWriterFactory.create(alacFile, quality, RecordingFileFormat.ALAC).use { w ->
            w.writePcm(pcm, pcm.size)
        }
        val alacMeta = AudioMetadataParser.parse(alacFile)
        assertNotNull(alacMeta)
        assertEquals(RecordingFileFormat.ALAC, alacMeta!!.format)
        assertEquals(96000, alacMeta.sampleRateHz)
        assertEquals(1, alacMeta.channels)
        assertEquals(16, alacMeta.bitsPerSample)
        val alacDecoded = AlacFormat.decodeToLittleEndianPcm(alacFile)
        assertNotNull(alacDecoded)
        assertTrue(pcm.contentEquals(alacDecoded!!.pcmLittleEndian))

        // 4. WAV round-trip via factory
        val wavFile = File(tempFolder.root, "sample.wav")
        AudioSegmentWriterFactory.create(wavFile, quality, RecordingFileFormat.WAV).use { w ->
            w.writePcm(pcm, pcm.size)
        }
        val wavMeta = AudioMetadataParser.parse(wavFile)
        assertNotNull(wavMeta)
        assertEquals(RecordingFileFormat.WAV, wavMeta!!.format)
        assertEquals(96000, wavMeta.sampleRateHz)

        // Format order check: FLAC, ALAC, WAV, AIFF
        assertEquals(
            listOf(
                RecordingFileFormat.FLAC,
                RecordingFileFormat.ALAC,
                RecordingFileFormat.WAV,
                RecordingFileFormat.AIFF
            ),
            RecordingFileFormat.entries
        )
    }

    @Test
    fun spectrogramAnalyzer_detectsDominantFrequencyAndModelsExtraBatteryCost() {
        val sampleRateHz = 44100
        val targetFreqHz = 4000.0
        val numSamples = SpectrogramAnalyzer.FFT_SIZE
        val pcm = ByteArray(numSamples * 2)
        for (i in 0 until numSamples) {
            val s = (kotlin.math.sin(2.0 * kotlin.math.PI * targetFreqHz * i / sampleRateHz) * 16000.0)
                .toInt()
                .toShort()
            pcm[i * 2] = (s.toInt() and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
        }

        val spectrum = SpectrogramAnalyzer.analyzePcmChunk(pcm, pcm.size, sampleRateHz)
        assertEquals(SpectrogramAnalyzer.BIN_COUNT, spectrum.bins.size)
        assertTrue(spectrum.bins.all { it in 0f..1f })
        assertTrue(
            "Expected peak frequency near 4000 Hz, got ${spectrum.peakFrequencyHz}",
            kotlin.math.abs(spectrum.peakFrequencyHz - targetFreqHz.toInt()) <= 150
        )

        val snap = BatterySnapshot(levelPercent = 80, isCharging = false, chargeCounterMah = 3600)
        val waveformEst = BatteryPowerEstimator.estimate(
            snapshot = snap,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = true,
            sampleRateHz = 44100,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS),
            visualizerMode = VisualizerMode.WAVEFORM
        )
        val spectrogramEst = BatteryPowerEstimator.estimate(
            snapshot = snap,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = true,
            sampleRateHz = 44100,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS),
            visualizerMode = VisualizerMode.SPECTROGRAM
        )
        assertEquals(0, waveformEst.visualizerExtraPercent)
        assertTrue(spectrogramEst.visualizerExtraPercent > 0)
        assertTrue(spectrogramEst.visualizerExtraMa > 0)
        assertEquals(waveformEst.estimatedMinutesRemaining, spectrogramEst.baselineMinutesWithoutVisualizer)
        assertTrue(spectrogramEst.estimatedMinutesRemaining < waveformEst.estimatedMinutesRemaining)
    }

    @Test
    fun gpsTagMode_formatsCoordinatesAndModelsMinimalBatteryImpact() {
        assertEquals(
            listOf(GpsTagMode.OFF, GpsTagMode.ONE_TIME, GpsTagMode.EACH_FILE),
            GpsTagMode.entries
        )

        val coord = GpsCoordinate(latitude = 22.5726, longitude = 88.3639, accuracyMeters = 8.4f)
        assertEquals("22.5726° N, 88.3639° E", coord.formatShort())
        assertEquals("22.5726° N, 88.3639° E (±8m)", coord.formatDetailed())

        val southWest = GpsCoordinate(latitude = -3.4653, longitude = -62.2159)
        assertEquals("3.4653° S, 62.2159° W", southWest.formatShort())

        val snap = BatterySnapshot(levelPercent = 85, isCharging = false, chargeCounterMah = 3825)
        val offEst = BatteryPowerEstimator.estimate(
            snapshot = snap,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = 44100,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS),
            gpsTagMode = GpsTagMode.OFF
        )
        val oneTimeEst = BatteryPowerEstimator.estimate(
            snapshot = snap,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = 44100,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS),
            gpsTagMode = GpsTagMode.ONE_TIME
        )
        val eachFileEst = BatteryPowerEstimator.estimate(
            snapshot = snap,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = 44100,
            schedule = RecordingSchedule(mode = ScheduleMode.ALWAYS),
            gpsTagMode = GpsTagMode.EACH_FILE
        )
        assertEquals(GpsTagMode.ONE_TIME, oneTimeEst.gpsTagMode)
        assertTrue(oneTimeEst.estimatedAverageCurrentMa <= offEst.estimatedAverageCurrentMa + 1)
        assertTrue(eachFileEst.estimatedMinutesRemaining <= oneTimeEst.estimatedMinutesRemaining)
    }

    @Test
    fun lowCutFilter_attenuatesSubCutoffAndPreservesHighFrequencies() {
        assertEquals(0, LowCutFilter.normalizeCutoffHz(0))
        assertEquals(20, LowCutFilter.normalizeCutoffHz(5))
        assertEquals(90, LowCutFilter.normalizeCutoffHz(90))
        assertEquals(200, LowCutFilter.normalizeCutoffHz(350))

        val sampleRate = 44100
        val totalSamples = sampleRate / 2 // 0.5 seconds so filter reaches steady state

        fun generateSinePcm(freqHz: Double): ByteArray {
            val bytes = ByteArray(totalSamples * 2)
            for (i in 0 until totalSamples) {
                val s = (kotlin.math.sin(2.0 * kotlin.math.PI * freqHz * i / sampleRate) * 14000.0)
                    .toInt()
                    .toShort()
                bytes[i * 2] = (s.toInt() and 0xFF).toByte()
                bytes[i * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
            }
            return bytes
        }

        fun rmsTail(bytes: ByteArray): Double {
            val startSample = totalSamples / 2
            var sumSq = 0.0
            var count = 0
            for (i in startSample until totalSamples) {
                val lo = bytes[i * 2].toInt() and 0xFF
                val hi = bytes[i * 2 + 1].toInt()
                val v = ((hi shl 8) or lo).toShort().toDouble()
                sumSq += v * v
                count++
            }
            return kotlin.math.sqrt(sumSq / count)
        }

        val filter = LowCutFilter()

        // 0 Hz = Off (bit-exact passthrough)
        val raw30Hz = generateSinePcm(30.0)
        val offFiltered = raw30Hz.copyOf()
        filter.configure(0, sampleRate)
        filter.processPcm16LeInPlace(offFiltered, offFiltered.size)
        assertTrue(raw30Hz.contentEquals(offFiltered))

        // At 90 Hz cutoff: 30 Hz wind rumble is strongly attenuated, 2500 Hz call is preserved
        val lowCutAt90 = raw30Hz.copyOf()
        filter.configure(90, sampleRate)
        filter.processPcm16LeInPlace(lowCutAt90, lowCutAt90.size)
        assertTrue(
            "30 Hz rumble should drop below 20% RMS with 90 Hz low-cut",
            rmsTail(lowCutAt90) < rmsTail(raw30Hz) * 0.20
        )

        val rawBird2500 = generateSinePcm(2500.0)
        val highCutAt200 = rawBird2500.copyOf()
        filter.configure(200, sampleRate)
        filter.processPcm16LeInPlace(highCutAt200, highCutAt200.size)
        assertTrue(
            "2500 Hz bird call should retain >95% RMS even with 200 Hz low-cut",
            rmsTail(highCutAt200) > rmsTail(rawBird2500) * 0.95
        )
    }

    @Test
    fun spectrogramZoomMath_zoomsPansAndFormatsFrequencyBounds() {
        assertEquals(256, SpectrogramAnalyzer.BIN_COUNT)

        // Zoom in 2x centered at 0.5 -> [0.25, 0.75]
        val (zStart, zEnd) = SpectrogramZoomMath.zoomRange(0f, 1f, zoomFactor = 2f, anchorNormalizedInView = 0.5f)
        assertEquals(0.25f, zStart, 0.001f)
        assertEquals(0.75f, zEnd, 0.001f)
        assertEquals(2.0f, SpectrogramZoomMath.zoomLevel(zStart, zEnd), 0.01f)

        // Pan up by +0.4 -> clamped to [0.5, 1.0] preserving 0.5 span
        val (pStart, pEnd) = SpectrogramZoomMath.panRange(zStart, zEnd, deltaFrac = 0.4f)
        assertEquals(0.5f, pStart, 0.001f)
        assertEquals(1.0f, pEnd, 0.001f)

        // Minimum zoom span enforcement (<= 12.5x)
        val (minStart, minEnd) = SpectrogramZoomMath.zoomRange(0.4f, 0.5f, zoomFactor = 10f)
        assertTrue((minEnd - minStart) >= SpectrogramZoomMath.MIN_ZOOM_SPAN - 0.001f)

        // Axis frequency formatting
        assertEquals("0 Hz", SpectrogramZoomMath.formatFreqAxisHz(0))
        assertEquals("450 Hz", SpectrogramZoomMath.formatFreqAxisHz(450))
        assertEquals("2.40k", SpectrogramZoomMath.formatFreqAxisHz(2400))
        assertEquals("22.0k", SpectrogramZoomMath.formatFreqAxisHz(22000))
        assertEquals("22.1k", SpectrogramZoomMath.formatFreqAxisHz(22050))
    }

    @Test
    fun recordingVisualizationExtractor_extractsWaveformAndSpectrogramAcrossFormats() {
        val sampleRate = 48000
        val quality = AudioQuality(sampleRateHz = sampleRate)
        val totalSamples = sampleRate / 2 // 0.5 seconds
        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val s = (kotlin.math.sin(2.0 * kotlin.math.PI * 2000.0 * i / sampleRate) * 14000.0)
                .toInt()
                .toShort()
            pcm[i * 2] = (s.toInt() and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
        }

        val wavFile = File(tempFolder.root, "20261124_051530.wav")
        AudioSegmentWriterFactory.create(wavFile, quality, RecordingFileFormat.WAV).use { w ->
            w.writePcm(pcm, pcm.size)
        }
        val wavViz = RecordingVisualizationExtractor.extract(
            file = wavFile,
            waveformBarCount = 48,
            spectrogramColumnCount = 32
        )
        assertNotNull(wavViz)
        assertEquals(48, wavViz!!.waveformAmplitudes.size)
        assertEquals(32, wavViz.spectrogramColumns.size)
        assertEquals(256, wavViz.spectrogramColumns.first().size)
        assertTrue(wavViz.waveformAmplitudes.all { it in 0.03f..1f })
        assertTrue(
            "Peak frequency should be near 2000 Hz (was ${wavViz.peakFrequencyHz})",
            wavViz.peakFrequencyHz in 1800..2200
        )

        val aiffFile = File(tempFolder.root, "20261124_051530.aiff")
        AudioSegmentWriterFactory.create(aiffFile, quality, RecordingFileFormat.AIFF).use { w ->
            w.writePcm(pcm, pcm.size)
        }
        val aiffViz = RecordingVisualizationExtractor.extract(
            file = aiffFile,
            waveformBarCount = 48,
            spectrogramColumnCount = 32
        )
        assertNotNull(aiffViz)
        assertEquals(48, aiffViz!!.waveformAmplitudes.size)
        assertEquals(32, aiffViz.spectrogramColumns.size)
        assertTrue(
            "AIFF peak frequency should be near 2000 Hz (was ${aiffViz.peakFrequencyHz})",
            aiffViz.peakFrequencyHz in 1800..2200
        )
    }

    @Test
    fun resolveRecordingStartMs_parsesTimestampPrefixAndFallsBackForRenamedFiles() {
        val parsed = Formatters.resolveRecordingStartMs(
            displayName = "20261124_051530",
            createdAtMs = 9_999_999_999L,
            durationMs = 300_000L
        )
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = parsed }
        assertEquals(2026, cal.get(java.util.Calendar.YEAR))
        assertEquals(java.util.Calendar.NOVEMBER, cal.get(java.util.Calendar.MONTH))
        assertEquals(24, cal.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(5, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(15, cal.get(java.util.Calendar.MINUTE))
        assertEquals(30, cal.get(java.util.Calendar.SECOND))

        val fallback = Formatters.resolveRecordingStartMs(
            displayName = "dawn_chorus_meadow",
            createdAtMs = 1_700_000_300_000L,
            durationMs = 300_000L
        )
        assertEquals(1_700_000_000_000L, fallback)
    }

    @Test
    fun timeZoomMath_zoomsPansClampsDurationAndFormatsTimestamps() {
        // Minimum span scales down to ~250ms for long files and >= MIN_TIME_SPAN overall
        assertEquals(0.01f, TimeZoomMath.minSpanForDuration(60_000L), 0.0001f)
        assertEquals(0.125f, TimeZoomMath.minSpanForDuration(2_000L), 0.0001f)
        assertEquals(1.0f, TimeZoomMath.minSpanForDuration(100L), 0.0001f)

        // Anchored zoom at 0.25 inside [0..1] by 2x -> anchor stays at 0.25 -> [0.125..0.625]
        val (zStart, zEnd) = TimeZoomMath.zoomRange(
            startFrac = 0f,
            endFrac = 1f,
            zoomFactor = 2f,
            anchorNormalizedInView = 0.25f
        )
        assertEquals(0.125f, zStart, 0.001f)
        assertEquals(0.625f, zEnd, 0.001f)

        // Pan shifts and clamps cleanly to [0..1] while preserving span
        val (pStart, pEnd) = TimeZoomMath.panRange(zStart, zEnd, deltaFrac = 0.6f)
        assertEquals(0.5f, pStart, 0.001f)
        assertEquals(1.0f, pEnd, 0.001f)

        val (leftStart, leftEnd) = TimeZoomMath.panRange(zStart, zEnd, deltaFrac = -0.5f)
        assertEquals(0f, leftStart, 0.001f)
        assertEquals(0.5f, leftEnd, 0.001f)

        // Time label formatting with and without tenths
        assertEquals("00:05", TimeZoomMath.formatTimeMs(5_400L, showTenths = false))
        assertEquals("00:05.4", TimeZoomMath.formatTimeMs(5_400L, showTenths = true))
        assertEquals("01:02:03", TimeZoomMath.formatTimeMs(3_723_000L, showTenths = false))
    }

    @Test
    fun recordingVisualizationExtractor_extractsZoomedTimeSliceAtFullResolution() {
        val sampleRate = 48000
        val quality = AudioQuality(sampleRateHz = sampleRate)
        val totalSamples = sampleRate // 1.0 second total
        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val frac = i.toDouble() / totalSamples.toDouble()
            // Middle slice [0.25 .. 0.75] holds a loud 5000 Hz call; outer edges hold 1000 Hz tone
            val freq = if (frac in 0.25..0.75) 5000.0 else 1000.0
            val amp = if (frac in 0.25..0.75) 16000.0 else 4000.0
            val s = (kotlin.math.sin(2.0 * kotlin.math.PI * freq * i / sampleRate) * amp)
                .toInt()
                .toShort()
            pcm[i * 2] = (s.toInt() and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
        }

        val wavFile = File(tempFolder.root, "20261124_060000.wav")
        AudioSegmentWriterFactory.create(wavFile, quality, RecordingFileFormat.WAV).use { w ->
            w.writePcm(pcm, pcm.size)
        }

        val sliced = RecordingVisualizationExtractor.extract(
            file = wavFile,
            waveformBarCount = 72,
            spectrogramColumnCount = 56,
            startFraction = 0.25f,
            endFraction = 0.75f
        )
        assertNotNull(sliced)
        sliced!!
        assertEquals(0.25f, sliced.startFraction, 0.001f)
        assertEquals(0.75f, sliced.endFraction, 0.001f)
        assertEquals(72, sliced.waveformAmplitudes.size)
        assertEquals(56, sliced.spectrogramColumns.size)
        assertTrue(
            "Expected peak frequency inside [0.25..0.75] slice near 5000 Hz, got ${sliced.peakFrequencyHz}",
            sliced.peakFrequencyHz in 4700..5300
        )
    }

    @Test
    fun pcmRingBuffer_wrapsChronologicallyAndRetainsNewestTail() {
        // 10 bytes capacity aligned to 2-byte PCM samples
        val ring = PcmRingBuffer(capacityBytes = 10, frameAlignmentBytes = 2)
        assertEquals(10, ring.capacityBytes)

        // Write 6 bytes: [1, 2, 3, 4, 5, 6]
        ring.write(byteArrayOf(1, 2, 3, 4, 5, 6), 6)
        assertEquals(6, ring.bufferedBytes)

        // Write 8 bytes: [7, 8, 9, 10, 11, 12, 13, 14] -> wraps around, retains newest 10 bytes [5..14]
        ring.write(byteArrayOf(7, 8, 9, 10, 11, 12, 13, 14), 8)
        assertEquals(10, ring.bufferedBytes)

        val drained = ring.drainChronological()
        assertEquals(10, drained.size)
        assertTrue(byteArrayOf(5, 6, 7, 8, 9, 10, 11, 12, 13, 14).contentEquals(drained))
        assertEquals(0, ring.bufferedBytes)

        // Oversized chunk keeps exact newest capacityBytes tail
        ring.write(byteArrayOf(20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31), 12)
        val tailDrained = ring.drainChronological()
        assertTrue(byteArrayOf(22, 23, 24, 25, 26, 27, 28, 29, 30, 31).contentEquals(tailDrained))
    }

    @Test
    fun acousticTriggerEvaluator_respectsFrequencyBandThresholdAndNormalization() {
        // Verify normalization clamps auto-stop silence (1..30m), pre-rec (0..10s), and Nyquist bounds
        val outOfBounds = AcousticTriggerConfig(
            enabled = true,
            entireFrequencyRange = false,
            minFreqHz = 500,
            maxFreqHz = 25000,
            amplitudeThresholdDb = -80f,
            preRecordSeconds = 25,
            autoStopSilenceMinutes = 45
        ).normalizedForSampleRate(sampleRateHz = 16000) // Nyquist = 8000 Hz

        assertEquals(500, outOfBounds.minFreqHz)
        assertEquals(8000, outOfBounds.maxFreqHz)
        assertEquals(-60f, outOfBounds.amplitudeThresholdDb, 0.01f)
        assertEquals(10, outOfBounds.preRecordSeconds)
        assertEquals(30, outOfBounds.autoStopSilenceMinutes)

        val zeroSilence = AcousticTriggerConfig(autoStopSilenceMinutes = 0).normalizedForSampleRate(44100)
        assertEquals(1, zeroSilence.autoStopSilenceMinutes)

        val sampleRate = 48000
        val sampleCount = 2048

        fun generateTonePcm(freqHz: Double, amplitudeScale: Double): ByteArray {
            val out = ByteArray(sampleCount * 2)
            for (i in 0 until sampleCount) {
                val s = (kotlin.math.sin(2.0 * kotlin.math.PI * freqHz * i / sampleRate) * 32767.0 * amplitudeScale)
                    .toInt()
                    .toShort()
                out[i * 2] = (s.toInt() and 0xFF).toByte()
                out[i * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
            }
            return out
        }

        // -12 dBFS amplitude ~ 0.251 peak
        val loud3kHz = generateTonePcm(freqHz = 3000.0, amplitudeScale = 0.25)
        val loud500Hz = generateTonePcm(freqHz = 500.0, amplitudeScale = 0.25)

        val band2kTo5k = AcousticTriggerConfig(
            enabled = true,
            entireFrequencyRange = false,
            minFreqHz = 2000,
            maxFreqHz = 5000,
            amplitudeThresholdDb = -25f
        )

        val inBandResult = AcousticTriggerEvaluator.evaluate(loud3kHz, loud3kHz.size, sampleRate, band2kTo5k)
        assertTrue("3 kHz tone should trigger inside 2–5 kHz band (got ${inBandResult.bandLevelDb} dB)", inBandResult.isTriggered)
        assertTrue(inBandResult.peakFreqInBandHz in 2700..3300)

        val outOfBandResult = AcousticTriggerEvaluator.evaluate(loud500Hz, loud500Hz.size, sampleRate, band2kTo5k)
        assertFalse("500 Hz tone should NOT trigger inside 2–5 kHz band (got ${outOfBandResult.bandLevelDb} dB)", outOfBandResult.isTriggered)

        val entireSpectrum = AcousticTriggerConfig(
            enabled = true,
            entireFrequencyRange = true,
            amplitudeThresholdDb = -25f
        )
        val fullSpectrumResult = AcousticTriggerEvaluator.evaluate(loud500Hz, loud500Hz.size, sampleRate, entireSpectrum)
        assertTrue("500 Hz tone should trigger in Entire Spectrum mode", fullSpectrumResult.isTriggered)
    }

    @Test
    fun gitHubReleaseParser_normalizesReposComparesSemVerAndGatesThreeDayCooldown() {
        assertEquals(
            "sougatawolf/PocketBioacoustics",
            GitHubReleaseParser.normalizeRepoSlug("https://github.com/sougatawolf/PocketBioacoustics.git")
        )
        assertEquals(
            "sougatawolf/PocketBioacoustics",
            GitHubReleaseParser.normalizeRepoSlug("github.com/sougatawolf/PocketBioacoustics/releases")
        )
        assertEquals(
            "sougatawolf/PocketBioacoustics",
            GitHubReleaseParser.normalizeRepoSlug("  sougatawolf/PocketBioacoustics  ")
        )
        assertEquals(null, GitHubReleaseParser.normalizeRepoSlug("not-a-repo"))

        assertTrue(GitHubReleaseParser.isRemoteVersionNewer("1.0", "v1.0.1"))
        assertTrue(GitHubReleaseParser.isRemoteVersionNewer("1.2.0", "v1.10.0"))
        assertTrue(GitHubReleaseParser.isRemoteVersionNewer("1.9.9", "2.0"))
        assertFalse(GitHubReleaseParser.isRemoteVersionNewer("1.0", "v1.0"))
        assertFalse(GitHubReleaseParser.isRemoteVersionNewer("1.0.0", "v1.0.0-beta"))

        val threeDaysMs = UpdateCheckFrequency.THREE_DAYS.intervalMs
        val now = 1_750_000_000_000L
        assertTrue(GitHubReleaseParser.shouldCheckNow(UpdateCheckFrequency.THREE_DAYS, 0L, now, force = false))
        assertFalse(GitHubReleaseParser.shouldCheckNow(UpdateCheckFrequency.THREE_DAYS, now - threeDaysMs + 1000L, now, force = false))
        assertTrue(GitHubReleaseParser.shouldCheckNow(UpdateCheckFrequency.THREE_DAYS, now - threeDaysMs, now, force = false))
        assertFalse(GitHubReleaseParser.shouldCheckNow(UpdateCheckFrequency.MANUAL_ONLY, 0L, now, force = false))
        assertTrue(GitHubReleaseParser.shouldCheckNow(UpdateCheckFrequency.MANUAL_ONLY, now, now, force = true))
    }

    @Test
    fun gitHubReleaseParser_extractsApkAssetAndCategorizesFeaturesAndFixes() {
        val sampleJson = """
            {
              "tag_name": "v1.2.0",
              "name": "Field Trigger & GPS Update",
              "draft": false,
              "html_url": "https://github.com/org/app/releases/tag/v1.2.0",
              "published_at": "2026-11-26T10:00:00Z",
              "body": "## New Features\n- Added **Acoustic Trigger** with pre-recording buffer\n- Added 320 kHz bat spectrogram zoom\n\n## Bug Fixes\n- Fixed FLAC tail flush on short recordings\n- Corrected low-battery pause resume state",
              "assets": [
                {
                  "name": "app-debug.apk",
                  "browser_download_url": "https://github.com/org/app/releases/download/v1.2.0/app-debug.apk"
                },
                {
                  "name": "PocketBioacoustics-v1.2.0-release.apk",
                  "browser_download_url": "https://github.com/org/app/releases/download/v1.2.0/PocketBioacoustics-v1.2.0-release.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubReleaseParser.parseLatestReleaseJson(sampleJson)
        assertNotNull(parsed)
        parsed!!
        assertEquals("v1.2.0", parsed.tagName)
        assertEquals("1.2.0", parsed.versionName)
        assertEquals(
            "https://github.com/org/app/releases/download/v1.2.0/PocketBioacoustics-v1.2.0-release.apk",
            parsed.apkDownloadUrl
        )
        assertEquals(2, parsed.parsedNotes.features.size)
        assertTrue(parsed.parsedNotes.features[0].contains("Acoustic Trigger"))
        assertEquals(2, parsed.parsedNotes.corrections.size)
        assertTrue(parsed.parsedNotes.corrections[0].contains("FLAC tail flush"))
    }

    @Test
    fun recordingsFolderNaming_formatsDefaultAndCustomTreeLabelsCorrectly() {
        assertEquals("Recordings/PocketBioacoustics/", RecordingsFolderNaming.defaultDisplayFolder(34))
        assertEquals("Recordings/PocketBioacoustics/", RecordingsFolderNaming.defaultDisplayFolder(31))
        assertEquals("Music/PocketBioacoustics/", RecordingsFolderNaming.defaultDisplayFolder(30))
        assertEquals("PocketBioacoustics/", RecordingsFolderNaming.defaultDisplayFolder(28))

        assertEquals(
            "Recordings/PocketBioacoustics/",
            RecordingsFolderNaming.formatDisplayPath(null, null, sdkInt = 34)
        )
        assertEquals(
            "FieldSurvey2026/",
            RecordingsFolderNaming.formatDisplayPath(
                "content://com.android.externalstorage.documents/tree/primary%3AFieldSurvey2026",
                "FieldSurvey2026",
                sdkInt = 34
            )
        )
        assertEquals(
            "Recordings/PocketBioacoustics/",
            RecordingsFolderNaming.extractTreeFolderLabel(
                "content://com.android.externalstorage.documents/tree/primary%3ARecordings%2FPocketBioacoustics"
            )
        )
        assertEquals(
            "1A2B-3C4D: BioAudio/",
            RecordingsFolderNaming.extractTreeFolderLabel(
                "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3ABioAudio"
            )
        )
        assertEquals(
            "dawn_chorus_01",
            RecordingsFolderNaming.sanitizeRecordingBaseName("  dawn:chorus/01.wav  ".replace(":", "_").replace("/", "_"))
        )
        assertEquals(
            "dawn_chorus_01",
            RecordingsFolderNaming.sanitizeRecordingBaseName("dawn:chorus/01.flac")
        )
    }

    @Test
    fun microphoneDescriptorHelper_classifiesBuiltInCapsulesAndFiltersRatesPerMic() {
        // Role classification by address/product tokens
        assertEquals(
            "Main Mic (Bottom)",
            MicrophoneDescriptorHelper.classifyBuiltInRole(
                address = "bottom",
                productName = null,
                positionY = null,
                positionZ = null,
                allBuiltInYPositions = emptyList(),
                indexAmongBuiltIns = 0,
                totalBuiltIns = 2
            )
        )
        assertEquals(
            "Top / Noise-Cancelling Mic",
            MicrophoneDescriptorHelper.classifyBuiltInRole(
                address = "top_anc",
                productName = null,
                positionY = null,
                positionZ = null,
                allBuiltInYPositions = emptyList(),
                indexAmongBuiltIns = 1,
                totalBuiltIns = 2
            )
        )
        assertEquals(
            "Rear / Camera Mic",
            MicrophoneDescriptorHelper.classifyBuiltInRole(
                address = "back_mic",
                productName = null,
                positionY = null,
                positionZ = null,
                allBuiltInYPositions = emptyList(),
                indexAmongBuiltIns = 2,
                totalBuiltIns = 3
            )
        )

        // Coordinate-based fallback when addresses are opaque (e.g. "0", "1")
        val yPositions = listOf(-0.07f, 0.07f)
        assertEquals(
            "Main Mic (Bottom)",
            MicrophoneDescriptorHelper.classifyBuiltInRole(
                address = "0",
                productName = null,
                positionY = -0.07f,
                positionZ = 0f,
                allBuiltInYPositions = yPositions,
                indexAmongBuiltIns = 0,
                totalBuiltIns = 2
            )
        )
        assertEquals(
            "Top / Noise-Cancelling Mic",
            MicrophoneDescriptorHelper.classifyBuiltInRole(
                address = "1",
                productName = null,
                positionY = 0.07f,
                positionZ = 0f,
                allBuiltInYPositions = yPositions,
                indexAmongBuiltIns = 1,
                totalBuiltIns = 2
            )
        )

        // Stable key determinism & duplicate disambiguation
        assertEquals(
            "15|bottom|Pixel Mic",
            MicrophoneDescriptorHelper.buildStableKey(15, " bottom ", " Pixel Mic ", duplicateOrdinal = 0)
        )
        assertEquals(
            "15|bottom|Pixel Mic#1",
            MicrophoneDescriptorHelper.buildStableKey(15, "bottom", "Pixel Mic", duplicateOrdinal = 1)
        )

        // Per-mic sample rate gating:
        // 1) Top/NC built-in mic capped at 48 kHz excludes 96/192/320 kHz even if another USB mic is plugged in
        val topMicRates = listOf(16000, 44100, 48000)
        assertTrue(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(8000, topMicRates))
        assertTrue(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(48000, topMicRates))
        assertFalse(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(96000, topMicRates))
        assertFalse(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(192000, topMicRates))

        // 2) Bluetooth SCO mic capped at 16 kHz excludes 44.1/48/96 kHz (even when HAL reports empty or >16k)
        val btScoRates = listOf(8000, 16000)
        assertTrue(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(16000, btScoRates, AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertFalse(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(44100, btScoRates, AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertFalse(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(48000, btScoRates, AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertTrue(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(8000, emptyList(), AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertTrue(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(16000, emptyList(), AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertFalse(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(44100, emptyList(), AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertFalse(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(48000, listOf(48000), AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertTrue(MicrophoneDescriptorHelper.isBluetoothType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertTrue(MicrophoneDescriptorHelper.isBluetoothType(AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertFalse(MicrophoneDescriptorHelper.isBluetoothType(AudioDeviceInfo.TYPE_BUILTIN_MIC))

        // 3) 192 kHz USB ultrasonic mic permits up to 192 kHz and blocks 320 kHz
        val usbMicRates = listOf(44100, 48000, 96000, 192000)
        assertTrue(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(192000, usbMicRates))
        assertFalse(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(320000, usbMicRates))

        // 4) Empty reported list (AudioFlinger flexible HAL) allows candidate probing for non-BT, caps BLE at 48 kHz
        assertTrue(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(96000, emptyList()))
        assertTrue(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(48000, emptyList(), AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertFalse(MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(96000, emptyList(), AudioDeviceInfo.TYPE_BLE_HEADSET))

        // Snap quality down cleanly when switching from 192 kHz USB mic to 48 kHz built-in mic
        val builtInCaps = AudioCapabilities(
            supportedRates = listOf(8000, 12000, 16000, 24000, 44100, 48000).map { AudioQuality(it) },
            maxSampleRateHz = 48000,
            isHardwareVerified = true,
            isProbing = false
        )
        assertEquals(48000, builtInCaps.closestSupported(192000).sampleRateHz)
        assertEquals(AudioInputSource.UNPROCESSED, AudioInputSource.fromStoredName("UNPROCESSED"))
        assertEquals(AudioInputSource.MIC, AudioInputSource.fromStoredName("UNKNOWN_VALUE"))
        assertEquals("auto", MicrophoneOption.KEY_AUTO)
    }

    @Test
    fun uiTourCatalog_andNavigator_progressesBasicToAdvancedAcrossBothTabs() {
        val steps = UiTourCatalog.steps
        assertEquals(12, steps.size)
        assertEquals(TourTargetId.STUDIO_WORKFLOW_MODE, steps[0].targetId)
        assertEquals(TourTargetId.STUDIO_RECORD_BUTTON, steps[1].targetId)
        assertEquals(TourTier.BASIC, steps.first().tier)
        assertEquals(UiTourCatalog.ROUTE_STUDIO, steps.first().route)
        assertEquals(TourTargetId.ARCHIVE_INSPECTOR, steps.last().targetId)
        assertEquals(UiTourCatalog.ROUTE_ARCHIVE, steps.last().route)

        // Studio steps precede Recordings tab steps; Studio progresses strictly Basic -> Intermediate -> Advanced
        val studioTiers = steps.filter { it.route == UiTourCatalog.ROUTE_STUDIO }.map { it.tier.ordinal }
        assertEquals(studioTiers.sorted(), studioTiers)
        assertTrue(steps.any { it.route == UiTourCatalog.ROUTE_ARCHIVE })

        var state = UiTourNavigator.start()
        assertTrue(state.isActive)
        assertTrue(state.isFirstStep)
        assertFalse(state.isLastStep)
        assertEquals(0, state.currentStepIndex)

        state = UiTourNavigator.next(state)
        assertEquals(1, state.currentStepIndex)
        assertFalse(state.isFirstStep)

        state = UiTourNavigator.previous(state)
        assertEquals(0, state.currentStepIndex)

        // Advance to end and verify finishing deactivates the tour
        repeat(steps.size - 1) {
            state = UiTourNavigator.next(state)
        }
        assertTrue(state.isLastStep)
        assertTrue(state.isActive)
        state = UiTourNavigator.next(state)
        assertFalse(state.isActive)

        // Skip from middle immediately ends tour
        val mid = UiTourNavigator.next(UiTourNavigator.start())
        assertFalse(UiTourNavigator.skip(mid).isActive)
    }

    @Test
    fun batterySaverPolicy_activatesOnScreenOffOrTwoMinContinuousAndRespectsWakeWindow() {
        // 1. Idle session never activates Battery Saver
        val idleEval = BatterySaverPolicy.evaluate(
            isSessionActive = false,
            isScreenOn = false,
            continuousRecordingElapsedMs = 300_000L,
            isTemporarilyAwake = false
        )
        assertFalse(idleEval.isActive)
        assertFalse(idleEval.shouldDimUi)
        assertEquals(BatterySaverReason.NONE, idleEval.reason)

        // 2. Active recording with screen on under 2 minutes stays at full 15 Hz UI cadence
        val shortEval = BatterySaverPolicy.evaluate(
            isSessionActive = true,
            isScreenOn = true,
            continuousRecordingElapsedMs = 119_999L,
            isTemporarilyAwake = false
        )
        assertFalse(shortEval.isActive)
        assertFalse(shortEval.shouldDimUi)
        assertEquals(BatterySaverPolicy.NORMAL_UI_EMIT_INTERVAL_MS, shortEval.uiEmitIntervalMs)
        assertEquals(BatterySaverPolicy.NORMAL_BATTERY_REFRESH_INTERVAL_MS, shortEval.batteryRefreshIntervalMs)
        assertTrue(shortEval.analyzeSpectrogramEveryChunk)

        // 3. Reaches 2 minutes continuous recording with screen on -> Battery Saver + UI Dimming active
        val prolongedEval = BatterySaverPolicy.evaluate(
            isSessionActive = true,
            isScreenOn = true,
            continuousRecordingElapsedMs = BatterySaverPolicy.PROLONGED_CONTINUOUS_THRESHOLD_MS,
            isTemporarilyAwake = false
        )
        assertTrue(prolongedEval.isActive)
        assertTrue(prolongedEval.shouldDimUi)
        assertEquals(BatterySaverReason.PROLONGED_CONTINUOUS, prolongedEval.reason)
        assertEquals(BatterySaverPolicy.DIMMED_UI_EMIT_INTERVAL_MS, prolongedEval.uiEmitIntervalMs)
        assertEquals(BatterySaverPolicy.SAVER_BATTERY_REFRESH_INTERVAL_MS, prolongedEval.batteryRefreshIntervalMs)
        assertFalse(prolongedEval.analyzeSpectrogramEveryChunk)

        // 4. Tap-to-wake temporarily restores full responsiveness while screen is on
        val wokenEval = BatterySaverPolicy.evaluate(
            isSessionActive = true,
            isScreenOn = true,
            continuousRecordingElapsedMs = 180_000L,
            isTemporarilyAwake = true
        )
        assertFalse(wokenEval.isActive)
        assertFalse(wokenEval.shouldDimUi)
        assertEquals(BatterySaverPolicy.NORMAL_UI_EMIT_INTERVAL_MS, wokenEval.uiEmitIntervalMs)
        assertTrue(wokenEval.analyzeSpectrogramEveryChunk)

        // 5. Screen off engages Battery Saver immediately even at 0 ms and overrides tap-to-wake
        val screenOffEval = BatterySaverPolicy.evaluate(
            isSessionActive = true,
            isScreenOn = false,
            continuousRecordingElapsedMs = 0L,
            isTemporarilyAwake = true
        )
        assertTrue(screenOffEval.isActive)
        assertFalse(screenOffEval.shouldDimUi)
        assertEquals(BatterySaverReason.SCREEN_OFF, screenOffEval.reason)
        assertEquals(BatterySaverPolicy.SCREEN_OFF_UI_EMIT_INTERVAL_MS, screenOffEval.uiEmitIntervalMs)
        assertEquals(BatterySaverPolicy.SAVER_BATTERY_REFRESH_INTERVAL_MS, screenOffEval.batteryRefreshIntervalMs)
        assertFalse(screenOffEval.analyzeSpectrogramEveryChunk)

        // 6. Paused prolonged recording keeps throttling active without dimming foreground controls
        val pausedEval = BatterySaverPolicy.evaluate(
            isSessionActive = true,
            isScreenOn = true,
            continuousRecordingElapsedMs = 180_000L,
            isTemporarilyAwake = false,
            isPaused = true
        )
        assertTrue(pausedEval.isActive)
        assertFalse(pausedEval.shouldDimUi)
    }

    @Test
    fun recordingSchedule_futureStartDateGatesWindowAndComputesCountdown() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 10, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val futureStartCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }

        // 1. ALWAYS mode with future start date stays inactive until the exact timestamp
        val alwaysFuture = RecordingSchedule(
            mode = ScheduleMode.ALWAYS,
            scheduledStartEpochMs = futureStartCal.timeInMillis
        )
        assertTrue(alwaysFuture.hasFutureStart(nowCal.timeInMillis))
        assertFalse(alwaysFuture.isActiveAt(nowCal))
        assertEquals(futureStartCal.timeInMillis, alwaysFuture.nextEffectiveStartEpochMs(nowCal))
        assertEquals(3L * 24L * 3600_000L, alwaysFuture.millisUntilNextWindow(nowCal))
        assertEquals("3d 00h", RecordingSchedule.formatCountdownCompact(alwaysFuture.millisUntilNextWindow(nowCal)))

        val atTargetCal = Calendar.getInstance().apply {
            timeInMillis = futureStartCal.timeInMillis
        }
        assertTrue(alwaysFuture.isActiveAt(atTargetCal))
        assertEquals(0L, alwaysFuture.millisUntilNextWindow(atTargetCal))

        // 2. DAY_ONLY mode (6 AM - 6 PM) with future start at 1:00 AM waits until 6:00 AM on that future date
        val futureEarlyMorningCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 1, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val expectedDayStartCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 6, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayOnlyFuture = RecordingSchedule(
            mode = ScheduleMode.DAY_ONLY,
            dayStartMinuteOfDay = 6 * 60,
            dayEndMinuteOfDay = 18 * 60,
            scheduledStartEpochMs = futureEarlyMorningCal.timeInMillis
        )
        assertFalse(dayOnlyFuture.isActiveAt(nowCal))
        assertEquals(expectedDayStartCal.timeInMillis, dayOnlyFuture.nextEffectiveStartEpochMs(nowCal))
        assertEquals(6 * 60, dayOnlyFuture.nextWindowStartMinute(nowCal))
        assertEquals("2d 20h", RecordingSchedule.formatCountdownCompact(dayOnlyFuture.millisUntilNextWindow(nowCal)))
    }

    @Test
    fun batteryPowerEstimator_airplaneModeReducesDrainAndExtendsRuntime() {
        val snapshot = BatterySnapshot(
            levelPercent = 80,
            isCharging = false,
            chargeCounterMah = 3600 // 4500 mAh inferred
        )
        val radiosOnEstimate = BatteryPowerEstimator.estimate(
            snapshot = snapshot,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = AudioQuality.CD_44K.sampleRateHz,
            schedule = RecordingSchedule(),
            airplaneModeActive = false
        )
        val airplaneEstimate = BatteryPowerEstimator.estimate(
            snapshot = snapshot,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = AudioQuality.CD_44K.sampleRateHz,
            schedule = RecordingSchedule(),
            airplaneModeActive = true
        )

        assertFalse(radiosOnEstimate.airplaneModeActive)
        assertEquals(0, radiosOnEstimate.airplaneModeSavedMa)
        assertTrue(airplaneEstimate.airplaneModeActive)
        assertEquals(
            BatteryPowerEstimator.AIRPLANE_MODE_RADIO_SAVINGS_MA.toInt(),
            airplaneEstimate.airplaneModeSavedMa
        )
        assertTrue(airplaneEstimate.estimatedAverageCurrentMa < radiosOnEstimate.estimatedAverageCurrentMa)
        assertTrue(airplaneEstimate.estimatedDrainPercentPerHour < radiosOnEstimate.estimatedDrainPercentPerHour)
        assertTrue(airplaneEstimate.estimatedMinutesRemaining > radiosOnEstimate.estimatedMinutesRemaining)
    }

    @Test
    fun batteryDrainCalibrator_learnsStandbyBackgroundAndActiveSeparately() {
        val calibrator = BatteryDrainCalibrator()
        var t = 1_000_000L

        // 1. Charging samples are ignored and never pollute learned drain
        val chargingSnap = BatterySnapshot(
            levelPercent = 60,
            isCharging = true,
            chargeCounterMah = 2700,
            instantaneousCurrentMa = 900
        )
        var profile = calibrator.recordSample(
            elapsedMs = t,
            snapshot = chargingSnap,
            bucket = BatteryDrainBucket.IDLE_BACKGROUND,
            expectedModelMa = 26.0,
            isAirplaneModeOn = false
        )
        t += 600_000L
        profile = calibrator.recordSample(
            elapsedMs = t,
            snapshot = chargingSnap.copy(chargeCounterMah = 2850),
            bucket = BatteryDrainBucket.IDLE_BACKGROUND,
            expectedModelMa = 26.0,
            isAirplaneModeOn = false
        )
        assertFalse(profile.hasAnyCalibration)

        // 2. Learn STANDBY_WAIT drain (10 min losing 10 mAh => 60 mA measured standby)
        calibrator.recordSample(
            elapsedMs = t,
            snapshot = BatterySnapshot(levelPercent = 80, isCharging = false, chargeCounterMah = 3600),
            bucket = BatteryDrainBucket.STANDBY_WAIT,
            expectedModelMa = 26.0,
            isAirplaneModeOn = false
        )
        t += 600_000L // 10 minutes
        profile = calibrator.recordSample(
            elapsedMs = t,
            snapshot = BatterySnapshot(levelPercent = 80, isCharging = false, chargeCounterMah = 3590),
            bucket = BatteryDrainBucket.STANDBY_WAIT,
            expectedModelMa = 26.0,
            isAirplaneModeOn = false
        )
        assertTrue(profile.hasAnyCalibration)
        assertEquals(10.0, profile.standbyObservedMinutes, 0.01)
        assertNotNull(profile.calibratedStandbyMa)
        assertTrue(profile.calibratedStandbyMa!! in 55.0..65.0)
        assertEquals(0.0, profile.backgroundObservedMinutes, 0.001)
        assertEquals(0.0, profile.activeObservedMinutes, 0.001)

        // 3. Bucket change to IDLE_BACKGROUND re-anchors cleanly without cross-bucket distortion
        calibrator.recordSample(
            elapsedMs = t,
            snapshot = BatterySnapshot(levelPercent = 80, isCharging = false, chargeCounterMah = 3590),
            bucket = BatteryDrainBucket.IDLE_BACKGROUND,
            expectedModelMa = 26.0,
            isAirplaneModeOn = false
        )
        t += 300_000L // 5 minutes losing 5 mAh => 60 mA vs 26 mA expected => +34 mA background offset
        profile = calibrator.recordSample(
            elapsedMs = t,
            snapshot = BatterySnapshot(levelPercent = 79, isCharging = false, chargeCounterMah = 3585),
            bucket = BatteryDrainBucket.IDLE_BACKGROUND,
            expectedModelMa = 26.0,
            isAirplaneModeOn = false
        )
        assertEquals(5.0, profile.backgroundObservedMinutes, 0.01)
        assertNotNull(profile.calibratedBackgroundOffsetMa)
        assertTrue(profile.calibratedBackgroundOffsetMa!! in 25.0..40.0)

        // 4. Active recording bucket learns active offset separately
        calibrator.recordSample(
            elapsedMs = t,
            snapshot = BatterySnapshot(levelPercent = 79, isCharging = false, chargeCounterMah = 3585),
            bucket = BatteryDrainBucket.ACTIVE_RECORDING,
            expectedModelMa = 131.0,
            isAirplaneModeOn = false
        )
        t += 300_000L // 5 minutes losing 15 mAh => 180 mA vs 131 mA expected => +49 mA active offset
        profile = calibrator.recordSample(
            elapsedMs = t,
            snapshot = BatterySnapshot(levelPercent = 79, isCharging = false, chargeCounterMah = 3570),
            bucket = BatteryDrainBucket.ACTIVE_RECORDING,
            expectedModelMa = 131.0,
            isAirplaneModeOn = false
        )
        assertEquals(5.0, profile.activeObservedMinutes, 0.01)
        assertNotNull(profile.calibratedActiveOffsetMa)
        assertTrue(profile.calibratedActiveOffsetMa!! in 40.0..58.0)

        // 5. Airplane mode toggle re-anchors safely and normalizes back to radios-on equivalent
        calibrator.recordSample(
            elapsedMs = t,
            snapshot = BatterySnapshot(levelPercent = 79, isCharging = false, chargeCounterMah = 3570),
            bucket = BatteryDrainBucket.STANDBY_WAIT,
            expectedModelMa = 8.0,
            isAirplaneModeOn = true
        )
        t += 600_000L // 10 min losing 7 mAh => 42 mA measured + 18 mA norm = 60 mA standby
        val afterAirplane = calibrator.recordSample(
            elapsedMs = t,
            snapshot = BatterySnapshot(levelPercent = 79, isCharging = false, chargeCounterMah = 3563),
            bucket = BatteryDrainBucket.STANDBY_WAIT,
            expectedModelMa = 8.0,
            isAirplaneModeOn = true
        )
        assertEquals(20.0, afterAirplane.standbyObservedMinutes, 0.01)
        assertTrue(afterAirplane.calibratedStandbyMa!! in 55.0..65.0)
    }

    @Test
    fun batteryPowerEstimator_blendsCalibratedBackgroundAndStandbyDrain() {
        val snapshot = BatterySnapshot(
            levelPercent = 80,
            isCharging = false,
            chargeCounterMah = 3600 // 4500 mAh
        )
        val uncalibrated = BatteryPowerEstimator.estimate(
            snapshot = snapshot,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = AudioQuality.CD_44K.sampleRateHz,
            schedule = RecordingSchedule(),
            airplaneModeActive = false,
            calibration = BatteryCalibrationProfile()
        )
        val defaultOverload = BatteryPowerEstimator.estimate(
            snapshot = snapshot,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = AudioQuality.CD_44K.sampleRateHz,
            schedule = RecordingSchedule(),
            airplaneModeActive = false
        )
        assertEquals(defaultOverload.estimatedMinutesRemaining, uncalibrated.estimatedMinutesRemaining)
        assertEquals(defaultOverload.estimatedAverageCurrentMa, uncalibrated.estimatedAverageCurrentMa)

        val heavyDeviceCalibration = BatteryCalibrationProfile(
            calibratedStandbyMa = 58.0,
            standbyObservedMinutes = 20.0,
            calibratedBackgroundOffsetMa = 32.0,
            backgroundObservedMinutes = 10.0,
            calibratedActiveOffsetMa = 28.0,
            activeObservedMinutes = 15.0,
            learnedCapacityMah = 4500
        )
        val calibratedRadiosOn = BatteryPowerEstimator.estimate(
            snapshot = snapshot,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = AudioQuality.CD_44K.sampleRateHz,
            schedule = RecordingSchedule(),
            airplaneModeActive = false,
            calibration = heavyDeviceCalibration
        )
        val calibratedAirplaneOn = BatteryPowerEstimator.estimate(
            snapshot = snapshot,
            protectionEnabled = true,
            thresholdPercent = 15,
            recordingDurationSeconds = 300,
            intervalSeconds = 1800,
            continuousNoGap = false,
            sampleRateHz = AudioQuality.CD_44K.sampleRateHz,
            schedule = RecordingSchedule(),
            airplaneModeActive = true,
            calibration = heavyDeviceCalibration
        )

        assertTrue(calibratedRadiosOn.estimatedAverageCurrentMa > uncalibrated.estimatedAverageCurrentMa + 15)
        assertTrue(calibratedRadiosOn.estimatedDrainPercentPerHour > uncalibrated.estimatedDrainPercentPerHour)
        assertTrue(calibratedRadiosOn.estimatedMinutesRemaining < uncalibrated.estimatedMinutesRemaining)
        assertTrue(calibratedAirplaneOn.estimatedAverageCurrentMa < calibratedRadiosOn.estimatedAverageCurrentMa)
        assertTrue(calibratedAirplaneOn.estimatedMinutesRemaining > calibratedRadiosOn.estimatedMinutesRemaining)
    }

    @Test
    fun acousticTriggerConfig_handlesOffPreRecOnlyAndTriggerModes() {
        val base = AcousticTriggerConfig(preRecordSeconds = 0)
        assertEquals(CaptureTriggerMode.OFF, base.effectiveMode)
        assertFalse(base.isArmedBufferMode)

        // Switching to PRE_RECORD_ONLY clamps 0s lookback up to a usable pre-record buffer (>= 2s)
        val preRecOnly = base.withMode(CaptureTriggerMode.PRE_RECORD_ONLY).normalizedForSampleRate(48000)
        assertEquals(CaptureTriggerMode.PRE_RECORD_ONLY, preRecOnly.effectiveMode)
        assertFalse(preRecOnly.enabled)
        assertTrue(preRecOnly.preRecordOnly)
        assertTrue(preRecOnly.isArmedBufferMode)
        assertTrue(preRecOnly.preRecordSeconds >= AcousticTriggerConfig.MIN_PRE_RECORD_ONLY_SECONDS)

        // Switching to ACOUSTIC_TRIGGER enables frequency/threshold trigger and clears preRecordOnly flag
        val triggerMode = preRecOnly.withMode(CaptureTriggerMode.ACOUSTIC_TRIGGER).normalizedForSampleRate(48000)
        assertEquals(CaptureTriggerMode.ACOUSTIC_TRIGGER, triggerMode.effectiveMode)
        assertTrue(triggerMode.enabled)
        assertFalse(triggerMode.preRecordOnly)
        assertTrue(triggerMode.isArmedBufferMode)

        // Switching back to OFF clears both flags
        val offMode = triggerMode.withMode(CaptureTriggerMode.OFF)
        assertEquals(CaptureTriggerMode.OFF, offMode.effectiveMode)
        assertFalse(offMode.enabled)
        assertFalse(offMode.preRecordOnly)
        assertFalse(offMode.isArmedBufferMode)
    }

    @Test
    fun recorderSettings_handheldModeBypassesIntervalAndScheduleWhilePreservingValues() {
        val savedSchedule = RecordingSchedule(
            mode = ScheduleMode.DAY_ONLY,
            dayStartMinuteOfDay = 6 * 60,
            dayEndMinuteOfDay = 18 * 60
        )
        val fieldSettings = RecorderSettings(
            workflowMode = CaptureWorkflowMode.FIELD_ARU,
            intervalSeconds = 1800,
            recordingDurationSeconds = 300,
            continuousNoGap = false,
            schedule = savedSchedule
        )
        assertEquals("Field / Schedule (ARU)", CaptureWorkflowMode.FIELD_ARU.label)
        assertFalse(fieldSettings.effectiveContinuousNoGap)
        assertEquals(ScheduleMode.DAY_ONLY, fieldSettings.effectiveSchedule.mode)
        assertEquals(2100, fieldSettings.totalCycleSeconds)

        val handheldSettings = fieldSettings.copy(workflowMode = CaptureWorkflowMode.HANDHELD)
        assertTrue(handheldSettings.effectiveContinuousNoGap)
        assertEquals(ScheduleMode.ALWAYS, handheldSettings.effectiveSchedule.mode)
        assertEquals(300, handheldSettings.totalCycleSeconds)
        // Stored Field / ARU settings remain intact for switching back
        assertEquals(1800, handheldSettings.intervalSeconds)
        assertEquals(ScheduleMode.DAY_ONLY, handheldSettings.schedule.mode)

        // Switching back restores exact Field / Schedule (ARU) settings
        val restoredField = handheldSettings.copy(workflowMode = CaptureWorkflowMode.FIELD_ARU)
        assertFalse(restoredField.effectiveContinuousNoGap)
        assertEquals(ScheduleMode.DAY_ONLY, restoredField.effectiveSchedule.mode)
        assertEquals(2100, restoredField.totalCycleSeconds)
    }

    @Test
    fun uiTourCatalog_filtersIntervalAndScheduleInHandheldMode() {
        val fieldSteps = UiTourCatalog.stepsForWorkflow(CaptureWorkflowMode.FIELD_ARU)
        val handheldSteps = UiTourCatalog.stepsForWorkflow(CaptureWorkflowMode.HANDHELD)

        assertEquals(UiTourCatalog.steps.size, fieldSteps.size)
        assertTrue(fieldSteps.any { it.targetId == TourTargetId.STUDIO_INTERVAL })
        assertTrue(fieldSteps.any { it.targetId == TourTargetId.STUDIO_SCHEDULE })

        assertEquals(UiTourCatalog.steps.size - 2, handheldSteps.size)
        assertEquals(TourTargetId.STUDIO_WORKFLOW_MODE, handheldSteps[0].targetId)
        assertEquals(TourTargetId.STUDIO_RECORD_BUTTON, handheldSteps[1].targetId)
        assertFalse(handheldSteps.any { it.targetId == TourTargetId.STUDIO_INTERVAL })
        assertFalse(handheldSteps.any { it.targetId == TourTargetId.STUDIO_SCHEDULE })
        assertTrue(handheldSteps.any { it.targetId == TourTargetId.STUDIO_TRIGGER })
    }

    @Test
    fun flacCrcLookupTables_matchBitwiseReferenceAndRoundTripPcm() {
        fun referenceCrc8(data: ByteArray, length: Int): Int {
            var crc = 0
            for (i in 0 until length) {
                crc = crc xor (data[i].toInt() and 0xFF)
                for (b in 0 until 8) {
                    crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
                }
            }
            return crc
        }

        fun referenceCrc16(data: ByteArray, length: Int): Int {
            var crc = 0
            for (i in 0 until length) {
                crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
                for (b in 0 until 8) {
                    crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x8005) and 0xFFFF else (crc shl 1) and 0xFFFF
                }
            }
            return crc
        }

        val rng = java.util.Random(42L)
        val payloads = listOf(
            ByteArray(0),
            ByteArray(1) { 0xFF.toByte() },
            ByteArray(17) { it.toByte() },
            ByteArray(513) { rng.nextInt(256).toByte() },
            ByteArray(4096) { rng.nextInt(256).toByte() }
        )
        for (payload in payloads) {
            assertEquals(referenceCrc8(payload, payload.size), FlacFormat.computeCrc8(payload, payload.size))
            assertEquals(referenceCrc16(payload, payload.size), FlacFormat.computeCrc16(payload, payload.size))
        }

        // Verify FlacFileWriter (using LUT CRC + DirectByteBuffer + batched unary) round-trips losslessly
        val flacFile = File(tempFolder.root, "lut_roundtrip.flac")
        val quality = AudioQuality.CD_44K
        val totalSamples = FlacFormat.BLOCK_SIZE * 2 + 373 // exercises full frames + partial last frame + Rice unary
        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val s = ((kotlin.math.sin(2.0 * Math.PI * 1000.0 * i / quality.sampleRateHz) * 18000.0) +
                (rng.nextInt(121) - 60)).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }

        val writer = FlacFileWriter(flacFile, quality)
        writer.writePcm(pcm, pcm.size)
        writer.close()

        val decoded = FlacFormat.decodeToLittleEndianPcm(flacFile)
        assertNotNull(decoded)
        assertEquals(pcm.size, decoded!!.pcmLittleEndian.size)
        assertTrue(pcm.contentEquals(decoded.pcmLittleEndian))
    }

    @Test
    fun spectrogramAnalyzer_scratchPrecomputedRmsAndTailSpectrumMatchUncached() {
        val sampleRate = 48000
        val totalSamples = 2048
        val pcm = ByteArray(totalSamples * 2)
        var sumSq = 0.0
        for (i in 0 until totalSamples) {
            val sampleFloat = 0.55 * kotlin.math.sin(2.0 * Math.PI * 3000.0 * i / sampleRate) +
                0.15 * kotlin.math.sin(2.0 * Math.PI * 750.0 * i / sampleRate)
            val s = (sampleFloat * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            val norm = s.toDouble() / 32768.0
            sumSq += norm * norm
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        val rmsDb = (20.0 * kotlin.math.log10(kotlin.math.sqrt(sumSq / totalSamples))).toFloat().coerceIn(-60f, 0f)

        val scratch = SpectrogramScratch()
        val uncachedChunk = SpectrogramAnalyzer.analyzePcmChunk(pcm, pcm.size, sampleRate)
        val scratchChunk = SpectrogramAnalyzer.analyzePcmChunk(pcm, pcm.size, sampleRate, scratch = scratch)
        assertEquals(uncachedChunk.peakFrequencyHz, scratchChunk.peakFrequencyHz)
        assertEquals(uncachedChunk.bins.size, scratchChunk.bins.size)
        for (i in uncachedChunk.bins.indices) {
            assertEquals(uncachedChunk.bins[i], scratchChunk.bins[i], 1e-6f)
        }

        val bandBaseline = SpectrogramAnalyzer.analyzeBandPeakDb(
            pcmBytes = pcm,
            lengthBytes = pcm.size,
            sampleRateHz = sampleRate,
            minFreqHz = 2000,
            maxFreqHz = 4500,
            entireBand = false
        )
        val bandWithScratch = SpectrogramAnalyzer.analyzeBandPeakDb(
            pcmBytes = pcm,
            lengthBytes = pcm.size,
            sampleRateHz = sampleRate,
            minFreqHz = 2000,
            maxFreqHz = 4500,
            entireBand = false,
            precomputedFullRmsDb = rmsDb,
            scratch = scratch,
            captureTailSpectrum = true
        )
        assertEquals(bandBaseline.levelDb, bandWithScratch.levelDb, 1e-5f)
        assertEquals(bandBaseline.peakFreqHz, bandWithScratch.peakFreqHz)
        val tail = requireNotNull(bandWithScratch.tailSpectrum)
        assertEquals(uncachedChunk.peakFrequencyHz, tail.peakFrequencyHz)
        for (i in uncachedChunk.bins.indices) {
            assertEquals(uncachedChunk.bins[i], tail.bins[i], 1e-6f)
        }

        val fullBaseline = SpectrogramAnalyzer.analyzeBandPeakDb(
            pcmBytes = pcm,
            lengthBytes = pcm.size,
            sampleRateHz = sampleRate,
            minFreqHz = 0,
            maxFreqHz = sampleRate / 2,
            entireBand = true
        )
        val fullPrecomputed = SpectrogramAnalyzer.analyzeBandPeakDb(
            pcmBytes = pcm,
            lengthBytes = pcm.size,
            sampleRateHz = sampleRate,
            minFreqHz = 0,
            maxFreqHz = sampleRate / 2,
            entireBand = true,
            precomputedFullRmsDb = rmsDb,
            scratch = scratch,
            captureTailSpectrum = true
        )
        assertEquals(fullBaseline.levelDb, fullPrecomputed.levelDb, 1e-5f)
        assertEquals(fullBaseline.peakFreqHz, fullPrecomputed.peakFreqHz)
        assertNotNull(fullPrecomputed.tailSpectrum)
    }

    @Test
    fun visualizationExtractor_clearDecodedCacheReleasesMemoryAndReExtractsCleanly() {
        RecordingVisualizationExtractor.clearDecodedCache()
        assertFalse(RecordingVisualizationExtractor.hasCachedDecodedAudioForTest())

        val flacFile = File(tempFolder.root, "cache_eviction.flac")
        val quality = AudioQuality.CD_44K
        val totalSamples = 4096
        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val s = (kotlin.math.sin(2.0 * Math.PI * 1500.0 * i / quality.sampleRateHz) * 16000.0).toInt()
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        val writer = FlacFileWriter(flacFile, quality)
        writer.writePcm(pcm, pcm.size)
        writer.close()

        val first = RecordingVisualizationExtractor.extract(flacFile, waveformBarCount = 24, spectrogramColumnCount = 16)
        assertNotNull(first)
        assertTrue(RecordingVisualizationExtractor.hasCachedDecodedAudioForTest())

        RecordingVisualizationExtractor.clearDecodedCache()
        assertFalse(RecordingVisualizationExtractor.hasCachedDecodedAudioForTest())

        val second = RecordingVisualizationExtractor.extract(flacFile, waveformBarCount = 24, spectrogramColumnCount = 16)
        assertNotNull(second)
        assertTrue(RecordingVisualizationExtractor.hasCachedDecodedAudioForTest())
        assertEquals(first!!.peakFrequencyHz, second!!.peakFrequencyHz)
        assertEquals(first.waveformAmplitudes, second.waveformAmplitudes)

        RecordingVisualizationExtractor.clearDecodedCache()
        assertFalse(RecordingVisualizationExtractor.hasCachedDecodedAudioForTest())
    }

    @Test
    fun versionAndDisplayCadence_reflectV13OptimizationTargets() {
        assertEquals(67L, BatterySaverPolicy.NORMAL_UI_EMIT_INTERVAL_MS)
        assertEquals(4, BuildConfig.VERSION_CODE)
        assertEquals("1.3", BuildConfig.VERSION_NAME)
    }

    @Test
    fun airplaneModeTip_suppressedInHandheldModeAndShownInFieldAruWhenRadiosOn() {
        assertFalse(
            shouldShowAirplaneModeTipOnSessionStart(
                workflowMode = CaptureWorkflowMode.HANDHELD,
                isTourActive = false,
                isAirplaneModeOn = false,
                isBluetoothMic = false
            )
        )
        assertTrue(
            shouldShowAirplaneModeTipOnSessionStart(
                workflowMode = CaptureWorkflowMode.FIELD_ARU,
                isTourActive = false,
                isAirplaneModeOn = false,
                isBluetoothMic = false
            )
        )
        assertFalse(
            shouldShowAirplaneModeTipOnSessionStart(
                workflowMode = CaptureWorkflowMode.FIELD_ARU,
                isTourActive = false,
                isAirplaneModeOn = true,
                isBluetoothMic = false
            )
        )
        assertFalse(
            shouldShowAirplaneModeTipOnSessionStart(
                workflowMode = CaptureWorkflowMode.FIELD_ARU,
                isTourActive = false,
                isAirplaneModeOn = false,
                isBluetoothMic = true
            )
        )
    }

    @Test
    fun formatters_sampleRateKhzAndArchiveWideBreakpoint() {
        assertEquals("8 kHz", Formatters.formatSampleRateKhz(8000))
        assertEquals("11.025 kHz", Formatters.formatSampleRateKhz(11025))
        assertEquals("12 kHz", Formatters.formatSampleRateKhz(12000))
        assertEquals("16 kHz", Formatters.formatSampleRateKhz(16000))
        assertEquals("22.05 kHz", Formatters.formatSampleRateKhz(22050))
        assertEquals("44.1 kHz", Formatters.formatSampleRateKhz(44100))
        assertEquals("48 kHz", Formatters.formatSampleRateKhz(48000))
        assertEquals("96 kHz", Formatters.formatSampleRateKhz(96000))
        assertEquals("192 kHz", Formatters.formatSampleRateKhz(192000))
        assertEquals("320 kHz", Formatters.formatSampleRateKhz(320000))
        assertEquals("--", Formatters.formatSampleRateKhz(0))

        assertFalse(isWideArchiveLayout(360f))
        assertFalse(isWideArchiveLayout(519.9f))
        assertTrue(isWideArchiveLayout(520f))
        assertTrue(isWideArchiveLayout(840f))
    }

    @Test
    fun handheldArmedStandby_keepsCenterRecordButtonAndShowsStopBesidePause() {
        val armedPreRecordHandheld = RecordingState(
            status = RecordingStatus.ARMED_PRE_RECORD,
            workflowMode = CaptureWorkflowMode.HANDHELD,
            triggerConfig = AcousticTriggerConfig(preRecordOnly = true, preRecordSeconds = 5)
        )
        assertTrue(isHandheldArmedStandby(armedPreRecordHandheld))
        assertTrue(shouldShowStopBesidePause(armedPreRecordHandheld))

        val armedTriggerHandheld = RecordingState(
            status = RecordingStatus.ARMED_TRIGGER,
            workflowMode = CaptureWorkflowMode.HANDHELD,
            triggerConfig = AcousticTriggerConfig(enabled = true, preRecordSeconds = 5)
        )
        assertTrue(isHandheldArmedStandby(armedTriggerHandheld))
        assertTrue(shouldShowStopBesidePause(armedTriggerHandheld))

        // Once actively recording with pre-record on, center transitions back while Stop beside Pause remains available
        val activeRecordingHandheld = armedPreRecordHandheld.copy(status = RecordingStatus.RECORDING)
        assertFalse(isHandheldArmedStandby(activeRecordingHandheld))
        assertTrue(shouldShowStopBesidePause(activeRecordingHandheld))

        // Standard Handheld recording without pre-record/trigger does not show duplicate Stop beside Pause
        val plainRecordingHandheld = RecordingState(
            status = RecordingStatus.RECORDING,
            workflowMode = CaptureWorkflowMode.HANDHELD
        )
        assertFalse(isHandheldArmedStandby(plainRecordingHandheld))
        assertFalse(shouldShowStopBesidePause(plainRecordingHandheld))

        // Field / ARU standby keeps center Stop button rather than Handheld double-press mode
        val armedFieldAru = armedPreRecordHandheld.copy(workflowMode = CaptureWorkflowMode.FIELD_ARU)
        assertFalse(isHandheldArmedStandby(armedFieldAru))
        assertFalse(shouldShowStopBesidePause(armedFieldAru))
    }

    @Test
    fun handheldRecordingDuration_enforcesOneMinuteMinimumAndFragmentWarning() {
        assertEquals(30, RecorderSettings.MIN_RECORDING_DURATION_SECONDS)
        assertEquals(60, RecorderSettings.MIN_HANDHELD_RECORDING_DURATION_SECONDS)
        assertEquals(60, RecorderSettings.minRecordingDurationSecondsFor(CaptureWorkflowMode.HANDHELD))
        assertEquals(30, RecorderSettings.minRecordingDurationSecondsFor(CaptureWorkflowMode.FIELD_ARU))

        // 30s setting clamps up to 60s (1 min) in Handheld while preserving 30s if returned to Field ARU
        val thirtySecHandheld = RecorderSettings(
            recordingDurationSeconds = 30,
            workflowMode = CaptureWorkflowMode.HANDHELD
        )
        assertEquals(60, thirtySecHandheld.effectiveRecordingDurationSeconds)
        assertEquals(60, thirtySecHandheld.totalCycleSeconds)
        assertEquals(
            30,
            thirtySecHandheld.copy(workflowMode = CaptureWorkflowMode.FIELD_ARU).effectiveRecordingDurationSeconds
        )

        // Handheld slider mapping stays within [60..3600] with exact preset round-trips
        assertEquals(60, Formatters.durationSliderFractionToSeconds(0f, minSeconds = 60))
        assertEquals(3600, Formatters.durationSliderFractionToSeconds(1f, minSeconds = 60))
        listOf(60, 120, 300, 900, 1800, 3600).forEach { seconds ->
            val fraction = Formatters.durationSecondsToSliderFraction(seconds, minSeconds = 60)
            val roundTrip = Formatters.durationSliderFractionToSeconds(fraction, minSeconds = 60)
            assertEquals("Handheld slider round-trip failed for $seconds", seconds, roundTrip)
        }

        // Handheld fragment warning banner text clamps below 60s to 1 min and reflects selected fragment size
        val minWarning = buildHandheldFragmentWarningText(30)
        assertTrue(minWarning.contains("Minimum duration 1 min"))
        assertTrue(minWarning.contains("1 min fragments"))
        val fiveMinWarning = buildHandheldFragmentWarningText(300)
        assertTrue(fiveMinWarning.contains("Minimum duration 1 min"))
        assertTrue(fiveMinWarning.contains("5 min fragments"))
    }

    @Test
    fun handheldRecordingDuration_defaultsToOffAndSupportsCustomToggle() {
        val defaultSettings = RecorderSettings()
        assertFalse(defaultSettings.handheldRecordingDurationEnabled)
        assertTrue(defaultSettings.isRecordingDurationLimited)

        val handheldDefault = defaultSettings.copy(workflowMode = CaptureWorkflowMode.HANDHELD)
        assertFalse(handheldDefault.handheldRecordingDurationEnabled)
        assertFalse(handheldDefault.isRecordingDurationLimited)

        val handheldCustom = handheldDefault.copy(handheldRecordingDurationEnabled = true)
        assertTrue(handheldCustom.isRecordingDurationLimited)

        val unlimitedState = RecordingState(
            status = RecordingStatus.RECORDING,
            workflowMode = CaptureWorkflowMode.HANDHELD,
            handheldRecordingDurationEnabled = false,
            currentSegmentElapsedMs = 90_000L,
            targetRecordingDurationSeconds = 300
        )
        assertFalse(unlimitedState.isRecordingDurationLimited)
        assertEquals(0f, unlimitedState.segmentProgress, 0.0001f)
        assertEquals(0L, unlimitedState.remainingSegmentMs)

        val customState = unlimitedState.copy(handheldRecordingDurationEnabled = true)
        assertTrue(customState.isRecordingDurationLimited)
        assertEquals(0.3f, customState.segmentProgress, 0.0001f)
        assertEquals(210_000L, customState.remainingSegmentMs)

        val fieldAruState = unlimitedState.copy(workflowMode = CaptureWorkflowMode.FIELD_ARU)
        assertTrue(fieldAruState.isRecordingDurationLimited)
        assertEquals(0.3f, fieldAruState.segmentProgress, 0.0001f)
    }

    @Test
    fun provenanceSignature_embedsAndDetectsAcrossAllFourFormatsAndLegacyPaths() {
        val quality = AudioQuality(sampleRateHz = 48000)
        val totalSamples = 2048
        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val s = (kotlin.math.sin(2.0 * Math.PI * 1800.0 * i / quality.sampleRateHz) * 14000.0)
                .toInt()
                .toShort()
            pcm[i * 2] = (s.toInt() and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
        }

        // Rename files away from timestamp pattern so detection relies purely on embedded container metadata
        RecordingFileFormat.entries.forEach { format ->
            val taggedFile = File(tempFolder.root, "custom_renamed_bird.${format.extension}")
            AudioSegmentWriterFactory.create(taggedFile, quality, format).use { w ->
                w.writePcm(pcm, pcm.size)
            }
            val parsed = AudioMetadataParser.parse(taggedFile)
            assertNotNull("Expected metadata for ${format.name}", parsed)
            parsed!!
            assertEquals(format, parsed.format)
            assertEquals(48000, parsed.sampleRateHz)
            assertTrue("Expected createdByApp=true for ${format.name}", parsed.createdByApp)
            assertTrue(
                RecordingsFolderNaming.isCreatedByPocketBioacoustics(
                    meta = parsed,
                    baseName = "custom_renamed_bird",
                    folderOrRelativePath = "ExternalDownloads"
                )
            )
            // Verify visualizer still decodes tagged files cleanly across all 4 formats
            val viz = RecordingVisualizationExtractor.extract(taggedFile, waveformBarCount = 24, spectrogramColumnCount = 16)
            assertNotNull("Expected visualization for tagged ${format.name}", viz)
        }

        // Synthetic raw WAV without PocketBioacoustics INFO chunk -> createdByApp=false
        val rawWavFile = File(tempFolder.root, "external_mic_capture.wav")
        rawWavFile.outputStream().use { out ->
            out.write(
                WavHeader.createHeader(
                    sampleRateHz = 48000,
                    channels = 1,
                    bitsPerSample = 16,
                    dataBytes = pcm.size.toLong()
                )
            )
            out.write(pcm)
        }
        val rawMeta = AudioMetadataParser.parse(rawWavFile)
        assertNotNull(rawMeta)
        assertFalse(rawMeta!!.createdByApp)
        assertFalse(
            RecordingsFolderNaming.isCreatedByPocketBioacoustics(
                meta = rawMeta,
                baseName = "external_mic_capture",
                folderOrRelativePath = "FieldSurvey/Day1"
            )
        )

        // Legacy timestamp filename OR PocketBioacoustics folder still matches older pre-signature recordings
        assertTrue(RecordingProvenance.isLegacyTimestampFileName("20261205_053015"))
        assertTrue(RecordingProvenance.isLegacyTimestampFileName("20261205_053015_2"))
        assertFalse(RecordingProvenance.isLegacyTimestampFileName("dawn_chorus_01"))

        assertTrue(RecordingsFolderNaming.isPocketBioacousticsPath("Recordings/PocketBioacoustics/Sub"))
        assertTrue(RecordingsFolderNaming.isPocketBioacousticsPath("Music/WaveLoop"))
        assertFalse(RecordingsFolderNaming.isPocketBioacousticsPath("FieldSurvey/Birds"))

        val untaggedMeta = ParsedAudioMetadata(
            format = RecordingFileFormat.WAV,
            sampleRateHz = 48000,
            channels = 1,
            bitsPerSample = 16,
            durationMs = 1000L,
            createdByApp = false
        )
        assertTrue(
            RecordingsFolderNaming.isCreatedByPocketBioacoustics(
                meta = untaggedMeta,
                baseName = "20261205_053015",
                folderOrRelativePath = "SomeFolder"
            )
        )
        assertTrue(
            RecordingsFolderNaming.isCreatedByPocketBioacoustics(
                meta = untaggedMeta,
                baseName = "renamed_clip",
                folderOrRelativePath = "Recordings/PocketBioacoustics/Night1"
            )
        )
    }

    @Test
    fun audioMediaPermissionHelper_mapsRequiredPermissionAcrossAndroidApiLevels() {
        assertEquals(
            android.Manifest.permission.READ_MEDIA_AUDIO,
            AudioMediaPermissionHelper.requiredPermission(sdkInt = 35)
        )
        assertEquals(
            android.Manifest.permission.READ_MEDIA_AUDIO,
            AudioMediaPermissionHelper.requiredPermission(sdkInt = 33)
        )
        assertEquals(
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
            AudioMediaPermissionHelper.requiredPermission(sdkInt = 32)
        )
        assertEquals(
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
            AudioMediaPermissionHelper.requiredPermission(sdkInt = 29)
        )
        assertEquals(
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
            AudioMediaPermissionHelper.requiredPermission(sdkInt = 23)
        )
        assertEquals(null, AudioMediaPermissionHelper.requiredPermission(sdkInt = 22))
    }
}

package com.example.audio

import kotlin.math.abs
import kotlin.math.roundToInt

enum class BatteryDrainBucket {
    IDLE_BACKGROUND,
    STANDBY_WAIT,
    ACTIVE_RECORDING
}

data class BatteryCalibrationProfile(
    val calibratedStandbyMa: Double? = null,
    val standbyObservedMinutes: Double = 0.0,
    val calibratedBackgroundOffsetMa: Double? = null,
    val backgroundObservedMinutes: Double = 0.0,
    val calibratedActiveOffsetMa: Double? = null,
    val activeObservedMinutes: Double = 0.0,
    val learnedCapacityMah: Int? = null,
    val lastMeasuredCurrentMa: Int? = null
) {
    val hasAnyCalibration: Boolean
        get() = standbyObservedMinutes > 0.0 ||
            backgroundObservedMinutes > 0.0 ||
            activeObservedMinutes > 0.0
}

/**
 * Learns device-specific power draw across idle/background, standby wait, and active recording
 * using monotonic elapsed time and Android fuel-gauge telemetry (charge counter delta, averaged
 * battery current, and percentage drop). Ignores charging periods and rejects transient outliers.
 */
class BatteryDrainCalibrator(
    initialProfile: BatteryCalibrationProfile = BatteryCalibrationProfile()
) {
    private data class AnchorSample(
        val elapsedMs: Long,
        val bucket: BatteryDrainBucket,
        val chargeCounterMah: Int?,
        val levelPercent: Int,
        val expectedModelMa: Double,
        val isAirplaneModeOn: Boolean
    )

    @Volatile
    private var profile: BatteryCalibrationProfile = initialProfile
    private var anchor: AnchorSample? = null
    private var smoothedCurrentMa: Double? = initialProfile.lastMeasuredCurrentMa?.toDouble()

    @Synchronized
    fun currentProfile(): BatteryCalibrationProfile = profile

    @Synchronized
    fun restoreProfile(saved: BatteryCalibrationProfile) {
        if (!profile.hasAnyCalibration && saved.hasAnyCalibration) {
            profile = saved
            smoothedCurrentMa = saved.lastMeasuredCurrentMa?.toDouble()
                ?: smoothedCurrentMa
        }
    }

    @Synchronized
    fun recordSample(
        elapsedMs: Long,
        snapshot: BatterySnapshot,
        bucket: BatteryDrainBucket,
        expectedModelMa: Double,
        isAirplaneModeOn: Boolean
    ): BatteryCalibrationProfile {
        if (snapshot.isCharging) {
            anchor = null
            return profile
        }

        // Update learned capacity smoothly whenever fuel gauge reports plausible charge & level
        val remainingMah = snapshot.chargeCounterMah
        if (remainingMah != null && remainingMah > 100 && snapshot.levelPercent in 5..100) {
            val inferredCap = ((remainingMah.toDouble() / snapshot.levelPercent.toDouble()) * 100.0)
                .roundToInt()
            if (inferredCap in 1500..15000) {
                val prevCap = profile.learnedCapacityMah
                val blendedCap = if (prevCap == null) {
                    inferredCap
                } else {
                    (prevCap * 0.8 + inferredCap * 0.2).roundToInt()
                }
                profile = profile.copy(learnedCapacityMah = blendedCap)
            }
        }

        // Smooth instantaneous hardware battery current while discharging
        val instMa = snapshot.instantaneousCurrentMa?.takeIf { it in 5..2500 }
        if (instMa != null) {
            val nextSmoothed = smoothedCurrentMa?.let { prev ->
                prev * 0.75 + instMa.toDouble() * 0.25
            } ?: instMa.toDouble()
            smoothedCurrentMa = nextSmoothed
            profile = profile.copy(lastMeasuredCurrentMa = nextSmoothed.roundToInt())
        }

        val currentAnchor = anchor
        if (currentAnchor == null) {
            anchor = AnchorSample(
                elapsedMs = elapsedMs,
                bucket = bucket,
                chargeCounterMah = snapshot.chargeCounterMah,
                levelPercent = snapshot.levelPercent,
                expectedModelMa = expectedModelMa,
                isAirplaneModeOn = isAirplaneModeOn
            )
            return profile
        }

        // Re-anchor cleanly whenever power mode or bucket changes (even within the same millisecond)
        if (currentAnchor.bucket != bucket || currentAnchor.isAirplaneModeOn != isAirplaneModeOn) {
            anchor = AnchorSample(
                elapsedMs = elapsedMs,
                bucket = bucket,
                chargeCounterMah = snapshot.chargeCounterMah,
                levelPercent = snapshot.levelPercent,
                expectedModelMa = expectedModelMa,
                isAirplaneModeOn = isAirplaneModeOn
            )
            return profile
        }

        if (elapsedMs <= currentAnchor.elapsedMs) {
            return profile
        }

        val dtMs = elapsedMs - currentAnchor.elapsedMs
        val deltaMah = if (currentAnchor.chargeCounterMah != null && snapshot.chargeCounterMah != null) {
            currentAnchor.chargeCounterMah - snapshot.chargeCounterMah
        } else {
            null
        }
        val deltaPct = currentAnchor.levelPercent - snapshot.levelPercent

        // Re-anchor if fuel gauge increased unexpectedly (e.g. brief charge glitch or calibration step)
        if ((deltaMah != null && deltaMah < -2) || deltaPct < 0) {
            anchor = AnchorSample(
                elapsedMs = elapsedMs,
                bucket = bucket,
                chargeCounterMah = snapshot.chargeCounterMah,
                levelPercent = snapshot.levelPercent,
                expectedModelMa = expectedModelMa,
                isAirplaneModeOn = isAirplaneModeOn
            )
            return profile
        }

        val chargeRateReady = deltaMah != null && deltaMah >= 2 && dtMs >= MIN_CHARGE_SAMPLE_MS
        val pctRateReady = deltaMah == null && deltaPct >= 1 && dtMs >= MIN_PCT_SAMPLE_MS
        val hardwareCurrentReady = deltaMah == null && deltaPct == 0 &&
            smoothedCurrentMa != null && dtMs >= MIN_CURRENT_SAMPLE_MS
        val maxWindowElapsed = dtMs >= MAX_ANCHOR_WINDOW_MS

        if (!chargeRateReady && !pctRateReady && !hardwareCurrentReady && !maxWindowElapsed) {
            return profile
        }

        val measuredTotalMa: Double? = when {
            chargeRateReady && deltaMah != null -> {
                val gaugeMa = (deltaMah.toDouble() * 3_600_000.0) / dtMs.toDouble()
                val hwCurrent = smoothedCurrentMa
                if (hwCurrent != null) {
                    gaugeMa * 0.75 + hwCurrent * 0.25
                } else {
                    gaugeMa
                }
            }
            pctRateReady -> {
                val capMah = (profile.learnedCapacityMah ?: DEFAULT_CAPACITY_MAH).toDouble()
                val pctMa = ((deltaPct.toDouble() / 100.0) * capMah * 3_600_000.0) / dtMs.toDouble()
                val hwCurrent = smoothedCurrentMa
                if (hwCurrent != null) {
                    pctMa * 0.65 + hwCurrent * 0.35
                } else {
                    pctMa
                }
            }
            hardwareCurrentReady -> smoothedCurrentMa
            maxWindowElapsed && deltaMah != null && deltaMah > 0 -> {
                (deltaMah.toDouble() * 3_600_000.0) / dtMs.toDouble()
            }
            else -> null
        }

        if (measuredTotalMa != null && measuredTotalMa in MIN_VALID_DRAW_MA..MAX_VALID_DRAW_MA) {
            applyBucketObservation(
                bucket = bucket,
                measuredTotalMa = measuredTotalMa,
                expectedModelMa = currentAnchor.expectedModelMa,
                isAirplaneModeOn = isAirplaneModeOn,
                dtMinutes = (dtMs.toDouble() / 60_000.0).coerceIn(0.25, 30.0)
            )
        }

        anchor = AnchorSample(
            elapsedMs = elapsedMs,
            bucket = bucket,
            chargeCounterMah = snapshot.chargeCounterMah,
            levelPercent = snapshot.levelPercent,
            expectedModelMa = expectedModelMa,
            isAirplaneModeOn = isAirplaneModeOn
        )
        return profile
    }

    private fun applyBucketObservation(
        bucket: BatteryDrainBucket,
        measuredTotalMa: Double,
        expectedModelMa: Double,
        isAirplaneModeOn: Boolean,
        dtMinutes: Double
    ) {
        // Normalize measurements to a radios-on baseline so toggling Airplane Mode stays accurate
        val airplaneNormMa = if (isAirplaneModeOn) {
            BatteryPowerEstimator.AIRPLANE_MODE_RADIO_SAVINGS_MA
        } else {
            0.0
        }
        val normalizedTotalMa = measuredTotalMa + airplaneNormMa
        val normalizedModelMa = expectedModelMa + airplaneNormMa

        when (bucket) {
            BatteryDrainBucket.STANDBY_WAIT -> {
                val clampedStandby = normalizedTotalMa.coerceIn(8.0, 220.0)
                val prev = profile.calibratedStandbyMa
                val alpha = emaAlpha(profile.standbyObservedMinutes, dtMinutes)
                val updated = if (prev == null) clampedStandby else prev * (1.0 - alpha) + clampedStandby * alpha
                profile = profile.copy(
                    calibratedStandbyMa = updated,
                    standbyObservedMinutes = (profile.standbyObservedMinutes + dtMinutes)
                        .coerceAtMost(MAX_TRACKED_MINUTES)
                )
            }

            BatteryDrainBucket.IDLE_BACKGROUND -> {
                val bgOffset = (normalizedTotalMa - normalizedModelMa).coerceIn(-15.0, 260.0)
                val prev = profile.calibratedBackgroundOffsetMa
                val alpha = emaAlpha(profile.backgroundObservedMinutes, dtMinutes)
                val updated = if (prev == null) bgOffset else prev * (1.0 - alpha) + bgOffset * alpha
                profile = profile.copy(
                    calibratedBackgroundOffsetMa = updated,
                    backgroundObservedMinutes = (profile.backgroundObservedMinutes + dtMinutes)
                        .coerceAtMost(MAX_TRACKED_MINUTES)
                )
            }

            BatteryDrainBucket.ACTIVE_RECORDING -> {
                val activeOffset = (normalizedTotalMa - normalizedModelMa).coerceIn(-45.0, 350.0)
                val prev = profile.calibratedActiveOffsetMa
                val alpha = emaAlpha(profile.activeObservedMinutes, dtMinutes)
                val updated = if (prev == null) activeOffset else prev * (1.0 - alpha) + activeOffset * alpha
                profile = profile.copy(
                    calibratedActiveOffsetMa = updated,
                    activeObservedMinutes = (profile.activeObservedMinutes + dtMinutes)
                        .coerceAtMost(MAX_TRACKED_MINUTES)
                )
            }
        }
    }

    private fun emaAlpha(observedMinutesSoFar: Double, dtMinutes: Double): Double {
        val base = (dtMinutes / (observedMinutesSoFar + 4.0)).coerceIn(0.08, 0.45)
        return abs(base)
    }

    companion object {
        private const val DEFAULT_CAPACITY_MAH = 4500
        private const val MIN_CHARGE_SAMPLE_MS = 60_000L
        private const val MIN_PCT_SAMPLE_MS = 180_000L
        private const val MIN_CURRENT_SAMPLE_MS = 60_000L
        private const val MAX_ANCHOR_WINDOW_MS = 600_000L
        private const val MIN_VALID_DRAW_MA = 6.0
        private const val MAX_VALID_DRAW_MA = 1500.0
        private const val MAX_TRACKED_MINUTES = 600.0
    }
}

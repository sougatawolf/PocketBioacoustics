package com.example.audio

enum class BatterySaverReason {
    NONE,
    SCREEN_OFF,
    PROLONGED_CONTINUOUS
}

data class BatterySaverEvaluation(
    val isActive: Boolean = false,
    val shouldDimUi: Boolean = false,
    val reason: BatterySaverReason = BatterySaverReason.NONE,
    val uiEmitIntervalMs: Long = BatterySaverPolicy.NORMAL_UI_EMIT_INTERVAL_MS,
    val batteryRefreshIntervalMs: Long = BatterySaverPolicy.NORMAL_BATTERY_REFRESH_INTERVAL_MS,
    val waitLoopSleepMs: Long = BatterySaverPolicy.NORMAL_WAIT_LOOP_SLEEP_MS,
    val analyzeSpectrogramEveryChunk: Boolean = true
) {
    val reasonLabel: String?
        get() = when (reason) {
            BatterySaverReason.NONE -> null
            BatterySaverReason.SCREEN_OFF -> "Screen off"
            BatterySaverReason.PROLONGED_CONTINUOUS -> "2m+ continuous"
        }
}

object BatterySaverPolicy {
    const val PROLONGED_CONTINUOUS_THRESHOLD_MS = 120_000L // 2 minutes
    const val TAP_TO_WAKE_DURATION_MS = 15_000L

    const val NORMAL_UI_EMIT_INTERVAL_MS = 50L
    const val DIMMED_UI_EMIT_INTERVAL_MS = 1000L
    const val SCREEN_OFF_UI_EMIT_INTERVAL_MS = 2000L

    const val NORMAL_BATTERY_REFRESH_INTERVAL_MS = 1500L
    const val SAVER_BATTERY_REFRESH_INTERVAL_MS = 10_000L

    const val NORMAL_WAIT_LOOP_SLEEP_MS = 150L
    const val SAVER_WAIT_LOOP_SLEEP_MS = 1000L
    const val SAVER_LOW_BATTERY_SLEEP_MS = 1500L

    const val DIMMED_SCREEN_BRIGHTNESS = 0.25f

    fun evaluate(
        isSessionActive: Boolean,
        isScreenOn: Boolean,
        continuousRecordingElapsedMs: Long,
        isTemporarilyAwake: Boolean,
        isPaused: Boolean = false
    ): BatterySaverEvaluation {
        if (!isSessionActive) {
            return BatterySaverEvaluation()
        }

        val isScreenOff = !isScreenOn
        val isProlongedContinuous = continuousRecordingElapsedMs >= PROLONGED_CONTINUOUS_THRESHOLD_MS

        if (!isScreenOff && !isProlongedContinuous) {
            return BatterySaverEvaluation()
        }

        // During a screen-on tap-to-wake window, temporarily restore full UI responsiveness
        if (!isScreenOff && isTemporarilyAwake) {
            return BatterySaverEvaluation(
                isActive = false,
                shouldDimUi = false,
                reason = BatterySaverReason.NONE,
                uiEmitIntervalMs = NORMAL_UI_EMIT_INTERVAL_MS,
                batteryRefreshIntervalMs = NORMAL_BATTERY_REFRESH_INTERVAL_MS,
                waitLoopSleepMs = NORMAL_WAIT_LOOP_SLEEP_MS,
                analyzeSpectrogramEveryChunk = true
            )
        }

        val reason = if (isScreenOff) {
            BatterySaverReason.SCREEN_OFF
        } else {
            BatterySaverReason.PROLONGED_CONTINUOUS
        }

        val emitInterval = if (isScreenOff) {
            SCREEN_OFF_UI_EMIT_INTERVAL_MS
        } else {
            DIMMED_UI_EMIT_INTERVAL_MS
        }

        return BatterySaverEvaluation(
            isActive = true,
            shouldDimUi = !isScreenOff && isProlongedContinuous && !isPaused,
            reason = reason,
            uiEmitIntervalMs = emitInterval,
            batteryRefreshIntervalMs = SAVER_BATTERY_REFRESH_INTERVAL_MS,
            waitLoopSleepMs = SAVER_WAIT_LOOP_SLEEP_MS,
            analyzeSpectrogramEveryChunk = false
        )
    }
}

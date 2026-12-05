package com.example.ui.tour

import com.example.audio.CaptureWorkflowMode

enum class TourTier(val label: String) {
    BASIC("BASIC"),
    INTERMEDIATE("INTERMEDIATE"),
    ADVANCED("ADVANCED")
}

enum class TourTargetId {
    STUDIO_WORKFLOW_MODE,
    STUDIO_RECORD_BUTTON,
    STUDIO_FORMAT_GPS,
    STUDIO_DISPLAY,
    STUDIO_WIND_BATTERY,
    STUDIO_DURATION,
    STUDIO_INTERVAL,
    STUDIO_SCHEDULE,
    STUDIO_SAMPLING_MIC,
    STUDIO_TRIGGER,
    ARCHIVE_FOLDER,
    ARCHIVE_INSPECTOR
}

data class UiTourStep(
    val targetId: TourTargetId,
    val route: String,
    val tier: TourTier,
    val title: String,
    val description: String,
    val archiveItemIndex: Int? = null
)

data class UiTourState(
    val isActive: Boolean = false,
    val currentStepIndex: Int = 0,
    val steps: List<UiTourStep> = UiTourCatalog.steps
) {
    val currentStep: UiTourStep?
        get() = if (isActive) steps.getOrNull(currentStepIndex) else null

    val totalSteps: Int
        get() = steps.size

    val isFirstStep: Boolean
        get() = currentStepIndex <= 0

    val isLastStep: Boolean
        get() = currentStepIndex >= steps.lastIndex
}

object UiTourNavigator {
    fun start(steps: List<UiTourStep> = UiTourCatalog.steps): UiTourState {
        return UiTourState(
            isActive = steps.isNotEmpty(),
            currentStepIndex = 0,
            steps = steps
        )
    }

    fun next(state: UiTourState): UiTourState {
        if (!state.isActive) return state
        return if (state.currentStepIndex >= state.steps.lastIndex) {
            state.copy(isActive = false)
        } else {
            state.copy(currentStepIndex = state.currentStepIndex + 1)
        }
    }

    fun previous(state: UiTourState): UiTourState {
        if (!state.isActive) return state
        return if (state.currentStepIndex <= 0) {
            state
        } else {
            state.copy(currentStepIndex = state.currentStepIndex - 1)
        }
    }

    fun skip(state: UiTourState): UiTourState {
        return state.copy(isActive = false)
    }
}

object UiTourCatalog {
    const val ROUTE_STUDIO = "studio"
    const val ROUTE_ARCHIVE = "archive"

    val steps: List<UiTourStep> = listOf(
        UiTourStep(
            targetId = TourTargetId.STUDIO_WORKFLOW_MODE,
            route = ROUTE_STUDIO,
            tier = TourTier.BASIC,
            title = "Handheld & Field / Schedule (ARU)",
            description = "Choose Handheld for instant continuous capture without schedules, or Field / Schedule (ARU) for timed autonomous deployments."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_RECORD_BUTTON,
            route = ROUTE_STUDIO,
            tier = TourTier.BASIC,
            title = "Start & Control Recording",
            description = "Tap Record to start capturing. While active, Pause, Split Segment, or Stop controls appear cleanly right below."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_FORMAT_GPS,
            route = ROUTE_STUDIO,
            tier = TourTier.BASIC,
            title = "Lossless Format & GPS",
            description = "Pick FLAC, ALAC, WAV, or AIFF lossless files, and choose whether GPS coordinates tag once or on every file."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_DISPLAY,
            route = ROUTE_STUDIO,
            tier = TourTier.BASIC,
            title = "Live Waveform & Spectrogram",
            description = "Watch elapsed time, sound levels, and estimated storage. Switch between Waveform and live Spectrogram views."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_WIND_BATTERY,
            route = ROUTE_STUDIO,
            tier = TourTier.BASIC,
            title = "Wind Filter & Battery Guard",
            description = "Cut low-frequency wind rumble (20–200 Hz) on the left, and set a low-battery auto-pause limit on the right."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_DURATION,
            route = ROUTE_STUDIO,
            tier = TourTier.INTERMEDIATE,
            title = "Recording Duration",
            description = "Default is Off in Handheld (single continuous file until Stop; tap Custom for 1–60 min fragments), or 30 sec to 60 min per file in Field ARU."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_INTERVAL,
            route = ROUTE_STUDIO,
            tier = TourTier.INTERMEDIATE,
            title = "Interval & Continuous Mode",
            description = "Set a wait gap between recordings to save battery and storage, or toggle Continuous Mode for back-to-back capture."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_SCHEDULE,
            route = ROUTE_STUDIO,
            tier = TourTier.INTERMEDIATE,
            title = "Autonomous Schedule",
            description = "Run Always, Day Only, Sunrise & Sunset, or a Custom time window for hands-free field deployments."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_SAMPLING_MIC,
            route = ROUTE_STUDIO,
            tier = TourTier.ADVANCED,
            title = "Sampling Rate & Mic Input",
            description = "Tap Mic Input to switch built-in or external microphones and raw DSP mode; rates update strictly for that mic."
        ),
        UiTourStep(
            targetId = TourTargetId.STUDIO_TRIGGER,
            route = ROUTE_STUDIO,
            tier = TourTier.ADVANCED,
            title = "Trigger & Pre-Record",
            description = "Choose Pre-Rec Only to buffer audio for one-tap capture, or Trigger to record automatically when calls exceed your dBFS threshold."
        ),
        UiTourStep(
            targetId = TourTargetId.ARCHIVE_FOLDER,
            route = ROUTE_ARCHIVE,
            tier = TourTier.BASIC,
            title = "Save Folder & Storage",
            description = "Recordings save to Recordings/PocketBioacoustics by default so they survive reinstalls. Tap Change to pick another folder."
        ),
        UiTourStep(
            targetId = TourTargetId.ARCHIVE_INSPECTOR,
            route = ROUTE_ARCHIVE,
            tier = TourTier.ADVANCED,
            title = "Playback & Spectrogram Zoom",
            description = "Inspect any saved file, scrub playback, pinch or zoom into frequency/time slices, and share or export lossless copies."
        )
    )

    fun stepsForWorkflow(mode: CaptureWorkflowMode): List<UiTourStep> {
        return if (mode == CaptureWorkflowMode.HANDHELD) {
            steps.filterNot {
                it.targetId == TourTargetId.STUDIO_INTERVAL ||
                    it.targetId == TourTargetId.STUDIO_SCHEDULE
            }
        } else {
            steps
        }
    }
}

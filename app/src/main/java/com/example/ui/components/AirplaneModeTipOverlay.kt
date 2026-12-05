package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.audio.CaptureWorkflowMode
import com.example.audio.RecordingState
import com.example.audio.RecordingStatus
import com.example.data.RecorderSettings
import com.example.data.RecordingSchedule
import com.example.data.ScheduleMode
import com.example.ui.tour.LocalTourTargetRegistry
import com.example.ui.tour.TourTargetId
import com.example.util.Formatters
import java.util.Calendar
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val AIRPLANE_TIP_AUTO_DISMISS_MS = 10_000

/**
 * Non-blocking translucent floating notification shown when a recording session starts with device radios on.
 * Auto-dismisses after 10 seconds if untouched, on clicking "I Understand", or on tapping outside the window.
 * Tapping inside the window stops the running timer while reading and resets a 10s idle countdown from the last tap.
 */
@Composable
fun AirplaneModeTipOverlay(
    visible: Boolean,
    tipKey: Int,
    recordingState: RecordingState,
    settings: RecorderSettings,
    onOpenAirplaneSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var interactionResetCount by remember(tipKey) { mutableIntStateOf(0) }
    val countdownProgress = remember(tipKey) { Animatable(1f) }

    LaunchedEffect(visible, tipKey, interactionResetCount) {
        if (visible) {
            countdownProgress.snapTo(1f)
            countdownProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = AIRPLANE_TIP_AUTO_DISMISS_MS,
                    easing = LinearEasing
                )
            )
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + scaleIn(
            animationSpec = spring(dampingRatio = 0.85f),
            initialScale = 0.94f
        ),
        exit = fadeOut(tween(180)) + scaleOut(
            animationSpec = tween(180),
            targetScale = 0.96f
        ),
        modifier = modifier
    ) {
        val density = LocalDensity.current
        val safeInsets = WindowInsets.safeDrawing
        val topSafePx = safeInsets.getTop(density).toFloat()
        val bottomSafePx = safeInsets.getBottom(density).toFloat()
        val tourRegistry = LocalTourTargetRegistry.current
        val recordBounds = tourRegistry?.getBounds(TourTargetId.STUDIO_RECORD_BUTTON)
        var popupHeightPx by remember(tipKey) { mutableIntStateOf(0) }

        val screenTapInteraction = remember { MutableInteractionSource() }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.22f))
                .clickable(
                    interactionSource = screenTapInteraction,
                    indication = null,
                    onClick = onDismiss
                )
                .testTag("airplane_mode_tip_backdrop")
        ) {
            val screenHeightPx = constraints.maxHeight.toFloat()
            val edgeMarginPx = with(density) { 12.dp.toPx() }
            val gapPx = with(density) { 14.dp.toPx() }
            val minY = topSafePx + edgeMarginPx
            val maxY = (screenHeightPx - bottomSafePx - edgeMarginPx - popupHeightPx.toFloat())
                .coerceAtLeast(minY)
            val centeredY = ((minY + maxY) * 0.5f).coerceIn(minY, maxY)

            val popupTopPx = if (recordBounds == null || popupHeightPx <= 0) {
                centeredY
            } else {
                val protectedTop = recordBounds.top - gapPx
                val protectedBottom = recordBounds.bottom + gapPx
                val overlapsCentered = centeredY < protectedBottom &&
                    (centeredY + popupHeightPx) > protectedTop

                if (!overlapsCentered) {
                    centeredY
                } else {
                    val spaceAbove = protectedTop - minY
                    val spaceBelow = (screenHeightPx - bottomSafePx - edgeMarginPx) - protectedBottom
                    when {
                        spaceAbove >= popupHeightPx -> {
                            val closestAbove = protectedTop - popupHeightPx
                            val centerAbove = (minY + closestAbove) * 0.5f
                            (closestAbove * 0.65f + centerAbove * 0.35f)
                                .coerceIn(minY, closestAbove.coerceAtLeast(minY))
                        }
                        spaceBelow >= popupHeightPx -> {
                            val centerBelow = (protectedBottom + maxY) * 0.5f
                            (protectedBottom * 0.65f + centerBelow * 0.35f)
                                .coerceIn(minY, maxY)
                        }
                        spaceAbove >= spaceBelow -> minY
                        else -> protectedBottom.coerceIn(minY, maxY)
                    }
                }
            }
            val remainingSeconds = ceil(countdownProgress.value * (AIRPLANE_TIP_AUTO_DISMISS_MS / 1000f))
                .toInt()
                .coerceIn(1, AIRPLANE_TIP_AUTO_DISMISS_MS / 1000)

            val isIdle = recordingState.status == RecordingStatus.IDLE
            val activeWorkflow = if (isIdle) settings.workflowMode else recordingState.workflowMode
            val isHandheld = activeWorkflow == CaptureWorkflowMode.HANDHELD
            val activeQuality = if (isIdle) settings.quality else recordingState.quality
            val activeFormat = if (isIdle) settings.fileFormat else recordingState.fileFormat
            val rawSchedule = if (isIdle) settings.schedule else recordingState.schedule
            val activeSchedule = if (isHandheld) RecordingSchedule() else rawSchedule
            val activeTrigger = if (isIdle) settings.acousticTrigger else recordingState.triggerConfig
            val recSeconds = recordingState.targetRecordingDurationSeconds
            val intervalSeconds = recordingState.targetIntervalSeconds
            val continuousNoGap = isHandheld || recordingState.continuousNoGap || activeTrigger.isArmedBufferMode

            val nowCal = remember(tipKey, activeSchedule) { Calendar.getInstance() }
            val isScheduleActiveNow = activeSchedule.isActiveAt(nowCal)
            val nextStartEpochMs = activeSchedule.nextEffectiveStartEpochMs(nowCal)

            val captureSummary = when {
                activeTrigger.preRecordOnly ->
                    "Pre-Rec Only • ${activeTrigger.preRecordSeconds}s tail • Tap Capture for ${
                        Formatters.formatDurationShort(recSeconds)
                    } ${activeFormat.label}"
                activeTrigger.enabled ->
                    "Trigger ≥${activeTrigger.amplitudeThresholdDb.roundToInt()} dB • ${
                        Formatters.formatDurationShort(recSeconds)
                    } clips (${activeTrigger.preRecordSeconds}s pre-rec)"
                isHandheld ->
                    "Handheld • Continuous ${Formatters.formatDurationShort(recSeconds)} ${activeFormat.label} segments"
                continuousNoGap ->
                    "Continuous • Saves ${Formatters.formatDurationShort(recSeconds)} ${activeFormat.label} segments"
                else ->
                    "Interval • Records ${Formatters.formatDurationShort(recSeconds)}, pauses ${
                        Formatters.formatDurationShort(intervalSeconds)
                    }"
            }

            val scheduleSummary = when {
                isHandheld ->
                    "Handheld mode • Schedule bypassed (starts immediately)"
                !isScheduleActiveNow && nextStartEpochMs != null ->
                    "Idle standby until ${RecordingSchedule.formatScheduledDayAndTime(nextStartEpochMs)}"
                activeSchedule.mode == ScheduleMode.ALWAYS ->
                    "Starts immediately • 24/7 (Always)"
                else ->
                    "Active now • ${activeSchedule.mode.label} (${activeSchedule.summaryLabel()})"
            }

            val batterySummary = buildString {
                append("Auto-dims (~25%) & slows polling after 2m or screen off")
                if (recordingState.batteryProtectionEnabled) {
                    append(" • Pauses <${recordingState.minBatteryThresholdPercent}%")
                }
            }

            val qualitySummary = "${activeFormat.label} ${activeQuality.shortLabel} • Audio quality unaffected"

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(x = 0, y = popupTopPx.roundToInt()) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.84f),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .onSizeChanged { popupHeightPx = it.height }
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { interactionResetCount++ }
                        )
                        .testTag("airplane_mode_floating_popup")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                    LinearProgressIndicator(
                        progress = { countdownProgress.value },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Header row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.AirplanemodeActive,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "Battery Tip: Airplane Mode",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (interactionResetCount > 0) {
                                            "Timer reset • Closes ${remainingSeconds}s after last tap"
                                        } else {
                                            "Tap card to reset timer • Tap outside to close"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.82f)
                            ) {
                                Text(
                                    text = "${remainingSeconds}s",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = "Turning on Airplane Mode disables cellular & Wi-Fi background scanning and may increase battery life during field sessions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Summarized Recorder Behavior Inset
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("recorder_behavior_summary_inset")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "RECORDER BEHAVIOR SUMMARY",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                BehaviorSummaryRow(
                                    icon = Icons.Rounded.GraphicEq,
                                    label = "Capture",
                                    value = captureSummary,
                                    iconTint = MaterialTheme.colorScheme.secondary
                                )
                                BehaviorSummaryRow(
                                    icon = Icons.Rounded.CalendarMonth,
                                    label = "Schedule",
                                    value = scheduleSummary,
                                    iconTint = MaterialTheme.colorScheme.tertiary
                                )
                                BehaviorSummaryRow(
                                    icon = Icons.Rounded.Bolt,
                                    label = "Power",
                                    value = batterySummary,
                                    iconTint = MaterialTheme.colorScheme.secondary
                                )
                                BehaviorSummaryRow(
                                    icon = Icons.Rounded.HighQuality,
                                    label = "Audio",
                                    value = qualitySummary,
                                    iconTint = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }

                        // Action Buttons Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onDismiss()
                                    onOpenAirplaneSettings()
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("airplane_tip_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Airplane Settings",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    maxLines = 1
                                )
                            }

                            Button(
                                onClick = onDismiss,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("airplane_tip_understand_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "I Understand",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun BehaviorSummaryRow(
    icon: ImageVector,
    label: String,
    value: String,
    iconTint: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(14.dp)
        )
        Text(
            text = "$label: ",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.RecordingSchedule
import com.example.data.ScheduleMode
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.TimeZone

private enum class ScheduleTimeTarget(val dialogTitle: String) {
    CUSTOM_START("Specific Window Start"),
    CUSTOM_END("Specific Window End"),
    DAY_START("Daytime Starts"),
    DAY_END("Daytime Ends"),
    SUNRISE_START("Sunrise Window Start"),
    SUNRISE_END("Sunrise Window End"),
    SUNSET_START("Sunset Window Start"),
    SUNSET_END("Sunset Window End")
}

private data class CustomWindowPreset(
    val label: String,
    val startMinute: Int,
    val endMinute: Int
)

private val CUSTOM_WINDOW_PRESETS = listOf(
    CustomWindowPreset("12 PM – 2 PM", 12 * 60, 14 * 60),
    CustomWindowPreset("9 AM – 5 PM", 9 * 60, 17 * 60),
    CustomWindowPreset("6 PM – 10 PM", 18 * 60, 22 * 60),
    CustomWindowPreset("10 PM – 6 AM", 22 * 60, 6 * 60)
)

@Composable
fun ScheduleSettingsCard(
    schedule: RecordingSchedule,
    onScheduleChanged: (RecordingSchedule) -> Unit,
    onStartScheduledNow: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var editingTarget by remember { mutableStateOf<ScheduleTimeTarget?>(null) }
    var showScheduleLaterDialog by remember { mutableStateOf(false) }
    var startNowExplanationEpochMs by remember { mutableStateOf<Long?>(null) }
    var savedOnRecordEpochMs by remember { mutableStateOf<Long?>(null) }
    var clockTickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(schedule.mode, schedule.scheduledStartEpochMs) {
        while (true) {
            clockTickMs = System.currentTimeMillis()
            delay(15_000L)
        }
    }

    val calendar = remember(clockTickMs, schedule) {
        Calendar.getInstance().apply { timeInMillis = clockTickMs }
    }
    val isActiveNow = schedule.isActiveAt(calendar)
    val nextEffectiveEpochMs = schedule.nextEffectiveStartEpochMs(calendar)
    val nextStartMin = schedule.nextWindowStartMinute(calendar)
    val hasFutureStart = schedule.hasFutureStart(clockTickMs)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = iconForScheduleMode(schedule.mode),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Recording Schedule",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = schedule.summaryLabel(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.autoScrollMarquee()
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isActiveNow) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isActiveNow) {
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                        }
                    ),
                    modifier = Modifier.widthIn(max = 175.dp)
                ) {
                    val badgeText = when {
                        isActiveNow -> "Active Now"
                        hasFutureStart && nextEffectiveEpochMs != null ->
                            RecordingSchedule.formatScheduledDateTimeShort(nextEffectiveEpochMs)
                        else -> "Next ${nextStartMin?.let { RecordingSchedule.formatTimeOfDay(it) } ?: ""}"
                    }
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isActiveNow) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        maxLines = 1,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .autoScrollMarquee()
                    )
                }
            }

            // 2x2 Mode Selector Grid
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScheduleModeTile(
                        mode = ScheduleMode.ALWAYS,
                        selected = schedule.mode == ScheduleMode.ALWAYS,
                        onClick = { onScheduleChanged(schedule.copy(mode = ScheduleMode.ALWAYS)) },
                        modifier = Modifier.weight(1f)
                    )
                    ScheduleModeTile(
                        mode = ScheduleMode.DAY_ONLY,
                        selected = schedule.mode == ScheduleMode.DAY_ONLY,
                        onClick = { onScheduleChanged(schedule.copy(mode = ScheduleMode.DAY_ONLY)) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScheduleModeTile(
                        mode = ScheduleMode.SUNRISE_SUNSET,
                        selected = schedule.mode == ScheduleMode.SUNRISE_SUNSET,
                        onClick = { onScheduleChanged(schedule.copy(mode = ScheduleMode.SUNRISE_SUNSET)) },
                        modifier = Modifier.weight(1f)
                    )
                    ScheduleModeTile(
                        mode = ScheduleMode.CUSTOM_WINDOW,
                        selected = schedule.mode == ScheduleMode.CUSTOM_WINDOW,
                        onClick = { onScheduleChanged(schedule.copy(mode = ScheduleMode.CUSTOM_WINDOW)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Mode-specific time window pickers
            when (schedule.mode) {
                ScheduleMode.ALWAYS -> {
                    Text(
                        text = "Records continuously or by interval at any hour of the day or night.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                ScheduleMode.DAY_ONLY -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TimeWindowField(
                            label = "DAY STARTS",
                            minuteOfDay = schedule.dayStartMinuteOfDay,
                            onClick = { editingTarget = ScheduleTimeTarget.DAY_START },
                            testTag = "schedule_day_start_button",
                            modifier = Modifier.weight(1f)
                        )
                        TimeWindowField(
                            label = "DAY ENDS",
                            minuteOfDay = schedule.dayEndMinuteOfDay,
                            onClick = { editingTarget = ScheduleTimeTarget.DAY_END },
                            testTag = "schedule_day_end_button",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                ScheduleMode.SUNRISE_SUNSET -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TimeWindowField(
                                label = "SUNRISE FROM",
                                minuteOfDay = schedule.sunriseStartMinuteOfDay,
                                onClick = { editingTarget = ScheduleTimeTarget.SUNRISE_START },
                                testTag = "schedule_sunrise_start_button",
                                modifier = Modifier.weight(1f)
                            )
                            TimeWindowField(
                                label = "SUNRISE TO",
                                minuteOfDay = schedule.sunriseEndMinuteOfDay,
                                onClick = { editingTarget = ScheduleTimeTarget.SUNRISE_END },
                                testTag = "schedule_sunrise_end_button",
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TimeWindowField(
                                label = "SUNSET FROM",
                                minuteOfDay = schedule.sunsetStartMinuteOfDay,
                                onClick = { editingTarget = ScheduleTimeTarget.SUNSET_START },
                                testTag = "schedule_sunset_start_button",
                                modifier = Modifier.weight(1f)
                            )
                            TimeWindowField(
                                label = "SUNSET TO",
                                minuteOfDay = schedule.sunsetEndMinuteOfDay,
                                onClick = { editingTarget = ScheduleTimeTarget.SUNSET_END },
                                testTag = "schedule_sunset_end_button",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                ScheduleMode.CUSTOM_WINDOW -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TimeWindowField(
                                label = "FROM",
                                minuteOfDay = schedule.customStartMinuteOfDay,
                                onClick = { editingTarget = ScheduleTimeTarget.CUSTOM_START },
                                testTag = "schedule_custom_start_button",
                                modifier = Modifier.weight(1f)
                            )
                            TimeWindowField(
                                label = "TO",
                                minuteOfDay = schedule.customEndMinuteOfDay,
                                onClick = { editingTarget = ScheduleTimeTarget.CUSTOM_END },
                                testTag = "schedule_custom_end_button",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CUSTOM_WINDOW_PRESETS.forEach { preset ->
                                val isSelected = schedule.customStartMinuteOfDay == preset.startMinute &&
                                    schedule.customEndMinuteOfDay == preset.endMinute
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        }
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            onScheduleChanged(
                                                schedule.copy(
                                                    mode = ScheduleMode.CUSTOM_WINDOW,
                                                    customStartMinuteOfDay = preset.startMinute,
                                                    customEndMinuteOfDay = preset.endMinute
                                                )
                                            )
                                        }
                                        .testTag("schedule_preset_${preset.startMinute}_${preset.endMinute}")
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onTertiary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Schedule for Later Button (greyed out by default; activates on click with easy Turn Off)
            val activeFutureStartMs = schedule.scheduledStartEpochMs?.takeIf { it > clockTickMs }
            val isLaterActivated = activeFutureStartMs != null || showScheduleLaterDialog
            val laterContainerColor by animateColorAsState(
                targetValue = when {
                    activeFutureStartMs != null ->
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    showScheduleLaterDialog ->
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
                    else ->
                        MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.55f)
                },
                label = "schedule_later_bg"
            )
            val laterBorderColor by animateColorAsState(
                targetValue = if (isLaterActivated) {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                },
                label = "schedule_later_border"
            )
            val laterContentAlpha by animateFloatAsState(
                targetValue = if (isLaterActivated) 1f else 0.62f,
                label = "schedule_later_alpha"
            )

            if (activeFutureStartMs != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = laterContainerColor,
                    border = BorderStroke(1.dp, laterBorderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showScheduleLaterDialog = true }
                                .padding(vertical = 4.dp)
                                .testTag("schedule_for_later_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EventAvailable,
                                contentDescription = "Change scheduled start date",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Starts ${RecordingSchedule.formatScheduledDateTimeShort(activeFutureStartMs)}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    modifier = Modifier.autoScrollMarquee()
                                )
                                Text(
                                    text = "Tap to edit • Idle until start date",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.autoScrollMarquee()
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                onScheduleChanged(schedule.copy(scheduledStartEpochMs = null))
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("schedule_for_later_clear_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = "Turn off scheduled start date",
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Turn Off",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = laterContainerColor,
                    border = BorderStroke(1.dp, laterBorderColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showScheduleLaterDialog = true }
                        .testTag("schedule_for_later_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(laterContentAlpha)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = null,
                                tint = if (showScheduleLaterDialog) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "Schedule for Later",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (showScheduleLaterDialog) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (showScheduleLaterDialog) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Text(
                                    text = if (showScheduleLaterDialog) {
                                        "Choose a future start date & time"
                                    } else {
                                        "Off • Tap to activate future start"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (showScheduleLaterDialog) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (showScheduleLaterDialog) {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                }
                            )
                        ) {
                            Text(
                                text = if (showScheduleLaterDialog) "Active" else "Off",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (showScheduleLaterDialog) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    editingTarget?.let { target ->
        val initialMinuteOfDay = when (target) {
            ScheduleTimeTarget.CUSTOM_START -> schedule.customStartMinuteOfDay
            ScheduleTimeTarget.CUSTOM_END -> schedule.customEndMinuteOfDay
            ScheduleTimeTarget.DAY_START -> schedule.dayStartMinuteOfDay
            ScheduleTimeTarget.DAY_END -> schedule.dayEndMinuteOfDay
            ScheduleTimeTarget.SUNRISE_START -> schedule.sunriseStartMinuteOfDay
            ScheduleTimeTarget.SUNRISE_END -> schedule.sunriseEndMinuteOfDay
            ScheduleTimeTarget.SUNSET_START -> schedule.sunsetStartMinuteOfDay
            ScheduleTimeTarget.SUNSET_END -> schedule.sunsetEndMinuteOfDay
        }

        ScheduleTimePickerDialog(
            title = target.dialogTitle,
            initialMinuteOfDay = initialMinuteOfDay,
            onDismiss = { editingTarget = null },
            onConfirm = { newMinuteOfDay ->
                val updated = when (target) {
                    ScheduleTimeTarget.CUSTOM_START -> schedule.copy(customStartMinuteOfDay = newMinuteOfDay)
                    ScheduleTimeTarget.CUSTOM_END -> schedule.copy(customEndMinuteOfDay = newMinuteOfDay)
                    ScheduleTimeTarget.DAY_START -> schedule.copy(dayStartMinuteOfDay = newMinuteOfDay)
                    ScheduleTimeTarget.DAY_END -> schedule.copy(dayEndMinuteOfDay = newMinuteOfDay)
                    ScheduleTimeTarget.SUNRISE_START -> schedule.copy(sunriseStartMinuteOfDay = newMinuteOfDay)
                    ScheduleTimeTarget.SUNRISE_END -> schedule.copy(sunriseEndMinuteOfDay = newMinuteOfDay)
                    ScheduleTimeTarget.SUNSET_START -> schedule.copy(sunsetStartMinuteOfDay = newMinuteOfDay)
                    ScheduleTimeTarget.SUNSET_END -> schedule.copy(sunsetEndMinuteOfDay = newMinuteOfDay)
                }
                onScheduleChanged(updated)
                editingTarget = null
            }
        )
    }

    if (showScheduleLaterDialog) {
        ScheduleForLaterDialog(
            schedule = schedule,
            onDismiss = { showScheduleLaterDialog = false },
            onTurnOff = {
                onScheduleChanged(schedule.copy(scheduledStartEpochMs = null))
                showScheduleLaterDialog = false
            },
            onStartNowChosen = { epochMs ->
                onScheduleChanged(schedule.copy(scheduledStartEpochMs = epochMs))
                showScheduleLaterDialog = false
                startNowExplanationEpochMs = epochMs
            },
            onStartOnRecordChosen = { epochMs ->
                onScheduleChanged(schedule.copy(scheduledStartEpochMs = epochMs))
                showScheduleLaterDialog = false
                savedOnRecordEpochMs = epochMs
            }
        )
    }

    startNowExplanationEpochMs?.let { scheduledEpochMs ->
        val updatedSchedule = schedule.copy(scheduledStartEpochMs = scheduledEpochMs)
        val effectiveStartMs = updatedSchedule.nextEffectiveStartEpochMs(
            Calendar.getInstance().apply { timeInMillis = scheduledEpochMs - 1L }
        ) ?: scheduledEpochMs
        val remainingMs = (effectiveStartMs - System.currentTimeMillis()).coerceAtLeast(0L)
        AlertDialog(
            onDismissRequest = { startNowExplanationEpochMs = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.EventAvailable,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
                )
            },
            title = { Text("Scheduled Recording Overview") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Starts on ${RecordingSchedule.formatScheduledDayAndTime(effectiveStartMs)} (in ${
                            RecordingSchedule.formatCountdownCompact(remainingMs)
                        }).",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "How it works: Starting now places the recorder into idle standby with low-power Battery Saver. No audio is saved until that date arrives, at which point recording automatically begins following your ${schedule.mode.label} (${schedule.summaryLabel()}) schedule.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        startNowExplanationEpochMs = null
                        onStartScheduledNow()
                    },
                    modifier = Modifier.testTag("schedule_later_confirm_start_now")
                ) {
                    Text("Start Standby Now")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { startNowExplanationEpochMs = null },
                    modifier = Modifier.testTag("schedule_later_keep_for_record")
                ) {
                    Text("Wait for Record")
                }
            }
        )
    }

    savedOnRecordEpochMs?.let { scheduledEpochMs ->
        val updatedSchedule = schedule.copy(scheduledStartEpochMs = scheduledEpochMs)
        val effectiveStartMs = updatedSchedule.nextEffectiveStartEpochMs(
            Calendar.getInstance().apply { timeInMillis = scheduledEpochMs - 1L }
        ) ?: scheduledEpochMs
        AlertDialog(
            onDismissRequest = { savedOnRecordEpochMs = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.RadioButtonChecked,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
            },
            title = { Text("Schedule Saved") },
            text = {
                Text(
                    text = "Scheduled to begin on ${RecordingSchedule.formatScheduledDayAndTime(effectiveStartMs)}. Once you press the Record button, the recorder will go idle in standby until that date and automatically begin recording.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { savedOnRecordEpochMs = null },
                    modifier = Modifier.testTag("schedule_later_saved_ok")
                ) {
                    Text("OK")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleForLaterDialog(
    schedule: RecordingSchedule,
    onDismiss: () -> Unit,
    onTurnOff: () -> Unit,
    onStartNowChosen: (Long) -> Unit,
    onStartOnRecordChosen: (Long) -> Unit
) {
    val nowMs = remember { System.currentTimeMillis() }
    val existingFuture = schedule.scheduledStartEpochMs?.takeIf { it > nowMs }

    val initialLocalCal = remember(existingFuture, schedule.mode) {
        if (existingFuture != null) {
            Calendar.getInstance().apply { timeInMillis = existingFuture }
        } else {
            val defaultMin = schedule.defaultStartMinuteForMode()
            val candidate = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, defaultMin / 60)
                set(Calendar.MINUTE, defaultMin % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (candidate.timeInMillis <= nowMs + 60_000L) {
                candidate.add(Calendar.DAY_OF_MONTH, 1)
            }
            candidate
        }
    }

    val todayUtcMidnight = remember {
        val localNow = Calendar.getInstance()
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                localNow.get(Calendar.YEAR),
                localNow.get(Calendar.MONTH),
                localNow.get(Calendar.DAY_OF_MONTH)
            )
        }.timeInMillis
    }

    val initialSelectedUtcMillis = remember(initialLocalCal) {
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                initialLocalCal.get(Calendar.YEAR),
                initialLocalCal.get(Calendar.MONTH),
                initialLocalCal.get(Calendar.DAY_OF_MONTH)
            )
        }.timeInMillis
    }

    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialSelectedUtcMillis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                return utcTimeMillis >= todayUtcMidnight
            }

            override fun isSelectableYear(year: Int): Boolean {
                val curYear = Calendar.getInstance().get(Calendar.YEAR)
                return year >= curYear
            }
        }
    )

    var selectedMinuteOfDay by remember {
        mutableIntStateOf(
            initialLocalCal.get(Calendar.HOUR_OF_DAY) * 60 + initialLocalCal.get(Calendar.MINUTE)
        )
    }
    var showTimePicker by remember { mutableStateOf(false) }

    val candidateEpochMs = remember(datePickerState.selectedDateMillis, selectedMinuteOfDay) {
        val utcMillis = datePickerState.selectedDateMillis ?: initialSelectedUtcMillis
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcMillis
        }
        Calendar.getInstance().apply {
            set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
            set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, selectedMinuteOfDay / 60)
            set(Calendar.MINUTE, selectedMinuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    val isValidFuture = candidateEpochMs > System.currentTimeMillis() + 5_000L

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .padding(horizontal = 14.dp, vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 8.dp, top = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Schedule for Later",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Pick the start date & time",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (existingFuture != null) {
                            TextButton(
                                onClick = onTurnOff,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.testTag("schedule_later_dialog_turn_off")
                            ) {
                                Text("Turn Off")
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Cancel")
                        }
                    }
                }

                DatePicker(
                    state = datePickerState,
                    title = null,
                    headline = null,
                    showModeToggle = false,
                    colors = DatePickerDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TimeWindowField(
                        label = "START TIME ON SELECTED DATE",
                        minuteOfDay = selectedMinuteOfDay,
                        onClick = { showTimePicker = true },
                        testTag = "schedule_later_time_button",
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isValidFuture) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isValidFuture) {
                                "Will start ${RecordingSchedule.formatScheduledDayAndTime(candidateEpochMs)}"
                            } else {
                                "Please pick a future date or a later time today."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isValidFuture) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }

                    // Two clickable options below the date & time picker
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onStartOnRecordChosen(candidateEpochMs) },
                            enabled = isValidFuture,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("schedule_later_on_record")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RadioButtonChecked,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Start on Record",
                                maxLines = 1,
                                modifier = Modifier.autoScrollMarquee()
                            )
                        }

                        Button(
                            onClick = { onStartNowChosen(candidateEpochMs) },
                            enabled = isValidFuture,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("schedule_later_start_now")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Start Now",
                                maxLines = 1,
                                modifier = Modifier.autoScrollMarquee()
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTimePicker) {
        ScheduleTimePickerDialog(
            title = "Scheduled Start Time",
            initialMinuteOfDay = selectedMinuteOfDay,
            onDismiss = { showTimePicker = false },
            onConfirm = { newMinute ->
                selectedMinuteOfDay = newMinute
                showTimePicker = false
            }
        )
    }
}

@Composable
private fun ScheduleModeTile(
    mode: ScheduleMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.tertiary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("schedule_mode_${mode.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = iconForScheduleMode(mode),
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = mode.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    modifier = Modifier.autoScrollMarquee()
                )
                Text(
                    text = mode.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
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

@Composable
private fun TimeWindowField(
    label: String,
    minuteOfDay: Int,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = RecordingSchedule.formatTimeOfDayFull(minuteOfDay),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Icon(
                imageVector = Icons.Rounded.AccessTime,
                contentDescription = "Change $label time",
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleTimePickerDialog(
    title: String,
    initialMinuteOfDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val clamped = initialMinuteOfDay.mod(RecordingSchedule.MINUTES_PER_DAY)
    val state = rememberTimePickerState(
        initialHour = clamped / 60,
        initialMinute = clamped % 60,
        is24Hour = false
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            TimePicker(state = state)
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(state.hour * 60 + state.minute) },
                modifier = Modifier.testTag("schedule_time_picker_apply")
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun iconForScheduleMode(mode: ScheduleMode): ImageVector {
    return when (mode) {
        ScheduleMode.ALWAYS -> Icons.Rounded.AllInclusive
        ScheduleMode.DAY_ONLY -> Icons.Rounded.WbSunny
        ScheduleMode.SUNRISE_SUNSET -> Icons.Rounded.WbTwilight
        ScheduleMode.CUSTOM_WINDOW -> Icons.Rounded.NightsStay
    }
}

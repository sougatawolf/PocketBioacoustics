package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.audio.AudioQuality
import com.example.audio.RecordingFileFormat
import com.example.data.RecorderSettings
import com.example.util.Formatters

private val DURATION_PRESETS = listOf(
    30 to "30s",
    60 to "1m",
    300 to "5m",
    900 to "15m",
    1800 to "30m",
    3600 to "60m"
)

@Composable
fun RecordingDurationCard(
    recordingDurationSeconds: Int,
    quality: AudioQuality,
    fileFormat: RecordingFileFormat = RecordingFileFormat.WAV,
    isRecordingActive: Boolean,
    minDurationSeconds: Int = RecorderSettings.MIN_RECORDING_DURATION_SECONDS,
    isHandheldMode: Boolean = false,
    handheldDurationEnabled: Boolean = false,
    onHandheldDurationEnabledChanged: (Boolean) -> Unit = {},
    onDurationSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDurationLimited = !isHandheldMode || handheldDurationEnabled
    val clampedMinSeconds = minDurationSeconds.coerceIn(
        RecorderSettings.MIN_RECORDING_DURATION_SECONDS,
        RecorderSettings.MAX_RECORDING_DURATION_SECONDS
    )
    val effectiveDurationSeconds = recordingDurationSeconds.coerceIn(
        clampedMinSeconds,
        RecorderSettings.MAX_RECORDING_DURATION_SECONDS
    )
    val presets = remember(clampedMinSeconds) {
        DURATION_PRESETS.filter { it.first >= clampedMinSeconds }
    }
    var showExactPicker by remember { mutableStateOf(false) }
    var dragFraction by remember(clampedMinSeconds) { mutableStateOf<Float?>(null) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.AudioFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Recording Duration",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    val estimatedSize = Formatters.formatFileSize(
                        quality.estimateSegmentBytes(effectiveDurationSeconds, fileFormat)
                    )
                    val minShort = Formatters.formatDurationShort(clampedMinSeconds)
                    val durationShort = Formatters.formatDurationShort(effectiveDurationSeconds)
                    Text(
                        text = when {
                            !isDurationLimited ->
                                "Off • Continuous single ${fileFormat.label} until Stop"
                            isHandheldMode && isRecordingActive ->
                                "${fileFormat.label} fragment ($durationShort) • ~$estimatedSize / file"
                            isHandheldMode ->
                                "$minShort to 60m fragments per ${fileFormat.label} • ~$estimatedSize / file"
                            isRecordingActive ->
                                "${fileFormat.label} file length • ~$estimatedSize / file"
                            else ->
                                "$minShort to 60m per ${fileFormat.label} • ~$estimatedSize / file"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.autoScrollMarquee()
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (isDurationLimited) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showExactPicker = true }
                            .testTag("recording_duration_exact_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = Formatters.formatRecordingDurationVerbose(effectiveDurationSeconds),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Enter custom recording duration",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.testTag("recording_duration_off_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AllInclusive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "OFF",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            if (isHandheldMode) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isOff = !handheldDurationEnabled
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isOff) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isOff) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onHandheldDurationEnabledChanged(false) }
                            .testTag("recording_duration_turn_off_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                tint = if (isOff) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isOff) "Off" else "Turn Off",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isOff) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (isOff) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.autoScrollMarquee()
                            )
                        }
                    }

                    val isCustom = handheldDurationEnabled
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isCustom) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isCustom) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onHandheldDurationEnabledChanged(true) }
                            .testTag("recording_duration_custom_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = if (isCustom) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Custom",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isCustom) FontWeight.Bold else FontWeight.SemiBold
                                ),
                                color = if (isCustom) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.autoScrollMarquee()
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isDurationLimited) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        presets.forEach { (seconds, label) ->
                            val selected = effectiveDurationSeconds == seconds
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onDurationSelected(seconds) }
                                    .testTag("duration_preset_$label")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSecondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                val step = durationStepDeltaFor(effectiveDurationSeconds, decrement = true)
                                onDurationSelected(
                                    (effectiveDurationSeconds - step).coerceAtLeast(clampedMinSeconds)
                                )
                            },
                            enabled = effectiveDurationSeconds > clampedMinSeconds,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("duration_decrease_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = "Decrease recording duration"
                            )
                        }

                        Slider(
                            value = dragFraction ?: Formatters.durationSecondsToSliderFraction(
                                seconds = effectiveDurationSeconds,
                                minSeconds = clampedMinSeconds
                            ),
                            onValueChange = { fraction ->
                                dragFraction = fraction
                                onDurationSelected(
                                    Formatters.durationSliderFractionToSeconds(
                                        fraction = fraction,
                                        minSeconds = clampedMinSeconds
                                    )
                                )
                            },
                            onValueChangeFinished = {
                                dragFraction = null
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.secondary,
                                activeTrackColor = MaterialTheme.colorScheme.secondary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                                .testTag("duration_slider")
                        )

                        FilledTonalIconButton(
                            onClick = {
                                val step = durationStepDeltaFor(effectiveDurationSeconds, decrement = false)
                                onDurationSelected(
                                    (effectiveDurationSeconds + step).coerceAtMost(
                                        RecorderSettings.MAX_RECORDING_DURATION_SECONDS
                                    )
                                )
                            },
                            enabled = effectiveDurationSeconds < RecorderSettings.MAX_RECORDING_DURATION_SECONDS,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("duration_increase_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Increase recording duration"
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = Formatters.formatRecordingDurationVerbose(clampedMinSeconds),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "5 min",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "60 min",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showExactPicker && isDurationLimited) {
        ExactRecordingDurationDialog(
            initialSeconds = effectiveDurationSeconds,
            minSeconds = clampedMinSeconds,
            onDismiss = { showExactPicker = false },
            onConfirm = { newSeconds ->
                onDurationSelected(newSeconds)
                showExactPicker = false
            }
        )
    }
}

private fun durationStepDeltaFor(currentSeconds: Int, decrement: Boolean): Int {
    return when {
        decrement && currentSeconds <= 120 -> 15
        !decrement && currentSeconds < 120 -> 15
        decrement && currentSeconds <= 600 -> 60
        !decrement && currentSeconds < 600 -> 60
        else -> 300
    }
}

@Composable
private fun ExactRecordingDurationDialog(
    initialSeconds: Int,
    minSeconds: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var minutesText by remember { mutableStateOf((initialSeconds / 60).toString()) }
    var secondsText by remember { mutableStateOf((initialSeconds % 60).toString()) }

    val parsedMinutes = minutesText.toIntOrNull()?.coerceIn(0, 60) ?: 0
    val parsedSeconds = secondsText.toIntOrNull()?.coerceIn(0, 59) ?: 0
    val totalSeconds = (parsedMinutes * 60 + parsedSeconds)
    val isValid = totalSeconds in minSeconds..RecorderSettings.MAX_RECORDING_DURATION_SECONDS
    val minMin = minSeconds / 60
    val minRemSec = minSeconds % 60
    val minVerbose = if (minSeconds >= 60 && minRemSec == 0) {
        if (minMin == 1) "1 minute" else "$minMin minutes"
    } else {
        "$minSeconds seconds"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom Recording Duration") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Set each audio file recording length between $minVerbose and 60 minutes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { input ->
                            if (input.length <= 2 && input.all { it.isDigit() }) {
                                minutesText = input
                            }
                        },
                        label = { Text("Minutes (0-60)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_duration_minutes_input")
                    )
                    OutlinedTextField(
                        value = secondsText,
                        onValueChange = { input ->
                            if (input.length <= 2 && input.all { it.isDigit() }) {
                                secondsText = input
                            }
                        },
                        label = { Text("Seconds (0-59)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_duration_seconds_input")
                    )
                }
                if (!isValid) {
                    Text(
                        text = String.format(
                            java.util.Locale.US,
                            "Duration must be between %dm %02ds and 60m 00s.",
                            minMin,
                            minRemSec
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        totalSeconds.coerceIn(
                            minSeconds,
                            RecorderSettings.MAX_RECORDING_DURATION_SECONDS
                        )
                    )
                },
                enabled = isValid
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

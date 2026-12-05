package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.AirplanemodeInactive
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.BatteryUsageEstimate
import com.example.audio.openAirplaneModeSettings
import com.example.data.RecorderSettings
import com.example.util.Formatters
import java.util.Locale
import kotlin.math.roundToInt

private val BATTERY_THRESHOLD_PRESETS = listOf(5, 10, 15, 20, 30, 50)

/**
 * Interactive Canvas-drawn battery guard & runtime widget sitting directly beside the Record/Stop button.
 * Tapping opens the Battery Guard & Runtime configuration dialog.
 */
@Composable
fun BatteryIconGraphic(
    estimate: BatteryUsageEstimate,
    protectionEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeColor = MaterialTheme.colorScheme.tertiary
    val cautionColor = MaterialTheme.colorScheme.secondary
    val dangerColor = MaterialTheme.colorScheme.primary
    val outlineColor = MaterialTheme.colorScheme.outline
    val surfaceBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val meterBg = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.65f)

    val podShape = RoundedCornerShape(
        topStart = 12.dp,
        bottomStart = 12.dp,
        topEnd = 20.dp,
        bottomEnd = 20.dp
    )

    val fillColor = when {
        estimate.isBlockedByThreshold -> dangerColor
        estimate.isCharging -> safeColor
        protectionEnabled && estimate.levelPercent <= estimate.thresholdPercent + 10 -> cautionColor
        estimate.levelPercent <= 15 -> dangerColor
        else -> safeColor
    }

    val containerBg = if (estimate.isBlockedByThreshold) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    } else {
        surfaceBg
    }

    val borderStroke = when {
        estimate.isBlockedByThreshold -> BorderStroke(1.2.dp, dangerColor.copy(alpha = 0.8f))
        protectionEnabled -> BorderStroke(1.dp, cautionColor.copy(alpha = 0.48f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    val glowAlpha = when {
        estimate.isBlockedByThreshold -> 0.2f
        estimate.isCharging || protectionEnabled -> 0.14f
        else -> 0.08f
    }

    val runtimeShort = when {
        estimate.isBlockedByThreshold -> "LOW"
        else -> Formatters.formatEstimatedRuntime(estimate.estimatedMinutesRemaining)
            .substringBefore(" ")
    }
    val guardLabel = if (protectionEnabled) "Min ${estimate.thresholdPercent}%" else "Off"

    Surface(
        shape = podShape,
        color = containerBg,
        border = borderStroke,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(podShape)
            .clickable(onClick = onClick)
            .testTag("transport_battery_graphic")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                fillColor.copy(alpha = glowAlpha),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.26f),
                            radius = size.maxDimension * 0.75f
                        )
                    )
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(width = 42.dp, height = 28.dp)
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val w = size.width
                        val h = size.height

                        // Outer recessed instrument bezel matching Low Cut pod
                        drawRoundRect(
                            color = meterBg,
                            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
                        )
                        drawRoundRect(
                            color = fillColor.copy(alpha = 0.24f),
                            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
                            style = Stroke(width = 1.dp.toPx())
                        )

                        // Horizontal field-recorder battery gauge inside bezel
                        val capWidth = 2.6.dp.toPx()
                        val capGap = 1.2.dp.toPx()
                        val padX = 5.dp.toPx()
                        val padY = 6.dp.toPx()
                        val bodyWidth = (w - padX * 2f - capWidth - capGap).coerceAtLeast(14f)
                        val bodyHeight = (h - padY * 2f).coerceAtLeast(10f)
                        val strokePx = 1.4.dp.toPx()
                        val innerPad = strokePx + 1.4.dp.toPx()

                        // Positive terminal cap on right
                        val capHeight = bodyHeight * 0.46f
                        drawRoundRect(
                            color = if (estimate.isBlockedByThreshold) dangerColor else outlineColor,
                            topLeft = Offset(padX + bodyWidth + capGap, (h - capHeight) / 2f),
                            size = Size(capWidth, capHeight),
                            cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx())
                        )

                        // Battery casing outline
                        drawRoundRect(
                            color = if (estimate.isBlockedByThreshold) dangerColor else outlineColor,
                            topLeft = Offset(padX, padY),
                            size = Size(bodyWidth, bodyHeight),
                            cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
                            style = Stroke(width = strokePx)
                        )

                        // Charge fill bar (left to right)
                        val innerWidth = (bodyWidth - innerPad * 2f).coerceAtLeast(2f)
                        val innerHeight = (bodyHeight - innerPad * 2f).coerceAtLeast(2f)
                        val levelFrac = (estimate.levelPercent / 100f).coerceIn(0f, 1f)
                        val fillWidth = (innerWidth * levelFrac).coerceAtLeast(
                            if (estimate.levelPercent > 0) 2.dp.toPx() else 0f
                        )

                        if (fillWidth > 0f) {
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        fillColor.copy(alpha = 0.82f),
                                        fillColor
                                    ),
                                    startX = padX + innerPad,
                                    endX = padX + innerPad + fillWidth
                                ),
                                topLeft = Offset(padX + innerPad, padY + innerPad),
                                size = Size(fillWidth, innerHeight),
                                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                            )
                        }

                        // Vertical cutoff guard tick line across gauge
                        if (protectionEnabled) {
                            val threshFrac = (estimate.thresholdPercent / 100f).coerceIn(0.05f, 0.95f)
                            val threshX = padX + innerPad + innerWidth * threshFrac
                            drawLine(
                                color = cautionColor,
                                start = Offset(threshX, padY + 0.8.dp.toPx()),
                                end = Offset(threshX, padY + bodyHeight - 0.8.dp.toPx()),
                                strokeWidth = 1.5.dp.toPx()
                            )
                        }
                    }

                    if (estimate.isCharging) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = "Charging",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(13.dp)
                        )
                    } else if (estimate.isBlockedByThreshold) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "Low battery guard active",
                            tint = dangerColor,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                Text(
                    text = "${estimate.levelPercent}% • $runtimeShort",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (estimate.isBlockedByThreshold) {
                        dangerColor
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    modifier = Modifier.autoScrollMarquee()
                )
                Text(
                    text = if (estimate.isCharging) "CHG • $guardLabel" else "Guard $guardLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        estimate.isBlockedByThreshold -> dangerColor
                        protectionEnabled -> cautionColor
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    modifier = Modifier.autoScrollMarquee()
                )
            }
        }
    }
}

@Composable
fun BatterySettingsCard(
    estimate: BatteryUsageEstimate,
    protectionEnabled: Boolean,
    thresholdPercent: Int,
    onProtectionChanged: (Boolean) -> Unit,
    onThresholdChanged: (Int) -> Unit,
    batterySaverActive: Boolean = false,
    batterySaverReasonLabel: String? = null,
    onDismiss: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var dragPercent by remember { mutableStateOf<Float?>(null) }

    val activeBorder = if (estimate.isBlockedByThreshold) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = activeBorder
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when {
                                estimate.isBlockedByThreshold -> Icons.Rounded.BatteryAlert
                                estimate.isCharging -> Icons.Rounded.BatteryChargingFull
                                else -> Icons.Rounded.BatteryStd
                            },
                            contentDescription = null,
                            tint = when {
                                estimate.isBlockedByThreshold -> MaterialTheme.colorScheme.primary
                                estimate.isCharging -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.secondary
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Battery Guard & Runtime",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    val statusSubtitle = when {
                        estimate.isBlockedByThreshold ->
                            "Blocked: ${estimate.levelPercent}% < $thresholdPercent% safety limit"
                        estimate.isCharging && protectionEnabled ->
                            "Charging (${estimate.levelPercent}%) • Cutoff armed at $thresholdPercent%"
                        protectionEnabled ->
                            "Auto-pauses below $thresholdPercent% to protect field device"
                        else ->
                            "Battery cutoff disabled (monitoring usage only)"
                    }
                    Text(
                        text = statusSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (estimate.isBlockedByThreshold) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (protectionEnabled) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        1.dp,
                        if (protectionEnabled) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                    modifier = Modifier.testTag("battery_threshold_badge")
                ) {
                    Text(
                        text = if (protectionEnabled) "Min $thresholdPercent%" else "Off",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (protectionEnabled) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Runtime & Battery Usage Telemetry Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BatteryStatBox(
                    label = if (protectionEnabled) "RUNS TO $thresholdPercent%" else "EST. RUNTIME",
                    value = if (estimate.isBlockedByThreshold) {
                        "0m"
                    } else {
                        Formatters.formatEstimatedRuntime(estimate.estimatedMinutesRemaining)
                    },
                    highlight = !estimate.isBlockedByThreshold,
                    modifier = Modifier.weight(1f)
                )
                BatteryStatBox(
                    label = "EST. DRAIN",
                    value = String.format(Locale.US, "%.1f%%/hr", estimate.estimatedDrainPercentPerHour),
                    highlight = false,
                    modifier = Modifier.weight(1f)
                )
                BatteryStatBox(
                    label = if (estimate.sessionUsedPercent > 0) "USED NOW" else "AVG DRAW",
                    value = if (estimate.sessionUsedPercent > 0) {
                        "${estimate.sessionUsedPercent}%"
                    } else {
                        "${estimate.estimatedAverageCurrentMa} mA"
                    },
                    highlight = false,
                    modifier = Modifier.weight(1f)
                )
            }

            // Protection Toggle Row
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onProtectionChanged(!protectionEnabled) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Low-Battery Auto-Pause",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Block start & pause recording below $thresholdPercent%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = protectionEnabled,
                        onCheckedChange = onProtectionChanged,
                        modifier = Modifier.testTag("battery_protection_switch")
                    )
                }
            }

            // Threshold Preset Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .alpha(if (protectionEnabled) 1f else 0.45f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BATTERY_THRESHOLD_PRESETS.forEach { preset ->
                    val selected = protectionEnabled && thresholdPercent == preset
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
                            .clickable(enabled = protectionEnabled) { onThresholdChanged(preset) }
                            .testTag("battery_preset_$preset")
                    ) {
                        Text(
                            text = "$preset%",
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

            // Threshold Slider + Step Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (protectionEnabled) 1f else 0.45f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = {
                        onThresholdChanged(
                            (thresholdPercent - 5).coerceAtLeast(
                                RecorderSettings.MIN_BATTERY_THRESHOLD_PERCENT
                            )
                        )
                    },
                    enabled = protectionEnabled &&
                        thresholdPercent > RecorderSettings.MIN_BATTERY_THRESHOLD_PERCENT,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("battery_threshold_decrease")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease battery threshold"
                    )
                }

                Slider(
                    value = dragPercent ?: thresholdPercent.toFloat(),
                    onValueChange = { raw ->
                        dragPercent = raw
                        onThresholdChanged(raw.roundToInt())
                    },
                    onValueChangeFinished = { dragPercent = null },
                    valueRange = RecorderSettings.MIN_BATTERY_THRESHOLD_PERCENT.toFloat()..
                        RecorderSettings.MAX_BATTERY_THRESHOLD_PERCENT.toFloat(),
                    enabled = protectionEnabled,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.secondary,
                        activeTrackColor = MaterialTheme.colorScheme.secondary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .testTag("battery_threshold_slider")
                )

                FilledTonalIconButton(
                    onClick = {
                        onThresholdChanged(
                            (thresholdPercent + 5).coerceAtMost(
                                RecorderSettings.MAX_BATTERY_THRESHOLD_PERCENT
                            )
                        )
                    },
                    enabled = protectionEnabled &&
                        thresholdPercent < RecorderSettings.MAX_BATTERY_THRESHOLD_PERCENT,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("battery_threshold_increase")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase battery threshold"
                    )
                }
            }

            // Live Airplane Mode Radio Status & Settings Shortcut
            val settingsContext = LocalContext.current
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (estimate.airplaneModeActive) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    1.dp,
                    if (estimate.airplaneModeActive) {
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("battery_airplane_mode_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (estimate.airplaneModeActive) {
                                Icons.Rounded.AirplanemodeActive
                            } else {
                                Icons.Rounded.AirplanemodeInactive
                            },
                            contentDescription = null,
                            tint = if (estimate.airplaneModeActive) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Airplane Mode",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (estimate.airplaneModeActive) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                ) {
                                    Text(
                                        text = if (estimate.airplaneModeActive) "On" else "Off",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = if (estimate.airplaneModeActive) {
                                            MaterialTheme.colorScheme.onTertiary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (estimate.airplaneModeActive) {
                                    "Radios off • Saving ~${estimate.airplaneModeSavedMa} mA"
                                } else {
                                    "Turn on to reduce cellular & Wi-Fi drain"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    FilledTonalButton(
                        onClick = { openAirplaneModeSettings(settingsContext) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("battery_airplane_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Open Airplane Mode settings",
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            // Bottom Read-Only Notice: Automatic Battery Saver
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (batterySaverActive) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    1.dp,
                    if (batterySaverActive) {
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auto_battery_saver_info")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = if (batterySaverActive) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Automatic Battery Saver",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (batterySaverActive) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ) {
                            Text(
                                text = if (batterySaverActive) {
                                    batterySaverReasonLabel ?: "Active"
                                } else {
                                    "Auto"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (batterySaverActive) {
                                    MaterialTheme.colorScheme.onTertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = "Battery Saver turns on automatically when the screen is off or after 2 minutes of continuous recording without changing recording quality.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (onDismiss != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    androidx.compose.material3.TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("battery_guard_done_button")
                    ) {
                        Text("Done")
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryStatBox(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .autoScrollMarquee()
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (highlight) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .autoScrollMarquee()
            )
        }
    }
}

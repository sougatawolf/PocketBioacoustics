package com.example.ui.components

import android.media.AudioDeviceInfo
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsInputComponent
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.AudioCapabilities
import com.example.audio.AudioInputSource
import com.example.audio.MicrophoneOption

@Composable
fun MicrophoneCompactButton(
    capabilities: AudioCapabilities,
    selectedMicKey: String,
    selectedInputSource: AudioInputSource,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val effectiveKey = if (capabilities.isSelectedMicDisconnected) {
        MicrophoneOption.KEY_AUTO
    } else {
        selectedMicKey
    }
    val activeOption = capabilities.availableMicrophones.firstOrNull {
        it.stableKey == effectiveKey
    }
    val isCustomized = effectiveKey != MicrophoneOption.KEY_AUTO ||
        selectedInputSource != AudioInputSource.MIC
    val isDisconnected = capabilities.isSelectedMicDisconnected

    val buttonText = buildString {
        when {
            isDisconnected -> append("Mic: Auto (Unplugged)")
            effectiveKey == MicrophoneOption.KEY_AUTO -> append("Mic Input • Auto")
            activeOption != null -> append("Mic: ${activeOption.label}")
            else -> append("Mic Input")
        }
        if (selectedInputSource != AudioInputSource.MIC) {
            append(" • ${selectedInputSource.shortLabel}")
        }
    }

    val containerColor = when {
        isDisconnected -> MaterialTheme.colorScheme.primaryContainer
        expanded || isCustomized -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        isDisconnected -> MaterialTheme.colorScheme.onPrimaryContainer
        expanded || isCustomized -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderColor = when {
        isDisconnected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        expanded || isCustomized -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggleExpand)
            .testTag("mic_options_toggle_button")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (isDisconnected) {
                    Icons.Rounded.Warning
                } else {
                    activeOption?.let(::iconForMicOption) ?: Icons.Rounded.Mic
                },
                contentDescription = "Toggle microphone input options",
                tint = contentColor,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = buttonText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .autoScrollMarquee()
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Hide microphone options" else "Show microphone options",
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun MicrophoneOptionsDrawer(
    capabilities: AudioCapabilities,
    selectedMicKey: String,
    selectedInputSource: AudioInputSource,
    isRecordingActive: Boolean,
    onMicSelected: (String) -> Unit,
    onInputSourceSelected: (AudioInputSource) -> Unit,
    onRefreshMicrophones: () -> Unit,
    modifier: Modifier = Modifier
) {
    val effectiveSelectedKey = if (capabilities.isSelectedMicDisconnected) {
        MicrophoneOption.KEY_AUTO
    } else {
        selectedMicKey
    }
    val activeOption = capabilities.availableMicrophones.firstOrNull {
        it.stableKey == effectiveSelectedKey
    } ?: capabilities.availableMicrophones.firstOrNull()

    val badgeLabel = when {
        isRecordingActive -> "LOCKED"
        capabilities.isSelectedMicDisconnected -> "UNPLUGGED"
        effectiveSelectedKey == MicrophoneOption.KEY_AUTO -> "AUTO"
        activeOption?.deviceType == AudioDeviceInfo.TYPE_USB_DEVICE ||
            activeOption?.deviceType == AudioDeviceInfo.TYPE_USB_HEADSET ||
            activeOption?.deviceType == AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
        activeOption?.deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            activeOption?.deviceType == AudioDeviceInfo.TYPE_BLE_HEADSET -> "BT"
        activeOption?.isExternal == true -> "EXT"
        else -> "BUILT-IN"
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.28f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("mic_options_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Microphone Source",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when {
                            capabilities.isSelectedMicDisconnected ->
                                "Saved mic disconnected • Using Auto fallback"
                            activeOption != null && activeOption.detailLabel.isNotBlank() ->
                                "${activeOption.label} • ${activeOption.detailLabel}"
                            else -> capabilities.inputDeviceLabel ?: "System automatic mic"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (capabilities.isSelectedMicDisconnected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .alpha(if (isRecordingActive || capabilities.isProbing) 0.5f else 1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !isRecordingActive && !capabilities.isProbing) {
                                onRefreshMicrophones()
                            }
                            .testTag("refresh_microphones_button")
                    ) {
                        Box(
                            modifier = Modifier.padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh available microphones",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (capabilities.isSelectedMicDisconnected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        },
                        border = BorderStroke(
                            1.dp,
                            if (capabilities.isSelectedMicDisconnected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                            }
                        ),
                        modifier = Modifier.testTag("active_mic_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isRecordingActive) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (capabilities.isSelectedMicDisconnected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                capabilities.availableMicrophones.forEach { option ->
                    val selected = option.stableKey == effectiveSelectedKey
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.tertiary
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
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .alpha(if (isRecordingActive) 0.65f else 1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !isRecordingActive) {
                                onMicSelected(option.stableKey)
                            }
                            .testTag("mic_option_${option.stableKey}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = iconForMicOption(option),
                                contentDescription = null,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.onTertiary
                                } else if (option.isExternal) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(17.dp)
                            )
                            Column {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                                    ),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onTertiary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1
                                )
                                Text(
                                    text = option.detailLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onTertiary.copy(alpha = 0.85f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Input Processing",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (selectedInputSource == AudioInputSource.UNPROCESSED && !capabilities.unprocessedSupported) {
                    Text(
                        text = "Uses Voice fallback",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            Spacer(modifier = Modifier.height(7.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioInputSource.entries.forEach { source ->
                    val selected = source == selectedInputSource
                    Surface(
                        shape = RoundedCornerShape(10.dp),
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
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .alpha(if (isRecordingActive) 0.65f else 1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !isRecordingActive) {
                                onInputSourceSelected(source)
                            }
                            .testTag("input_source_${source.name}")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = source.shortLabel,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = when {
                    isRecordingActive ->
                        "Microphone & input processing are locked during active recording."
                    activeOption?.deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ->
                        "Bluetooth HFP routes via voice channel (up to 16 kHz) when recording starts."
                    else ->
                        "${selectedInputSource.label}: ${selectedInputSource.description}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun iconForMicOption(option: MicrophoneOption): ImageVector {
    if (option.stableKey == MicrophoneOption.KEY_AUTO) {
        return Icons.Rounded.AutoAwesome
    }
    return when (option.deviceType) {
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> Icons.Rounded.Usb
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> Icons.Rounded.Headset
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET -> Icons.Rounded.Bluetooth
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> Icons.Rounded.SettingsInputComponent
        else -> Icons.Rounded.Mic
    }
}

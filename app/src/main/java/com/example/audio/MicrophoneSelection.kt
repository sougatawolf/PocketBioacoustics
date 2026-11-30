package com.example.audio

import android.media.AudioDeviceInfo
import android.media.MediaRecorder
import java.util.Locale

enum class AudioInputSource(
    val label: String,
    val shortLabel: String,
    val description: String,
    val mediaRecorderSource: Int
) {
    UNPROCESSED(
        label = "Raw (Unprocessed)",
        shortLabel = "Raw",
        description = "Bypasses Android AGC & noise reduction for flat bioacoustics",
        mediaRecorderSource = MediaRecorder.AudioSource.UNPROCESSED
    ),
    MIC(
        label = "Standard (Main Mic)",
        shortLabel = "Standard",
        description = "Default Android microphone capture & tuning",
        mediaRecorderSource = MediaRecorder.AudioSource.MIC
    ),
    CAMCORDER(
        label = "Rear / Camcorder",
        shortLabel = "Rear / Field",
        description = "Routes to rear/field mic tuning on unified-HAL phones",
        mediaRecorderSource = MediaRecorder.AudioSource.CAMCORDER
    ),
    VOICE_RECOGNITION(
        label = "Noise-Reduced (Voice)",
        shortLabel = "Noise-Reduced",
        description = "Secondary / noise-suppressed speech-band mic routing",
        mediaRecorderSource = MediaRecorder.AudioSource.VOICE_RECOGNITION
    );

    companion object {
        fun fromStoredName(name: String?): AudioInputSource {
            return entries.firstOrNull { it.name == name } ?: MIC
        }
    }
}

data class MicrophoneOption(
    val stableKey: String,
    val deviceId: Int,
    val label: String,
    val detailLabel: String,
    val deviceType: Int,
    val isBuiltIn: Boolean = false,
    val isExternal: Boolean = false,
    val reportedSampleRates: List<Int> = emptyList(),
    val directionalityLabel: String? = null,
    val isAvailable: Boolean = true
) {
    val maxReportedRateHz: Int?
        get() = reportedSampleRates.maxOrNull()

    companion object {
        const val KEY_AUTO = "auto"

        fun autoOption(activeLabel: String? = null): MicrophoneOption {
            return MicrophoneOption(
                stableKey = KEY_AUTO,
                deviceId = -1,
                label = "Auto (Default)",
                detailLabel = activeLabel?.let { "Uses $it" } ?: "System automatic mic",
                deviceType = AudioDeviceInfo.TYPE_UNKNOWN,
                isBuiltIn = false,
                isExternal = false,
                isAvailable = true
            )
        }
    }
}

object MicrophoneDescriptorHelper {

    private val SUPPORTED_INPUT_DEVICE_TYPES = setOf(
        AudioDeviceInfo.TYPE_BUILTIN_MIC,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET
    )

    fun isSelectableInputType(deviceType: Int): Boolean {
        return deviceType in SUPPORTED_INPUT_DEVICE_TYPES
    }

    fun isBluetoothType(deviceType: Int): Boolean {
        return deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            deviceType == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    fun isBluetoothScoType(deviceType: Int): Boolean {
        return deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    }

    fun buildStableKey(
        deviceType: Int,
        address: String?,
        productName: String?,
        duplicateOrdinal: Int = 0
    ): String {
        val cleanAddress = address.orEmpty().trim()
        val cleanProduct = productName.orEmpty().trim()
        val base = "$deviceType|$cleanAddress|$cleanProduct"
        return if (duplicateOrdinal <= 0) base else "$base#$duplicateOrdinal"
    }

    fun classifyBuiltInRole(
        address: String?,
        productName: String?,
        positionY: Float?,
        positionZ: Float?,
        allBuiltInYPositions: List<Float>,
        indexAmongBuiltIns: Int,
        totalBuiltIns: Int
    ): String {
        val combined = "${address.orEmpty()} ${productName.orEmpty()}".lowercase(Locale.US)
        when {
            "bottom" in combined || "main" in combined || "primary" in combined ->
                return "Main Mic (Bottom)"
            "top" in combined || "anc" in combined || "noise" in combined || "secondary" in combined || "sub" in combined ->
                return "Top / Noise-Cancelling Mic"
            "back" in combined || "rear" in combined || "cam" in combined ->
                return "Rear / Camera Mic"
            "front" in combined ->
                return "Front Mic"
        }

        if (totalBuiltIns > 1 && positionY != null && allBuiltInYPositions.size >= 2) {
            val minY = allBuiltInYPositions.minOrNull() ?: positionY
            val maxY = allBuiltInYPositions.maxOrNull() ?: positionY
            val span = maxY - minY
            if (span > 0.02f) {
                if (positionY >= maxY - span * 0.25f) {
                    return "Top / Noise-Cancelling Mic"
                }
                if (positionY <= minY + span * 0.25f) {
                    return "Main Mic (Bottom)"
                }
                if (positionZ != null && positionZ < 0f) {
                    return "Rear / Camera Mic"
                }
            }
        }

        return if (totalBuiltIns > 1) {
            when (indexAmongBuiltIns) {
                0 -> "Built-in Mic 1 (Main)"
                1 -> "Built-in Mic 2 (Top / NC)"
                2 -> "Built-in Mic 3 (Rear)"
                else -> "Built-in Mic ${indexAmongBuiltIns + 1}"
            }
        } else {
            "Built-in Mic"
        }
    }

    fun labelForExternalType(deviceType: Int, productName: String?): String {
        val cleanProduct = productName?.trim()?.takeIf { it.isNotEmpty() }
        return when (deviceType) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> {
                if (cleanProduct != null) "USB Mic ($cleanProduct)" else "USB-C External Mic"
            }
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> {
                if (cleanProduct != null) "Wired Mic ($cleanProduct)" else "Wired Headset Mic"
            }
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> {
                if (cleanProduct != null) "Line In ($cleanProduct)" else "Line-In Audio"
            }
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET -> {
                if (cleanProduct != null) "Bluetooth ($cleanProduct)" else "Bluetooth Mic"
            }
            else -> cleanProduct ?: "External Mic"
        }
    }

    fun directionalityLabel(directionality: Int): String? {
        return when (directionality) {
            1 -> "Omnidirectional"
            2 -> "Bi-directional"
            3 -> "Cardioid"
            4 -> "Hyper-cardioid"
            5 -> "Super-cardioid"
            else -> null
        }
    }

    /**
     * Filters candidate rates strictly against the currently selected microphone's reported hardware
     * sample rates (when reported by Android) and link transport limits (e.g. Bluetooth SCO HFP
     * caps at 16 kHz wideband speech). When [explicitDeviceRates] is empty on non-Bluetooth
     * HALs, AudioFlinger-supported rates remain eligible for live AudioRecord probing.
     */
    fun isCandidateRateAllowedForDevice(
        rateHz: Int,
        explicitDeviceRates: List<Int>,
        deviceType: Int = AudioDeviceInfo.TYPE_UNKNOWN
    ): Boolean {
        if (deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            val maxSco = explicitDeviceRates
                .filter { it <= 16000 }
                .maxOrNull()
                ?: 16000
            return rateHz <= maxSco
        }
        if (deviceType == AudioDeviceInfo.TYPE_BLE_HEADSET && explicitDeviceRates.isEmpty()) {
            return rateHz <= 48000
        }
        if (explicitDeviceRates.isEmpty()) return true
        val maxExplicit = explicitDeviceRates.maxOrNull() ?: return true
        if (rateHz > maxExplicit) return false
        val adaptiveCap = minOf(48000, maxExplicit)
        return rateHz in explicitDeviceRates || rateHz <= adaptiveCap
    }
}

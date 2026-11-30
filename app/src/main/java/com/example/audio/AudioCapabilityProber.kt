package com.example.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.MicrophoneInfo
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AudioCapabilities(
    val supportedRates: List<AudioQuality> = listOf(
        AudioQuality.VOICE_16K,
        AudioQuality.CD_44K,
        AudioQuality.PRO_48K
    ),
    val maxSampleRateHz: Int = 48000,
    val isHardwareVerified: Boolean = false,
    val isProbing: Boolean = true,
    val inputDeviceLabel: String? = null,
    val availableMicrophones: List<MicrophoneOption> = listOf(MicrophoneOption.autoOption()),
    val selectedMicKey: String = MicrophoneOption.KEY_AUTO,
    val resolvedMicKey: String = MicrophoneOption.KEY_AUTO,
    val isSelectedMicDisconnected: Boolean = false,
    val activeInputSource: AudioInputSource = AudioInputSource.MIC,
    val unprocessedSupported: Boolean = false
) {
    val maxQuality: AudioQuality
        get() = AudioQuality.fromSampleRate(maxSampleRateHz)

    fun isRateSupported(sampleRateHz: Int): Boolean {
        return supportedRates.any { it.sampleRateHz == sampleRateHz }
    }

    fun displayCandidateRates(): List<AudioQuality> {
        return AudioQuality.STANDARD_CANDIDATE_RATES.map { AudioQuality(it) }
    }

    fun closestSupported(preferredRateHz: Int): AudioQuality {
        if (supportedRates.isEmpty()) return AudioQuality.CD_44K
        supportedRates.firstOrNull { it.sampleRateHz == preferredRateHz }?.let { return it }
        return supportedRates
            .filter { it.sampleRateHz <= preferredRateHz }
            .maxByOrNull { it.sampleRateHz }
            ?: supportedRates.first()
    }
}

class AudioCapabilityProber(private val context: Context) {

    private val probeMutex = Mutex()
    private val _capabilities = MutableStateFlow(AudioCapabilities())
    val capabilities: StateFlow<AudioCapabilities> = _capabilities.asStateFlow()

    private val _deviceChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val deviceChanges: SharedFlow<Unit> = _deviceChanges.asSharedFlow()

    private val audioManager: AudioManager?
        get() = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private data class ResolvedDeviceEntry(
        val device: AudioDeviceInfo,
        val option: MicrophoneOption
    )

    init {
        audioManager?.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    if (addedDevices?.any { it.isSource } == true) {
                        _deviceChanges.tryEmit(Unit)
                    }
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    if (removedDevices?.any { it.isSource } == true) {
                        _deviceChanges.tryEmit(Unit)
                    }
                }
            },
            null
        )
    }

    fun isUnprocessedSupported(): Boolean {
        return audioManager?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)
            ?.equals("true", ignoreCase = true) == true
    }

    fun resolveEffectiveAudioSource(requested: AudioInputSource): Int {
        return when (requested) {
            AudioInputSource.UNPROCESSED -> {
                if (isUnprocessedSupported()) {
                    MediaRecorder.AudioSource.UNPROCESSED
                } else {
                    MediaRecorder.AudioSource.VOICE_RECOGNITION
                }
            }
            else -> requested.mediaRecorderSource
        }
    }

    fun findPreferredInputDevice(selectedMicKey: String): AudioDeviceInfo? {
        if (selectedMicKey.isBlank() || selectedMicKey == MicrophoneOption.KEY_AUTO) {
            return null
        }
        val entries = inspectInputDevices()
        entries.firstOrNull { it.option.stableKey == selectedMicKey }?.let { return it.device }
        // Fallback match by type|address in case productName string varied slightly
        val targetParts = selectedMicKey.split('|')
        if (targetParts.size >= 2) {
            val targetType = targetParts[0].toIntOrNull()
            val targetAddress = targetParts[1]
            if (targetType != null && targetAddress.isNotEmpty()) {
                entries.firstOrNull {
                    it.device.type == targetType &&
                        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.device.address else "") == targetAddress
                }?.let { return it.device }
            }
        }
        return null
    }

    fun resolveMicDisplayLabel(selectedMicKey: String): String {
        if (selectedMicKey.isBlank() || selectedMicKey == MicrophoneOption.KEY_AUTO) {
            val entries = inspectInputDevices()
            val defaultDevice = pickDefaultEntry(entries)
            return defaultDevice?.option?.label ?: "Auto (Default)"
        }
        val entries = inspectInputDevices()
        return entries.firstOrNull { it.option.stableKey == selectedMicKey }?.option?.label
            ?: "Auto (Fallback)"
    }

    suspend fun probe(
        selectedMicKey: String = MicrophoneOption.KEY_AUTO,
        inputSource: AudioInputSource = AudioInputSource.MIC,
        isRecordingActive: Boolean = false
    ): AudioCapabilities = probeMutex.withLock {
        if (isRecordingActive && !_capabilities.value.isProbing) {
            return _capabilities.value
        }

        _capabilities.value = _capabilities.value.copy(
            isProbing = true,
            selectedMicKey = selectedMicKey,
            activeInputSource = inputSource
        )

        val result = withContext(Dispatchers.IO) {
            performProbe(selectedMicKey = selectedMicKey, inputSource = inputSource)
        }
        _capabilities.value = result
        result
    }

    @SuppressLint("MissingPermission")
    private fun performProbe(
        selectedMicKey: String,
        inputSource: AudioInputSource
    ): AudioCapabilities {
        val hasMicPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val entries = inspectInputDevices()
        val defaultEntry = pickDefaultEntry(entries)

        val explicitMatch = if (selectedMicKey == MicrophoneOption.KEY_AUTO) {
            null
        } else {
            entries.firstOrNull { it.option.stableKey == selectedMicKey }
                ?: run {
                    val matchedDevice = findPreferredInputDevice(selectedMicKey)
                    matchedDevice?.let { dev -> entries.firstOrNull { it.device.id == dev.id } }
                }
        }

        val isDisconnected = selectedMicKey != MicrophoneOption.KEY_AUTO && explicitMatch == null
        val targetEntry = explicitMatch ?: defaultEntry
        val preferredDeviceForInit = if (selectedMicKey != MicrophoneOption.KEY_AUTO && explicitMatch != null) {
            explicitMatch.device
        } else {
            null
        }

        val targetDeviceType = targetEntry?.device?.type ?: AudioDeviceInfo.TYPE_UNKNOWN
        val targetDeviceRates = targetEntry?.option?.reportedSampleRates.orEmpty()
        val nativeOutputRate = audioManager
            ?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
            ?.toIntOrNull()
            ?.takeIf { it in 8000..384000 }

        val unprocessedSupported = isUnprocessedSupported()
        val effectiveAudioSource = resolveEffectiveAudioSource(inputSource)

        val verifiedRates = mutableListOf<Int>()
        for (rate in AudioQuality.STANDARD_CANDIDATE_RATES) {
            if (!MicrophoneDescriptorHelper.isCandidateRateAllowedForDevice(
                    rateHz = rate,
                    explicitDeviceRates = targetDeviceRates,
                    deviceType = targetDeviceType
                )
            ) {
                continue
            }

            val minBuf = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) continue

            if (hasMicPermission) {
                if (canInitializeAudioRecord(
                        sampleRateHz = rate,
                        minBufBytes = minBuf,
                        audioSource = effectiveAudioSource,
                        preferredDevice = preferredDeviceForInit
                    )
                ) {
                    verifiedRates.add(rate)
                }
            } else {
                val allowedPrePermission = if (targetDeviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                    rate <= 16000
                } else if (targetDeviceType == AudioDeviceInfo.TYPE_BLE_HEADSET && targetDeviceRates.isEmpty()) {
                    rate <= 48000
                } else if (targetDeviceRates.isNotEmpty()) {
                    true
                } else {
                    val ceiling = maxOf(48000, nativeOutputRate ?: 48000)
                    rate <= ceiling
                }
                if (allowedPrePermission) {
                    verifiedRates.add(rate)
                }
            }
        }

        if (verifiedRates.isEmpty()) {
            val fallbackCandidates = when {
                targetDeviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> listOf(8000, 16000)
                targetDeviceRates.isNotEmpty() ->
                    targetDeviceRates.filter { it in AudioQuality.STANDARD_CANDIDATE_RATES }
                else -> listOf(16000, 44100, 48000)
            }
            val validFallback = fallbackCandidates.filter { rate ->
                AudioRecord.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ) > 0
            }
            if (validFallback.isNotEmpty()) {
                verifiedRates.addAll(validFallback)
            } else {
                verifiedRates.add(
                    if (targetDeviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) 16000 else 44100
                )
            }
        }

        val sortedQualities = verifiedRates.distinct().sorted().map { AudioQuality(sampleRateHz = it) }
        val maxRate = sortedQualities.maxOf { it.sampleRateHz }
        val autoOption = MicrophoneOption.autoOption(activeLabel = defaultEntry?.option?.label)
        val allOptions = listOf(autoOption) + entries.map { it.option }

        val resolvedKey = explicitMatch?.option?.stableKey ?: MicrophoneOption.KEY_AUTO
        val activeLabel = when {
            explicitMatch != null -> explicitMatch.option.label
            defaultEntry != null -> "Auto (${defaultEntry.option.label})"
            else -> "Auto (Default Mic)"
        }

        return AudioCapabilities(
            supportedRates = sortedQualities,
            maxSampleRateHz = maxRate,
            isHardwareVerified = hasMicPermission,
            isProbing = false,
            inputDeviceLabel = activeLabel,
            availableMicrophones = allOptions,
            selectedMicKey = selectedMicKey,
            resolvedMicKey = resolvedKey,
            isSelectedMicDisconnected = isDisconnected,
            activeInputSource = inputSource,
            unprocessedSupported = unprocessedSupported
        )
    }

    private fun inspectInputDevices(): List<ResolvedDeviceEntry> {
        val rawDevices = audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS)
            ?.filter { MicrophoneDescriptorHelper.isSelectableInputType(it.type) }
            .orEmpty()
        if (rawDevices.isEmpty()) return emptyList()

        val micInfoByAddress = readMicrophoneInfoByAddress()
        val builtInDevices = rawDevices.filter { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        val allBuiltInYPositions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builtInDevices.mapNotNull { dev ->
                micInfoByAddress[dev.address]?.position?.y
            }
        } else {
            emptyList()
        }

        val seenSignatures = HashMap<String, Int>()
        var builtInIndex = 0

        return rawDevices.map { device ->
            val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                device.address
            } else {
                ""
            }
            val product = device.productName?.toString()
            val baseSig = "${device.type}|${address.trim()}|${product.orEmpty().trim()}"
            val ordinal = seenSignatures.getOrDefault(baseSig, 0)
            seenSignatures[baseSig] = ordinal + 1
            val stableKey = MicrophoneDescriptorHelper.buildStableKey(
                deviceType = device.type,
                address = address,
                productName = product,
                duplicateOrdinal = ordinal
            )

            val isBuiltIn = device.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
            val micInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && address.isNotBlank()) {
                micInfoByAddress[address]
            } else {
                null
            }
            val posY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) micInfo?.position?.y else null
            val posZ = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) micInfo?.position?.z else null
            val directionality = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && micInfo != null) {
                MicrophoneDescriptorHelper.directionalityLabel(micInfo.directionality)
            } else {
                null
            }

            val label = if (isBuiltIn) {
                val role = MicrophoneDescriptorHelper.classifyBuiltInRole(
                    address = address,
                    productName = product,
                    positionY = posY,
                    positionZ = posZ,
                    allBuiltInYPositions = allBuiltInYPositions,
                    indexAmongBuiltIns = builtInIndex,
                    totalBuiltIns = builtInDevices.size
                )
                builtInIndex++
                role
            } else {
                MicrophoneDescriptorHelper.labelForExternalType(device.type, product)
            }

            val deviceRates = device.sampleRates
                .filter { it in 8000..384000 }
                .distinct()
                .sorted()
            val effectiveMaxRate = when (device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO ->
                    deviceRates.filter { it <= 16000 }.maxOrNull() ?: 16000
                AudioDeviceInfo.TYPE_BLE_HEADSET ->
                    deviceRates.filter { it <= 48000 }.maxOrNull()
                else -> deviceRates.maxOrNull()
            }
            val maxRateLabel = effectiveMaxRate?.let { rate ->
                if (rate % 1000 == 0) "${rate / 1000}k max" else "${rate / 1000f}k max"
            } ?: when (device.type) {
                AudioDeviceInfo.TYPE_BLE_HEADSET -> "BLE Audio"
                else -> "Standard rates"
            }

            val detailParts = buildList {
                add(maxRateLabel)
                if (device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                    add("BT HFP")
                }
                directionality?.let { add(it) }
                if (address.isNotBlank() && isBuiltIn && !address.equals("bottom", true)) {
                    add(address)
                }
            }

            ResolvedDeviceEntry(
                device = device,
                option = MicrophoneOption(
                    stableKey = stableKey,
                    deviceId = device.id,
                    label = label,
                    detailLabel = detailParts.joinToString(" • "),
                    deviceType = device.type,
                    isBuiltIn = isBuiltIn,
                    isExternal = !isBuiltIn,
                    reportedSampleRates = deviceRates,
                    directionalityLabel = directionality,
                    isAvailable = true
                )
            )
        }
    }

    private fun readMicrophoneInfoByAddress(): Map<String, MicrophoneInfo> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return emptyMap()
        return try {
            val list = audioManager?.microphones.orEmpty()
            val map = HashMap<String, MicrophoneInfo>(list.size)
            for (info in list) {
                val addr = info.address
                if (!addr.isNullOrBlank() && !map.containsKey(addr)) {
                    map[addr] = info
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun pickDefaultEntry(entries: List<ResolvedDeviceEntry>): ResolvedDeviceEntry? {
        if (entries.isEmpty()) return null
        return entries.firstOrNull {
            it.device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
        } ?: entries.firstOrNull {
            it.device.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
        } ?: entries.first()
    }

    @SuppressLint("MissingPermission")
    private fun canInitializeAudioRecord(
        sampleRateHz: Int,
        minBufBytes: Int,
        audioSource: Int,
        preferredDevice: AudioDeviceInfo?
    ): Boolean {
        val sourcesToTry = when {
            preferredDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> listOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC
            )
            audioSource == MediaRecorder.AudioSource.UNPROCESSED -> listOf(
                MediaRecorder.AudioSource.UNPROCESSED,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC
            )
            else -> listOf(audioSource, MediaRecorder.AudioSource.MIC).distinct()
        }

        for (source in sourcesToTry) {
            var recorder: AudioRecord? = null
            try {
                val bufferSize = maxOf(minBufBytes * 2, (sampleRateHz * 2) / 5)
                recorder = AudioRecord(
                    source,
                    sampleRateHz,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                if (preferredDevice != null) {
                    recorder.setPreferredDevice(preferredDevice)
                }
                if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                    return true
                }
            } catch (_: Exception) {
            } finally {
                try {
                    recorder?.release()
                } catch (_: Exception) {
                }
            }
        }
        return false
    }
}

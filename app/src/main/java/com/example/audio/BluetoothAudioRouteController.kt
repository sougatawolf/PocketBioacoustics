package com.example.audio

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed class BluetoothRouteResult {
    data object NotNeeded : BluetoothRouteResult()
    data object Connected : BluetoothRouteResult()
    data class Failed(val userMessage: String) : BluetoothRouteResult()
}

class BluetoothAudioRouteController(private val context: Context) {

    private val routeLock = Any()
    private var previousAudioMode: Int? = null
    private var usedCommunicationDevice = false
    private var usedLegacySco = false
    private var routeActive = false

    private val audioManager: AudioManager?
        get() = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun isRouteActive(): Boolean = synchronized(routeLock) { routeActive }

    fun activateRoute(
        targetInputDevice: AudioDeviceInfo?,
        forceCommunicationForBle: Boolean = false,
        shouldContinue: () -> Boolean
    ): BluetoothRouteResult {
        if (targetInputDevice == null || !MicrophoneDescriptorHelper.isBluetoothType(targetInputDevice.type)) {
            return BluetoothRouteResult.NotNeeded
        }

        if (!hasBluetoothConnectPermission(context)) {
            val label = targetInputDevice.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth mic"
            return BluetoothRouteResult.Failed(
                "Nearby devices permission is required to record from $label."
            )
        }

        // BLE Audio headsets support direct AudioRecord.setPreferredDevice() without forcing
        // MODE_IN_COMMUNICATION unless direct routing failed to attach.
        if (targetInputDevice.type == AudioDeviceInfo.TYPE_BLE_HEADSET && !forceCommunicationForBle) {
            return BluetoothRouteResult.Connected
        }

        val manager = audioManager
            ?: return BluetoothRouteResult.Failed("Audio service is unavailable for Bluetooth routing.")

        synchronized(routeLock) {
            if (routeActive) {
                releaseRouteInternal()
            }
            previousAudioMode = manager.mode
            try {
                manager.mode = AudioManager.MODE_IN_COMMUNICATION
            } catch (_: SecurityException) {
                releaseRouteInternal()
                return BluetoothRouteResult.Failed("Permission denied while switching audio mode for Bluetooth mic.")
            } catch (_: Exception) {
            }
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activateViaCommunicationDeviceApi31(
                manager = manager,
                targetInputDevice = targetInputDevice,
                shouldContinue = shouldContinue
            )
        } else {
            activateViaLegacySco(
                manager = manager,
                targetInputDevice = targetInputDevice,
                shouldContinue = shouldContinue
            )
        }
    }

    private fun activateViaCommunicationDeviceApi31(
        manager: AudioManager,
        targetInputDevice: AudioDeviceInfo,
        shouldContinue: () -> Boolean
    ): BluetoothRouteResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return activateViaLegacySco(manager, targetInputDevice, shouldContinue)
        }

        var commDevice = findMatchingCommunicationDevice(manager, targetInputDevice)
        if (commDevice == null) {
            // Setting MODE_IN_COMMUNICATION can take a brief moment before SCO appears in availableCommunicationDevices.
            var waitedMs = 0L
            while (commDevice == null && waitedMs < 500L && shouldContinue()) {
                try {
                    Thread.sleep(50L)
                } catch (_: InterruptedException) {
                    break
                }
                waitedMs += 50L
                commDevice = findMatchingCommunicationDevice(manager, targetInputDevice)
            }
        }

        if (commDevice == null) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                targetInputDevice.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            ) {
                return activateViaLegacySco(manager, targetInputDevice, shouldContinue)
            }
            releaseRoute()
            return BluetoothRouteResult.Failed(
                "Bluetooth headset microphone channel is unavailable. Make sure it is connected for audio/calls."
            )
        }

        val latch = CountDownLatch(1)
        val scoState = AtomicInteger(AudioManager.SCO_AUDIO_STATE_DISCONNECTED)
        val commChangedMatch = AtomicBoolean(false)
        val directExecutor = Executor { command -> command.run() }

        val commListener = AudioManager.OnCommunicationDeviceChangedListener { activeDevice ->
            if (activeDevice != null &&
                (activeDevice.id == commDevice.id || activeDevice.type == commDevice.type)
            ) {
                commChangedMatch.set(true)
                latch.countDown()
            }
        }

        val scoReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) return
                val state = intent.getIntExtra(
                    AudioManager.EXTRA_SCO_AUDIO_STATE,
                    AudioManager.SCO_AUDIO_STATE_DISCONNECTED
                )
                scoState.set(state)
                if (state == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                    latch.countDown()
                }
            }
        }

        var registeredListener = false
        var registeredReceiver = false
        try {
            manager.addOnCommunicationDeviceChangedListener(directExecutor, commListener)
            registeredListener = true
        } catch (_: Exception) {
        }
        try {
            ContextCompat.registerReceiver(
                context,
                scoReceiver,
                IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED),
                ContextCompat.RECEIVER_EXPORTED
            )
            registeredReceiver = true
        } catch (_: Exception) {
        }

        return try {
            val accepted = try {
                manager.setCommunicationDevice(commDevice)
            } catch (_: Exception) {
                false
            }

            if (!accepted) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                    targetInputDevice.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                ) {
                    return activateViaLegacySco(manager, targetInputDevice, shouldContinue)
                }
                releaseRoute()
                return BluetoothRouteResult.Failed(
                    "Could not switch audio input to Bluetooth microphone."
                )
            }

            synchronized(routeLock) {
                usedCommunicationDevice = true
                routeActive = true
            }

            val deadlineMs = System.currentTimeMillis() + ROUTE_TIMEOUT_MS
            while (shouldContinue() && System.currentTimeMillis() < deadlineMs) {
                val activeNow = try {
                    manager.communicationDevice
                } catch (_: Exception) {
                    null
                }
                val isCommMatched = commChangedMatch.get() ||
                    (activeNow != null && (activeNow.id == commDevice.id || activeNow.type == commDevice.type))
                val isScoConnected = scoState.get() == AudioManager.SCO_AUDIO_STATE_CONNECTED

                if (isCommMatched || isScoConnected) {
                    // Brief settle delay on SCO link establishment so AudioRecord opens on an active HFP channel.
                    if (targetInputDevice.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && !isScoConnected) {
                        latch.await(300L, TimeUnit.MILLISECONDS)
                    }
                    return BluetoothRouteResult.Connected
                }
                latch.await(60L, TimeUnit.MILLISECONDS)
            }

            if (!shouldContinue()) {
                releaseRoute()
                return BluetoothRouteResult.Failed("Recording cancelled.")
            }

            // Even if callback didn't fire in time, proceed if AudioManager still reports the device selected
            val currentComm = try {
                manager.communicationDevice
            } catch (_: Exception) {
                null
            }
            if (currentComm != null && (currentComm.id == commDevice.id || currentComm.type == commDevice.type)) {
                BluetoothRouteResult.Connected
            } else {
                releaseRoute()
                BluetoothRouteResult.Failed(
                    "Bluetooth mic audio link timed out. Ensure headset is awake and connected."
                )
            }
        } finally {
            if (registeredListener) {
                try {
                    manager.removeOnCommunicationDeviceChangedListener(commListener)
                } catch (_: Exception) {
                }
            }
            if (registeredReceiver) {
                try {
                    context.unregisterReceiver(scoReceiver)
                } catch (_: Exception) {
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun activateViaLegacySco(
        manager: AudioManager,
        targetInputDevice: AudioDeviceInfo,
        shouldContinue: () -> Boolean
    ): BluetoothRouteResult {
        if (targetInputDevice.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            return BluetoothRouteResult.Connected
        }

        val latch = CountDownLatch(1)
        val connected = AtomicBoolean(false)
        val sawConnectingOrInitial = AtomicBoolean(false)
        val errorState = AtomicBoolean(false)

        val scoReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) return
                val state = intent.getIntExtra(
                    AudioManager.EXTRA_SCO_AUDIO_STATE,
                    AudioManager.SCO_AUDIO_STATE_DISCONNECTED
                )
                when (state) {
                    AudioManager.SCO_AUDIO_STATE_CONNECTED -> {
                        connected.set(true)
                        latch.countDown()
                    }
                    AudioManager.SCO_AUDIO_STATE_CONNECTING -> {
                        sawConnectingOrInitial.set(true)
                    }
                    AudioManager.SCO_AUDIO_STATE_ERROR -> {
                        errorState.set(true)
                        latch.countDown()
                    }
                }
            }
        }

        var registered = false
        try {
            ContextCompat.registerReceiver(
                context,
                scoReceiver,
                IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED),
                ContextCompat.RECEIVER_EXPORTED
            )
            registered = true
        } catch (_: Exception) {
        }

        return try {
            synchronized(routeLock) {
                usedLegacySco = true
                routeActive = true
            }
            manager.isBluetoothScoOn = true
            manager.startBluetoothSco()

            val deadlineMs = System.currentTimeMillis() + ROUTE_TIMEOUT_MS
            while (shouldContinue() && System.currentTimeMillis() < deadlineMs) {
                if (connected.get()) {
                    return BluetoothRouteResult.Connected
                }
                if (errorState.get()) {
                    break
                }
                latch.await(60L, TimeUnit.MILLISECONDS)
            }

            if (connected.get()) {
                BluetoothRouteResult.Connected
            } else if (!shouldContinue()) {
                releaseRoute()
                BluetoothRouteResult.Failed("Recording cancelled.")
            } else {
                releaseRoute()
                BluetoothRouteResult.Failed(
                    "Bluetooth mic SCO connection failed. Ensure your Bluetooth headset is connected for calls."
                )
            }
        } catch (_: Exception) {
            releaseRoute()
            BluetoothRouteResult.Failed("Unable to start Bluetooth microphone audio routing.")
        } finally {
            if (registered) {
                try {
                    context.unregisterReceiver(scoReceiver)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun findMatchingCommunicationDevice(
        manager: AudioManager,
        targetInputDevice: AudioDeviceInfo
    ): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val available = try {
            manager.availableCommunicationDevices
        } catch (_: Exception) {
            emptyList()
        }
        if (available.isEmpty()) return null

        val targetAddr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            targetInputDevice.address.orEmpty().trim()
        } else {
            ""
        }
        val targetName = targetInputDevice.productName?.toString().orEmpty().trim()

        return available.firstOrNull { it.id == targetInputDevice.id }
            ?: available.firstOrNull { comm ->
                comm.type == targetInputDevice.type &&
                    targetAddr.isNotEmpty() &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    comm.address.orEmpty().trim().equals(targetAddr, ignoreCase = true)
            }
            ?: available.firstOrNull { comm ->
                comm.type == targetInputDevice.type &&
                    targetName.isNotEmpty() &&
                    comm.productName?.toString().orEmpty().trim().equals(targetName, ignoreCase = true)
            }
            ?: available.firstOrNull { it.type == targetInputDevice.type }
    }

    fun releaseRoute() {
        synchronized(routeLock) {
            releaseRouteInternal()
        }
    }

    @Suppress("DEPRECATION")
    private fun releaseRouteInternal() {
        val manager = audioManager
        if (manager != null) {
            if (usedCommunicationDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    manager.clearCommunicationDevice()
                } catch (_: Exception) {
                }
            }
            if (usedLegacySco) {
                try {
                    manager.stopBluetoothSco()
                } catch (_: Exception) {
                }
                try {
                    manager.isBluetoothScoOn = false
                } catch (_: Exception) {
                }
            }
            previousAudioMode?.let { mode ->
                try {
                    manager.mode = mode
                } catch (_: Exception) {
                }
            }
        }
        usedCommunicationDevice = false
        usedLegacySco = false
        previousAudioMode = null
        routeActive = false
    }

    companion object {
        private const val ROUTE_TIMEOUT_MS = 3500L

        fun hasBluetoothConnectPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
}

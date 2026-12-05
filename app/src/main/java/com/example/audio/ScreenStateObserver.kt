package com.example.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ScreenStateObserver(context: Context) {

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val _isScreenOn = MutableStateFlow(readInteractiveNow())
    val isScreenOn: StateFlow<Boolean> = _isScreenOn.asStateFlow()

    @Volatile
    private var lastVerifiedElapsedMs: Long = SystemClock.elapsedRealtime()

    @Volatile
    private var onScreenStateChangedListener: ((Boolean) -> Unit)? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val newState = when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> false
                Intent.ACTION_SCREEN_ON -> true
                else -> readInteractiveNow()
            }
            lastVerifiedElapsedMs = SystemClock.elapsedRealtime()
            val changed = _isScreenOn.value != newState
            _isScreenOn.value = newState
            if (changed) {
                onScreenStateChangedListener?.invoke(newState)
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        try {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
        }
    }

    fun isScreenOnNow(): Boolean {
        val interactive = readInteractiveNow()
        lastVerifiedElapsedMs = SystemClock.elapsedRealtime()
        _isScreenOn.value = interactive
        return interactive
    }

    /**
     * Broadcast-backed fast screen-state check for the 50ms audio capture loop;
     * refreshes PowerManager Binder state at most once every 2 seconds as a fallback guard.
     */
    fun isScreenOnFast(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastVerifiedElapsedMs >= 2000L) {
            return isScreenOnNow()
        }
        return _isScreenOn.value
    }

    fun setOnScreenStateChangedListener(listener: ((Boolean) -> Unit)?) {
        onScreenStateChangedListener = listener
    }

    private fun readInteractiveNow(): Boolean {
        return powerManager?.isInteractive ?: true
    }
}

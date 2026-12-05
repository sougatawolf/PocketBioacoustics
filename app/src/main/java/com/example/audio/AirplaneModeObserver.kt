package com.example.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AirplaneModeObserver(private val context: Context) {

    private val _isAirplaneModeOn = MutableStateFlow(readSystemAirplaneMode())
    val isAirplaneModeOn: StateFlow<Boolean> = _isAirplaneModeOn.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_AIRPLANE_MODE_CHANGED) {
                val extraState = if (intent.hasExtra("state")) {
                    intent.getBooleanExtra("state", readSystemAirplaneMode())
                } else {
                    readSystemAirplaneMode()
                }
                _isAirplaneModeOn.value = extraState
            }
        }
    }

    init {
        val filter = IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED)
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

    fun isAirplaneModeOnNow(): Boolean {
        val current = readSystemAirplaneMode()
        _isAirplaneModeOn.value = current
        return current
    }

    private fun readSystemAirplaneMode(): Boolean {
        return try {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0
            ) != 0
        } catch (_: Exception) {
            false
        }
    }
}

fun openAirplaneModeSettings(context: Context): Boolean {
    val actions = listOf(
        Settings.ACTION_AIRPLANE_MODE_SETTINGS,
        Settings.ACTION_WIRELESS_SETTINGS,
        Settings.ACTION_SETTINGS
    )
    for (action in actions) {
        try {
            val intent = Intent(action).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return true
        } catch (_: Exception) {
        }
    }
    return false
}

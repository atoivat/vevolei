package com.vevolei.app.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface HotspotState {
    data object Stopped : HotspotState
    data object Starting : HotspotState
    data class Active(val ssid: String, val password: String) : HotspotState
    data class Error(val reasonCode: Int) : HotspotState
}

class LocalOnlyHotspotManager(context: Context) {

    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    private val _state = MutableStateFlow<HotspotState>(HotspotState.Stopped)
    val state: StateFlow<HotspotState> = _state.asStateFlow()

    @SuppressLint("MissingPermission")
    fun start() {
        if (_state.value is HotspotState.Active || _state.value is HotspotState.Starting) {
            return
        }
        _state.value = HotspotState.Starting
        try {
            wifiManager.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                        reservation = res
                        val (ssid, password) = extractCredentials(res)
                        _state.value = HotspotState.Active(ssid = ssid, password = password)
                    }

                    override fun onStopped() {
                        reservation = null
                        _state.value = HotspotState.Stopped
                    }

                    override fun onFailed(reason: Int) {
                        reservation = null
                        _state.value = HotspotState.Error(reason)
                    }
                },
                mainHandler,
            )
        } catch (_: SecurityException) {
            _state.value = HotspotState.Error(ERROR_MISSING_PERMISSION)
        } catch (_: IllegalStateException) {
            _state.value = HotspotState.Error(ERROR_ILLEGAL_STATE)
        }
    }

    fun stop() {
        try {
            reservation?.close()
        } catch (_: Exception) {
            // Ignore shutdown races.
        } finally {
            reservation = null
            _state.value = HotspotState.Stopped
        }
    }

    @Suppress("DEPRECATION")
    private fun extractCredentials(res: WifiManager.LocalOnlyHotspotReservation): Pair<String, String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val config = res.softApConfiguration
            val ssid = config.ssid.orEmpty()
            val password = config.passphrase.orEmpty()
            ssid to password
        } else {
            val config = res.wifiConfiguration
            val ssid = config?.SSID.orEmpty()
            val password = config?.preSharedKey.orEmpty()
            ssid to password
        }
    }

    companion object {
        const val ERROR_MISSING_PERMISSION = -100
        const val ERROR_ILLEGAL_STATE = -101
    }
}

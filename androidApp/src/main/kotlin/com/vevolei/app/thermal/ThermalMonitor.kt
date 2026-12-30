package com.vevolei.app.thermal

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.vevolei.shared.model.ThermalLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ThermalMonitor(context: Context) {

    private val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var listener: PowerManager.OnThermalStatusChangedListener? = null

    private val _level = MutableStateFlow(ThermalLevel.NONE)
    val level: StateFlow<ThermalLevel> = _level.asStateFlow()

    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _level.value = ThermalLevel.NONE
            return
        }
        if (listener != null) return
        val pm = powerManager ?: return

        _level.value = mapStatus(pm.currentThermalStatus)
        val newListener = PowerManager.OnThermalStatusChangedListener { status ->
            _level.value = mapStatus(status)
        }
        runCatching {
            pm.addThermalStatusListener(newListener)
            listener = newListener
        }
    }

    fun stop() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val existing = listener ?: return
        runCatching {
            powerManager?.removeThermalStatusListener(existing)
        }
        listener = null
    }

    companion object {
        fun mapStatus(status: Int): ThermalLevel = when (status) {
            PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> ThermalLevel.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN,
            -> ThermalLevel.CRITICAL
            else -> ThermalLevel.NONE
        }
    }
}

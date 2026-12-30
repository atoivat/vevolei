package com.vevolei.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.vevolei.app.network.HotspotState
import com.vevolei.app.service.VeVoleiService
import com.vevolei.app.ui.ScoreboardScreen
import com.vevolei.app.ui.SetupQrOverlay
import com.vevolei.shared.model.DisplayMode
import com.vevolei.shared.model.ScoreboardState

class MainActivity : ComponentActivity() {

    private var boundService by mutableStateOf<VeVoleiService?>(null)
    private var showQrOverlay by mutableStateOf(true)
    private var permissionDenied by mutableStateOf(false)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val localBinder = service as? VeVoleiService.LocalBinder
            val svc = localBinder?.getService()
            boundService = svc
            if (svc != null && hasHotspotPermissions()) {
                permissionDenied = false
                svc.startHotspot()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val hotspotGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            grants[Manifest.permission.NEARBY_WIFI_DEVICES] == true
        } else {
            grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        }
        permissionDenied = !hotspotGranted
        if (hotspotGranted) {
            boundService?.startHotspot()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val serviceIntent = Intent(this, VeVoleiService::class.java)
        ContextCompat.startForegroundService(this, serviceIntent)
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val svc = boundService
                val state by svc?.scoreboardState?.collectAsState()
                    ?: androidx.compose.runtime.remember { mutableStateOf(ScoreboardState()) }
                val pin by svc?.pin?.collectAsState()
                    ?: androidx.compose.runtime.remember { mutableStateOf("----") }
                val hotspotState by svc?.hotspotState?.collectAsState()
                    ?: androidx.compose.runtime.remember { mutableStateOf<HotspotState>(HotspotState.Stopped) }
                val hostIp by svc?.hostIp?.collectAsState()
                    ?: androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
                val serverPort by svc?.serverPort?.collectAsState()
                    ?: androidx.compose.runtime.remember { mutableStateOf<Int?>(null) }
                val serverError by svc?.serverError?.collectAsState()
                    ?: androidx.compose.runtime.remember { mutableStateOf<String?>(null) }

                LaunchedEffect(state.displayMode, state.neonMaxBrightness) {
                    applyBrightnessForMode(state.displayMode, state.neonMaxBrightness)
                }

                ScoreboardScreen(
                    state = state,
                    pin = pin,
                    hotspotActive = hotspotState is HotspotState.Active,
                    onScore = { team, delta -> svc?.applyLocalScore(team, delta) },
                    onReset = { svc?.resetScore() },
                    onToggleSides = { svc?.toggleSides() },
                    onSetDisplayMode = { mode -> svc?.setDisplayMode(mode) },
                    onSetNeonMaxBrightness = { enabled -> svc?.setNeonMaxBrightness(enabled) },
                    onSetAudioEnabled = { enabled -> svc?.setAudioEnabled(enabled) },
                    onSetClipDuration = { sec -> svc?.setClipDuration(sec) },
                    onUpdatePin = { newPin -> svc?.updatePin(newPin) ?: false },
                    onOpenQr = {
                        showQrOverlay = true
                        if (!hasHotspotPermissions()) {
                            requestHotspotPermissions()
                        } else {
                            svc?.refreshHostIp()
                        }
                    },
                    onToggleHotspot = {
                        if (hotspotState is HotspotState.Active) {
                            svc?.stopHotspot()
                        } else {
                            startHotspotWithPermissions()
                        }
                    },
                )

                if (showQrOverlay) {
                    SetupQrOverlay(
                        hotspotState = hotspotState,
                        hostIp = hostIp,
                        serverPort = serverPort,
                        serverError = serverError,
                        pin = pin,
                        permissionDenied = permissionDenied,
                        onStartHotspot = { startHotspotWithPermissions() },
                        onStopHotspot = { svc?.stopHotspot() },
                        onRefreshIp = { svc?.refreshHostIp() },
                        onDismiss = { showQrOverlay = false },
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        runCatching { unbindService(serviceConnection) }
        super.onDestroy()
    }

    private fun startHotspotWithPermissions() {
        if (hasHotspotPermissions()) {
            permissionDenied = false
            boundService?.startHotspot()
        } else {
            requestHotspotPermissions()
        }
    }

    private fun hasHotspotPermissions(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION
        }
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestHotspotPermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun applyBrightnessForMode(mode: DisplayMode, forceMaxInNeon: Boolean) {
        val lp = window.attributes
        lp.screenBrightness = if (mode == DisplayMode.NEON && forceMaxInNeon) {
            1.0f
        } else {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        window.attributes = lp
    }
}

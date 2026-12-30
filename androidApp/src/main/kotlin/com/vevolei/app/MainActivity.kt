package com.vevolei.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.vevolei.app.network.HotspotState
import com.vevolei.app.service.VeVoleiService
import com.vevolei.app.ui.FramingScreen
import com.vevolei.app.ui.ScoreboardScreen
import com.vevolei.app.ui.SetupQrOverlay
import com.vevolei.shared.model.DisplayMode
import com.vevolei.shared.model.ScoreboardState
import com.vevolei.shared.model.ThermalLevel

class MainActivity : ComponentActivity() {

    private var boundService by mutableStateOf<VeVoleiService?>(null)
    private var showQrOverlay by mutableStateOf(false)
    private var showFramingScreen by mutableStateOf(false)
    private var permissionDenied by mutableStateOf(false)

    private var pendingCameraAction: PendingCameraAction = PendingCameraAction.NONE

    private enum class PendingCameraAction {
        NONE,
        ENABLE_BUFFER,
        OPEN_FRAMING,
        ENABLE_AUDIO,
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val localBinder = service as? VeVoleiService.LocalBinder
            boundService = localBinder?.getService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
        }
    }

    private val hotspotPermissionLauncher = registerForActivityResult(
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

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val action = pendingCameraAction
        pendingCameraAction = PendingCameraAction.NONE

        val cameraGranted = grants[Manifest.permission.CAMERA] == true || hasPermission(Manifest.permission.CAMERA)
        val audioGranted = grants[Manifest.permission.RECORD_AUDIO] == true || hasPermission(Manifest.permission.RECORD_AUDIO)

        when (action) {
            PendingCameraAction.ENABLE_BUFFER -> {
                if (cameraGranted) {
                    boundService?.enableCameraAfterFraming()
                    showFramingScreen = true
                } else {
                    Toast.makeText(this, R.string.camera_permission_hint, Toast.LENGTH_SHORT).show()
                }
            }
            PendingCameraAction.OPEN_FRAMING -> {
                if (cameraGranted) {
                    boundService?.pauseCameraForFraming()
                    showFramingScreen = true
                } else {
                    Toast.makeText(this, R.string.camera_permission_hint, Toast.LENGTH_SHORT).show()
                }
            }
            PendingCameraAction.ENABLE_AUDIO -> {
                if (audioGranted) {
                    boundService?.setAudioEnabled(true)
                }
            }
            PendingCameraAction.NONE -> Unit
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
                    ?: remember { mutableStateOf(ScoreboardState()) }
                val pin by svc?.pin?.collectAsState()
                    ?: remember { mutableStateOf("----") }
                val hotspotState by svc?.hotspotState?.collectAsState()
                    ?: remember { mutableStateOf<HotspotState>(HotspotState.Stopped) }
                val hostIp by svc?.hostIp?.collectAsState()
                    ?: remember { mutableStateOf<String?>(null) }
                val serverPort by svc?.serverPort?.collectAsState()
                    ?: remember { mutableStateOf<Int?>(null) }
                val serverError by svc?.serverError?.collectAsState()
                    ?: remember { mutableStateOf<String?>(null) }
                val lensFacing by svc?.selectedLensFacing?.collectAsState()
                    ?: remember { mutableStateOf(CameraSelector.LENS_FACING_FRONT) }
                val lastCameraError by svc?.lastCameraError?.collectAsState()
                    ?: remember { mutableStateOf<String?>(null) }
                val lastSavedClipUri by svc?.lastSavedClipUri?.collectAsState()
                    ?: remember { mutableStateOf<String?>(null) }
                val clientAuthenticatedCount by svc?.clientAuthenticatedCount?.collectAsState()
                    ?: remember { mutableStateOf(0) }
                val qrOpenedClientBaseline = remember(showQrOverlay) { clientAuthenticatedCount }

                LaunchedEffect(clientAuthenticatedCount, showQrOverlay) {
                    if (showQrOverlay && clientAuthenticatedCount > qrOpenedClientBaseline) {
                        showQrOverlay = false
                    }
                }

                LaunchedEffect(state.displayMode, state.thermalWarning) {
                    applyBrightnessForMode(state.displayMode, state.thermalWarning)
                }

                // Resume background replay encoder strictly AFTER FramingScreen has left composition
                // and disposed its Preview use case, avoiding Max-1-camera conflicts on Android.
                LaunchedEffect(showFramingScreen, svc) {
                    if (!showFramingScreen) {
                        svc?.resumeCameraAfterFraming()
                    }
                }

                if (showFramingScreen) {
                    FramingScreen(
                        lensFacing = lensFacing,
                        onToggleLens = {
                            val next = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                                CameraSelector.LENS_FACING_BACK
                            } else {
                                CameraSelector.LENS_FACING_FRONT
                            }
                            svc?.setSelectedLensFacing(next)
                        },
                        onReturn = {
                            showFramingScreen = false
                        },
                    )
                } else {
                    ScoreboardScreen(
                        state = state,
                        connectionsActive = serverPort != null || hotspotState is HotspotState.Active,
                        onScore = { team, delta -> svc?.applyLocalScore(team, delta) },
                        onReset = { svc?.resetScore() },
                        onToggleSides = { svc?.toggleSides() },
                        onSetDisplayMode = { mode -> svc?.setDisplayMode(mode) },
                        onSetAudioEnabled = { enabled -> handleAudioToggle(enabled) },
                        onSetClipDuration = { sec -> svc?.setClipDuration(sec) },
                        onOpenQr = {
                            showQrOverlay = true
                            if (!hasHotspotPermissions()) {
                                requestHotspotPermissions()
                            } else {
                                if (serverPort == null || hotspotState !is HotspotState.Active) {
                                    svc?.startConnections()
                                } else {
                                    svc?.refreshHostIp()
                                }
                            }
                        },
                        onStartConnections = {
                            if (hasHotspotPermissions()) {
                                permissionDenied = false
                                svc?.startConnections()
                            } else {
                                requestHotspotPermissions()
                            }
                        },
                        onStopConnections = { svc?.stopConnections() },
                        onToggleCamera = {
                            if (state.cameraEnabled) {
                                svc?.setCameraEnabled(false)
                            } else {
                                startCameraBufferWithPermissions(includeAudio = state.audioEnabled)
                            }
                        },
                        onOpenFraming = { openFramingWithPermissions() },
                        onSaveClip = { svc?.triggerLocalClipSave() },
                        savedClipUri = lastSavedClipUri,
                        onOpenSavedClip = { uri -> openSavedClip(uri) },
                        cameraError = lastCameraError,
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
                            onDismiss = { showQrOverlay = false },
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        boundService?.resumeCameraFromBackground(isFramingVisible = showFramingScreen)
    }

    override fun onStop() {
        if (isFinishing) {
            boundService?.stopCameraIfRunning()
        } else if (!isChangingConfigurations) {
            boundService?.pauseCameraForBackground()
        }
        super.onStop()
    }

    override fun onDestroy() {
        runCatching { unbindService(serviceConnection) }
        super.onDestroy()
    }

    private fun openSavedClip(uriOrPath: String) {
        val opened = if (uriOrPath.startsWith("content://")) {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(uriOrPath), "video/mp4")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(intent)
            }.isSuccess
        } else {
            false
        }
        if (!opened) {
            runCatching {
                val fallback = Intent(Intent.ACTION_VIEW, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                startActivity(fallback)
            }
        }
    }

    private fun startCameraBufferWithPermissions(includeAudio: Boolean) {
        val missing = buildList {
            if (!hasPermission(Manifest.permission.CAMERA)) add(Manifest.permission.CAMERA)
            if (includeAudio && !hasPermission(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                !hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            ) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        if (missing.isEmpty()) {
            boundService?.enableCameraAfterFraming()
            showFramingScreen = true
        } else {
            pendingCameraAction = PendingCameraAction.ENABLE_BUFFER
            cameraPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun openFramingWithPermissions() {
        if (hasPermission(Manifest.permission.CAMERA)) {
            boundService?.pauseCameraForFraming()
            showFramingScreen = true
        } else {
            pendingCameraAction = PendingCameraAction.OPEN_FRAMING
            cameraPermissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
    }

    private fun handleAudioToggle(enabled: Boolean) {
        if (!enabled) {
            boundService?.setAudioEnabled(false)
            return
        }
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) {
            boundService?.setAudioEnabled(true)
        } else {
            pendingCameraAction = PendingCameraAction.ENABLE_AUDIO
            cameraPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
        }
    }

    private fun startHotspotWithPermissions() {
        if (hasHotspotPermissions()) {
            permissionDenied = false
            boundService?.startConnections()
        } else {
            requestHotspotPermissions()
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasHotspotPermissions(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION
        }
        return hasPermission(perm)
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
        hotspotPermissionLauncher.launch(perms.toTypedArray())
    }

    private fun applyBrightnessForMode(
        mode: DisplayMode,
        thermalLevel: ThermalLevel,
    ) {
        val lp = window.attributes
        lp.screenBrightness = when {
            thermalLevel == ThermalLevel.CRITICAL -> 0.35f
            mode == DisplayMode.NEON -> 1.0f
            else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        window.attributes = lp
    }
}

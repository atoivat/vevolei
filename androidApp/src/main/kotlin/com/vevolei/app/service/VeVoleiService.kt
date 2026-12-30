package com.vevolei.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.camera.core.CameraSelector
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.vevolei.app.MainActivity
import com.vevolei.app.R
import com.vevolei.app.camera.ClipExportResult
import com.vevolei.app.camera.MediaStoreExporter
import com.vevolei.app.camera.ReplayBufferEngine
import com.vevolei.app.data.ScoreboardPreferences
import com.vevolei.app.network.HotspotState
import com.vevolei.app.network.IpResolver
import com.vevolei.app.network.LocalOnlyHotspotManager
import com.vevolei.app.server.AuthRateLimiter
import com.vevolei.app.server.CommandOutcome
import com.vevolei.app.server.EmbeddedKtorServer
import com.vevolei.app.server.ScoreboardCommandHandler
import com.vevolei.app.thermal.ThermalMonitor
import com.vevolei.shared.api.ActionResultResponse
import com.vevolei.shared.api.ApiErrorCodes
import com.vevolei.shared.api.ApiErrorResponse
import com.vevolei.shared.api.ClipSaveRequest
import com.vevolei.shared.api.PinAuthRequest
import com.vevolei.shared.api.ResetRequest
import com.vevolei.shared.api.ScoreRequest
import com.vevolei.shared.api.StateResponse
import com.vevolei.shared.domain.ActionDebouncer
import com.vevolei.shared.domain.IdempotencyCache
import com.vevolei.shared.domain.PinValidator
import com.vevolei.shared.domain.ScoreboardReducer
import com.vevolei.shared.model.ClipStatus
import com.vevolei.shared.model.DisplayMode
import com.vevolei.shared.model.ScoreboardState
import com.vevolei.shared.model.Team
import com.vevolei.shared.model.ThermalLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class VeVoleiService : LifecycleService(), ScoreboardCommandHandler {

    inner class LocalBinder : Binder() {
        fun getService(): VeVoleiService = this@VeVoleiService
    }

    private val binder = LocalBinder()
    private val commandMutex = Mutex()
    private val serverMutex = Mutex()
    private val idempotencyCache = IdempotencyCache()
    private val actionDebouncer = ActionDebouncer()
    private val rateLimiter = AuthRateLimiter()

    private lateinit var preferences: ScoreboardPreferences
    private lateinit var hotspotManager: LocalOnlyHotspotManager
    private lateinit var ktorServer: EmbeddedKtorServer
    private lateinit var replayEngine: ReplayBufferEngine
    private lateinit var thermalMonitor: ThermalMonitor
    private var wakeLock: PowerManager.WakeLock? = null
    private var clipStatusResetJob: Job? = null

    private val sessionId = UUID.randomUUID().toString()

    private val _scoreboardState = MutableStateFlow(
        ScoreboardState(
            sessionId = sessionId,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    )
    val scoreboardState: StateFlow<ScoreboardState> = _scoreboardState.asStateFlow()

    override val stateFlow: StateFlow<StateResponse> by lazy {
        _scoreboardState
            .map { StateResponse.fromState(it) }
            .stateIn(
                scope = lifecycleScope,
                started = SharingStarted.Eagerly,
                initialValue = StateResponse.fromState(_scoreboardState.value),
            )
    }

    private val _pin = MutableStateFlow(PinValidator.generatePin())
    val pin: StateFlow<String> = _pin.asStateFlow()

    private val _serverPort = MutableStateFlow<Int?>(null)
    val serverPort: StateFlow<Int?> = _serverPort.asStateFlow()

    private val _serverError = MutableStateFlow<String?>(null)
    val serverError: StateFlow<String?> = _serverError.asStateFlow()

    private val _hostIp = MutableStateFlow<String?>(null)
    val hostIp: StateFlow<String?> = _hostIp.asStateFlow()

    // Front camera is default so scoreboard faces players and camera films the same side.
    private val _selectedLensFacing = MutableStateFlow(CameraSelector.LENS_FACING_FRONT)
    val selectedLensFacing: StateFlow<Int> = _selectedLensFacing.asStateFlow()

    private val _lastCameraError = MutableStateFlow<String?>(null)
    val lastCameraError: StateFlow<String?> = _lastCameraError.asStateFlow()

    private val _lastSavedClipUri = MutableStateFlow<String?>(null)
    val lastSavedClipUri: StateFlow<String?> = _lastSavedClipUri.asStateFlow()

    private val _clientAuthenticatedCount = MutableStateFlow(0)
    val clientAuthenticatedCount: StateFlow<Int> = _clientAuthenticatedCount.asStateFlow()

    val hotspotState: StateFlow<HotspotState>
        get() = hotspotManager.state

    private var cameraPausedForFraming = false
    private var cameraPausedForBackground = false
    private var rememberedAudioEnabled = false
    private var isForegroundActive = false
    private var ipPollJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        preferences = ScoreboardPreferences(this)
        hotspotManager = LocalOnlyHotspotManager(this)
        ktorServer = EmbeddedKtorServer(this, this)
        thermalMonitor = ThermalMonitor(this)
        replayEngine = ReplayBufferEngine(
            context = this,
            lifecycleOwner = this,
            onBufferSecondsChanged = { seconds ->
                lifecycleScope.launch {
                    updateStateOnly { current, now ->
                        ScoreboardReducer.setBufferSeconds(current, seconds, now)
                    }
                }
            },
            onError = { errCode ->
                _lastCameraError.value = errCode
                if (errCode == "camera_start_failed" || errCode == "encoder_runtime_failed") {
                    lifecycleScope.launch {
                        stopCameraBufferInternal()
                    }
                }
            },
        )
        replayEngine.purgeStaleCache()

        createNotificationChannel()

        lifecycleScope.launch(Dispatchers.IO) {
            val saved = preferences.load()
            _scoreboardState.value = ScoreboardState(
                red = saved.red,
                blue = saved.blue,
                sidesSwapped = saved.sidesSwapped,
                displayMode = saved.displayMode,
                neonMaxBrightness = saved.neonMaxBrightness,
                cameraEnabled = false, // Always OFF by default on launch
                audioEnabled = false,  // Always OFF by default on launch
                clipDurationSec = saved.clipDurationSec,
                sessionId = sessionId,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            rememberedAudioEnabled = false
            // Server, hotspot, camera, and notification stay OFF until user activates one.
        }

        lifecycleScope.launch {
            hotspotManager.state.collect { hs ->
                if (hs is HotspotState.Active) {
                    startIpPolling()
                } else {
                    stopIpPolling()
                }
                syncForegroundState()
            }
        }

        thermalMonitor.start()
        lifecycleScope.launch {
            thermalMonitor.level.collect { level ->
                updateStateOnly { current, now ->
                    ScoreboardReducer.setThermalLevel(current, level, now)
                }
                if (level == ThermalLevel.CRITICAL && _scoreboardState.value.cameraEnabled) {
                    // Auto-pause camera at CRITICAL thermal level; manual resume required.
                    stopCameraBufferInternal()
                }
            }
        }
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return binder
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopIpPolling()
        thermalMonitor.stop()
        replayEngine.release()
        replayEngine.purgeStaleCache()
        hotspotManager.stop()
        ktorServer.stop()
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopCameraIfRunning()
        super.onTaskRemoved(rootIntent)
    }

    fun stopCameraIfRunning() {
        cameraPausedForFraming = false
        cameraPausedForBackground = false
        if (_scoreboardState.value.cameraEnabled || replayEngine.isRunning()) {
            lifecycleScope.launch { stopCameraBufferInternal() }
        }
    }

    fun pauseCameraForBackground() {
        if (_scoreboardState.value.cameraEnabled || replayEngine.isRunning()) {
            cameraPausedForBackground = true
            cameraPausedForFraming = false
            lifecycleScope.launch { stopCameraBufferInternal() }
        }
    }

    fun resumeCameraFromBackground(isFramingVisible: Boolean) {
        if (!cameraPausedForBackground) return
        cameraPausedForBackground = false
        if (!hasPermission(Manifest.permission.CAMERA)) return
        if (isFramingVisible) {
            cameraPausedForFraming = true
            lifecycleScope.launch {
                val restoreAudio = rememberedAudioEnabled && hasPermission(Manifest.permission.RECORD_AUDIO)
                updateStateOnly { current, now ->
                    ScoreboardReducer.setCameraEnabled(
                        ScoreboardReducer.setAudioEnabled(current, restoreAudio, now),
                        enabled = true,
                        nowMs = now,
                    )
                }
            }
        } else {
            lifecycleScope.launch { startCameraBufferInternal(clearPrevious = false) }
        }
    }

    private fun startIpPolling() {
        stopIpPolling()
        ipPollJob = lifecycleScope.launch(Dispatchers.IO) {
            repeat(20) {
                val ip = IpResolver.findHotspotIpv4()
                if (!ip.isNullOrBlank()) {
                    _hostIp.value = ip
                    return@launch
                }
                delay(1_000L)
            }
        }
    }

    private fun stopIpPolling() {
        ipPollJob?.cancel()
        ipPollJob = null
    }

    fun startHotspot() {
        lifecycleScope.launch(Dispatchers.IO) { startHttpServer() }
        hotspotManager.start()
    }

    fun stopHotspot() = hotspotManager.stop()

    fun startConnections() {
        lifecycleScope.launch(Dispatchers.IO) { startHttpServer() }
        hotspotManager.start()
    }

    fun stopConnections() {
        hotspotManager.stop()
        lifecycleScope.launch(Dispatchers.IO) {
            serverMutex.withLock {
                ktorServer.stop()
                _serverPort.value = null
                _hostIp.value = null
            }
            syncForegroundState()
        }
    }

    fun refreshHostIp() {
        lifecycleScope.launch(Dispatchers.IO) {
            _hostIp.value = IpResolver.findHotspotIpv4()
        }
    }

    fun updatePin(newPin: String): Boolean {
        if (!PinValidator.isValidFormat(newPin)) return false
        _pin.value = newPin
        return true
    }

    fun applyLocalScore(team: Team, delta: Int) {
        lifecycleScope.launch {
            updateAndPersist { current, now -> ScoreboardReducer.applyScore(current, team, delta, now) }
        }
    }

    fun resetScore() {
        lifecycleScope.launch {
            updateAndPersist { current, now -> ScoreboardReducer.reset(current, now) }
        }
    }

    fun toggleSides() {
        lifecycleScope.launch {
            updateAndPersist { current, now -> ScoreboardReducer.toggleSides(current, now) }
        }
    }

    fun setDisplayMode(mode: DisplayMode) {
        lifecycleScope.launch {
            updateAndPersist { current, now -> ScoreboardReducer.setDisplayMode(current, mode, now) }
        }
    }

    fun setNeonMaxBrightness(enabled: Boolean) {
        lifecycleScope.launch {
            updateAndPersist { current, now -> ScoreboardReducer.setNeonMaxBrightness(current, enabled, now) }
        }
    }

    fun setClipDuration(seconds: Int) {
        lifecycleScope.launch {
            updateAndPersist { current, now -> ScoreboardReducer.setClipDuration(current, seconds, now) }
        }
    }

    fun setAudioEnabled(enabled: Boolean) {
        lifecycleScope.launch {
            rememberedAudioEnabled = enabled
            if (_scoreboardState.value.cameraEnabled) {
                updateAndPersist { current, now -> ScoreboardReducer.setAudioEnabled(current, enabled, now) }
                if (!cameraPausedForFraming) {
                    // Restart capture to apply new audio track setting; Media3 handles mixed segments on export.
                    startCameraBufferInternal(clearPrevious = false)
                }
            }
        }
    }

    fun setSelectedLensFacing(lensFacing: Int) {
        _selectedLensFacing.value = lensFacing
    }

    fun setCameraEnabled(enabled: Boolean) {
        lifecycleScope.launch {
            if (enabled) {
                cameraPausedForBackground = false
                // Explicit manual Camera OFF -> ON starts a clean session so old stopped sessions aren't mixed in.
                startCameraBufferInternal(clearPrevious = true)
            } else {
                cameraPausedForBackground = false
                stopCameraBufferInternal()
            }
        }
    }

    fun pauseCameraForFraming() {
        if (_scoreboardState.value.cameraEnabled && !cameraPausedForFraming) {
            cameraPausedForFraming = true
            replayEngine.stop()
        }
    }

    /**
     * Marks camera enabled while entering Check Framing so the replay encoder starts
     * cleanly only after the user returns to the scoreboard (avoids double camera open/close).
     */
    fun enableCameraAfterFraming() {
        lifecycleScope.launch {
            if (!hasPermission(Manifest.permission.CAMERA)) {
                _lastCameraError.value = "camera_permission_missing"
                return@launch
            }
            _lastCameraError.value = null
            replayEngine.purgeStaleCache()
            cameraPausedForFraming = true
            val restoreAudio = rememberedAudioEnabled && hasPermission(Manifest.permission.RECORD_AUDIO)
            updateStateOnly { current, now ->
                ScoreboardReducer.setCameraEnabled(
                    ScoreboardReducer.setAudioEnabled(current, restoreAudio, now),
                    enabled = true,
                    nowMs = now,
                )
            }
        }
    }

    fun resumeCameraAfterFraming() {
        if (cameraPausedForFraming) {
            cameraPausedForFraming = false
            if (_scoreboardState.value.cameraEnabled) {
                // Preserve buffered segments across lens switches in Check Framing.
                lifecycleScope.launch { startCameraBufferInternal(clearPrevious = false) }
            }
        }
    }

    fun triggerLocalClipSave() {
        lifecycleScope.launch {
            if (!_scoreboardState.value.cameraEnabled) return@launch
            if (_scoreboardState.value.clipStatus == ClipStatus.SAVING) return@launch
            val duration = _scoreboardState.value.clipDurationSec
            launchClipExport(duration)
        }
    }

    private suspend fun startCameraBufferInternal(clearPrevious: Boolean) {
        if (!hasPermission(Manifest.permission.CAMERA)) {
            _lastCameraError.value = "camera_permission_missing"
            return
        }
        if (clearPrevious) {
            replayEngine.purgeStaleCache()
        }
        _lastCameraError.value = null
        val wantAudio = rememberedAudioEnabled && hasPermission(Manifest.permission.RECORD_AUDIO)
        syncForegroundState(cameraOverride = true, micOverride = wantAudio)
        replayEngine.start(
            lensFacing = _selectedLensFacing.value,
            includeAudio = wantAudio,
            hasAudioPermission = hasPermission(Manifest.permission.RECORD_AUDIO),
        )
        updateStateOnly { current, now ->
            ScoreboardReducer.setCameraEnabled(
                ScoreboardReducer.setAudioEnabled(current, wantAudio, now),
                enabled = true,
                nowMs = now,
            )
        }
        syncForegroundState(cameraOverride = true, micOverride = wantAudio)
    }

    private suspend fun stopCameraBufferInternal() {
        val wasEnabled = _scoreboardState.value.cameraEnabled
        if (wasEnabled) {
            rememberedAudioEnabled = _scoreboardState.value.audioEnabled
        }
        replayEngine.stop()
        updateStateOnly { current, now ->
            ScoreboardReducer.setCameraEnabled(
                ScoreboardReducer.setAudioEnabled(current, false, now),
                enabled = false,
                nowMs = now,
            )
        }
        syncForegroundState(cameraOverride = false, micOverride = false)
    }

    private fun launchClipExport(durationSec: Int) {
        clipStatusResetJob?.cancel()
        lifecycleScope.launch(Dispatchers.IO) {
            _lastSavedClipUri.value = null
            updateStateOnly { current, now ->
                ScoreboardReducer.setClipStatus(current, ClipStatus.SAVING, errorCode = null, nowMs = now)
            }

            val segments = replayEngine.flushAndSnapshotLast(durationSec)
            val result = MediaStoreExporter.exportSegments(this@VeVoleiService, segments)

            when (result) {
                is ClipExportResult.Success -> {
                    _lastSavedClipUri.value = result.uriOrPath
                    updateStateOnly { current, now ->
                        ScoreboardReducer.setClipStatus(current, ClipStatus.SAVED, errorCode = null, nowMs = now)
                    }
                }
                is ClipExportResult.Failure -> {
                    _lastSavedClipUri.value = null
                    updateStateOnly { current, now ->
                        ScoreboardReducer.setClipStatus(current, ClipStatus.FAILED, errorCode = result.errorCode, nowMs = now)
                    }
                }
            }

            clipStatusResetJob = lifecycleScope.launch {
                delay(5_000L)
                if (_scoreboardState.value.clipStatus != ClipStatus.SAVING) {
                    _lastSavedClipUri.value = null
                    updateStateOnly { current, now ->
                        ScoreboardReducer.setClipStatus(current, ClipStatus.IDLE, errorCode = null, nowMs = now)
                    }
                }
            }
        }
    }

    override suspend fun handleAuth(clientIp: String, request: PinAuthRequest): CommandOutcome {
        return commandMutex.withLock {
            val now = System.currentTimeMillis()
            validatePinOnly(clientIp, request.pin, now)?.let { return@withLock it }
            _clientAuthenticatedCount.value += 1
            okResult()
        }
    }

    override suspend fun handleScore(clientIp: String, request: ScoreRequest): CommandOutcome {
        return commandMutex.withLock {
            val now = System.currentTimeMillis()
            validateAuthAndKey(clientIp, request.pin, request.idempotencyKey, now)?.let { return@withLock it }

            if (!ScoreboardReducer.isValidDelta(request.delta)) {
                return@withLock CommandOutcome.Error(
                    httpStatus = 400,
                    error = ApiErrorResponse(ApiErrorCodes.INVALID_DELTA, "Delta must be 1 or -1"),
                )
            }

            if (idempotencyCache.isDuplicateAndRecord(request.idempotencyKey, now)) {
                return@withLock okResult(duplicate = true)
            }

            val debounceKey = if (request.team == Team.RED) {
                ActionDebouncer.KEY_SCORE_RED
            } else {
                ActionDebouncer.KEY_SCORE_BLUE
            }
            if (!actionDebouncer.shouldAllow(debounceKey, now)) {
                return@withLock okResult(debounced = true)
            }

            val next = ScoreboardReducer.applyScore(_scoreboardState.value, request.team, request.delta, now)
            _scoreboardState.value = next
            persistAsync(next)
            okResult()
        }
    }

    override suspend fun handleReset(clientIp: String, request: ResetRequest): CommandOutcome {
        return commandMutex.withLock {
            val now = System.currentTimeMillis()
            validateAuthAndKey(clientIp, request.pin, request.idempotencyKey, now)?.let { return@withLock it }

            if (idempotencyCache.isDuplicateAndRecord(request.idempotencyKey, now)) {
                return@withLock okResult(duplicate = true)
            }

            if (!actionDebouncer.shouldAllow(ActionDebouncer.KEY_RESET, now)) {
                return@withLock okResult(debounced = true)
            }

            val next = ScoreboardReducer.reset(_scoreboardState.value, now)
            _scoreboardState.value = next
            persistAsync(next)
            okResult()
        }
    }

    override suspend fun handleClipSave(clientIp: String, request: ClipSaveRequest): CommandOutcome {
        val durationToSave: Int? = commandMutex.withLock {
            val now = System.currentTimeMillis()
            validateAuthAndKey(clientIp, request.pin, request.idempotencyKey, now)?.let { return@handleClipSave it }

            if (idempotencyCache.isDuplicateAndRecord(request.idempotencyKey, now)) {
                return@handleClipSave okResult(duplicate = true)
            }

            if (!_scoreboardState.value.cameraEnabled) {
                return@handleClipSave CommandOutcome.Error(
                    httpStatus = 409,
                    error = ApiErrorResponse(ApiErrorCodes.CAMERA_DISABLED, "Camera buffer is disabled"),
                )
            }

            if (_scoreboardState.value.clipStatus == ClipStatus.SAVING) {
                return@handleClipSave CommandOutcome.Error(
                    httpStatus = 409,
                    error = ApiErrorResponse(ApiErrorCodes.CLIP_ALREADY_SAVING, "A clip export is already running"),
                )
            }

            if (!actionDebouncer.shouldAllow(ActionDebouncer.KEY_CLIP_SAVE, now)) {
                return@handleClipSave okResult(debounced = true)
            }

            val resolved = ScoreboardReducer.resolveRequestedClipDuration(_scoreboardState.value, request.durationSec)
            _scoreboardState.value = ScoreboardReducer.setClipStatus(_scoreboardState.value, ClipStatus.SAVING, null, now)
            resolved
        }

        if (durationToSave != null) {
            launchClipExport(durationToSave)
        }
        return okResult()
    }

    private fun validatePinOnly(
        clientIp: String,
        providedPin: String,
        now: Long,
    ): CommandOutcome.Error? {
        rateLimiter.checkLockedOutSeconds(clientIp, now)?.let { retryAfter ->
            return CommandOutcome.Error(
                httpStatus = 429,
                error = ApiErrorResponse(
                    error = ApiErrorCodes.PIN_LOCKED_OUT,
                    message = "Too many invalid PIN attempts",
                    retryAfterSec = retryAfter,
                ),
            )
        }

        if (!PinValidator.matches(_pin.value, providedPin)) {
            val lockedFor = rateLimiter.recordFailure(clientIp, now)
            return if (lockedFor != null) {
                CommandOutcome.Error(
                    httpStatus = 429,
                    error = ApiErrorResponse(
                        error = ApiErrorCodes.PIN_LOCKED_OUT,
                        message = "Too many invalid PIN attempts",
                        retryAfterSec = lockedFor,
                    ),
                )
            } else {
                CommandOutcome.Error(
                    httpStatus = 401,
                    error = ApiErrorResponse(ApiErrorCodes.INVALID_PIN, "Invalid PIN"),
                )
            }
        }
        rateLimiter.recordSuccess(clientIp)
        return null
    }

    private fun validateAuthAndKey(
        clientIp: String,
        providedPin: String,
        idempotencyKey: String,
        now: Long,
    ): CommandOutcome.Error? {
        validatePinOnly(clientIp, providedPin, now)?.let { return it }
        _clientAuthenticatedCount.value += 1

        if (!idempotencyCache.isValidKey(idempotencyKey)) {
            return CommandOutcome.Error(
                httpStatus = 400,
                error = ApiErrorResponse(ApiErrorCodes.INVALID_IDEMPOTENCY_KEY, "Invalid idempotencyKey"),
            )
        }
        return null
    }

    private fun okResult(duplicate: Boolean = false, debounced: Boolean = false): CommandOutcome.Ok {
        val status = when {
            duplicate -> "duplicate_ignored"
            debounced -> "debounced"
            else -> "ok"
        }
        return CommandOutcome.Ok(
            ActionResultResponse(
                status = status,
                state = StateResponse.fromState(_scoreboardState.value),
                duplicate = duplicate,
                debounced = debounced,
            )
        )
    }

    private suspend fun updateStateOnly(transform: (ScoreboardState, Long) -> ScoreboardState) {
        commandMutex.withLock {
            _scoreboardState.value = transform(_scoreboardState.value, System.currentTimeMillis())
        }
    }

    private suspend fun updateAndPersist(transform: (ScoreboardState, Long) -> ScoreboardState) {
        val next = commandMutex.withLock {
            val updated = transform(_scoreboardState.value, System.currentTimeMillis())
            _scoreboardState.value = updated
            updated
        }
        persistAsync(next)
    }

    private fun persistAsync(snapshot: ScoreboardState) {
        lifecycleScope.launch(Dispatchers.IO) {
            preferences.save(snapshot)
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private suspend fun startHttpServer() {
        serverMutex.withLock {
            if (_serverPort.value != null || ktorServer.activePort != null) return
            runCatching {
                val port = ktorServer.start(EmbeddedKtorServer.DEFAULT_PORT)
                _serverPort.value = port
                _serverError.value = null
                _hostIp.value = IpResolver.findHotspotIpv4()
                syncForegroundState()
            }.onFailure { err ->
                _serverError.value = err.message ?: "Server start failed"
            }
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VeVolei::ServerWakeLock").apply {
            setReferenceCounted(false)
            acquire(6L * 60L * 60L * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = when {
            _scoreboardState.value.cameraEnabled -> getString(R.string.notification_recording)
            _serverPort.value != null -> getString(R.string.notification_remotes_ready)
            else -> getString(R.string.notification_idle)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vevolei)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun syncForegroundState(
        cameraOverride: Boolean? = null,
        micOverride: Boolean? = null,
    ) {
        lifecycleScope.launch(Dispatchers.Main.immediate) {
            val includeCamera = cameraOverride ?: _scoreboardState.value.cameraEnabled
            val includeMic = micOverride ?: (_scoreboardState.value.audioEnabled && includeCamera)
            val hsActive = hotspotManager.state.value is HotspotState.Active ||
                hotspotManager.state.value is HotspotState.Starting
            val serverActive = _serverPort.value != null
            val needForeground = includeCamera || hsActive || serverActive

            if (needForeground) {
                if (!isForegroundActive) {
                    runCatching {
                        ContextCompat.startForegroundService(
                            this@VeVoleiService,
                            Intent(this@VeVoleiService, VeVoleiService::class.java),
                        )
                    }
                    acquireWakeLock()
                    isForegroundActive = true
                }
                startForegroundCompat(
                    includeCamera = includeCamera,
                    includeMicrophone = includeMic,
                )
            } else {
                if (isForegroundActive) {
                    ServiceCompat.stopForeground(
                        this@VeVoleiService,
                        ServiceCompat.STOP_FOREGROUND_REMOVE,
                    )
                    isForegroundActive = false
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIFICATION_ID)
                releaseWakeLock()
                stopSelf()
            }
        }
    }

    private fun startForegroundCompat(includeCamera: Boolean, includeMicrophone: Boolean) {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (includeCamera && hasPermission(Manifest.permission.CAMERA)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (includeMicrophone && hasPermission(Manifest.permission.RECORD_AUDIO)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            runCatching {
                startForeground(NOTIFICATION_ID, notification, types)
            }.onFailure {
                // Fallback to specialUse only if OEM rejects combined type transition
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "vevolei_server"
        private const val NOTIFICATION_ID = 1001
    }
}

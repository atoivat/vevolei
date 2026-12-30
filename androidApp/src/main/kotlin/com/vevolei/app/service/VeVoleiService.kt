package com.vevolei.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.vevolei.app.MainActivity
import com.vevolei.app.R
import com.vevolei.app.data.ScoreboardPreferences
import com.vevolei.app.network.HotspotState
import com.vevolei.app.network.IpResolver
import com.vevolei.app.network.LocalOnlyHotspotManager
import com.vevolei.app.server.AuthRateLimiter
import com.vevolei.app.server.CommandOutcome
import com.vevolei.app.server.EmbeddedKtorServer
import com.vevolei.app.server.ScoreboardCommandHandler
import com.vevolei.shared.api.ActionResultResponse
import com.vevolei.shared.api.ApiErrorCodes
import com.vevolei.shared.api.ApiErrorResponse
import com.vevolei.shared.api.ClipSaveRequest
import com.vevolei.shared.api.ResetRequest
import com.vevolei.shared.api.ScoreRequest
import com.vevolei.shared.api.StateResponse
import com.vevolei.shared.domain.ActionDebouncer
import com.vevolei.shared.domain.IdempotencyCache
import com.vevolei.shared.domain.PinValidator
import com.vevolei.shared.domain.ScoreboardReducer
import com.vevolei.shared.model.DisplayMode
import com.vevolei.shared.model.ScoreboardState
import com.vevolei.shared.model.Team
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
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
    private val idempotencyCache = IdempotencyCache()
    private val actionDebouncer = ActionDebouncer()
    private val rateLimiter = AuthRateLimiter()

    private lateinit var preferences: ScoreboardPreferences
    private lateinit var hotspotManager: LocalOnlyHotspotManager
    private lateinit var ktorServer: EmbeddedKtorServer
    private var wakeLock: PowerManager.WakeLock? = null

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

    val hotspotState: StateFlow<HotspotState>
        get() = hotspotManager.state

    override fun onCreate() {
        super.onCreate()
        preferences = ScoreboardPreferences(this)
        hotspotManager = LocalOnlyHotspotManager(this)
        ktorServer = EmbeddedKtorServer(this, this)

        createNotificationChannel()
        startForegroundCompat()
        acquireWakeLock()

        lifecycleScope.launch(Dispatchers.IO) {
            val saved = preferences.load()
            _scoreboardState.value = ScoreboardState(
                red = saved.red,
                blue = saved.blue,
                sidesSwapped = saved.sidesSwapped,
                displayMode = saved.displayMode,
                neonMaxBrightness = saved.neonMaxBrightness,
                audioEnabled = saved.audioEnabled,
                clipDurationSec = saved.clipDurationSec,
                sessionId = sessionId,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            startHttpServer()
        }

        lifecycleScope.launch {
            hotspotManager.state.collect { hs ->
                if (hs is HotspotState.Active) {
                    refreshHostIp()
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
        return START_STICKY
    }

    override fun onDestroy() {
        hotspotManager.stop()
        ktorServer.stop()
        releaseWakeLock()
        super.onDestroy()
    }

    fun startHotspot() {
        hotspotManager.start()
    }

    fun stopHotspot() {
        hotspotManager.stop()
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
            updateAndPersist { current, now ->
                ScoreboardReducer.applyScore(current, team, delta, now)
            }
        }
    }

    fun resetScore() {
        lifecycleScope.launch {
            updateAndPersist { current, now ->
                ScoreboardReducer.reset(current, now)
            }
        }
    }

    fun toggleSides() {
        lifecycleScope.launch {
            updateAndPersist { current, now ->
                ScoreboardReducer.toggleSides(current, now)
            }
        }
    }

    fun setDisplayMode(mode: DisplayMode) {
        lifecycleScope.launch {
            updateAndPersist { current, now ->
                ScoreboardReducer.setDisplayMode(current, mode, now)
            }
        }
    }

    fun setNeonMaxBrightness(enabled: Boolean) {
        lifecycleScope.launch {
            updateAndPersist { current, now ->
                ScoreboardReducer.setNeonMaxBrightness(current, enabled, now)
            }
        }
    }

    fun setClipDuration(seconds: Int) {
        lifecycleScope.launch {
            updateAndPersist { current, now ->
                ScoreboardReducer.setClipDuration(current, seconds, now)
            }
        }
    }

    fun setAudioEnabled(enabled: Boolean) {
        lifecycleScope.launch {
            updateAndPersist { current, now ->
                ScoreboardReducer.setAudioEnabled(current, enabled, now)
            }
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
        return commandMutex.withLock {
            val now = System.currentTimeMillis()
            validateAuthAndKey(clientIp, request.pin, request.idempotencyKey, now)?.let { return@withLock it }

            if (idempotencyCache.isDuplicateAndRecord(request.idempotencyKey, now)) {
                return@withLock okResult(duplicate = true)
            }

            if (!_scoreboardState.value.cameraEnabled) {
                return@withLock CommandOutcome.Error(
                    httpStatus = 409,
                    error = ApiErrorResponse(ApiErrorCodes.CAMERA_DISABLED, "Camera buffer is disabled (Phase 2)"),
                )
            }

            if (!actionDebouncer.shouldAllow(ActionDebouncer.KEY_CLIP_SAVE, now)) {
                return@withLock okResult(debounced = true)
            }

            // Camera pipeline wiring lands in Phase 2.
            okResult()
        }
    }

    private fun validateAuthAndKey(
        clientIp: String,
        providedPin: String,
        idempotencyKey: String,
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

    private fun startHttpServer() {
        runCatching {
            val port = ktorServer.start(EmbeddedKtorServer.DEFAULT_PORT)
            _serverPort.value = port
            _serverError.value = null
            _hostIp.value = IpResolver.findHotspotIpv4()
            updateNotification(port)
        }.onFailure { err ->
            _serverError.value = err.message ?: "Server start failed"
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VeVolei::ServerWakeLock").apply {
            setReferenceCounted(false)
            acquire(6L * 60L * 60L * 1000L) // 6-hour safety timeout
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

    private fun buildNotification(port: Int?): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (port != null) {
            getString(R.string.notification_running_port, port)
        } else {
            getString(R.string.notification_starting)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun startForegroundCompat() {
        val notification = buildNotification(port = null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(port: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(port))
    }

    companion object {
        private const val CHANNEL_ID = "vevolei_server"
        private const val NOTIFICATION_ID = 1001
    }
}

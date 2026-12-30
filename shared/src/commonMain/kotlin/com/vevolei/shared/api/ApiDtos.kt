package com.vevolei.shared.api

import com.vevolei.shared.model.ClipStatus
import com.vevolei.shared.model.ScoreboardState
import com.vevolei.shared.model.Team
import com.vevolei.shared.model.ThermalLevel
import kotlinx.serialization.Serializable

@Serializable
data class StateResponse(
    val red: Int,
    val blue: Int,
    val sidesSwapped: Boolean,
    val cameraEnabled: Boolean,
    val audioEnabled: Boolean,
    val clipDurationSec: Int,
    val bufferSecondsAvailable: Int,
    val clipStatus: ClipStatus,
    val clipErrorCode: String? = null,
    val thermalWarning: ThermalLevel,
    val pinRequired: Boolean = true,
    val sessionId: String,
    val updatedAtEpochMs: Long,
) {
    companion object {
        fun fromState(state: ScoreboardState): StateResponse = StateResponse(
            red = state.red,
            blue = state.blue,
            sidesSwapped = state.sidesSwapped,
            cameraEnabled = state.cameraEnabled,
            audioEnabled = state.audioEnabled,
            clipDurationSec = state.clipDurationSec,
            bufferSecondsAvailable = state.bufferSecondsAvailable,
            clipStatus = state.clipStatus,
            clipErrorCode = state.clipErrorCode,
            thermalWarning = state.thermalWarning,
            pinRequired = true,
            sessionId = state.sessionId,
            updatedAtEpochMs = state.updatedAtEpochMs,
        )
    }
}

@Serializable
data class PinAuthRequest(
    val pin: String,
)

@Serializable
data class ScoreRequest(
    val team: Team,
    val delta: Int,
    val pin: String,
    val idempotencyKey: String,
)

@Serializable
data class ResetRequest(
    val pin: String,
    val idempotencyKey: String,
)

@Serializable
data class ClipSaveRequest(
    val pin: String,
    val idempotencyKey: String,
    val durationSec: Int? = null,
)

@Serializable
data class ActionResultResponse(
    val status: String,
    val state: StateResponse,
    val duplicate: Boolean = false,
    val debounced: Boolean = false,
)

@Serializable
data class ApiErrorResponse(
    val error: String,
    val message: String,
    val retryAfterSec: Int? = null,
)

object ApiErrorCodes {
    const val INVALID_PIN = "invalid_pin"
    const val PIN_LOCKED_OUT = "pin_locked_out"
    const val INVALID_PAYLOAD = "invalid_payload"
    const val INVALID_IDEMPOTENCY_KEY = "invalid_idempotency_key"
    const val INVALID_DELTA = "invalid_delta"
    const val CAMERA_DISABLED = "camera_disabled"
    const val CLIP_ALREADY_SAVING = "clip_already_saving"
}

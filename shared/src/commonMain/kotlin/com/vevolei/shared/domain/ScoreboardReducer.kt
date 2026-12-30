package com.vevolei.shared.domain

import com.vevolei.shared.model.ClipStatus
import com.vevolei.shared.model.DisplayMode
import com.vevolei.shared.model.ScoreboardState
import com.vevolei.shared.model.Team
import com.vevolei.shared.model.ThermalLevel

object ScoreboardReducer {

    fun isValidDelta(delta: Int): Boolean = delta == 1 || delta == -1

    fun applyScore(
        state: ScoreboardState,
        team: Team,
        delta: Int,
        nowMs: Long,
    ): ScoreboardState {
        require(isValidDelta(delta)) { "Delta must be 1 or -1, was $delta" }
        return when (team) {
            Team.RED -> state.copy(
                red = (state.red + delta).coerceIn(ScoreboardState.MIN_SCORE, ScoreboardState.MAX_SCORE),
                updatedAtEpochMs = nowMs,
            )

            Team.BLUE -> state.copy(
                blue = (state.blue + delta).coerceIn(ScoreboardState.MIN_SCORE, ScoreboardState.MAX_SCORE),
                updatedAtEpochMs = nowMs,
            )
        }
    }

    fun reset(state: ScoreboardState, nowMs: Long): ScoreboardState = state.copy(
        red = 0,
        blue = 0,
        updatedAtEpochMs = nowMs,
    )

    fun toggleSides(state: ScoreboardState, nowMs: Long): ScoreboardState = state.copy(
        sidesSwapped = !state.sidesSwapped,
        updatedAtEpochMs = nowMs,
    )

    fun setDisplayMode(state: ScoreboardState, mode: DisplayMode, nowMs: Long): ScoreboardState = state.copy(
        displayMode = mode,
        updatedAtEpochMs = nowMs,
    )

    fun setNeonMaxBrightness(state: ScoreboardState, enabled: Boolean, nowMs: Long): ScoreboardState = state.copy(
        neonMaxBrightness = enabled,
        updatedAtEpochMs = nowMs,
    )

    fun setClipDuration(state: ScoreboardState, durationSec: Int, nowMs: Long): ScoreboardState {
        val normalized = if (durationSec in ScoreboardState.ALLOWED_CLIP_DURATIONS) {
            durationSec
        } else {
            durationSec.coerceIn(15, ScoreboardState.MAX_CLIP_DURATION_SEC)
        }
        return state.copy(
            clipDurationSec = normalized,
            updatedAtEpochMs = nowMs,
        )
    }

    fun resolveRequestedClipDuration(state: ScoreboardState, requestedSec: Int?): Int {
        val raw = requestedSec ?: state.clipDurationSec
        return raw.coerceIn(1, ScoreboardState.MAX_CLIP_DURATION_SEC)
    }

    fun setCameraEnabled(state: ScoreboardState, enabled: Boolean, nowMs: Long): ScoreboardState = state.copy(
        cameraEnabled = enabled,
        bufferSecondsAvailable = if (enabled) state.bufferSecondsAvailable else 0,
        updatedAtEpochMs = nowMs,
    )

    fun setAudioEnabled(state: ScoreboardState, enabled: Boolean, nowMs: Long): ScoreboardState = state.copy(
        audioEnabled = enabled,
        updatedAtEpochMs = nowMs,
    )

    fun setBufferSeconds(state: ScoreboardState, seconds: Int, nowMs: Long): ScoreboardState = state.copy(
        bufferSecondsAvailable = seconds.coerceIn(0, ScoreboardState.MAX_CLIP_DURATION_SEC),
        updatedAtEpochMs = nowMs,
    )

    fun setClipStatus(
        state: ScoreboardState,
        status: ClipStatus,
        errorCode: String? = null,
        nowMs: Long,
    ): ScoreboardState = state.copy(
        clipStatus = status,
        clipErrorCode = errorCode,
        updatedAtEpochMs = nowMs,
    )

    fun setThermalLevel(state: ScoreboardState, level: ThermalLevel, nowMs: Long): ScoreboardState = state.copy(
        thermalWarning = level,
        updatedAtEpochMs = nowMs,
    )
}

package com.vevolei.app.server

import com.vevolei.shared.api.ApiErrorResponse
import com.vevolei.shared.api.ClipSaveRequest
import com.vevolei.shared.api.PinAuthRequest
import com.vevolei.shared.api.ResetRequest
import com.vevolei.shared.api.ScoreRequest
import com.vevolei.shared.api.StateResponse
import com.vevolei.shared.api.ActionResultResponse
import kotlinx.coroutines.flow.StateFlow

sealed interface CommandOutcome {
    data class Ok(val response: ActionResultResponse) : CommandOutcome
    data class Error(val httpStatus: Int, val error: ApiErrorResponse) : CommandOutcome
}

interface ScoreboardCommandHandler {
    val stateFlow: StateFlow<StateResponse>
    suspend fun handleAuth(clientIp: String, request: PinAuthRequest): CommandOutcome =
        CommandOutcome.Error(404, ApiErrorResponse("not_implemented", "Auth endpoint not implemented"))
    suspend fun handleScore(clientIp: String, request: ScoreRequest): CommandOutcome
    suspend fun handleReset(clientIp: String, request: ResetRequest): CommandOutcome
    suspend fun handleClipSave(clientIp: String, request: ClipSaveRequest): CommandOutcome
}

data class StaticAsset(val contentType: String, val bytes: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StaticAsset) return false
        return contentType == other.contentType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = contentType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

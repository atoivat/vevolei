package com.vevolei.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Team {
    @SerialName("red")
    RED,

    @SerialName("blue")
    BLUE,
}

@Serializable
enum class DisplayMode {
    @SerialName("standard")
    STANDARD,

    @SerialName("neon")
    NEON,
}

@Serializable
enum class ClipStatus {
    @SerialName("idle")
    IDLE,

    @SerialName("saving")
    SAVING,

    @SerialName("saved")
    SAVED,

    @SerialName("failed")
    FAILED,
}

@Serializable
enum class ThermalLevel {
    @SerialName("none")
    NONE,

    @SerialName("moderate")
    MODERATE,

    @SerialName("severe")
    SEVERE,

    @SerialName("critical")
    CRITICAL,
}

@Serializable
data class ScoreboardState(
    val red: Int = 0,
    val blue: Int = 0,
    val sidesSwapped: Boolean = false,
    val displayMode: DisplayMode = DisplayMode.STANDARD,
    val neonMaxBrightness: Boolean = true,
    val cameraEnabled: Boolean = false,
    val audioEnabled: Boolean = false,
    val clipDurationSec: Int = DEFAULT_CLIP_DURATION_SEC,
    val bufferSecondsAvailable: Int = 0,
    val clipStatus: ClipStatus = ClipStatus.IDLE,
    val clipErrorCode: String? = null,
    val thermalWarning: ThermalLevel = ThermalLevel.NONE,
    val sessionId: String = "",
    val updatedAtEpochMs: Long = 0L,
) {
    companion object {
        const val MIN_SCORE = 0
        const val MAX_SCORE = 999
        const val DEFAULT_CLIP_DURATION_SEC = 30
        const val MAX_CLIP_DURATION_SEC = 60
        val ALLOWED_CLIP_DURATIONS = listOf(15, 30, 60)
    }
}

package com.vevolei.shared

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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScoreboardDomainTest {

    @Test
    fun scoreClampsBetweenZeroAnd999() {
        val initial = ScoreboardState(red = 0, blue = 999)
        val afterRedMinus = ScoreboardReducer.applyScore(initial, Team.RED, -1, nowMs = 100L)
        assertEquals(0, afterRedMinus.red)

        val afterBluePlus = ScoreboardReducer.applyScore(afterRedMinus, Team.BLUE, 1, nowMs = 200L)
        assertEquals(999, afterBluePlus.blue)

        val afterRedPlus = ScoreboardReducer.applyScore(afterBluePlus, Team.RED, 1, nowMs = 300L)
        assertEquals(1, afterRedPlus.red)
        assertEquals(300L, afterRedPlus.updatedAtEpochMs)
    }

    @Test
    fun invalidDeltaIsRejected() {
        val initial = ScoreboardState()
        assertFailsWith<IllegalArgumentException> {
            ScoreboardReducer.applyScore(initial, Team.RED, 2, nowMs = 100L)
        }
        assertFailsWith<IllegalArgumentException> {
            ScoreboardReducer.applyScore(initial, Team.BLUE, 0, nowMs = 100L)
        }
    }

    @Test
    fun resetAndToggleSidesAndModesWork() {
        val state = ScoreboardState(red = 21, blue = 19, sidesSwapped = false, displayMode = DisplayMode.STANDARD)
        val swapped = ScoreboardReducer.toggleSides(state, nowMs = 10L)
        assertTrue(swapped.sidesSwapped)

        val neon = ScoreboardReducer.setDisplayMode(swapped, DisplayMode.NEON, nowMs = 20L)
        assertEquals(DisplayMode.NEON, neon.displayMode)

        val reset = ScoreboardReducer.reset(neon, nowMs = 30L)
        assertEquals(0, reset.red)
        assertEquals(0, reset.blue)
        assertTrue(reset.sidesSwapped)
    }

    @Test
    fun cameraOffClearsAvailableBufferSeconds() {
        val recording = ScoreboardState(cameraEnabled = true, bufferSecondsAvailable = 42)
        val stopped = ScoreboardReducer.setCameraEnabled(recording, enabled = false, nowMs = 50L)
        assertFalse(stopped.cameraEnabled)
        assertEquals(0, stopped.bufferSecondsAvailable)
    }

    @Test
    fun pinValidationAndGeneration() {
        val generated = PinValidator.generatePin(Random(42))
        assertTrue(PinValidator.isValidFormat(generated))
        assertTrue(PinValidator.matches(generated, generated))
        assertFalse(PinValidator.matches("1234", "1235"))
        assertFalse(PinValidator.isValidFormat("123"))
        assertFalse(PinValidator.isValidFormat("12ab"))
        assertFalse(PinValidator.matches("1234", "12345"))
    }

    @Test
    fun idempotencyCacheRespectsTtl() {
        val cache = IdempotencyCache(ttlMs = 10_000L)
        assertTrue(cache.isValidKey("12345678-abcd-ef01-2345-6789abcdef01"))
        assertFalse(cache.isValidKey("short"))

        assertFalse(cache.isDuplicateAndRecord("key-00001", nowMs = 1_000L))
        assertTrue(cache.isDuplicateAndRecord("key-00001", nowMs = 5_000L))
        assertTrue(cache.isDuplicateAndRecord("key-00001", nowMs = 10_999L))
        assertFalse(cache.isDuplicateAndRecord("key-00001", nowMs = 11_000L))
    }

    @Test
    fun actionDebouncerEnforcesPerActionCooldown() {
        val debouncer = ActionDebouncer(cooldownMs = 250L)
        assertTrue(debouncer.shouldAllow(ActionDebouncer.KEY_SCORE_RED, nowMs = 1_000L))
        assertFalse(debouncer.shouldAllow(ActionDebouncer.KEY_SCORE_RED, nowMs = 1_100L))
        assertTrue(debouncer.shouldAllow(ActionDebouncer.KEY_SCORE_BLUE, nowMs = 1_100L))
        assertTrue(debouncer.shouldAllow(ActionDebouncer.KEY_SCORE_RED, nowMs = 1_250L))
    }

    @Test
    fun apiDtosSerializeWithExpectedNames() {
        val json = Json { encodeDefaults = true }
        val scoreReq = ScoreRequest(
            team = Team.RED,
            delta = 1,
            pin = "0420",
            idempotencyKey = "uuid-12345678",
        )
        val encoded = json.encodeToString(scoreReq)
        assertTrue(encoded.contains("\"team\":\"red\""))
        assertTrue(encoded.contains("\"delta\":1"))

        val stateResp = StateResponse.fromState(
            ScoreboardState(
                red = 12,
                blue = 9,
                clipStatus = ClipStatus.SAVING,
                thermalWarning = ThermalLevel.MODERATE,
                sessionId = "sess-1",
            )
        )
        val stateJson = json.encodeToString(stateResp)
        assertTrue(stateJson.contains("\"clipStatus\":\"saving\""))
        assertTrue(stateJson.contains("\"thermalWarning\":\"moderate\""))
        assertTrue(stateJson.contains("\"pinRequired\":true"))
    }
}

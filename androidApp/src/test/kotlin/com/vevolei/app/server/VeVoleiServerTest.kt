package com.vevolei.app.server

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
import com.vevolei.shared.model.ScoreboardState
import com.vevolei.shared.model.Team
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation as ClientContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VeVoleiServerTest {

    private class FakeHandler(
        private val pin: String = "1234",
        private var nowMs: Long = 1_000L,
    ) : ScoreboardCommandHandler {
        private val mutex = Mutex()
        private val cache = IdempotencyCache()
        private val debouncer = ActionDebouncer()
        private val limiter = AuthRateLimiter(maxFailures = 3, lockoutMs = 30_000L)
        private var internalState = ScoreboardState(sessionId = "test-session")

        private val _stateFlow = MutableStateFlow(StateResponse.fromState(internalState))
        override val stateFlow: StateFlow<StateResponse> = _stateFlow.asStateFlow()

        fun advanceMs(deltaMs: Long) {
            nowMs += deltaMs
        }

        override suspend fun handleAuth(clientIp: String, request: PinAuthRequest): CommandOutcome = mutex.withLock {
            if (!PinValidator.matches(pin, request.pin)) {
                return@withLock CommandOutcome.Error(401, ApiErrorResponse(ApiErrorCodes.INVALID_PIN, "Bad PIN"))
            }
            CommandOutcome.Ok(ActionResultResponse("ok", _stateFlow.value))
        }

        override suspend fun handleScore(clientIp: String, request: ScoreRequest): CommandOutcome = mutex.withLock {
            limiter.checkLockedOutSeconds(clientIp, nowMs)?.let {
                return@withLock CommandOutcome.Error(429, ApiErrorResponse(ApiErrorCodes.PIN_LOCKED_OUT, "Locked", it))
            }
            if (!PinValidator.matches(pin, request.pin)) {
                val locked = limiter.recordFailure(clientIp, nowMs)
                return@withLock if (locked != null) {
                    CommandOutcome.Error(429, ApiErrorResponse(ApiErrorCodes.PIN_LOCKED_OUT, "Locked", locked))
                } else {
                    CommandOutcome.Error(401, ApiErrorResponse(ApiErrorCodes.INVALID_PIN, "Bad PIN"))
                }
            }
            limiter.recordSuccess(clientIp)
            if (cache.isDuplicateAndRecord(request.idempotencyKey, nowMs)) {
                return@withLock CommandOutcome.Ok(ActionResultResponse("duplicate_ignored", _stateFlow.value, duplicate = true))
            }
            val key = if (request.team == Team.RED) ActionDebouncer.KEY_SCORE_RED else ActionDebouncer.KEY_SCORE_BLUE
            if (!debouncer.shouldAllow(key, nowMs)) {
                return@withLock CommandOutcome.Ok(ActionResultResponse("debounced", _stateFlow.value, debounced = true))
            }
            internalState = ScoreboardReducer.applyScore(internalState, request.team, request.delta, nowMs)
            _stateFlow.value = StateResponse.fromState(internalState)
            CommandOutcome.Ok(ActionResultResponse("ok", _stateFlow.value))
        }

        override suspend fun handleReset(clientIp: String, request: ResetRequest): CommandOutcome = mutex.withLock {
            if (!PinValidator.matches(pin, request.pin)) {
                return@withLock CommandOutcome.Error(401, ApiErrorResponse(ApiErrorCodes.INVALID_PIN, "Bad PIN"))
            }
            internalState = ScoreboardReducer.reset(internalState, nowMs)
            _stateFlow.value = StateResponse.fromState(internalState)
            CommandOutcome.Ok(ActionResultResponse("ok", _stateFlow.value))
        }

        override suspend fun handleClipSave(clientIp: String, request: ClipSaveRequest): CommandOutcome =
            CommandOutcome.Error(409, ApiErrorResponse(ApiErrorCodes.CAMERA_DISABLED, "Camera disabled"))
    }

    @Test
    fun stateEndpointIsReadableWithoutPin() = testApplication {
        val handler = FakeHandler()
        application { configureVeVoleiServer(handler) { null } }

        val res = client.get("/api/state")
        assertEquals(HttpStatusCode.OK, res.status)
        val body = res.bodyAsText()
        assertTrue(body.contains("\"red\":0"))
        assertTrue(body.contains("\"pinRequired\":true"))
    }

    @Test
    fun scoreValidatesPinIdempotencyAndDebounce() = testApplication {
        val handler = FakeHandler()
        application { configureVeVoleiServer(handler) { null } }

        val http = createClient {
            install(ClientContentNegotiation) { json(veVoleiJson) }
        }

        // Valid score
        val okRes = http.post("/api/score") {
            contentType(ContentType.Application.Json)
            setBody(veVoleiJson.encodeToString(ScoreRequest(Team.RED, 1, "1234", "uuid-00000001")))
        }
        assertEquals(HttpStatusCode.OK, okRes.status)
        assertEquals(1, handler.stateFlow.value.red)

        // Duplicate idempotency key is ignored
        val dupRes = http.post("/api/score") {
            contentType(ContentType.Application.Json)
            setBody(veVoleiJson.encodeToString(ScoreRequest(Team.RED, 1, "1234", "uuid-00000001")))
        }
        assertEquals(HttpStatusCode.OK, dupRes.status)
        assertTrue(dupRes.bodyAsText().contains("\"duplicate\":true"))
        assertEquals(1, handler.stateFlow.value.red)

        // Within debounce window -> ignored
        handler.advanceMs(100L)
        val debRes = http.post("/api/score") {
            contentType(ContentType.Application.Json)
            setBody(veVoleiJson.encodeToString(ScoreRequest(Team.RED, 1, "1234", "uuid-00000002")))
        }
        assertEquals(HttpStatusCode.OK, debRes.status)
        assertTrue(debRes.bodyAsText().contains("\"debounced\":true"))
        assertEquals(1, handler.stateFlow.value.red)

        // After debounce window -> applies
        handler.advanceMs(200L)
        val secondOk = http.post("/api/score") {
            contentType(ContentType.Application.Json)
            setBody(veVoleiJson.encodeToString(ScoreRequest(Team.RED, 1, "1234", "uuid-00000003")))
        }
        assertEquals(HttpStatusCode.OK, secondOk.status)
        assertEquals(2, handler.stateFlow.value.red)
    }

    @Test
    fun pinBruteForceTriggersLockout() = testApplication {
        val handler = FakeHandler()
        application { configureVeVoleiServer(handler) { null } }

        val badBody = veVoleiJson.encodeToString(ScoreRequest(Team.BLUE, 1, "9999", "uuid-bad-0001"))
        val res1 = client.post("/api/score") { contentType(ContentType.Application.Json); setBody(badBody) }
        val res2 = client.post("/api/score") { contentType(ContentType.Application.Json); setBody(badBody) }
        val res3 = client.post("/api/score") { contentType(ContentType.Application.Json); setBody(badBody) }

        assertEquals(HttpStatusCode.Unauthorized, res1.status)
        assertEquals(HttpStatusCode.Unauthorized, res2.status)
        assertEquals(HttpStatusCode.TooManyRequests, res3.status)
    }

    @Test
    fun authEndpointValidatesPin() = testApplication {
        val handler = FakeHandler()
        application { configureVeVoleiServer(handler) { null } }

        val bad = client.post("/api/auth") {
            contentType(ContentType.Application.Json)
            setBody(veVoleiJson.encodeToString(PinAuthRequest("9999")))
        }
        assertEquals(HttpStatusCode.Unauthorized, bad.status)

        val good = client.post("/api/auth") {
            contentType(ContentType.Application.Json)
            setBody(veVoleiJson.encodeToString(PinAuthRequest("1234")))
        }
        assertEquals(HttpStatusCode.OK, good.status)
    }

    @Test
    fun webSocketPushesInitialStateAndCaptivePortalRedirects() = testApplication {
        val handler = FakeHandler()
        application { configureVeVoleiServer(handler) { null } }

        val noFollowClient = createClient {
            followRedirects = false
            install(ClientWebSockets)
        }

        val probe = noFollowClient.get("/generate_204")
        assertEquals(HttpStatusCode.Found, probe.status)

        noFollowClient.webSocket("/ws") {
            val frame = incoming.receive() as Frame.Text
            assertTrue(frame.readText().contains("\"sessionId\":\"test-session\""))
        }
    }
}

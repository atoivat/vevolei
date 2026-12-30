package com.vevolei.app.server

import android.content.Context
import com.vevolei.shared.api.ApiErrorCodes
import com.vevolei.shared.api.ApiErrorResponse
import com.vevolei.shared.api.ClipSaveRequest
import com.vevolei.shared.api.PinAuthRequest
import com.vevolei.shared.api.ResetRequest
import com.vevolei.shared.api.ScoreRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.BindException
import java.net.ServerSocket
import kotlin.time.Duration.Companion.seconds

val veVoleiJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun Application.configureVeVoleiServer(
    handler: ScoreboardCommandHandler,
    assetLoader: (String) -> StaticAsset?,
) {
    install(ContentNegotiation) {
        json(veVoleiJson)
    }

    install(WebSockets) {
        pingPeriod = 15.seconds
        timeout = 30.seconds
        maxFrameSize = 64L * 1024L
        masking = false
    }

    install(StatusPages) {
        exception<BadRequestException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(ApiErrorCodes.INVALID_PAYLOAD, cause.message ?: "Invalid request body"),
            )
        }
        exception<SerializationException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(ApiErrorCodes.INVALID_PAYLOAD, cause.message ?: "Malformed JSON"),
            )
        }
    }

    routing {
        // Best-effort OS captive portal probes
        get("/generate_204") { call.respondRedirect("/", permanent = false) }
        get("/gen_204") { call.respondRedirect("/", permanent = false) }
        get("/hotspot-detect.html") { call.respondRedirect("/", permanent = false) }
        get("/connecttest.txt") { call.respondRedirect("/", permanent = false) }
        get("/ncsi.txt") { call.respondRedirect("/", permanent = false) }
        get("/success.txt") { call.respondRedirect("/", permanent = false) }

        // Static zero-install web remote
        get("/") { serveAsset(call, assetLoader, "index.html") }
        get("/index.html") { serveAsset(call, assetLoader, "index.html") }
        get("/styles.css") { serveAsset(call, assetLoader, "styles.css") }
        get("/i18n.js") { serveAsset(call, assetLoader, "i18n.js") }
        get("/app.js") { serveAsset(call, assetLoader, "app.js") }

        // Read-only state snapshot (no PIN required)
        get("/api/state") {
            call.respond(HttpStatusCode.OK, handler.stateFlow.value)
        }

        // Verify PIN on unlock (dismisses host connection overlay upon success)
        post("/api/auth") {
            val req = call.receive<PinAuthRequest>()
            val outcome = handler.handleAuth(call.request.local.remoteAddress, req)
            respondOutcome(call, outcome)
        }

        // Mutating endpoints (PIN + idempotency + debounce)
        post("/api/score") {
            val req = call.receive<ScoreRequest>()
            val outcome = handler.handleScore(call.request.local.remoteAddress, req)
            respondOutcome(call, outcome)
        }

        post("/api/reset") {
            val req = call.receive<ResetRequest>()
            val outcome = handler.handleReset(call.request.local.remoteAddress, req)
            respondOutcome(call, outcome)
        }

        post("/api/clip/save") {
            val req = call.receive<ClipSaveRequest>()
            val outcome = handler.handleClipSave(call.request.local.remoteAddress, req)
            respondOutcome(call, outcome)
        }

        // Real-time WebSocket state broadcast (read-only, no PIN required)
        webSocket("/ws") {
            try {
                handler.stateFlow.collectLatest { snapshot ->
                    val payload = veVoleiJson.encodeToString(snapshot)
                    send(Frame.Text(payload))
                }
            } catch (_: CancellationException) {
                // Normal disconnect
            } catch (_: Throwable) {
                // Client dropped connection
            }
        }
    }
}

private suspend fun serveAsset(
    call: io.ktor.server.application.ApplicationCall,
    assetLoader: (String) -> StaticAsset?,
    fileName: String,
) {
    val asset = assetLoader(fileName)
    if (asset == null) {
        call.respond(HttpStatusCode.NotFound, "Asset not found: $fileName")
        return
    }
    call.respondBytes(
        bytes = asset.bytes,
        contentType = ContentType.parse(asset.contentType),
        status = HttpStatusCode.OK,
    )
}

private suspend fun respondOutcome(
    call: io.ktor.server.application.ApplicationCall,
    outcome: CommandOutcome,
) {
    when (outcome) {
        is CommandOutcome.Ok -> call.respond(HttpStatusCode.OK, outcome.response)
        is CommandOutcome.Error -> call.respond(
            HttpStatusCode.fromValue(outcome.httpStatus),
            outcome.error,
        )
    }
}

class EmbeddedKtorServer(
    private val context: Context,
    private val handler: ScoreboardCommandHandler,
) {
    private var server: EmbeddedServer<*, *>? = null
    var activePort: Int? = null
        private set

    @Synchronized
    fun start(preferredPort: Int = DEFAULT_PORT): Int {
        server?.let { return activePort ?: preferredPort }

        val candidatePorts = listOf(preferredPort, 8081, 8082, 8088, 0)
        var lastError: Exception? = null

        for (candidate in candidatePorts) {
            try {
                val port = if (candidate == 0) findFreePort() else candidate
                if (!isPortAvailable(port)) continue
                val instance = embeddedServer(
                    factory = CIO,
                    port = port,
                    host = "0.0.0.0",
                ) {
                    configureVeVoleiServer(
                        handler = handler,
                        assetLoader = { file -> loadWebAsset(context, file) },
                    )
                }.start(wait = false)
                server = instance
                activePort = port
                return port
            } catch (e: BindException) {
                lastError = e
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Could not bind Ktor HTTP server to any local port")
    }

    @Synchronized
    fun stop() {
        runCatching {
            server?.stop(gracePeriodMillis = 300, timeoutMillis = 1000)
        }
        server = null
        activePort = null
    }

    private fun isPortAvailable(port: Int): Boolean = runCatching {
        ServerSocket(port).use { true }
    }.getOrDefault(false)

    private fun findFreePort(): Int = ServerSocket(0).use { it.localPort }

    private fun loadWebAsset(context: Context, fileName: String): StaticAsset? {
        val contentType = when {
            fileName.endsWith(".html") -> "text/html; charset=utf-8"
            fileName.endsWith(".css") -> "text/css; charset=utf-8"
            fileName.endsWith(".js") -> "application/javascript; charset=utf-8"
            else -> "application/octet-stream"
        }
        return runCatching {
            context.assets.open("web/$fileName").use { stream ->
                StaticAsset(contentType = contentType, bytes = stream.readBytes())
            }
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_PORT = 8080
    }
}

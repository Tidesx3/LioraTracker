package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.access.AccessKind
import app.liora.server.store.BatchStore
import app.liora.sync.server.BatchList
import app.liora.sync.server.ErrorResponse.Reason
import app.liora.sync.server.HelloResponse
import app.liora.sync.server.PairRequest
import app.liora.sync.server.PairResponse
import app.liora.sync.server.ServerProtocol
import app.liora.sync.server.StatusResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.origin
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.SerializationException

/** Phones getting in, and leaving their changes for each other (see [ServerProtocol] and [BatchStore]). */
internal fun Route.syncRoutes(server: LioraServer) {
    pairing(server)
    batches(server)
    images(server)
    get(ServerProtocol.STATUS) {
        val device = call.device(server) ?: return@get
        call.respondJson(StatusResponse(server.store.usedBytes(), server.store.wantsSnapshot(device.id)))
    }
}

private fun Route.pairing(server: LioraServer) {
    post(ServerProtocol.PAIR) {
        val from = call.request.origin.remoteAddress
        if (!server.tries.mayTry(from)) return@post call.refuse(HttpStatusCode.TooManyRequests, Reason.TooManyTries)
        val request = call.pairRequest() ?: return@post call.refuse(HttpStatusCode.BadRequest, Reason.Invalid)
        if (!server.pairingCode.use(request.code)) {
            server.tries.failed(from)
            return@post call.refuse(HttpStatusCode.Forbidden, Reason.WrongCode)
        }
        server.tries.succeeded(from)
        val token =
            server.access.letIn(
                AccessKind.Device,
                request.device,
                request.name.trim().take(MAX_NAME),
                language = request.language?.take(MAX_LANGUAGE),
            )
        call.respondJson(PairResponse(server.store.id, token))
    }
    get(ServerProtocol.HELLO) {
        val nonce = call.request.queryParameters[ServerProtocol.NONCE].orEmpty()
        val hash = call.request.queryParameters[ServerProtocol.DEVICE_ID]?.let { server.access.tokenHash(it) }
        when {
            // Too short a question could have been asked before, and its answer kept.
            nonce.length < MIN_NONCE -> {
                call.refuse(HttpStatusCode.BadRequest, Reason.Invalid)
            }

            hash == null -> {
                call.refuse(HttpStatusCode.Unauthorized, Reason.UnknownDevice)
            }

            else -> {
                call.respondJson(HelloResponse(server.store.id, ServerProtocol.proof(hash, nonce)))
            }
        }
    }
    delete(ServerProtocol.DEVICE) {
        val device = call.device(server) ?: return@delete
        server.access.remove(AccessKind.Device, device.id)
        call.respond(HttpStatusCode.NoContent)
    }
}

private suspend fun RoutingCall.pairRequest(): PairRequest? {
    val body = received(MAX_PAIRING)?.decodeToString() ?: return null
    val request =
        try {
            ServerProtocol.json.decodeFromString<PairRequest>(body)
        } catch (_: SerializationException) {
            return null
        }
    return request.takeIf { BatchStore.isSafeName(it.device) && it.name.isNotBlank() }
}

private fun Route.batches(server: LioraServer) {
    get(ServerProtocol.BATCHES) {
        val device = call.device(server) ?: return@get
        val after = call.request.queryParameters[ServerProtocol.AFTER]?.toLongOrNull() ?: 0
        val new = server.store.newFor(device.id, after)
        call.respondJson(BatchList(new.numbers, new.cursor))
    }
    get("${ServerProtocol.BATCHES}/{number}") {
        call.device(server) ?: return@get
        val content = call.parameters["number"]?.toLongOrNull()?.let { server.store.read(it) }
        if (content == null) {
            call.refuse(HttpStatusCode.NotFound, Reason.NotFound)
        } else {
            call.respondBytes(content, ContentType.Application.GZip)
        }
    }
    post(ServerProtocol.BATCHES) {
        val device = call.device(server) ?: return@post
        call.storing(server, MAX_BATCH, ::isGzip) { server.store.add(device.id, it) }
    }
    put(ServerProtocol.SNAPSHOT) {
        val device = call.device(server) ?: return@put
        call.storing(server, MAX_BATCH, ::isGzip) { server.store.replaceWithSnapshot(device.id, it) }
    }
}

private fun Route.images(server: LioraServer) {
    get("${ServerProtocol.IMAGES}/{name}") {
        call.device(server) ?: return@get
        val image = call.imageName()?.let { server.store.images.get(it) }
        if (image == null) {
            call.refuse(HttpStatusCode.NotFound, Reason.NotFound)
        } else {
            call.respondBytes(image, ContentType.Image.JPEG)
        }
    }
    put("${ServerProtocol.IMAGES}/{name}") {
        call.device(server) ?: return@put
        val name = call.imageName() ?: return@put call.refuse(HttpStatusCode.BadRequest, Reason.Invalid)
        call.storing(server, MAX_IMAGE, { it.isNotEmpty() }) { server.store.images.put(name, it) }
    }
}

private fun RoutingCall.imageName(): String? = parameters["name"]?.takeIf(BatchStore::isSafeName)

private const val MAX_NAME = 60
private const val MAX_LANGUAGE = 35
private const val MIN_NONCE = 32
private const val MAX_PAIRING = 4_096L

// Years of training are a few megabytes, and a photo as Liora stores it well under one.
private const val MAX_BATCH = 100_000_000L
private const val MAX_IMAGE = 50_000_000L

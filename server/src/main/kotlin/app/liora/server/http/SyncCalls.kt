package app.liora.server.http

import app.liora.core.common.gunzip
import app.liora.server.LioraServer
import app.liora.server.access.AccessEntity
import app.liora.server.access.AccessKind
import app.liora.sync.server.ErrorResponse
import app.liora.sync.server.ErrorResponse.Reason
import app.liora.sync.server.ServerProtocol
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.contentLength
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingCall
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.nio.file.Files

/** The phone that's asking, by its token; when it isn't let in (any more), it's told so and this is null. */
internal suspend fun RoutingCall.device(server: LioraServer): AccessEntity? {
    val token = request.header(HttpHeaders.Authorization)?.removePrefix("Bearer ")
    val device = token?.let { server.access.whose(it, AccessKind.Device) }
    if (device == null) refuse(HttpStatusCode.Unauthorized, Reason.UnknownDevice)
    return device
}

/** Hands what the phone sent to [store], if it's whole and there's room, and tells the server's own Liora. */
internal suspend fun RoutingCall.storing(
    server: LioraServer,
    limit: Long,
    isWhole: (ByteArray) -> Boolean,
    store: suspend (ByteArray) -> Unit,
) {
    val announced = request.contentLength()
    if (announced != null && announced > limit) return refuse(HttpStatusCode.PayloadTooLarge, Reason.TooLarge)
    val content = received(limit)
    if (content == null || !isWhole(content)) return refuse(HttpStatusCode.BadRequest, Reason.Invalid)
    if (Files.getFileStore(server.config.data).usableSpace < content.size + ROOM_TO_SPARE) {
        return refuse(HttpStatusCode.InsufficientStorage, Reason.Full)
    }
    store(content)
    server.liora.somethingNew()
    respond(HttpStatusCode.NoContent)
}

/** The request's body; null when it broke off on the way or is over [limit]. */
internal suspend fun RoutingCall.received(limit: Long): ByteArray? {
    val bytes =
        try {
            receiveChannel().readBuffer(limit + 1).readByteArray()
        } catch (_: IOException) {
            return null
        }
    val announced = request.contentLength()
    return bytes.takeIf { it.size <= limit && (announced == null || announced == it.size.toLong()) }
}

/** What's in a batch is the phones' business, but half of one would stop everyone who reads it. */
internal fun isGzip(content: ByteArray): Boolean =
    try {
        gunzip(content).isNotEmpty()
    } catch (_: IOException) {
        false
    }

internal suspend fun RoutingCall.refuse(
    status: HttpStatusCode,
    reason: Reason,
) = respondJson(ErrorResponse(reason), status)

internal suspend inline fun <reified T> RoutingCall.respondJson(
    value: T,
    status: HttpStatusCode = HttpStatusCode.OK,
) = respondText(ServerProtocol.json.encodeToString(value), ContentType.Application.Json, status)

/** Left free for the databases, which must never run out of room. */
private const val ROOM_TO_SPARE = 200_000_000L

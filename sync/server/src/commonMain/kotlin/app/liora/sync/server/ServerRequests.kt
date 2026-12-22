package app.liora.sync.server

import app.liora.core.data.sync.SyncSignInNeededException
import app.liora.core.data.sync.SyncStoreFullException
import app.liora.core.data.sync.SyncUnreachableException
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlin.uuid.Uuid

/**
 * Requests to the server at [address], over [http], and what its answers mean for syncing.
 */
internal class ServerRequests(
    http: HttpClient,
    private val address: String,
) {
    // A home server that isn't there doesn't say so: without a limit, away from home every sync would hang.
    private val http =
        http.config {
            install(HttpTimeout) {
                connectTimeoutMillis = CONNECT_MS
                socketTimeoutMillis = SILENCE_MS
            }
            // Another machine's idea of where to go next is none of ours.
            followRedirects = false
        }

    /** Exchanges the code on the server's page for access of this phone's own. */
    suspend fun pair(request: PairRequest): PairResponse =
        decode(
            send {
                method = HttpMethod.Post
                url(address + ServerProtocol.PAIR)
                setBody(TextContent(ServerProtocol.json.encodeToString(request), ContentType.Application.Json))
            },
        )

    /**
     * Makes sure that what answers is the server of this [connection], and not another at the same address: only that
     * one can tell what [ServerProtocol.proof] says about the phone's token.
     */
    suspend fun prove(connection: ServerConnection) {
        val nonce = Uuid.random().toHexString() + Uuid.random().toHexString()
        val hello =
            decode<HelloResponse>(
                send {
                    url(address + ServerProtocol.HELLO)
                    parameter(ServerProtocol.DEVICE_ID, connection.device)
                    parameter(ServerProtocol.NONCE, nonce)
                },
            )
        val expected = ServerProtocol.proof(ServerProtocol.hash(connection.token), nonce)
        // A Liora server, but not the user's: a friend's at the same address, say. Home is out of reach.
        if (hello.proof != expected || hello.server != connection.server) {
            throw SyncUnreachableException("Another server answers at $address")
        }
    }

    suspend fun send(configure: HttpRequestBuilder.() -> Unit): HttpResponse =
        try {
            // Not `build()`: that's the builder's own function, which would leave the request unset.
            http.request { configure(this) }
        } catch (e: IOException) {
            throw SyncUnreachableException("The server can't be reached", e)
        }

    /** The bytes of an answer; null when there's no such thing. */
    suspend fun read(response: HttpResponse): ByteArray? {
        if (!response.status.isSuccess() && reason(response) == ErrorResponse.Reason.NotFound) return null
        accepted(response)
        return reading { response.readRawBytes() }
    }

    suspend inline fun <reified T> decode(response: HttpResponse): T {
        accepted(response)
        val text = reading { response.bodyAsText() }
        return try {
            ServerProtocol.json.decodeFromString<T>(text)
        } catch (e: SerializationException) {
            // A router's login page, a different program on that port.
            throw SyncUnreachableException("What answers at $address isn't Liora", e)
        }
    }

    /** Throws what a refusal means for syncing. Only Liora's own word counts: anything else isn't the server. */
    suspend fun accepted(response: HttpResponse) {
        if (response.status.isSuccess()) return
        throw when (val reason = reason(response)) {
            ErrorResponse.Reason.UnknownDevice -> SyncSignInNeededException()
            ErrorResponse.Reason.Full -> SyncStoreFullException()
            null -> SyncUnreachableException("$address answered ${response.status}")
            else -> ServerRefusedException(reason)
        }
    }

    private suspend fun reason(response: HttpResponse): ErrorResponse.Reason? =
        try {
            ServerProtocol.json.decodeFromString<ErrorResponse>(reading { response.bodyAsText() }).liora
        } catch (_: SerializationException) {
            null
        }

    /** The rest of an answer can break off too. */
    private inline fun <T> reading(read: () -> T): T =
        try {
            read()
        } catch (e: IOException) {
            throw SyncUnreachableException("The connection broke off", e)
        }

    private companion object {
        const val CONNECT_MS = 10_000L
        const val SILENCE_MS = 60_000L
    }
}

/** The server understood a request and turned it down. */
internal class ServerRefusedException(
    val reason: ErrorResponse.Reason,
) : Exception("The server said no: $reason")

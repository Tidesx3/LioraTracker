package app.liora.sync.server

import app.liora.core.data.sync.SyncUnreachableException
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent

/**
 * What this phone asks of the server it paired with, over its [connection]. The first request makes sure it's still
 * that server (see [ServerProtocol]); only then does anything of the user's leave the phone.
 */
internal class ServerApi(
    http: HttpClient,
    private val connection: ServerConnection,
) {
    private val address = connection.address
    private val requests = ServerRequests(http, address)
    private var proven = false

    suspend fun batches(after: Long): BatchList =
        requests.decode(
            asDevice {
                url(address + ServerProtocol.BATCHES)
                parameter(ServerProtocol.AFTER, after)
            },
        )

    suspend fun batch(number: Long): ByteArray =
        requests.read(asDevice { url("$address${ServerProtocol.BATCHES}/$number") }) ?: throw SyncUnreachableException(
            // Folded into a snapshot since it was listed: the next try finds that.
            "Batch $number is gone",
        )

    suspend fun addBatch(content: ByteArray) {
        change {
            method = HttpMethod.Post
            url(address + ServerProtocol.BATCHES)
            setBody(ByteArrayContent(content, ContentType.Application.GZip))
        }
    }

    suspend fun putSnapshot(content: ByteArray) {
        change {
            method = HttpMethod.Put
            url(address + ServerProtocol.SNAPSHOT)
            setBody(ByteArrayContent(content, ContentType.Application.GZip))
        }
    }

    suspend fun image(name: String): ByteArray? =
        requests.read(asDevice { url("$address${ServerProtocol.IMAGES}/$name") })

    suspend fun putImage(
        name: String,
        content: ByteArray,
    ) {
        change {
            method = HttpMethod.Put
            url("$address${ServerProtocol.IMAGES}/$name")
            setBody(ByteArrayContent(content, ContentType.Image.JPEG))
        }
    }

    suspend fun status(): StatusResponse = requests.decode(asDevice { url(address + ServerProtocol.STATUS) })

    /** Has the server forget this phone's token. */
    suspend fun leave() {
        change {
            method = HttpMethod.Delete
            url(address + ServerProtocol.DEVICE)
        }
    }

    /** A request that changes something: nothing comes back but that the server took it. */
    private suspend fun change(configure: HttpRequestBuilder.() -> Unit) = requests.accepted(asDevice(configure))

    /** Sends a request in this phone's name, to a server that has proven to be the right one. */
    private suspend fun asDevice(configure: HttpRequestBuilder.() -> Unit): HttpResponse {
        if (!proven) {
            requests.prove(connection)
            proven = true
        }
        return requests.send {
            configure(this)
            bearerAuth(connection.token)
        }
    }
}

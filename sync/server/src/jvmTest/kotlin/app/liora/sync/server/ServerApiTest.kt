package app.liora.sync.server

import app.liora.core.data.sync.SyncSignInNeededException
import app.liora.core.data.sync.SyncStoreFullException
import app.liora.core.data.sync.SyncUnreachableException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** What answers at the server's address isn't always the server: nothing of the user's goes to anything else. */
class ServerApiTest {
    private val asked = mutableListOf<HttpRequestData>()

    @Test
    fun theTokenOnlyGoesToTheServerThatProvesItself() =
        runTest {
            api { request ->
                if (isHello(request)) prove(request) else json("""{"batches":[],"cursor":3}""")
            }.batches(0)
            assertEquals(null, asked[0].headers[HttpHeaders.Authorization])
            assertEquals("Bearer token", asked[1].headers[HttpHeaders.Authorization])
        }

    @Test
    fun anotherMachineAtTheAddressGetsNothing() =
        runTest {
            val others =
                listOf<MockRequestHandleScope.(HttpRequestData) -> HttpResponseData>(
                    // A router's login page, with whatever status.
                    { respond("<html>Login</html>") },
                    { respond("<html>Login</html>", HttpStatusCode.Unauthorized) },
                    { respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "http://elsewhere/")) },
                    { respond("Not here", HttpStatusCode.NotFound) },
                    // A Liora server that isn't the one the phone paired with.
                    { json("""{"server":"home","proof":"00"}""") },
                    { request -> prove(request, server = "another") },
                    { throw IOException("No route to host") },
                )
            for (other in others) {
                asked.clear()
                assertFailsWith<SyncUnreachableException> { api(other).addBatch(ByteArray(3)) }
                assertEquals(1, asked.size)
                assertTrue(asked.none { HttpHeaders.Authorization in it.headers })
            }
        }

    @Test
    fun whatTheServerSaysIsUnderstood() =
        runTest {
            assertFailsWith<SyncSignInNeededException> {
                api { json("""{"liora":"UnknownDevice"}""", HttpStatusCode.Unauthorized) }.status()
            }
            assertFailsWith<SyncStoreFullException> {
                api { if (isHello(it)) prove(it) else json("""{"liora":"Full"}""", HttpStatusCode.InsufficientStorage) }
                    .addBatch(ByteArray(3))
            }
            assertEquals(
                null,
                api {
                    if (isHello(
                            it,
                        )
                    ) {
                        prove(it)
                    } else {
                        json("""{"liora":"NotFound"}""", HttpStatusCode.NotFound)
                    }
                }.image("x"),
            )
            // Its proxy is there, but it isn't.
            assertFailsWith<SyncUnreachableException> {
                api { if (isHello(it)) prove(it) else respond("Bad gateway", HttpStatusCode.BadGateway) }.status()
            }
        }

    private fun api(answer: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ServerApi {
        val engine =
            MockEngine { request ->
                asked += request
                answer(request)
            }
        return ServerApi(HttpClient(engine), ServerConnection("http://home", "home", "phone", "token"))
    }

    private fun isHello(request: HttpRequestData) = request.url.encodedPath == ServerProtocol.HELLO

    private fun MockRequestHandleScope.prove(
        request: HttpRequestData,
        server: String = "home",
    ): HttpResponseData {
        val nonce = request.url.parameters[ServerProtocol.NONCE].orEmpty()
        assertEquals("phone", request.url.parameters[ServerProtocol.DEVICE_ID])
        return json("""{"server":"$server","proof":"${ServerProtocol.proof(ServerProtocol.hash("token"), nonce)}"}""")
    }

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
}

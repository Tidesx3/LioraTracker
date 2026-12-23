package app.liora.server.web

import app.liora.server.LioraServer
import app.liora.server.TestClock
import app.liora.server.agents.SampleTraining
import app.liora.server.agents.at
import app.liora.server.agents.text
import app.liora.server.eventually
import app.liora.server.http.signedIn
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.assertEquals

/** Runs [test] with a signed-in browser and [SampleTraining] on the server. */
fun withTraining(
    clock: TestClock,
    test: suspend ApplicationTestBuilder.(LioraServer, HttpClient) -> Unit,
) = withServer(clock) { server ->
    eventually {
        server.liora.exercises
            .observeExercises("en")
            .first()
            .isNotEmpty()
    }
    SampleTraining.fill(server)
    test(server, signedIn(server))
}

/** A black JPEG. */
fun picture(
    width: Int,
    height: Int,
): ByteArray =
    ByteArrayOutputStream()
        .also { ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpg", it) }
        .toByteArray()

/** What a page is answered. */
suspend fun HttpClient.ask(path: String): JsonElement {
    val answer = get("/app/$path")
    val body = answer.bodyAsText()
    assertEquals(HttpStatusCode.OK, answer.status, "$path: $body")
    assertEquals("no-store", answer.headers[HttpHeaders.CacheControl], path)
    return Json.parseToJsonElement(body)
}

/** Sends [body] as a page does. */
suspend fun HttpClient.send(
    path: String,
    body: String = "{}",
): HttpResponse =
    post("/app/$path") {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

/** What a change answers that works. */
suspend fun HttpClient.change(
    path: String,
    body: String = "{}",
): JsonElement {
    val answer = send(path, body)
    val text = answer.bodyAsText()
    assertEquals(HttpStatusCode.OK, answer.status, "$path: $text")
    return Json.parseToJsonElement(text)
}

/** Why a change can't be made. */
suspend fun HttpClient.refused(
    path: String,
    body: String,
): String? {
    val answer = send(path, body)
    val text = answer.bodyAsText()
    assertEquals(HttpStatusCode.UnprocessableEntity, answer.status, "$path: $text")
    return Json.parseToJsonElement(text).text("why")
}

fun JsonElement?.size(path: String? = null): Int = ((path?.let { at(it) } ?: this) as JsonArray).size

fun JsonElement?.values(): List<String?> = (this as JsonArray).map { it.text() }

fun JsonElement?.find(id: String): JsonElement = (this as JsonArray).single { it.text("id") == id }

package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.operations.Desk
import app.liora.server.store.scaledJpeg
import app.liora.server.web.bodyForWeb
import app.liora.server.web.exerciseForWeb
import app.liora.server.web.exercisesForWeb
import app.liora.server.web.historyForWeb
import app.liora.server.web.overviewForWeb
import app.liora.server.web.progressForWeb
import app.liora.server.web.statusForWeb
import app.liora.server.web.workoutForWeb
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

/** What the web app is made of, and what it asks for. Its page itself is at "/", for those signed in. */
internal fun Route.webRoutes(server: LioraServer) {
    route("/assets") {
        compressed()
        // A file with other content has another name, so what a browser has stays right.
        staticResources("", "app/assets") { cacheControl { listOf(CacheControl.MaxAge(YEAR_SECONDS)) } }
    }
    route("/app") {
        compressed()
        answers(server, "/status") { statusForWeb() }
        answers(server, "/overview") { overviewForWeb() }
        answers(server, "/workouts") { historyForWeb() }
        answers(server, "/workouts/{id}") { workoutForWeb(it) }
        answers(server, "/progress") { progressForWeb() }
        answers(server, "/exercises") { exercisesForWeb() }
        answers(server, "/exercises/{id}") { exerciseForWeb(it) }
        answers(server, "/body") { bodyForWeb() }
        get("/photos/{id}") { call.photo(server) }
    }
}

/** Behind a signed-in browser only, in the language it asks for; what's null isn't there. */
private inline fun <reified Answer> Route.answers(
    server: LioraServer,
    path: String,
    crossinline answer: suspend Desk.(id: String) -> Answer?,
) = get(path) {
    call.response.header(HttpHeaders.CacheControl, "no-store")
    val browser = call.signedIn(server) ?: return@get call.respond(HttpStatusCode.Unauthorized)
    val language = call.request.queryParameters["language"]?.let(Locale::forLanguageTag)
    // Going through every set ever logged is work for more than the thread that answers calls.
    val shown =
        withContext(Dispatchers.Default) {
            Desk(server, browser, language).answer(call.parameters["id"].orEmpty())?.let { json.encodeToString(it) }
        }
    if (shown == null) call.respond(HttpStatusCode.NotFound) else call.respondText(shown, ContentType.Application.Json)
}

/** A progress photo, private as it is: nothing keeps it, and only a signed-in browser gets it. */
private suspend fun RoutingCall.photo(server: LioraServer) {
    response.header(HttpHeaders.CacheControl, "no-store")
    signedIn(server) ?: return respond(HttpStatusCode.Unauthorized)
    val photo =
        server.liora.photos.photos
            .first()
            .firstOrNull { it.id == parameters["id"] }
    val image = photo?.let { server.liora.images.read(it.path) }
    if (image == null) return respond(HttpStatusCode.NotFound)
    val shown = withContext(Dispatchers.Default) { scaledJpeg(image, PHOTO_EDGE) }
    if (shown == null) respond(HttpStatusCode.NotFound) else respondBytes(shown, ContentType.Image.JPEG)
}

/** Pages of figures and script shrink to a quarter, which a phone on the road notices. */
private fun Route.compressed() = install(Compression) { gzip() }

@OptIn(ExperimentalSerializationApi::class)
private val json = Json { explicitNulls = false }

private const val YEAR_SECONDS = 31_536_000
private const val PHOTO_EDGE = 1_200

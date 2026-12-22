package app.liora.server.http

import io.ktor.http.CacheControl
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.html.respondHtml
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.RoutingCall
import kotlinx.html.HTML

/** Where the page was opened, as the browser says: what works for it likely works for a phone in the same network. */
internal fun RoutingCall.address(): String {
    val host = request.header(HttpHeaders.XForwardedHost) ?: request.header(HttpHeaders.Host) ?: "localhost"
    return "${if (secure()) "https" else "http"}://$host"
}

/** Whether the browser's side of the connection is encrypted, by a proxy in front such as Tailscale's. */
internal fun RoutingCall.secure(): Boolean = request.header(HttpHeaders.XForwardedProto) == "https"

internal suspend fun RoutingCall.seeOther() {
    response.header(HttpHeaders.Location, "/")
    respond(HttpStatusCode.SeeOther)
}

internal suspend fun RoutingCall.page(
    status: HttpStatusCode = HttpStatusCode.OK,
    content: HTML.() -> Unit,
) {
    response.header(HttpHeaders.CacheControl, "no-store")
    respondHtml(status) { content() }
}

/** The pages in the browser's language: German if it prefers that, or else English. */
internal fun RoutingCall.texts(): Texts = Texts.of(request.header(HttpHeaders.AcceptLanguage))

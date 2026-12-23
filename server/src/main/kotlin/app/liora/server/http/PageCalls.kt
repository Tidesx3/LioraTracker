package app.liora.server.http

import io.ktor.http.CacheControl
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.RoutingCall
import kotlinx.html.HTML

/** Where the page was opened, as the browser says: what works for it likely works for a phone in the same network. */
internal fun ApplicationCall.address(): String {
    val host = request.header(HttpHeaders.XForwardedHost) ?: request.header(HttpHeaders.Host) ?: "localhost"
    return "${if (secure()) "https" else "http"}://$host"
}

/** A page opened on the server's own machine doesn't know where others find it. */
internal fun isLocal(address: String): Boolean {
    val host = address.substringAfter("://")
    return host.startsWith("localhost") || host.startsWith("127.")
}

/** Whether the browser's side of the connection is encrypted, by a proxy in front such as Tailscale's. */
internal fun ApplicationCall.secure(): Boolean = request.header(HttpHeaders.XForwardedProto) == "https"

internal suspend fun RoutingCall.seeOther(path: String) {
    response.header(HttpHeaders.Location, path)
    respond(HttpStatusCode.SeeOther)
}

internal suspend fun RoutingCall.page(
    status: HttpStatusCode = HttpStatusCode.OK,
    content: HTML.() -> Unit,
) {
    response.header(HttpHeaders.CacheControl, "no-store")
    respondHtml(status) { content() }
}

/**
 * Whether a call comes from this server's own page, or from no page at all. The session cookie doesn't travel from
 * other sites, but to a browser, everything on one address is the same site, and a home server often has several
 * things running.
 */
internal fun ApplicationCall.isFromOurPage(): Boolean {
    val origin = request.header(HttpHeaders.Origin) ?: return true
    return origin.substringAfter("://") == address().substringAfter("://")
}

/** The pages in the browser's language: German if it prefers that, or else English. */
internal fun RoutingCall.texts(): Texts = Texts.of(request.header(HttpHeaders.AcceptLanguage))

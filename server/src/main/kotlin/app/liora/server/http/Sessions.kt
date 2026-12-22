package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.access.Access
import app.liora.server.access.AccessEntity
import app.liora.server.access.AccessKind
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.plugins.origin
import io.ktor.server.request.header
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.RoutingCall
import java.util.UUID

/** The browser that's asking, if it's signed in. */
internal suspend fun RoutingCall.signedIn(server: LioraServer): AccessEntity? =
    request.cookies[SESSION]?.let { server.access.whose(it, AccessKind.Browser) }

/** Signs the browser in, and goes on to the page. */
internal suspend fun RoutingCall.signIn(server: LioraServer) {
    val name = request.header(HttpHeaders.UserAgent).orEmpty().take(MAX_BROWSER_NAME)
    val token = server.access.letIn(AccessKind.Browser, UUID.randomUUID().toString(), name)
    response.cookies.append(sessionCookie(token, maxAge = Access.SIGNED_IN_FOR.inWholeSeconds.toInt()))
    seeOther()
}

/** Signs [browser] out. */
internal suspend fun RoutingCall.signOut(
    server: LioraServer,
    browser: AccessEntity,
) {
    server.access.remove(AccessKind.Browser, browser.id)
    response.cookies.append(sessionCookie("", maxAge = 0))
}

private fun RoutingCall.sessionCookie(
    token: String,
    maxAge: Int,
) = Cookie(
    name = SESSION,
    value = token,
    maxAge = maxAge,
    path = "/",
    secure = secure(),
    httpOnly = true,
    extensions = mapOf("SameSite" to "Strict"),
)

/** Runs a try at a password or code, unless this address has had too many wrong ones. */
internal suspend fun RoutingCall.trying(
    server: LioraServer,
    attempt: suspend () -> Boolean,
): Boolean {
    val from = request.origin.remoteAddress
    if (!server.tries.mayTry(from)) return false
    val right = attempt()
    if (right) server.tries.succeeded(from) else server.tries.failed(from)
    return right
}

/** A change made with a button on the page, by someone signed in; then back to the page. */
internal suspend fun RoutingCall.changing(
    server: LioraServer,
    change: suspend (AccessEntity) -> Unit,
) {
    val browser = signedIn(server)
    if (browser != null) {
        if (!isFromOurPage()) return respond(HttpStatusCode.Forbidden)
        change(browser)
    }
    seeOther()
}

/** A form sent from the server's own page; null when another site sent it. */
internal suspend fun RoutingCall.form(): Parameters? = if (isFromOurPage()) receiveParameters() else null

/**
 * Whether a form comes from this server. The session cookie doesn't travel from other sites, but to a browser,
 * everything on one address is the same site, and a home server often has several things running.
 */
private fun RoutingCall.isFromOurPage(): Boolean {
    val origin = request.header(HttpHeaders.Origin) ?: return true
    return origin.substringAfter("://") == address().substringAfter("://")
}

private const val SESSION = "liora_session"
private const val MAX_BROWSER_NAME = 200

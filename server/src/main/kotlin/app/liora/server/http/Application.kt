package app.liora.server.http

import app.liora.server.LioraServer
import io.ktor.http.ContentType
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing

/** What the server answers: phones that sync, AI agents, the web app, and its own pages. */
fun Application.liora(server: LioraServer) {
    intercept(ApplicationCallPipeline.Plugins) {
        for ((name, value) in SAFETY_HEADERS) call.response.header(name, value)
    }
    mcp(server)
    routing {
        get("/health") { call.respondText("ok", ContentType.Text.Plain) }
        syncRoutes(server)
        apiRoutes(server)
        assetRoutes()
        webRoutes(server)
        pageRoutes(server)
    }
}

/** The pages load nothing from elsewhere, and nobody shows them inside theirs. */
private val SAFETY_HEADERS =
    mapOf(
        "Content-Security-Policy" to
            "default-src 'none'; style-src 'self'; script-src 'self'; font-src 'self'; img-src 'self'; " +
            "connect-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'",
        "X-Content-Type-Options" to "nosniff",
        // What else runs on this machine is the same site to a browser, but it doesn't get to show what's here.
        "Cross-Origin-Resource-Policy" to "same-origin",
        // Not "no-referrer": forms would then come without the origin that tells they're from here.
        "Referrer-Policy" to "same-origin",
    )

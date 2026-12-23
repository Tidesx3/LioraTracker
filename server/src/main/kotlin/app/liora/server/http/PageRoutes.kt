package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.access.Password
import app.liora.server.liora.resource
import io.ktor.http.CacheControl
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.origin
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post

/** The style, the script, the typeface and the logo. */
internal fun Route.assetRoutes() =
    staticResources("/web", "web") {
        cacheControl { listOf(CacheControl.MaxAge(ASSET_SECONDS)) }
    }

/** Where phones and agents are connected: a page of the web app, which is at "/". */
private const val SERVER_PAGE = "/#server"

/** Getting in: setting the server's password and signing in. Everything after that is the web app. */
internal fun Route.pageRoutes(server: LioraServer) {
    get("/") {
        when {
            !server.password.isSet() -> {
                server.showSetupCode()
                call.page { setupPage(call.texts()) }
            }

            call.signedIn(server) == null -> {
                call.page { signInPage(call.texts()) }
            }

            else -> {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respondText(webApp(), ContentType.Text.Html)
            }
        }
    }
    // Its address before the web app had a page for it, and still the one to remember.
    get("/server") { call.respondRedirect(SERVER_PAGE) }
    // What the QR code opens when it's scanned with the camera instead of with Liora.
    get("/pair") { call.page { scannedPage(call.texts()) } }
    gettingIn(server)
    get("/backups/{name}") {
        call.signedIn(server) ?: return@get call.respondRedirect("/")
        val file = call.parameters["name"]?.let { server.backups.find(it) }
        if (file == null) {
            call.respond(HttpStatusCode.NotFound)
        } else {
            val attachment =
                ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, file.toFile().name)
            call.response.header(HttpHeaders.ContentDisposition, attachment.toString())
            call.respondFile(file.toFile())
        }
    }
}

private fun Route.gettingIn(server: LioraServer) {
    // Someone opens a form's own address, from the browser's history say.
    for (form in listOf("/setup", "/sign-in")) get(form) { call.respondRedirect("/") }
    settingUp(server)
    post("/sign-in") {
        val form = call.form() ?: return@post call.respond(HttpStatusCode.Forbidden)
        val password = form["password"].orEmpty().take(Password.MAX_LENGTH + 1)
        if (call.trying(server) { server.password.check(password) }) {
            call.signIn(server, then = "/")
        } else {
            val tooMany = !server.tries.mayTry(call.request.origin.remoteAddress)
            val problem = if (tooMany) Problem.TooManyTries else Problem.WrongPassword
            call.page(HttpStatusCode.UnprocessableEntity) { signInPage(call.texts(), problem) }
        }
    }
    post("/sign-out") {
        if (!call.isFromOurPage()) return@post call.respond(HttpStatusCode.Forbidden)
        call.signedIn(server)?.let { call.signOut(server, it) }
        call.seeOther("/")
    }
}

/** The first visit, which sets the password. */
private fun Route.settingUp(server: LioraServer) {
    post("/setup") {
        val form = call.form() ?: return@post call.respond(HttpStatusCode.Forbidden)
        if (server.password.isSet()) return@post call.respondRedirect("/")
        val password = form["password"].orEmpty()
        val problem =
            when {
                password.length < Password.MIN_LENGTH -> Problem.PasswordTooShort
                password.length > Password.MAX_LENGTH -> Problem.PasswordTooLong
                password != form["repeat"] -> Problem.PasswordsDiffer
                !call.trying(server) { server.setupCode.use(form["code"].orEmpty()) } -> Problem.WrongCode
                else -> null
            }
        if (problem == null) {
            server.password.set(password)
            // First of all, a phone wants to be connected.
            call.signIn(server, then = SERVER_PAGE)
        } else {
            // A code tried too often is replaced, and the new one goes to the log.
            server.showSetupCode()
            val code = form["code"].orEmpty().takeIf { problem != Problem.WrongCode }.orEmpty()
            call.page(HttpStatusCode.UnprocessableEntity) { setupPage(call.texts(), problem, code) }
        }
    }
}

/** The web app's page, which loads everything else. */
private suspend fun webApp(): String = resource("/app/index.html")

private const val ASSET_SECONDS = 3_600

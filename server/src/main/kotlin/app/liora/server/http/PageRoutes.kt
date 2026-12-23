package app.liora.server.http

import app.liora.core.data.sync.SyncProblem
import app.liora.core.model.SyncStore
import app.liora.server.LioraServer
import app.liora.server.access.AccessKind
import app.liora.server.access.Password
import app.liora.server.liora.resource
import io.ktor.http.CacheControl
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.origin
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.flow.first

/** The style, the script, the typeface and the logo. */
internal fun Route.assetRoutes() =
    staticResources("/web", "web") {
        cacheControl { listOf(CacheControl.MaxAge(ASSET_SECONDS)) }
    }

/** Where phones and agents are connected. "/" is the training: the web app. */
internal const val SERVER_PAGE = "/server"

/**
 * The server's own pages: setting its password, signing in, and then connecting phones and agents, seeing which are,
 * what agents changed, and the backups. Next, the web app takes their place.
 */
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
    get(SERVER_PAGE) {
        call.signedIn(server) ?: return@get call.respondRedirect("/")
        val home = server.home(call)
        call.page { homePage(call.texts(), home) }
    }
    // What the QR code opens when it's scanned with the camera instead of with Liora.
    get("/pair") { call.page { scannedPage(call.texts()) } }
    gettingIn(server)
    agentPageRoutes(server)
    get("/state") {
        call.signedIn(server) ?: return@get call.respond(HttpStatusCode.Unauthorized)
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText(server.home(call).state(), ContentType.Text.Plain)
    }
    post("/devices/{id}/disconnect") {
        call.changing(server) { call.parameters["id"]?.let { server.access.remove(AccessKind.Device, it) } }
    }
    post("/backups") { call.changing(server) { server.backups.make() } }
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
        call.changing(server, then = "/") { browser -> call.signOut(server, browser) }
    }
}

/** The web app's page, which loads everything else. */
private suspend fun webApp(): String = resource("/app/index.html")

/** What the home page shows. */
private suspend fun LioraServer.home(call: RoutingCall): Home {
    val code = pairingCode.show()
    val language = call.texts().locale.language
    return Home(
        address = config.url ?: call.address(),
        code = code.text,
        devices = access.devices.first(),
        agents = access.agents.first(),
        changes = changes.last(CHANGES_SHOWN).first().map { it.copy(things = liora.named(it.things, language)) },
        backups = backups.all(),
        backupFailed = backups.failed,
        newerPhone =
            liora.sync
                .state(SyncStore.HomeServer)
                .first()
                .problem == SyncProblem.NewerApp,
        workouts = liora.history.workouts.first(),
        routines =
            liora.routines.routines
                .first()
                .size,
        now = clock.now(),
    )
}

private const val ASSET_SECONDS = 3_600
private const val CHANGES_SHOWN = 20

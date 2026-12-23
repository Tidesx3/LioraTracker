package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.access.AccessKind
import app.liora.server.agents.CantUndoException
import app.liora.server.agents.Changer
import app.liora.server.agents.NoCopyException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.flow.first
import java.util.UUID

/** Letting agents in on the page, sending them away, and undoing what they changed. */
internal fun Route.agentPageRoutes(server: LioraServer) {
    get("/agents") { call.respondRedirect(SERVER_PAGE) }
    post("/agents") {
        val browser = call.signedIn(server) ?: return@post call.seeOther(SERVER_PAGE)
        val form = call.form() ?: return@post call.respond(HttpStatusCode.Forbidden)
        val name = form["name"].orEmpty().trim().take(MAX_AGENT_NAME)
        if (name.isEmpty()) return@post call.seeOther(SERVER_PAGE)
        val id = UUID.randomUUID().toString()
        val token =
            server.access.letIn(
                AccessKind.Agent,
                id,
                name,
                // Anything but the one that says so only reads.
                mayWrite = form[MAY] == MAY_WRITE,
                language = call.texts().locale.toLanguageTag(),
            )
        server.newTokens.keep(id, browser.id, token)
        call.seeOther("/agents/$id")
    }
    get("/agents/{id}") {
        val browser = call.signedIn(server) ?: return@get call.respondRedirect(SERVER_PAGE)
        val agent = server.agent(call)
        val token =
            agent?.let { server.newTokens.find(it.id, browser.id) } ?: return@get call.respondRedirect(SERVER_PAGE)
        val address = server.config.url ?: call.address()
        call.page { newAgentPage(call.texts(), agent, address, token) }
    }
    get("/agents/{id}/state") {
        call.signedIn(server) ?: return@get call.respond(HttpStatusCode.Unauthorized)
        val agent = server.agent(call) ?: return@get call.respond(HttpStatusCode.NotFound)
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText(agent.state)
    }
    post("/agents/{id}/disconnect") {
        call.changing(server) {
            val id = call.parameters["id"].orEmpty()
            server.access.remove(AccessKind.Agent, id)
            server.newTokens.forget(id)
        }
    }
    for (turn in listOf(UNDO, REDO)) {
        get("/changes/{id}/$turn") { call.respondRedirect(SERVER_PAGE) }
        post("/changes/{id}/$turn") {
            call.signedIn(server) ?: return@post call.seeOther(SERVER_PAGE)
            val form = call.form() ?: return@post call.respond(HttpStatusCode.Forbidden)
            call.undo(server, call.parameters["id"].orEmpty(), again = turn == REDO, force = form[FORCE] == "true")
        }
    }
}

private suspend fun LioraServer.agent(call: RoutingCall) =
    access.agents.first().firstOrNull { it.id == call.parameters["id"] }

private suspend fun RoutingCall.undo(
    server: LioraServer,
    change: String,
    again: Boolean,
    force: Boolean,
) {
    val texts = texts()
    try {
        server.changes.undo(Changer.ThePage, change, again, force)
        seeOther(SERVER_PAGE)
    } catch (e: CantUndoException.ChangedSince) {
        val things = server.liora.named(e.things, texts.locale.language)
        page(HttpStatusCode.Conflict) { changedSincePage(texts, change, again, things) }
    } catch (_: CantUndoException.TooLongAgo) {
        page(HttpStatusCode.Gone) { cantPage(texts, texts.agents.undoTooLate) }
    } catch (_: CantUndoException) {
        // It's that way already, or not there: the page says how things are.
        seeOther(SERVER_PAGE)
    } catch (_: NoCopyException) {
        page(HttpStatusCode.InternalServerError) { cantPage(texts, texts.agents.undoNoCopy) }
    }
}

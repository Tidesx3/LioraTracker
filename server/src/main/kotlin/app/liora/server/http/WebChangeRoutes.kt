package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.access.AccessEntity
import app.liora.server.access.AccessKind
import app.liora.server.agents.Outcome
import app.liora.server.agents.outcomeOf
import app.liora.server.operations.Answer
import app.liora.server.operations.Desk
import app.liora.server.operations.Effect
import app.liora.server.operations.Operation
import app.liora.server.operations.Operations
import app.liora.server.operations.Refusal
import app.liora.server.operations.cantDo
import app.liora.server.operations.jsonOf
import app.liora.server.operations.readArguments
import app.liora.server.web.AgentLetIn
import app.liora.server.web.Refused
import app.liora.server.web.saveRoutineDraft
import app.liora.server.web.saveWorkoutDraft
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer
import java.util.UUID

/**
 * What the web app changes. The training by what agents do it with, so that it gets the same copy first and can be
 * undone the same way, and beyond that who's let in, and the backups.
 */
internal fun Route.webChangeRoutes(server: LioraServer) {
    post("/do/{operation}") {
        val name = call.parameters["operation"].orEmpty()
        val operation = webOperations[name]
        call.change(server, name) { browser, arguments ->
            val desk = Desk(server, browser, call.language())
            operation?.run(desk, arguments) ?: cantDo("There’s no “$name”")
        }
    }
    post("/agents") {
        call.change(server, "Letting an agent in") { _, arguments ->
            val wanted = readArguments(serializer<LetAgentIn>(), arguments)
            val name =
                wanted.name
                    .trim()
                    .take(MAX_AGENT_NAME)
                    .ifEmpty { cantDo("name: missing") }
            val id = UUID.randomUUID().toString()
            // The page's language, and where in the world the browser is, for when a week starts.
            val here = call.texts().locale
            val language = call.language()?.takeIf { it.language != here.language } ?: here
            val token = server.access.letIn(AccessKind.Agent, id, name, wanted.mayWrite, language.toLanguageTag())
            Answer(jsonOf(AgentLetIn(id, token)))
        }
    }
    for ((path, kind) in listOf("agents" to AccessKind.Agent, "phones" to AccessKind.Device)) {
        post("/$path/{id}/disconnect") {
            call.change(server, "Disconnecting") { _, _ ->
                server.access.remove(kind, call.parameters["id"].orEmpty())
                NOTHING_TO_SAY
            }
        }
    }
    post("/backups") {
        call.change(server, "A backup") { _, _ ->
            server.backups.make()
            NOTHING_TO_SAY
        }
    }
}

@Serializable
private class LetAgentIn(
    val name: String,
    /** Unless it says so, it only reads. */
    val mayWrite: Boolean = false,
)

/** Everything agents change the training with, and what only the editors here need. */
private val webOperations: Map<String, Operation> =
    (Operations.all.filter { it.effect != Effect.Reads } + saveRoutineDraft + saveWorkoutDraft).associateBy { it.name }

/** Does [work] for a signed-in browser that asks from the server's own page, with the JSON it sent. */
private suspend fun RoutingCall.change(
    server: LioraServer,
    what: String,
    work: suspend (AccessEntity, JsonObject) -> Answer,
) {
    if (!isFromOurPage()) return respond(HttpStatusCode.Forbidden)
    val browser = signedIn(server) ?: return respond(HttpStatusCode.Unauthorized)
    val arguments = arguments() ?: return respond(HttpStatusCode.BadRequest)
    when (val outcome = withContext(Dispatchers.Default) { outcomeOf(what) { work(browser, arguments) } }) {
        is Outcome.Done -> respondJsonObject(outcome.answer.json)
        is Outcome.Refused -> refuse(HttpStatusCode.UnprocessableEntity, outcome.refusal, outcome.why)
        is Outcome.Failed -> refuse(HttpStatusCode.InternalServerError, outcome.refusal, outcome.why)
        is Outcome.NotAllowed -> respond(HttpStatusCode.NotFound)
    }
}

private suspend fun RoutingCall.refuse(
    status: HttpStatusCode,
    why: Refusal,
    words: String,
) = respondJsonObject(jsonOf(Refused(why, words)), status)

private val NOTHING_TO_SAY = Answer(JsonObject(emptyMap()))
private const val MAX_AGENT_NAME = 60

package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.agents.Outcome
import app.liora.server.agents.perform
import app.liora.server.operations.Operation
import app.liora.server.operations.Operations
import app.liora.server.version
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Base64

/**
 * The same operations as over MCP, for scripts and whatever else speaks HTTP: each is a POST with its arguments as
 * JSON. What there is describes itself in `openapi.json`, which holds nothing of the user's and needs no token.
 */
internal fun Route.apiRoutes(server: LioraServer) {
    get("$API_PATH/openapi.json") { call.respondJsonObject(openApi(call.address())) }
    route("$API_PATH/{operation}") {
        agentsOnly(server)
        post {
            val arguments = call.arguments() ?: return@post call.respondProblem(HttpStatusCode.BadRequest, NOT_JSON)
            val name = call.parameters["operation"].orEmpty()
            when (val outcome = server.perform(call.agent, name, arguments)) {
                is Outcome.Done -> call.respondJsonObject(outcome.answer.json.withImage(outcome.answer.image))
                is Outcome.Refused -> call.respondProblem(HttpStatusCode.UnprocessableEntity, outcome.why)
                is Outcome.NotAllowed -> call.respondProblem(notAllowed(name), outcome.why)
                is Outcome.Failed -> call.respondProblem(HttpStatusCode.InternalServerError, outcome.why)
            }
        }
    }
}

private fun notAllowed(operation: String) =
    if (Operations[operation] == null) HttpStatusCode.NotFound else HttpStatusCode.Forbidden

/** The request's body as arguments, none for an empty one; null when it isn't a JSON object. */
internal suspend fun RoutingCall.arguments(): JsonObject? {
    val body = received(MAX_ARGUMENTS)?.decodeToString() ?: return null
    if (body.isBlank()) return JsonObject(emptyMap())
    return try {
        Json.parseToJsonElement(body) as? JsonObject
    } catch (_: SerializationException) {
        null
    }
}

private fun JsonObject.withImage(image: ByteArray?): JsonObject =
    if (image == null) {
        this
    } else {
        JsonObject(this + ("image" to JsonPrimitive(Base64.getEncoder().encodeToString(image))))
    }

/** The API described in OpenAPI 3.1, made from the operations themselves. */
private fun openApi(address: String): JsonObject =
    buildJsonObject {
        put("openapi", "3.1.0")
        putJsonObject("info") {
            put("title", "Liora")
            put("version", version())
            put(
                "description",
                "Read and change the training on your own Liora server. AI agents have the same over MCP at $MCP_PATH.",
            )
        }
        putJsonArray("servers") { add(buildJsonObject { put("url", address + API_PATH) }) }
        putJsonArray("security") { add(buildJsonObject { put("token", JsonArray(emptyList())) }) }
        putJsonObject("paths") {
            for (operation in Operations.all) {
                putJsonObject("/${operation.name}") { putJsonObject("post") { describe(operation) } }
            }
        }
        putJsonObject("components") {
            putJsonObject("securitySchemes") {
                putJsonObject("token") {
                    put("type", "http")
                    put("scheme", "bearer")
                    put("description", "An agent’s token, from the server’s page")
                }
            }
            putJsonObject("schemas") {
                putJsonObject("Problem") {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("error") { put("type", "string") } }
                }
            }
        }
    }

private fun JsonObjectBuilder.describe(operation: Operation) {
    put("operationId", operation.name)
    put("summary", operation.title)
    put("description", operation.description)
    putJsonObject("requestBody") { content(operation.schema) }
    putJsonObject("responses") {
        putJsonObject("200") {
            put("description", "Done")
            content(buildJsonObject { put("type", "object") })
        }
        val problem = buildJsonObject { put("\$ref", "#/components/schemas/Problem") }
        for ((status, why) in PROBLEMS) {
            putJsonObject(status) {
                put("description", why)
                content(problem)
            }
        }
    }
}

private fun JsonObjectBuilder.content(schema: JsonObject) =
    putJsonObject("content") { putJsonObject("application/json") { put("schema", schema) } }

private val PROBLEMS =
    listOf(
        "400" to "The body isn’t a JSON object",
        "401" to "No token, or not a valid one",
        "403" to "The agent may only read",
        "422" to "It can’t be done as asked; the error says why",
        "500" to "The server’s own fault",
    )

internal const val API_PATH = "/api/v1"
private const val NOT_JSON = "The body has to be a JSON object with the arguments."

/** A photo as text, or years of another app's workouts. */
private const val MAX_ARGUMENTS = 30_000_000L

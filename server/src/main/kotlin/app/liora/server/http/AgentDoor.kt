package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.access.AccessEntity
import app.liora.server.access.AccessKind
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.util.AttributeKey
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Only agents that were let in on the server's page get to this route, by the token they got there. */
internal fun Route.agentsOnly(server: LioraServer) = install(AgentsOnly) { this.server = server }

/** The agent that's calling, behind [agentsOnly]. */
internal val ApplicationCall.agent: AccessEntity get() = attributes[AGENT]

private val AGENT = AttributeKey<AccessEntity>("Agent")

private class AgentsOnlyConfig {
    lateinit var server: LioraServer
}

private val AgentsOnly =
    createRouteScopedPlugin("AgentsOnly", ::AgentsOnlyConfig) {
        val server = pluginConfig.server
        onCall { call ->
            // A web page has no business here, whatever browser it runs in: agents don't send where they're from.
            if (!call.isFromOurPage()) {
                call.respondProblem(HttpStatusCode.Forbidden, "This isn’t for web pages of other sites.")
                return@onCall
            }
            val token = call.request.header(HttpHeaders.Authorization)?.bearer()
            val agent = token?.let { server.access.whose(it, AccessKind.Agent) }
            if (agent != null) {
                call.attributes.put(AGENT, agent)
                return@onCall
            }
            call.response.header(HttpHeaders.WWWAuthenticate, "Bearer realm=\"Liora\"")
            call.respondProblem(
                HttpStatusCode.Unauthorized,
                if (token == null) {
                    "Send the token from the server’s page as “Authorization: Bearer <token>”."
                } else {
                    "This token isn’t valid (any more). Connect the agent again on the server’s page."
                },
            )
        }
    }

private fun String.bearer(): String? =
    takeIf { it.startsWith(BEARER, ignoreCase = true) }?.drop(BEARER.length)?.trim()?.ifEmpty { null }

internal suspend fun ApplicationCall.respondProblem(
    status: HttpStatusCode,
    why: String,
) = respondJsonObject(buildJsonObject { put("error", why) }, status)

internal suspend fun ApplicationCall.respondJsonObject(
    json: JsonObject,
    status: HttpStatusCode = HttpStatusCode.OK,
) {
    response.header(HttpHeaders.CacheControl, "no-store")
    respondText(json.toString(), ContentType.Application.Json, status)
}

private const val BEARER = "Bearer "

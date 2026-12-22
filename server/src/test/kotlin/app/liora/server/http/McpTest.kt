package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.access.AccessKind
import app.liora.server.agents.AgentGuide
import app.liora.server.agents.SampleTraining
import app.liora.server.agents.at
import app.liora.server.agents.each
import app.liora.server.agents.lastOne
import app.liora.server.agents.text
import app.liora.server.eventually
import app.liora.server.operations.Operations
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The MCP endpoint as clients speak to it: those that open with a handshake, and those that no longer do. */
class McpTest {
    private enum class Protocol(
        val version: String,
    ) {
        WithHandshake("2025-06-18"),
        Stateless("2026-07-28"),
        ;

        /** A request's parameters; without a handshake, each says who's asking. */
        fun params(fields: String): String =
            when (this) {
                WithHandshake -> {
                    "{$fields}"
                }

                Stateless -> {
                    val about =
                        """
                        "_meta": {"io.modelcontextprotocol/protocolVersion": "$version",
                                  "io.modelcontextprotocol/clientCapabilities": {}}
                        """
                    listOf(fields, about).filter { it.isNotEmpty() }.joinToString(prefix = "{", postfix = "}")
                }
            }
    }

    private suspend fun HttpClient.send(
        protocol: Protocol,
        token: String?,
        method: String,
        params: String = "",
        name: String? = null,
        origin: String? = null,
    ): HttpResponse =
        post("/mcp") {
            if (token != null) bearerAuth(token)
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            header("MCP-Protocol-Version", protocol.version)
            if (protocol == Protocol.Stateless) {
                header("Mcp-Method", method)
                if (name != null) header("Mcp-Name", name)
            }
            if (origin != null) header(HttpHeaders.Origin, origin)
            setBody("""{"jsonrpc": "2.0", "id": 1, "method": "$method", "params": ${protocol.params(params)}}""")
        }

    /** The result in an answer, which may come as an event stream. */
    private suspend fun HttpResponse.result(): JsonElement {
        val body = bodyAsText()
        assertEquals(200, status.value, body)
        val lines = body.lines().filter { it.startsWith("data:") }
        val json = if (body.startsWith("{")) body else lines.joinToString("") { it.removePrefix("data:") }
        return assertNotNull(Json.parseToJsonElement(json).at("result"), body)
    }

    private suspend fun HttpClient.callTool(
        protocol: Protocol,
        token: String,
        tool: String,
        arguments: String,
    ): HttpResponse = send(protocol, token, "tools/call", """"name": "$tool", "arguments": $arguments""", name = tool)

    private suspend fun LioraServer.token(mayWrite: Boolean = true): String {
        eventually {
            liora.exercises
                .observeExercises("en")
                .first()
                .isNotEmpty()
        }
        SampleTraining.fill(this)
        return access.letIn(AccessKind.Agent, "agent", "Claude", mayWrite, "en")
    }

    private suspend fun LioraServer.routineNames() =
        liora.routines.routines
            .first()
            .map { it.name }

    @Test
    fun aClientIsToldWhatLioraIsWithAHandshakeOrWithout() =
        withServer { server ->
            val token = server.token()
            val who =
                """
                "protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "test", "version": "1"}
                """
            val hello = client.send(Protocol.WithHandshake, token, "initialize", who).result()
            assertEquals("2025-06-18" to "liora", hello.text("protocolVersion") to hello.text("serverInfo.name"))
            assertEquals(AgentGuide.INSTRUCTIONS, hello.text("instructions"))
            val about = client.send(Protocol.Stateless, token, "server/discover").result()
            assertEquals(AgentGuide.INSTRUCTIONS, about.text("instructions"))
        }

    @Test
    fun bothSeeTheToolsAndUseThem() =
        withServer { server ->
            val token = server.token()
            for (protocol in Protocol.entries) {
                val tools = client.send(protocol, token, "tools/list").result().at("tools")
                assertEquals(Operations.all.map { it.name }, tools.each("name"), "$protocol")
                val deletes = tools.each("name").zip(tools.each("annotations.destructiveHint")).toMap()
                assertEquals("true" to "false", deletes["delete_routine"] to deletes["edit_routine"])

                val answer = client.callTool(protocol, token, "get_routine", """{"routine": "Push"}""").result()
                assertEquals("Push", Json.parseToJsonElement(assertNotNull(answer.text("content.0.text"))).text("name"))
                client
                    .callTool(
                        protocol,
                        token,
                        "copy_routine",
                        """{"routine": "Push", "name": "$protocol"}""",
                    ).result()
                assertTrue("$protocol" in server.routineNames())

                // What can't be done is an answer the agent reads, not a broken call.
                val refused = client.callTool(protocol, token, "get_routine", """{"routine": "Legs"}""").result()
                assertEquals("true", refused.text("isError"))
                assertTrue("Legs" in refused.text("content.0.text").orEmpty())

                val review = client.send(protocol, token, "prompts/get", """"name": "$REVIEW"""", REVIEW).result()
                assertTrue("get_training_summary" in review.text("messages.0.content.text").orEmpty())
            }
        }

    @Test
    fun whoMayOnlyReadSeesOnlyWhatReads() =
        withServer { server ->
            val token = server.token(mayWrite = false)
            for (protocol in Protocol.entries) {
                val tools = client.send(protocol, token, "tools/list").result().at("tools")
                assertEquals(setOf<String?>("true"), tools.each("annotations.readOnlyHint").toSet())
                client.callTool(protocol, token, "delete_routine", """{"routines": ["Push"]}""")
                assertEquals(listOf("Push", "Pull"), server.routineNames())
            }
            assertNull(server.changes.lastOne())
        }

    @Test
    fun nobodyGetsInWithoutAnAgentsToken() =
        withServer { server ->
            val token = server.token()
            // A phone's is for syncing.
            val phone = server.access.letIn(AccessKind.Device, "phone", "Fold")
            for (protocol in Protocol.entries) {
                val without = client.send(protocol, token = null, "tools/list")
                assertEquals(401, without.status.value)
                assertTrue(assertNotNull(without.headers[HttpHeaders.WWWAuthenticate]).startsWith("Bearer"))
                assertEquals(401, client.send(protocol, "guessed", "tools/list").status.value)
                assertEquals(401, client.send(protocol, phone, "tools/list").status.value)
                // A web page in someone's browser isn't an agent, whatever it got hold of.
                val page = client.send(protocol, token, "tools/list", origin = "https://example.com")
                assertEquals(403, page.status.value)
            }
            server.access.remove(AccessKind.Agent, "agent")
            assertEquals(401, client.send(Protocol.Stateless, token, "tools/list").status.value)
        }

    private companion object {
        const val REVIEW = AgentGuide.REVIEW
    }
}

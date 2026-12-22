package app.liora.server.http

import app.liora.server.access.AccessKind
import app.liora.server.agents.TestAgent
import app.liora.server.agents.at
import app.liora.server.agents.text
import app.liora.server.operations.Operations
import app.liora.server.withServer
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The operations over plain HTTP, and how they describe themselves. */
class ApiTest {
    @Test
    fun theDescriptionHoldsEveryOperationAndNeedsNoToken() =
        withServer {
            val response =
                client.get("/api/v1/openapi.json") {
                    header(HttpHeaders.XForwardedProto, "https")
                    header(HttpHeaders.XForwardedHost, "liora.example.ts.net")
                }
            val api = Json.parseToJsonElement(response.bodyAsText())
            assertEquals("https://liora.example.ts.net/api/v1", api.text("servers.0.url"))
            assertEquals(Operations.all.map { "/${it.name}" }, assertNotNull(api.at("paths")).jsonObject.keys.toList())
        }

    @Test
    fun everyOperationAndFieldSaysWhatItIsFor() {
        for (operation in Operations.all) {
            assertTrue(operation.description.isNotBlank(), operation.name)
            assertEquals(emptyList(), undescribed(operation.schema, operation.name))
        }
    }

    /** The fields in [schema] nobody wrote a word about, by where they are. */
    private fun undescribed(
        schema: JsonElement?,
        at: String,
    ): List<String> {
        if (schema !is JsonObject) return emptyList()
        val fields = (schema["properties"] as? JsonObject).orEmpty()
        return fields.flatMap { (name, field) ->
            // Which tool to use is what the tools themselves say.
            val isMissing = field.jsonObject["description"] == null && name != "tool"
            listOfNotNull("$at.$name".takeIf { isMissing }) + undescribed(field, "$at.$name")
        } + undescribed(schema["items"], "$at[]") + undescribed(schema["additionalProperties"], "$at{}")
    }

    @Test
    fun problemsHaveTheirStatus() =
        withServer { server ->
            assertEquals(401, client.post("/api/v1/get_overview").status.value)
            val writer = TestAgent(client, server.access.letIn(AccessKind.Agent, "w", "Writer"))
            assertEquals(404, writer.ask("order_pizza").status.value)
            assertTrue("order_pizza" in writer.ask("order_pizza").bodyAsText())
            assertEquals(400, writer.ask("get_overview", "[1]").status.value)
            assertEquals(400, writer.ask("get_overview", "{").status.value)
            assertEquals(200, writer.ask("get_overview", "").status.value)
        }
}

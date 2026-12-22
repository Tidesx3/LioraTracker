package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.access.AccessEntity
import app.liora.server.agents.AgentGuide
import app.liora.server.agents.Outcome
import app.liora.server.agents.perform
import app.liora.server.operations.Effect
import app.liora.server.operations.Operation
import app.liora.server.operations.Operations
import app.liora.server.version
import io.ktor.server.application.Application
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.modelcontextprotocol.kotlin.sdk.server.RegisteredPrompt
import io.modelcontextprotocol.kotlin.sdk.server.RegisteredTool
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.mcpStatelessStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.GetPromptResult
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.Prompt
import io.modelcontextprotocol.kotlin.sdk.types.PromptArgument
import io.modelcontextprotocol.kotlin.sdk.types.PromptMessage
import io.modelcontextprotocol.kotlin.sdk.types.Role
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64

/** Where AI agents talk to the server: the Model Context Protocol, with every operation as a tool. */
internal fun Application.mcp(server: LioraServer) {
    // Before the endpoint is there: it's behind this door from the first moment.
    routing { route(MCP_PATH) { agentsOnly(server) } }
    mcpStatelessStreamableHttp(
        path = MCP_PATH,
        // That's for servers without a password, which this one isn't; and it can't know what names people give theirs.
        enableDnsRebindingProtection = false,
    ) { mcpServer(server, call.agent) }
}

/** The MCP server as [agent] sees it. Nothing is kept between requests, so there's one for each. */
private fun mcpServer(
    server: LioraServer,
    agent: AccessEntity,
): Server {
    val capabilities =
        ServerCapabilities(
            tools = ServerCapabilities.Tools(listChanged = false),
            prompts = ServerCapabilities.Prompts(listChanged = false),
        )
    val mcp =
        Server(
            Implementation(name = "liora", version = version(), title = "Liora"),
            ServerOptions(capabilities),
            AgentGuide.INSTRUCTIONS,
        )
    mcp.addTools(
        Operations.allowed(agent.mayWrite).map { operation ->
            RegisteredTool(TOOLS.getValue(operation.name)) { request ->
                resultOf(server.perform(agent, operation.name, request.arguments ?: JsonObject(emptyMap())))
            }
        },
    )
    mcp.addPrompts(listOf(weeklyReview))
    return mcp
}

private fun resultOf(outcome: Outcome): CallToolResult =
    when (outcome) {
        is Outcome.Done -> {
            val image = outcome.answer.image?.let { ImageContent(Base64.getEncoder().encodeToString(it), "image/jpeg") }
            CallToolResult(listOfNotNull(TextContent(outcome.answer.json.toString()), image))
        }

        is Outcome.Refused -> {
            error(outcome.why)
        }

        is Outcome.NotAllowed -> {
            error(outcome.why)
        }

        is Outcome.Failed -> {
            error(outcome.why)
        }
    }

private fun error(why: String) = CallToolResult(listOf(TextContent(why)), isError = true)

private val TOOLS: Map<String, Tool> by lazy { Operations.all.associate { it.name to it.toTool() } }

private fun Operation.toTool() =
    Tool(
        name = name,
        title = title,
        description = description,
        inputSchema =
            ToolSchema(
                properties = schema.getValue("properties").jsonObject,
                required = schema["required"]?.jsonArray?.map { it.jsonPrimitive.content },
            ),
        annotations =
            ToolAnnotations(
                title = title,
                readOnlyHint = effect == Effect.Reads,
                destructiveHint = effect == Effect.Deletes,
                idempotentHint = effect == Effect.Reads,
                openWorldHint = false,
            ),
    )

private val weeklyReview =
    RegisteredPrompt(
        Prompt(
            name = AgentGuide.REVIEW,
            title = AgentGuide.REVIEW_TITLE,
            description = AgentGuide.REVIEW_DESCRIPTION,
            arguments =
                listOf(
                    PromptArgument(AgentGuide.REVIEW_DAY, AgentGuide.REVIEW_DAY_DESCRIPTION, required = false),
                ),
        ),
    ) { request ->
        val text = AgentGuide.review(request.arguments?.get(AgentGuide.REVIEW_DAY))
        GetPromptResult(listOf(PromptMessage(Role.User, TextContent(text))), AgentGuide.REVIEW_DESCRIPTION)
    }

internal const val MCP_PATH = "/mcp"

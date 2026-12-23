package app.liora.server.http

import app.liora.server.access.AccessEntity
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.UL
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.fieldSet
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.role
import kotlinx.html.script
import kotlinx.html.section
import kotlinx.html.small
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.ul
import kotlin.time.Instant

/** Who's let in to work on the training here, and the way to let in another. */
internal fun FlowContent.agents(
    texts: Texts,
    home: Home,
) = section("pane") {
    val words = texts.agents
    h2 { +words.title }
    if (home.agents.isEmpty()) p { +words.none }
    if (home.agents.isNotEmpty()) ul("rows") { home.agents.forEach { agent(texts, it) } }
    details("more") {
        summary {
            span { +words.connect }
            chevron()
        }
        post("/agents") {
            field(words.name, "agent") {
                input(InputType.text, name = "name") {
                    attributes["id"] = "agent"
                    autoComplete = "off"
                    placeholder = "Claude"
                    maxLength = MAX_AGENT_NAME.toString()
                    required = true
                }
            }
            fieldSet {
                legend { +words.mayTitle }
                may(MAY_WRITE, words.mayWrite, words.mayWriteHint, isChosen = true)
                may(MAY_READ, words.mayRead, words.mayReadHint, isChosen = false)
            }
            button(type = ButtonType.submit, classes = "main") { +words.connectButton }
        }
    }
}

private fun UL.agent(
    texts: Texts,
    agent: AccessEntity,
) = li {
    val words = texts.agents
    details {
        summary {
            div {
                span("headline") { +agent.name }
                small {
                    val seen = Instant.fromEpochMilliseconds(agent.lastSeenAt)
                    +(if (agent.mayWrite) words.writes else words.reads)
                    +" · "
                    +(if (agent.hasBeenHere) texts.deviceSeen(texts.moment(seen)) else words.neverHere)
                }
            }
            chevron()
        }
        p { +words.disconnectBody }
        post("/agents/${agent.id}/disconnect") {
            button(type = ButtonType.submit, classes = "danger") { +texts.deviceDisconnect }
        }
    }
}

private fun FlowContent.may(
    value: String,
    name: String,
    hint: String,
    isChosen: Boolean,
) = label("choice") {
    input(InputType.radio, name = MAY) {
        this.value = value
        checked = isChosen
    }
    span {
        span("headline") { +name }
        small { +hint }
    }
}

/** A new agent's token, with what to do with it. It's shown until the browser forgets it, and once more never. */
internal fun HTML.newAgentPage(
    texts: Texts,
    agent: AccessEntity,
    address: String,
    token: String,
) = page(texts, texts.agents.connecting(agent.name)) {
    val words = texts.agents
    attributes["data-state"] = agent.state
    attributes["data-look"] = "/agents/${agent.id}/state"
    main("doorway") {
        section("pane wide") {
            logo()
            h1 { +words.connecting(agent.name) }
            p { +words.tokenOnce }
            if (isLocal(address)) p("heads-up") { +words.local }
            way("Claude Code", words.claudeBody, texts, claudeCommand(address, token))
            way("Hermes", words.hermesBody, texts, hermesConfig(address, token))
            details("more") {
                summary {
                    span { +words.otherTitle }
                    chevron()
                }
                p { +words.otherBody }
                copied(texts, "$address$MCP_PATH", texts.connectAddress)
                copied(texts, token, words.token)
            }
            div("ending") {
                p("status") {
                    role = "status"
                    span(if (agent.hasBeenHere) "dot here" else "dot") { attributes["aria-hidden"] = "true" }
                    +(if (agent.hasBeenHere) words.here(agent.name) else words.waiting(agent.name))
                }
                a(href = SERVER_PAGE, classes = "tonal") { +words.done }
            }
        }
    }
    script(src = "/web/home.js") { attributes["defer"] = "" }
}

/** Changes when the agent has called for the first time. */
internal val AccessEntity.state: String get() = if (hasBeenHere) "here" else "waiting"

private fun FlowContent.way(
    name: String,
    body: String,
    texts: Texts,
    text: String,
) = div("way") {
    h2 { +name }
    p { +body }
    copied(texts, text)
}

/** Something to copy. The button is the script's, so without it there's none that does nothing. */
private fun FlowContent.copied(
    texts: Texts,
    text: String,
    name: String? = null,
) = div("copied") {
    if (name != null) small { +name }
    pre {
        attributes["tabindex"] = "0"
        code { +text }
    }
    button(type = ButtonType.button, classes = "tonal copy") {
        attributes["hidden"] = ""
        attributes["data-done"] = texts.agents.copied
        +texts.agents.copy
    }
}

internal fun claudeCommand(
    address: String,
    token: String,
) = "claude mcp add --transport http --scope user liora $address$MCP_PATH --header \"Authorization: Bearer $token\""

internal fun hermesConfig(
    address: String,
    token: String,
) = """
    mcp_servers:
      liora:
        url: "$address$MCP_PATH"
        headers:
          Authorization: "Bearer $token"
    """.trimIndent()

internal const val MAY = "may"
internal const val MAY_WRITE = "write"
internal const val MAY_READ = "read"

internal const val MAX_AGENT_NAME = 60

package app.liora.server.agents

import app.liora.server.LioraServer
import app.liora.server.access.AccessEntity
import app.liora.server.operations.Answer
import app.liora.server.operations.CantDoException
import app.liora.server.operations.Desk
import app.liora.server.operations.Operations
import app.liora.server.operations.Refusal
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import org.slf4j.LoggerFactory

/** What came of something an agent asked for. */
internal sealed interface Outcome {
    class Done(
        val answer: Answer,
    ) : Outcome

    /** It wasn't done, and [why] is for the agent to act on; [refusal] says it for the web app. */
    class Refused(
        val why: String,
        val refusal: Refusal,
    ) : Outcome

    /** There's no such operation for this agent: it doesn't exist, or it changes something and they may only read. */
    class NotAllowed(
        val why: String,
    ) : Outcome

    /** The server's own fault. */
    class Failed(
        val why: String,
        val refusal: Refusal = Refusal.Other,
    ) : Outcome
}

/** Does what [agent] asks for, over MCP and the API alike. */
internal suspend fun LioraServer.perform(
    agent: AccessEntity,
    operation: String,
    arguments: JsonObject,
): Outcome {
    val wanted =
        Operations.allowed(agent.mayWrite).firstOrNull { it.name == operation }
            ?: return Outcome.NotAllowed(whyNot(operation))
    return outcomeOf(operation) { wanted.run(Desk(this, agent), arguments) }
}

/** What comes of [work] on [operation], whatever goes wrong with it. */
internal suspend fun outcomeOf(
    operation: String,
    work: suspend () -> Answer,
): Outcome =
    try {
        Outcome.Done(work())
    } catch (e: CantDoException) {
        Outcome.Refused(e.message.orEmpty(), e.why)
    } catch (e: NoCopyException) {
        log.error("No copy could be made before a change, so it wasn't made", e)
        Outcome.Failed(
            "The server couldn’t make a copy of everything first, so nothing was changed. Its disk may be full; its " +
                "log says more.",
            Refusal.NoCopy,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception, // whatever it is, the agent should hear and go on
    ) {
        log.error("{} failed", operation, e)
        Outcome.Failed("Something went wrong on the server, and nothing was changed. Its log says what.")
    }

private fun whyNot(operation: String): String {
    val exists = Operations[operation] != null
    return if (exists) "“$operation” isn’t for an agent that may only read." else "There’s no “$operation”."
}

private val log = LoggerFactory.getLogger("app.liora.server.agents")

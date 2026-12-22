package app.liora.server.operations

import app.liora.server.agents.Changer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer

/** Something that can't be done, in words an agent can act on. */
internal class CantDoException(
    message: String,
) : Exception(message)

internal fun cantDo(message: String): Nothing = throw CantDoException(message)

/** What an operation does to the training here. */
internal enum class Effect {
    Reads,

    /** Makes something new, or changes what's there. */
    Changes,

    /** Takes something away; it can be undone like any change. */
    Deletes,
}

/** What an operation answers: JSON, and an image when that's what was asked for. */
internal class Answer(
    val json: JsonObject,
    val image: ByteArray? = null,
)

/**
 * One thing an agent can do: a tool of the MCP server and a call of the REST API, which are both made from the list
 * of these (see [Operations]). [description] is what an agent decides by.
 */
internal abstract class Operation(
    val name: String,
    val title: String,
    val description: String,
    val effect: Effect,
) {
    /** The JSON schema of the arguments. */
    abstract val schema: JsonObject

    abstract suspend fun run(
        desk: Desk,
        arguments: JsonObject,
    ): Answer
}

private class Reading<I>(
    name: String,
    title: String,
    description: String,
    private val input: KSerializer<I>,
    private val read: suspend Desk.(I) -> Answer,
) : Operation(name, title, description, Effect.Reads) {
    override val schema = schemaOf(input.descriptor)

    override suspend fun run(
        desk: Desk,
        arguments: JsonObject,
    ) = desk.read(readArguments(input, arguments))
}

/** An operation that changes something: as a whole or not at all, with a copy before it, logged and undoable. */
internal class Changing<I>(
    name: String,
    title: String,
    description: String,
    effect: Effect,
    private val input: KSerializer<I>,
    private val change: suspend Desk.(I) -> JsonObject,
) : Operation(name, title, description, effect) {
    override val schema = schemaOf(input.descriptor).with(TRIAL, TRIAL_SCHEMA)

    override suspend fun run(
        desk: Desk,
        arguments: JsonObject,
    ): Answer {
        val trial = arguments.isTrial()
        val made =
            desk.server.changes.make(Changer(desk.agent), name, trial) {
                runInside(desk, JsonObject(arguments - TRIAL))
            }
        return Answer(desk.changeAnswer(made, trial, made.result))
    }

    /** Makes the change as part of one that's under way. */
    suspend fun runInside(
        desk: Desk,
        arguments: JsonObject,
    ): JsonObject = desk.change(readArguments(input, arguments))
}

internal const val TRIAL = "trial"

internal val TRIAL_SCHEMA =
    buildJsonObject {
        put("type", "boolean")
        put("description", "true tries it out: the answer says what would change, and nothing does")
    }

internal fun JsonObject.isTrial(): Boolean {
    val trial = this[TRIAL] ?: return false
    return (trial as? JsonPrimitive)?.booleanOrNull ?: cantDo("$TRIAL: should be true or false")
}

/** This object schema with another field. */
internal fun JsonObject.with(
    name: String,
    field: JsonObject,
) = JsonObject(this + ("properties" to JsonObject(getValue("properties").jsonObject + (name to field))))

/** An operation that only reads. */
internal inline fun <reified I, reified O> reads(
    name: String,
    title: String,
    description: String,
    noinline read: suspend Desk.(I) -> O,
): Operation = readsAnswer<I>(name, title, description) { Answer(jsonOf(read(it))) }

internal inline fun <reified I> readsAnswer(
    name: String,
    title: String,
    description: String,
    noinline read: suspend Desk.(I) -> Answer,
): Operation = reading(name, title, description, serializer<I>(), read)

@PublishedApi
internal fun <I> reading(
    name: String,
    title: String,
    description: String,
    input: KSerializer<I>,
    read: suspend Desk.(I) -> Answer,
): Operation = Reading(name, title, description, input, read)

/** An operation that changes something; what it returns goes into the answer beside what every change says. */
internal inline fun <reified I, reified O> changes(
    name: String,
    title: String,
    description: String,
    effect: Effect = Effect.Changes,
    noinline change: suspend Desk.(I) -> O,
): Operation = Changing(name, title, description, effect, serializer<I>()) { jsonOf(change(it)) }

/** An operation that takes something away. */
internal inline fun <reified I, reified O> deletes(
    name: String,
    title: String,
    description: String,
    noinline change: suspend Desk.(I) -> O,
): Operation = changes(name, title, description, Effect.Deletes, change)

internal inline fun <reified T> jsonOf(value: T): JsonObject =
    if (value is Unit) JsonObject(emptyMap()) else operationJson.encodeToJsonElement(serializer<T>(), value).jsonObject

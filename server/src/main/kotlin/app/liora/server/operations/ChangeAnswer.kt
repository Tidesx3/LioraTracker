package app.liora.server.operations

import app.liora.core.data.backup.ChangedThing
import app.liora.server.agents.Made
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

/** What every change answers: its id to undo it by, and what it touched, beside what it has to say itself. */
internal suspend fun Desk.changeAnswer(
    made: Made<*>,
    trial: Boolean,
    result: JsonObject = JsonObject(emptyMap()),
): JsonObject {
    val things = thingsJson(made.things, MOST_THINGS)
    return buildJsonObject {
        if (trial) put(TRIAL, true)
        made.id?.let { put("changeId", it) }
        put("changed", JsonArray(things))
        if (made.things.size > MOST_THINGS) put("andMore", made.things.size - MOST_THINGS)
        result.forEach { (name, value) -> put(name, value) }
    }
}

/** The first [most] of [things] as agents read them. */
internal suspend fun Desk.thingsJson(
    things: List<ChangedThing>,
    most: Int,
): List<JsonObject> =
    liora.named(things.take(most), language).map { thing ->
        buildJsonObject {
            put("what", thing.part.word)
            put("did", thing.kind.name.lowercase())
            thing.name?.let { put("name", it) }
            thing.at?.let { put("day", dayOf(Instant.fromEpochMilliseconds(it)).toString()) }
            put("id", thing.id)
        }
    }

private const val MOST_THINGS = 30

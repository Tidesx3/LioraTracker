package app.liora.server.operations

import app.liora.core.data.backup.CopyPart
import app.liora.core.data.backup.ExportFileException
import app.liora.core.data.backup.InvalidBackupException
import app.liora.server.agents.CantUndoException
import app.liora.server.backup.BackupFile
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.serializer
import java.nio.file.Path
import kotlin.io.path.absolutePathString
import kotlin.time.Instant

@Serializable
internal class ListChangesInput(
    @Doc("At most this many of the latest, 1 to 100; 20 unless given") val limit: Int = 20,
)

@Serializable
internal class ChangesShown(
    val changes: List<ChangeShown>,
)

@Serializable
internal class ChangeShown(
    val change: String,
    val at: String,
    val by: String,
    val tool: String,
    val changed: List<JsonObject>,
    val andMore: Int?,
    val undone: String?,
    val undoneBy: String?,
    /** It's too long ago to undo it, or to make it again. */
    val tooLongAgo: Boolean?,
)

@Serializable
internal class UndoInput(
    @Doc("The change’s id, from its answer or list_changes") val change: String,
    @Doc("true makes a change again that was undone") val redo: Boolean = false,
    @Doc("true does it even when what it touched was changed again since, which is lost then")
    val force: Boolean = false,
)

@Serializable
internal class CopiesShown(
    val copies: List<CopyShown>,
)

@Serializable
internal class CopyShown(
    val copy: String,
    val madeAt: String,
    /** nightly, or before a change by an agent. */
    val from: String,
)

@Serializable
internal class GoBackInput(
    @Doc("The copy, from list_copies") val copy: String,
)

@Serializable
internal class WentBack(
    val to: String,
    val parts: List<PartShown>,
    /** Photos that stayed away, as their image is gone. */
    val photosMissing: Int?,
)

@Serializable
internal class PartShown(
    val what: String,
    val changed: Int?,
    val broughtBack: Int?,
    val deleted: Int?,
)

internal val listChanges =
    reads<ListChangesInput, ChangesShown>(
        name = "list_changes",
        title = "What agents changed",
        description =
            "The latest changes made by agents, newest first, each with what it touched and whether it was undone.",
    ) { input ->
        if (input.limit !in 1..MOST_CHANGES) cantDo("limit: from 1 to $MOST_CHANGES")
        ChangesShown(
            server.changes.last(input.limit).first().map { change ->
                ChangeShown(
                    change = change.id,
                    at = clockTime(change.at),
                    by = change.by.name,
                    tool = change.operation,
                    changed = thingsJson(change.things, MOST_THINGS_LISTED),
                    andMore = (change.things.size - MOST_THINGS_LISTED).takeIf { it > 0 },
                    undone = change.undone?.let { clockTime(it.at) },
                    undoneBy = change.undone?.by,
                    tooLongAgo = true.takeIf { !change.canTurn },
                )
            },
        )
    }

/** Undoing goes through the log itself, so it's an operation of its own kind. */
internal object UndoChange : Operation(
    name = "undo_change",
    title = "Undo a change",
    description =
        "Puts back what a change by an agent replaced, all of it. With redo, a change that was undone is made again.",
    effect = Effect.Changes,
) {
    private val input = serializer<UndoInput>()
    override val schema = schemaOf(input.descriptor).with(TRIAL, TRIAL_SCHEMA)

    override suspend fun run(
        desk: Desk,
        arguments: JsonObject,
    ): Answer {
        val trial = arguments.isTrial()
        val asked = readArguments(input, JsonObject(arguments - TRIAL))
        try {
            val made = desk.server.changes.undo(desk.changer, asked.change.trim(), asked.redo, asked.force, trial)
            return Answer(desk.changeAnswer(made, trial))
        } catch (e: CantUndoException) {
            cantDo(words(e, asked.redo), e.refusal)
        }
    }

    private val CantUndoException.refusal: Refusal
        get() =
            when (this) {
                is CantUndoException.Unknown -> Refusal.Gone
                is CantUndoException.Already -> Refusal.Already
                is CantUndoException.TooLongAgo -> Refusal.TooLongAgo
                is CantUndoException.ChangedSince -> Refusal.ChangedSince
            }

    private fun words(
        problem: CantUndoException,
        redo: Boolean,
    ): String =
        when (problem) {
            is CantUndoException.Unknown -> {
                "There’s no such change. list_changes gives the ids."
            }

            is CantUndoException.Already -> {
                if (redo) "It isn’t undone." else "It’s undone already. redo makes it again."
            }

            is CantUndoException.TooLongAgo -> {
                "It was over 30 days ago, so what was there before is no longer kept. list_copies may have a copy."
            }

            is CantUndoException.ChangedSince -> {
                val things = problem.things.joinToString { "${it.part.word} “${it.name ?: it.id}”" }
                "Changed again since: $things. That would be lost too. Ask the user, then set force."
            }
        }
}

internal val listCopies =
    reads<NoInput, CopiesShown>(
        name = "list_copies",
        title = "Copies to go back to",
        description =
            "The dated copies the server keeps of everything: one a night, and one from before agents change " +
                "something.",
    ) {
        val all =
            server.backups.all().map { it to CopyFrom.Nightly } +
                server.copiesBeforeAgents.all().map { it to CopyFrom.BeforeAgents }
        CopiesShown(
            all.sortedByDescending { (file, _) -> file.madeAt }.map { (file, from) ->
                CopyShown(from.nameOf(file), clockTime(file.madeAt), from.words)
            },
        )
    }

/** The server's two sets of copies, told apart by the name they get here. */
private enum class CopyFrom(
    private val prefix: String,
    val words: String,
) {
    Nightly("nightly/", "nightly"),
    BeforeAgents("before-agents/", "before a change by an agent"),
    ;

    fun nameOf(file: BackupFile) = prefix + file.name

    suspend fun find(
        desk: Desk,
        name: String,
    ): Path? {
        if (!name.startsWith(prefix)) return null
        val file = name.removePrefix(prefix)
        return when (this) {
            Nightly -> desk.server.backups.find(file)
            BeforeAgents -> desk.server.copiesBeforeAgents.find(file)
        }
    }
}

internal val goBackToCopy =
    deletes<GoBackInput, WentBack>(
        name = "go_back_to_copy",
        title = "Go back to a copy",
        description =
            "Puts everything a copy knows back to how it was then, on every device. What was made after it stays. Do " +
                "it with trial first and tell the user what would change; for a single mistake, undo_change is better.",
    ) { input ->
        val path =
            CopyFrom.entries.firstNotNullOfOrNull { it.find(this, input.copy.trim()) }
                ?: cantDo("copy: there’s no “${input.copy}”. list_copies gives the names.")
        try {
            val copy = liora.copies.look(liora.backups.read(path.absolutePathString()))
            val missing = liora.copies.goBack(copy)
            WentBack(
                to = clockTime(copy.madeAt),
                parts =
                    copy.changes.map {
                        val word = if (it.part == CopyPart.Settings) it.part.word else "${it.part.word}s"
                        PartShown(
                            word,
                            it.changed.takeIf { n -> n > 0 },
                            it.back.takeIf { n -> n > 0 },
                            it.deleted.takeIf { n -> n > 0 },
                        )
                    },
                photosMissing = missing.takeIf { it > 0 },
            )
        } catch (_: InvalidBackupException) {
            cantDo("copy: that one is damaged")
        } catch (_: ExportFileException) {
            cantDo("copy: that one can’t be read")
        }
    }

/** Several changes as one: they're all made or none is, and undone together. */
internal class MakeChanges(
    others: List<Operation>,
) : Operation(
        name = "make_changes",
        title = "Several changes in one",
        description =
            "Makes several changes, in order, as one: when one can’t be made, none is, and they’re undone together. " +
                "Each is another tool with its arguments; a later one can go by the names of what an earlier one made.",
        effect = Effect.Deletes,
    ) {
    private val tools = others.filterIsInstance<Changing<*>>().associateBy { it.name }

    override val schema =
        buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject(CHANGES) {
                    put("type", "array")
                    put("description", "The changes, in the order to make them")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject(TOOL) {
                                put("type", "string")
                                put("enum", JsonArray(tools.keys.map(::JsonPrimitive)))
                            }
                            putJsonObject(ARGUMENTS) {
                                put("type", "object")
                                put("description", "What that tool takes")
                            }
                        }
                        putJsonArray("required") { listOf(TOOL, ARGUMENTS).forEach { add(JsonPrimitive(it)) } }
                        put("additionalProperties", false)
                    }
                }
                put(TRIAL, TRIAL_SCHEMA)
            }
            putJsonArray("required") { add(JsonPrimitive(CHANGES)) }
            put("additionalProperties", false)
        }

    override suspend fun run(
        desk: Desk,
        arguments: JsonObject,
    ): Answer {
        val trial = arguments.isTrial()
        val wanted = readArguments(serializer<MakeChangesInput>(), JsonObject(arguments - TRIAL)).changes
        if (wanted.isEmpty()) cantDo("$CHANGES: at least one is needed")
        val made =
            desk.server.changes.make(desk.changer, name, trial) {
                wanted.mapIndexed { index, change -> make(desk, change, index) }
            }
        return Answer(desk.changeAnswer(made, trial, buildJsonObject { put("results", JsonArray(made.result)) }))
    }

    private suspend fun make(
        desk: Desk,
        change: OneChange,
        index: Int,
    ): JsonObject {
        val at = "$CHANGES[${index + 1}]"
        val tool = tools[change.tool] ?: cantDo("$at.$TOOL: “${change.tool}” isn’t one of ${tools.keys.joinToString()}")
        try {
            return tool.runInside(desk, JsonObject(change.arguments - TRIAL))
        } catch (e: CantDoException) {
            cantDo("$at (${change.tool}): ${e.message}\nNothing was changed.")
        }
    }

    private companion object {
        const val CHANGES = "changes"
        const val TOOL = "tool"
        const val ARGUMENTS = "arguments"
    }
}

@Serializable
internal class MakeChangesInput(
    val changes: List<OneChange>,
)

@Serializable
internal class OneChange(
    val tool: String,
    val arguments: JsonObject,
)

private const val MOST_CHANGES = 100
private const val MOST_THINGS_LISTED = 10

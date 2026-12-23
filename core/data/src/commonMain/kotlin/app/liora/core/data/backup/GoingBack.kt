@file:Suppress("TooManyFunctions") // one per kind of row

package app.liora.core.data.backup

/** The parts of what the user made that a copy holds, as shown before going back to it. */
enum class CopyPart { Workouts, Routines, Folders, Exercises, Measurements, Photos, Gyms, Settings }

/** What going back does to one [part]: how many of it change, come back, or are deleted (again). */
data class PartChanges(
    val part: CopyPart,
    val changed: Int = 0,
    val back: Int = 0,
    val deleted: Int = 0,
)

/**
 * Going back to an earlier copy: [rows] are what to write, [before] is the same things as they are now, which
 * going back to undoes it, and [changes] says what happens to each part, those left alone left out.
 */
internal class GoingBack(
    val rows: Backup,
    val before: Backup,
    val changes: List<PartChanges>,
    private val steps: Map<Table, List<Step>>,
) {
    /** Each thing that changes, with its version in [after], how it all is then. */
    fun things(after: Backup): List<ChangedThing> {
        val versions = after.versions()
        // An exercise and its settings are one thing to the user, and its own row says more about it.
        return steps
            .flatMap { (table, steps) -> steps.map { Triple(table, it, it.to.row()) } }
            .distinctBy { (table, step, _) -> table.part to step.to.id }
            .map { (table, step, row) ->
                ChangedThing(
                    part = table.part,
                    id = step.to.id,
                    kind = if (table.settings) ChangeKind.Changed else step.change.kind,
                    name = nameOf(row),
                    at = timeOf(row),
                    version = versions[table.part to step.to.id].orEmpty(),
                )
            }
    }
}

/** The newest version of anything in each thing, a deletion too. */
internal fun Backup.versions(): Map<Pair<CopyPart, String>, String> =
    Table.entries
        .flatMap { table -> table.nodes(this).map { (table.part to it.id) to it.newest() } }
        .groupingBy { it.first }
        .fold("") { newest, (_, version) -> maxOf(newest, version) }

private fun nameOf(row: Any): String? =
    when (row) {
        is BackupExercise -> row.name
        is BackupRoutineFolder -> row.name
        is BackupRoutine -> row.name
        is BackupWorkout -> row.name
        is BackupMeasurement -> row.type
        is BackupPhoto -> row.pose
        is BackupGym -> row.name
        else -> null
    }

private fun timeOf(row: Any): Long? =
    when (row) {
        is BackupWorkout -> row.startedAt
        is BackupMeasurement -> row.takenAt
        is BackupPhoto -> row.takenAt
        else -> null
    }

/**
 * What it takes to go from [now] (everything, deletions too) back to [copy]. Unlike restoring, which keeps the
 * newer version of each row, what's in the copy returns to how it was, as a new change with a version from
 * [version], so it wins on every device. A routine or workout goes back whole: what was added to it since is
 * deleted. What the copy doesn't know of was made after it and stays. Something the copy has as deleted that's
 * here again is deleted again, at [at].
 *
 * Photos in [leaveOut] stay as they are: their image is gone, and without it there's nothing to bring back.
 */
internal suspend fun goingBack(
    now: Backup,
    copy: Backup,
    at: Long,
    leaveOut: Set<String> = emptySet(),
    version: suspend () -> String,
): GoingBack {
    val differ = Differ(at, version)
    val known = copy.withRoutineNotesOf(now)
    val steps =
        Table.entries.associateWith { table ->
            val here = table.nodes(now).associateBy { it.id }
            table
                .nodes(known)
                .filterNot { table == Table.Photos && it.id in leaveOut }
                .mapNotNull { differ.back(here[it.id], it, parentLive = true) }
                .filter { it.changed }
        }
    return GoingBack(
        rows = backupOf(steps.mapValues { (_, steps) -> steps.map { it.to } }, at),
        before = backupOf(steps.mapValues { (_, steps) -> steps.map { it.before } }, at),
        changes = changes(steps),
        steps = steps,
    )
}

/** A copy from before routines had notes of their own says nothing about them, so they stay as [now] has them. */
private fun Backup.withRoutineNotesOf(now: Backup): Backup {
    val notes = now.routines.flatMap { it.exercises }.associate { it.id to it.note }
    return copy(
        routines =
            routines.map { routine ->
                routine.copy(exercises = routine.exercises.map { it.copy(note = it.note ?: notes[it.id]) })
            },
    )
}

/** What's in this backup, deletions aside. */
internal fun Backup.counts() =
    CopyCounts(
        workouts = workouts.count { it.deletedAt == null },
        routines = routines.count { it.deletedAt == null },
        customExercises = exercises.count { it.deletedAt == null },
        measurements = measurements.count { it.deletedAt == null },
        photos = photos.count { it.deletedAt == null },
    )

private fun changes(steps: Map<Table, List<Step>>): List<PartChanges> =
    CopyPart.entries.mapNotNull { part ->
        // An exercise and its settings are one thing to the user, so they count once.
        val changes =
            steps.entries
                .filter { it.key.part == part }
                .flatMap { (table, steps) ->
                    steps.map { it.to.id to if (table.settings) Change.Changed else it.change }
                }.distinctBy { (id, _) -> id }
                .map { (_, change) -> change }
        if (changes.isEmpty()) return@mapNotNull null
        PartChanges(
            part = part,
            changed = changes.count { it == Change.Changed },
            back = changes.count { it == Change.Back },
            deleted = changes.count { it == Change.Deleted },
        )
    }

internal enum class Change(
    val kind: ChangeKind,
) {
    Changed(ChangeKind.Changed),
    Back(ChangeKind.Added),
    Deleted(ChangeKind.Deleted),
}

/** A row as it will be ([to]) and as it is ([before]), each with everything under it. */
internal class Step(
    val to: Node,
    val before: Node,
    val changed: Boolean,
) {
    val change: Change
        get() =
            when {
                before.deletedAt != null -> Change.Back
                to.deletedAt != null -> Change.Deleted
                else -> Change.Changed
            }
}

/**
 * A row of a backup with what's nested under it, whatever its table. [content] is what it says without its
 * versions, so two rows that say the same are equal; [write] is the row with another version and children.
 */
internal class Node(
    val id: String,
    val hlc: String,
    val deletedAt: Long?,
    val content: Any,
    val children: List<Node> = emptyList(),
    private val write: (hlc: String, deletedAt: Long?, children: List<Node>) -> Any,
) {
    fun row(): Any = write(hlc, deletedAt, children)

    fun newest(): String = children.fold(hlc) { newest, child -> maxOf(newest, child.newest()) }

    fun with(
        hlc: String = this.hlc,
        deletedAt: Long? = this.deletedAt,
        children: List<Node> = this.children,
    ) = Node(id, hlc, deletedAt, content, children, write)
}

private class Differ(
    private val at: Long,
    private val version: suspend () -> String,
) {
    /** How a row that's [now] here goes back to how [copy] has it; null when it was and is nothing. */
    suspend fun back(
        now: Node?,
        copy: Node,
        parentLive: Boolean,
    ): Step? {
        val isLive = now != null && now.deletedAt == null
        val wasLive = parentLive && copy.deletedAt == null
        if (!isLive && !wasLive) return now?.let { Step(it, it, changed = false) }

        val here = now?.children.orEmpty().associateBy { it.id }
        val known = copy.children.map { it.id }.toSet()
        val children =
            copy.children.mapNotNull { back(here[it.id], it, parentLive = wasLive) } +
                here.values.filter { it.id !in known }.map { gone(it) }
        val same = now != null && isLive == wasLive && now.content == copy.content
        val to = if (same) now else copy.with(hlc = version(), deletedAt = if (wasLive) null else at)
        // What isn't here yet is deleted again when this is undone.
        val before = now ?: copy.with(deletedAt = at)
        return Step(
            to = to.with(children = children.map { it.to }),
            before = before.with(children = children.map { it.before }),
            changed = !same || children.any { it.changed },
        )
    }

    /** Deletes a row added since, with everything under it. */
    private suspend fun gone(now: Node): Step {
        if (now.deletedAt != null) return Step(now, now, changed = false)
        val children = now.children.map { gone(it) }
        return Step(
            to = now.with(hlc = version(), deletedAt = at, children = children.map { it.to }),
            before = now,
            changed = true,
        )
    }
}

/** The lists of a backup, and what each is part of to the user. */
internal enum class Table(
    val part: CopyPart,
    /** Values rather than things: they change, and never come or go. */
    val settings: Boolean = false,
    val nodes: (Backup) -> List<Node>,
) {
    Exercises(CopyPart.Exercises, nodes = { backup -> backup.exercises.map { it.node() } }),
    ExerciseSettings(CopyPart.Exercises, settings = true, { backup -> backup.exerciseSettings.map { it.node() } }),
    Folders(CopyPart.Folders, nodes = { backup -> backup.routineFolders.map { it.node() } }),
    Routines(CopyPart.Routines, nodes = { backup -> backup.routines.map { it.node() } }),
    Workouts(CopyPart.Workouts, nodes = { backup -> backup.workouts.map { it.node() } }),
    Measurements(CopyPart.Measurements, nodes = { backup -> backup.measurements.map { it.node() } }),
    Photos(CopyPart.Photos, nodes = { backup -> backup.photos.map { it.node() } }),
    Gyms(CopyPart.Gyms, nodes = { backup -> backup.gyms.map { it.node() } }),
    Preferences(CopyPart.Settings, settings = true, { backup -> backup.preferences.map { it.node() } }),
}

private fun backupOf(
    rows: Map<Table, List<Node>>,
    at: Long,
) = Backup(
    format = BackupJson.FORMAT,
    version = BackupJson.VERSION,
    exportedAt = at,
    exercises = rows.getValue(Table.Exercises).rows(),
    exerciseSettings = rows.getValue(Table.ExerciseSettings).rows(),
    routineFolders = rows.getValue(Table.Folders).rows(),
    routines = rows.getValue(Table.Routines).rows(),
    workouts = rows.getValue(Table.Workouts).rows(),
    measurements = rows.getValue(Table.Measurements).rows(),
    photos = rows.getValue(Table.Photos).rows(),
    gyms = rows.getValue(Table.Gyms).rows(),
    preferences = rows.getValue(Table.Preferences).rows(),
)

private inline fun <reified T> List<Node>.rows(): List<T> = map { it.row() as T }

private fun BackupExercise.node() =
    Node(id, hlc, deletedAt, copy(createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

private fun BackupExerciseSettings.node() =
    Node(exerciseId, hlc, deletedAt, copy(createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

private fun BackupRoutineFolder.node() =
    Node(id, hlc, deletedAt, copy(createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

private fun BackupRoutine.node() =
    Node(
        id,
        hlc,
        deletedAt,
        content = copy(createdAt = 0, hlc = "", deletedAt = null, exercises = emptyList()),
        children = exercises.map { it.node() },
    ) { hlc, deletedAt, children -> copy(hlc = hlc, deletedAt = deletedAt, exercises = children.rows()) }

private fun BackupRoutineExercise.node() =
    Node(
        id,
        hlc,
        deletedAt,
        content = copy(createdAt = 0, hlc = "", deletedAt = null, sets = emptyList()),
        children = sets.map { it.node() },
    ) { hlc, deletedAt, children -> copy(hlc = hlc, deletedAt = deletedAt, sets = children.rows()) }

private fun BackupRoutineSet.node() =
    Node(id, hlc, deletedAt, copy(createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

private fun BackupWorkout.node() =
    Node(
        id,
        hlc,
        deletedAt,
        content = copy(createdAt = 0, hlc = "", deletedAt = null, exercises = emptyList()),
        children = exercises.map { it.node() },
    ) { hlc, deletedAt, children -> copy(hlc = hlc, deletedAt = deletedAt, exercises = children.rows()) }

private fun BackupWorkoutExercise.node() =
    Node(
        id,
        hlc,
        deletedAt,
        content = copy(createdAt = 0, hlc = "", deletedAt = null, sets = emptyList()),
        children = sets.map { it.node() },
    ) { hlc, deletedAt, children -> copy(hlc = hlc, deletedAt = deletedAt, sets = children.rows()) }

private fun BackupWorkoutSet.node() =
    Node(id, hlc, deletedAt, copy(createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

private fun BackupMeasurement.node() =
    Node(id, hlc, deletedAt, copy(createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

/** Where the image is in the file says nothing about the photo. */
private fun BackupPhoto.node() =
    Node(id, hlc, deletedAt, copy(file = null, createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

private fun BackupGym.node() =
    Node(id, hlc, deletedAt, copy(createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

private fun BackupPreference.node() =
    Node(key, hlc, deletedAt, copy(createdAt = 0, hlc = "", deletedAt = null)) { hlc, deletedAt, _ ->
        copy(hlc = hlc, deletedAt = deletedAt)
    }

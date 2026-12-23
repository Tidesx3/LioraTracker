package app.liora.server.operations

import app.liora.core.data.progression.ExerciseProgression
import app.liora.core.domain.ProgressionReason
import app.liora.core.model.Mass
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.RoutineSet
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
internal class RoutineRef(
    @Doc("The routine, by name or id") val routine: String,
)

@Serializable
internal class RoutinesShown(
    val folders: List<FolderShown>,
    /** In the order the app lists them. */
    val routines: List<RoutineBrief>,
)

@Serializable
internal class FolderShown(
    val id: String,
    val name: String,
    /** Its routines take turns in their order. */
    val rotation: Boolean,
    val next: String?,
)

@Serializable
internal class RoutineShown(
    val id: String,
    val name: String,
    val folder: String?,
    val notes: String?,
    val lastDone: String?,
    val exercises: List<ExercisePlanned>,
    val units: UnitsUsed,
)

@Serializable
internal class ExercisePlanned(
    val exercise: String,
    val exerciseId: String,
    val superset: String?,
    val rest: Int?,
    val progression: Rule?,
    /** The exercise's own note, which shows wherever it appears. */
    val note: String?,
    val sets: List<SetShown>,
    val nextTime: NextTime?,
)

/** What progression aims for the next time the routine is started. */
@Serializable
internal class NextTime(
    /** One for each set; null for those progression leaves alone. */
    val sets: List<String?>,
    val why: String,
    val warning: String?,
)

@Serializable
internal class EditRoutineInput(
    @Doc("The routines to change, by name or id; several get the same change") val routines: List<String>,
    @Doc("A new name. Only for one routine at a time") val name: String? = null,
    @Doc("What the day is for, how to run it; null removes the notes") val notes: Patch<String> = Patch.Keep,
    @Doc("The folder to move it to, by name or id; null takes it out of its folder")
    val folder: Patch<String> = Patch.Keep,
    @Doc("Changes to its exercises and sets, made in order") val steps: List<StepInput> = emptyList(),
)

@Serializable
internal class RoutinesChanged(
    val routines: List<RoutineShown>,
    val warnings: List<String>? = null,
)

@Serializable
internal class CopyRoutineInput(
    @Doc("The routine to copy, by name or id") val routine: String,
    @Doc("The copy’s name") val name: String,
)

@Serializable
internal class RoutineRefs(
    @Doc("The routines, by name or id") val routines: List<String>,
)

@Serializable
internal class SaveFolderInput(
    @Doc("The folder to change, by name or id. Left out, a new one is made") val folder: String? = null,
    @Doc("Its name; needed for a new one") val name: String? = null,
    @Doc("true: its routines take turns in their order, and the app says which is next") val rotation: Boolean? = null,
    @Doc(
        "Routines to have in it, by name or id, in this order. They move here from wherever they are; others in it " +
            "stay, after them",
    )
    val routines: List<String>? = null,
)

@Serializable
internal class FolderMade(
    val folderId: String,
)

@Serializable
internal class FolderRef(
    @Doc("The folder, by name or id") val folder: String,
)

@Serializable
internal class ArrangeInput(
    @Doc("Routines by name or id, in the order to list them; the others follow as they were")
    val routines: List<String>? = null,
    @Doc("Folders by name or id, in the order to list them; the others follow as they were")
    val folders: List<String>? = null,
)

internal val listRoutines =
    reads<NoInput, RoutinesShown>(
        name = "list_routines",
        title = "Routines",
        description =
            "Every routine with its exercises and when it was last done, the folders, and what rotations have next.",
    ) {
        val folders = folders()
        val routines = routines()
        val book = exercises()
        val lastDone = liora.history.lastDoneByRoutine.first()
        val next = turns(workouts()).associate { it.folderId to it.nextRoutineId }
        RoutinesShown(
            folders =
                folders.map { folder ->
                    val turn = next[folder.id]
                    FolderShown(folder.id, folder.name, folder.rotation, routines.firstOrNull { it.id == turn }?.name)
                },
            routines =
                routines.map { routine ->
                    RoutineBrief(
                        id = routine.id,
                        name = routine.name,
                        folder = folders.firstOrNull { it.id == routine.folderId }?.name,
                        lastDone = lastDone[routine.id]?.let(::dayOf)?.toString(),
                        exercises = routine.exercises.map { "${it.sets.size} × ${book.nameOf(it.exerciseId)}" },
                    )
                },
        )
    }

internal val getRoutine =
    reads<RoutineRef, RoutineShown>(
        name = "get_routine",
        title = "One routine",
        description =
            "A routine with every exercise and set, and what progression aims for next time and why. The exercises " +
                "are written the way save_routines takes them.",
    ) { input -> shown(routine(input.routine)) }

internal suspend fun Desk.shown(routine: Routine): RoutineShown {
    val book = exercises()
    val measures = measures()
    val targets = liora.progression.targets(routine, now)
    return RoutineShown(
        id = routine.id,
        name = routine.name,
        folder = folders().firstOrNull { it.id == routine.folderId }?.name,
        notes = routine.notes,
        lastDone =
            liora.history.lastDoneByRoutine
                .first()[routine.id]
                ?.let(::dayOf)
                ?.toString(),
        exercises =
            routine.exercises.map { planned ->
                ExercisePlanned(
                    exercise = book.nameOf(planned.exerciseId),
                    exerciseId = planned.exerciseId,
                    superset = supersetLabel(planned.supersetGroup),
                    rest = planned.restSeconds,
                    progression = planned.progression,
                    note = book[planned.exerciseId]?.settings?.stickyNote,
                    sets = planned.sets.map { measures.show(EntrySet(it)) },
                    nextTime = targets[planned.id]?.let { nextTime(it, measures) },
                )
            },
        units = measures.used,
    )
}

private fun nextTime(
    progression: ExerciseProgression,
    measures: Measures,
) = NextTime(
    sets =
        progression.target.sets.map { target ->
            target?.let { set ->
                listOfNotNull(set.weight?.let(measures::weightText), set.reps?.toString())
                    .joinToString(" × ")
                    .ifEmpty { null }
            }
        },
    why = measures.words(progression.target.reason),
    warning =
        progression.bigJump?.let {
            "${measures.weightText(it.target)} is a big jump from ${measures.weightText(it.heaviestLately)}, the " +
                "heaviest lately. Check the history and the exercise’s step."
        },
)

private fun Measures.words(reason: ProgressionReason): String {
    fun step(
        from: Mass,
        to: Mass,
    ) = "from ${weightText(from)} to ${weightText(to)}"
    return when (reason) {
        ProgressionReason.FirstTime -> {
            "First time: the routine’s own weights, from the bottom of the range"
        }

        is ProgressionReason.TopReached -> {
            "Every set reached ${reason.reps} reps: up ${step(reason.from, reason.to)}"
        }

        is ProgressionReason.TotalReached -> {
            "${reason.total} reps in all, the top of the ranges: up ${step(reason.from, reason.to)}"
        }

        is ProgressionReason.FirstSetReached -> {
            "The first set reached ${reason.reps} reps: up ${step(reason.from, reason.to)}"
        }

        is ProgressionReason.NothingHeavier -> {
            "At the top, but the gym has nothing heavier than ${weightText(reason.weight)}"
        }

        is ProgressionReason.KeepGoing -> {
            "Not at the top yet: ${weightText(reason.weight)} again, last time ${reason.reps.joinToString()} reps"
        }

        is ProgressionReason.BelowTwice -> {
            "Below ${reason.reps} reps twice in a row: down ${step(reason.from, reason.to)}"
        }

        is ProgressionReason.BelowOnce -> {
            "Below ${reason.reps} reps last time: down ${step(reason.from, reason.to)}"
        }
    }
}

internal val editRoutine =
    changes<EditRoutineInput, RoutinesChanged>(
        name = "edit_routine",
        title = "Change routines",
        description =
            "Changes routines step by step: exercises, their order, supersets, rests, progression and single sets; " +
                "or their name, notes and folder. Several routines at once get the same steps. The rest stays as it " +
                "is, so prefer this over writing a routine anew.",
    ) { input ->
        val ids = input.routines.map { routine(it).id }.distinct()
        if (ids.isEmpty()) cantDo("routines: at least one is needed")
        if (ids.size > 1 && input.name != null) cantDo("name is for one routine at a time")
        val folderId = input.folder.or<String, String>(null) { folder(it).id }
        val maker = stepMaker(ListKind.Routine)
        val warnings = mutableListOf<String>()
        for (id in ids) {
            val routine = checkNotNull(liora.routines.get(id))
            val entries = maker.make(routine.exercises.map(::entryOf), input.steps)
            liora.routines.save(
                routine
                    .copy(
                        name = input.name?.let { named(it, "name") } ?: routine.name,
                        notes = input.notes.or(routine.notes),
                    ).with(entries, liora.ids::newId),
            )
            if (input.folder != Patch.Keep) liora.routines.moveToFolder(id, folderId)
            if (input.steps.isNotEmpty()) warnings += weightWarnings(entries).orEmpty()
        }
        RoutinesChanged(ids.map { shown(routine(it)) }, warnings.distinct().ifEmpty { null })
    }

internal fun entryOf(exercise: RoutineExercise) =
    Entry(
        id = exercise.id,
        exerciseId = exercise.exerciseId,
        superset = supersetLabel(exercise.supersetGroup),
        restSeconds = exercise.restSeconds,
        note = exercise.notes,
        progression = exercise.progression,
        sets = exercise.sets.map(::EntrySet),
    )

internal fun Routine.with(
    entries: List<Entry>,
    newId: () -> String,
): Routine {
    val groups = supersetGroups(entries.map { it.superset })
    return copy(
        exercises =
            entries.mapIndexed { index, entry ->
                RoutineExercise(
                    id = entry.id ?: newId(),
                    exerciseId = entry.exerciseId,
                    supersetGroup = groups[index],
                    restSeconds = entry.restSeconds,
                    notes = entry.note,
                    progression = entry.progression,
                    sets = entry.sets.map { it.planned(newId) },
                )
            },
    )
}

private fun EntrySet.planned(newId: () -> String) =
    RoutineSet(id ?: newId(), type, weight, reps, duration, distanceMeters, rpe)

internal val copyRoutine =
    changes<CopyRoutineInput, RoutineMade>(
        name = "copy_routine",
        title = "Copy a routine",
        description = "A copy of a routine under another name, in the same folder.",
    ) { input -> RoutineMade(liora.routines.duplicate(routine(input.routine).id, named(input.name, "name"))) }

internal val deleteRoutine =
    deletes<RoutineRefs, Unit>(
        name = "delete_routine",
        title = "Delete routines",
        description = "Deletes routines. The workouts done with them stay in the history.",
    ) { input ->
        if (input.routines.isEmpty()) cantDo("routines: at least one is needed")
        input.routines
            .map { routine(it).id }
            .distinct()
            .forEach { liora.routines.delete(it) }
    }

internal val saveFolder =
    changes<SaveFolderInput, FolderMade>(
        name = "save_folder",
        title = "Make or change a folder",
        description =
            "Makes a folder for routines, or changes one: its name, whether its routines take turns (a rotation), " +
                "and which routines are in it, in which order.",
    ) { input ->
        val old = input.folder?.let { folder(it) }
        val id =
            old?.id ?: liora.routines.createFolder(named(input.name ?: cantDo("name: a new folder needs one"), "name"))
        if (old != null && input.name != null) liora.routines.renameFolder(id, named(input.name, "name"))
        input.rotation?.let { liora.routines.setRotation(id, it) }
        input.routines?.let { fill(id, it) }
        FolderMade(id)
    }

/** Puts [references] into the folder, first and in this order. */
private suspend fun Desk.fill(
    folderId: String,
    references: List<String>,
) {
    val wanted = references.map { routine(it) }.distinctBy { it.id }
    wanted.filter { it.folderId != folderId }.forEach { liora.routines.moveToFolder(it.id, folderId) }
    val ids = wanted.map { it.id }
    val (inFolder, others) = routines().partition { it.folderId == folderId }
    // Only the folder's own places are dealt out again: what's elsewhere keeps its order.
    liora.routines.setOrder(others.map { it.id } + ids + inFolder.map { it.id }.filterNot(ids::contains))
}

internal val deleteFolder =
    deletes<FolderRef, Unit>(
        name = "delete_folder",
        title = "Delete a folder",
        description = "Deletes a folder. Its routines stay, outside any folder; delete_routine deletes those.",
    ) { input -> liora.routines.deleteFolder(folder(input.folder).id) }

internal val arrangeRoutines =
    changes<ArrangeInput, RoutinesOrder>(
        name = "arrange_routines",
        title = "Put routines in order",
        description =
            "Sets the order routines and folders are listed in. In a rotation that’s also the order they’re trained " +
                "in.",
    ) { input ->
        if (input.routines == null && input.folders == null) cantDo("Give routines, folders or both")
        input.routines?.let { names -> liora.routines.setOrder(names.map { routine(it).id }.distinct()) }
        input.folders?.let { names -> liora.routines.setFolderOrder(names.map { folder(it).id }.distinct()) }
        RoutinesOrder(routines().map { it.name }, folders().map { it.name })
    }

@Serializable
internal class RoutinesOrder(
    val routines: List<String>,
    val folders: List<String>,
)

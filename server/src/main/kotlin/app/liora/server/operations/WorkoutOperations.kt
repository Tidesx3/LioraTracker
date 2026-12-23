package app.liora.server.operations

import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.WorkoutExercise
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Serializable
internal class ListWorkoutsInput(
    @Doc("Only workouts from this day on, such as 2026-12-01") val from: String? = null,
    @Doc("Only workouts until this day") val to: String? = null,
    @Doc("Only workouts with this exercise, by name or id") val exercise: String? = null,
    @Doc("Only workouts started from this routine, by name or id") val routine: String? = null,
    @Doc("Only workouts with this in their name or notes") val text: String? = null,
    @Doc("At most this many, 1 to 100; 20 unless given") val limit: Int = 20,
    @Doc("Skip this many of the newest, to see further back") val skip: Int = 0,
)

@Serializable
internal class WorkoutsShown(
    val found: Int,
    val workouts: List<WorkoutBrief>,
    val units: UnitsUsed,
)

@Serializable
internal class WorkoutId(
    @Doc("The workout’s id, from list_workouts") val workout: String,
)

@Serializable
internal class WorkoutExerciseInput(
    @Doc("The exercise’s name (any common one, English or German) or id") val exercise: String,
    @Doc("The sets done, in order") val sets: List<SetInput>,
    @Doc("That day’s note on the exercise") val note: String? = null,
    @Doc("A label like \"A\"; exercises next to each other with the same one were a superset")
    val superset: String? = null,
)

@Serializable
internal class LogWorkoutInput(
    @Doc("When it started, in the user’s time zone, such as 2026-12-21T18:05") val start: String,
    @Doc("When it ended; give this or minutes") val end: String? = null,
    @Doc("How long it took; give this or end") val minutes: Int? = null,
    @Doc("Its name; the routine’s unless given") val name: String? = null,
    @Doc("The routine it followed, by name or id. Progression and “last time” go by it") val routine: String? = null,
    @Doc("A note on the whole workout") val notes: String? = null,
    @Doc("What was done, in order") val exercises: List<WorkoutExerciseInput>,
)

@Serializable
internal class EditWorkoutInput(
    @Doc("The workouts to change, by id; several get the same change") val workouts: List<String>,
    @Doc("A new name; null goes back to the default") val name: Patch<String> = Patch.Keep,
    @Doc("The note on the whole workout; null removes it") val notes: Patch<String> = Patch.Keep,
    @Doc("When it started; its sets move along. Only for one workout at a time") val start: String? = null,
    @Doc("When it ended. Only for one workout at a time") val end: String? = null,
    @Doc("Changes to its exercises and sets, made in order") val steps: List<StepInput> = emptyList(),
)

@Serializable
internal class WorkoutIds(
    @Doc("The workouts’ ids, from list_workouts") val workouts: List<String>,
)

@Serializable
internal class WorkoutToRoutineInput(
    @Doc("The workout’s id") val workout: String,
    @Doc("The new routine’s name") val name: String,
)

@Serializable
internal class RoutineMade(
    val routineId: String,
)

@Serializable
internal class WorkoutsChanged(
    val workouts: List<WorkoutShown>,
    val warnings: List<String>? = null,
)

internal val listWorkouts =
    reads<ListWorkoutsInput, WorkoutsShown>(
        name = "list_workouts",
        title = "Workouts",
        description =
            "Finished workouts, newest first, each with its exercises, their best sets and the records set. Filter " +
                "by days, exercise, routine or text.",
    ) { input ->
        if (input.limit !in 1..MOST_LISTED) cantDo("limit: from 1 to $MOST_LISTED")
        val all = workouts()
        val from = input.from?.let { day(it, "from") }
        val to = input.to?.let { day(it, "to") }
        val exercise = input.exercise?.let { exercises().find(it) }
        val routine = input.routine?.let { routine(it) }
        val found =
            all.filter { workout ->
                val day = dayOf(workout.startedAt)
                (from == null || day >= from) &&
                    (to == null || day <= to) &&
                    (exercise == null || workout.exercises.any { it.exerciseId == exercise.id }) &&
                    (routine == null || workout.routineId == routine.id) &&
                    (input.text == null || workout.mentions(input.text))
            }
        val reader = workoutReader(all)
        WorkoutsShown(
            found = found.size,
            workouts = found.drop(input.skip.coerceAtLeast(0)).take(input.limit).map(reader::brief),
            units = measures().used,
        )
    }

private fun FinishedWorkout.mentions(text: String): Boolean =
    (listOf(name, notes) + exercises.map { it.notes }).any { it?.contains(text, ignoreCase = true) == true }

internal val getWorkout =
    reads<WorkoutId, WorkoutShown>(
        name = "get_workout",
        title = "One workout",
        description = "A workout with every set, its notes and the records it set.",
    ) { input ->
        val workout = workout(input.workout)
        workoutReader(workouts()).full(workout)
    }

internal val logWorkout =
    changes<LogWorkoutInput, WorkoutsChanged>(
        name = "log_workout",
        title = "Log a workout",
        description =
            "Adds a finished workout to the history, such as one done without the phone. It counts for streaks, " +
                "records and progression like any other. A workout still to be done belongs in a routine instead.",
    ) { input ->
        val start = moment(input.start, "start")
        val end = endOf(input, start)
        if (start > now) cantDo("start: ${input.start} hasn’t been yet. Plan with save_routines instead")
        val same = workouts().firstOrNull { it.startedAt.epochSeconds / MINUTE == start.epochSeconds / MINUTE }
        if (same != null) cantDo("There’s a workout from then already (${same.id}). Change it with edit_workout.")
        if (input.exercises.isEmpty()) cantDo("exercises: at least one is needed")
        val routine = input.routine?.let { routine(it) }
        val book = exercises()
        val reader = SetReader(measures())
        val entries =
            input.exercises.mapIndexed { index, planned ->
                val at = "exercises[${index + 1}]"
                val exercise = book.find(planned.exercise, "$at.exercise")
                Entry(
                    exerciseId = exercise.id,
                    superset = planned.superset?.trim()?.ifEmpty { null },
                    note = planned.note,
                    sets = reader.read(planned.sets, exercise, "$at.sets"),
                )
            }
        val workout =
            FinishedWorkout(
                id = liora.ids.newId(),
                name = input.name ?: routine?.name,
                startedAt = start,
                endedAt = end,
                routineId = routine?.id,
                notes = input.notes,
            ).with(entries, liora.ids::newId, spread = true)
        val warnings = weightWarnings(entries, before = start)
        liora.history.save(workout)
        WorkoutsChanged(listOf(shown(workout.id)), warnings)
    }

private fun Desk.endOf(
    input: LogWorkoutInput,
    start: Instant,
): Instant {
    val end =
        when {
            input.end != null -> moment(input.end, "end")
            input.minutes != null -> start + input.minutes.minutes
            else -> cantDo("Give end or minutes, so it’s clear how long it took")
        }
    if (end < start || end - start > LONGEST) cantDo("It can’t have taken ${(end - start).inWholeMinutes} minutes")
    return end
}

internal val editWorkout =
    changes<EditWorkoutInput, WorkoutsChanged>(
        name = "edit_workout",
        title = "Correct workouts",
        description =
            "Changes finished workouts: their name, notes and times, and their exercises and sets, step by step. " +
                "Several workouts at once get the same steps.",
    ) { input ->
        val ids = input.workouts.distinct()
        if (ids.isEmpty()) cantDo("workouts: at least one is needed")
        if (ids.size > 1 && (input.start != null || input.end != null)) {
            cantDo("start and end are for one workout at a time")
        }
        val maker = stepMaker(ListKind.Workout)
        val warnings = mutableListOf<String>()
        for (id in ids) {
            val workout = workout(id)
            val entries = maker.make(workout.exercises.map(::entryOf), input.steps)
            liora.history.save(
                workout
                    .copy(name = input.name.or(workout.name), notes = input.notes.or(workout.notes))
                    .with(entries, liora.ids::newId),
            )
            if (input.steps.isNotEmpty()) warnings += weightWarnings(entries, before = workout.startedAt).orEmpty()
            if (input.start != null || input.end != null) move(workout, input)
        }
        WorkoutsChanged(ids.map { shown(it) }, warnings.distinct().ifEmpty { null })
    }

private suspend fun Desk.move(
    workout: FinishedWorkout,
    input: EditWorkoutInput,
) {
    val start = input.start?.let { moment(it, "start") } ?: workout.startedAt
    // Moved to another time, it took as long as it did.
    val end = input.end?.let { moment(it, "end") } ?: (start + workout.duration)
    if (end < start || end - start > LONGEST) cantDo("end: it has to be after the start, and within a day")
    if (start > now) cantDo("start: that hasn’t been yet")
    liora.history.edit(workout.id).setTimes(start, end)
}

internal val deleteWorkout =
    deletes<WorkoutIds, Unit>(
        name = "delete_workout",
        title = "Delete workouts",
        description = "Removes finished workouts from the history, with their sets.",
    ) { input ->
        if (input.workouts.isEmpty()) cantDo("workouts: at least one is needed")
        input.workouts.distinct().forEach { liora.history.delete(workout(it).id) }
    }

internal val saveWorkoutAsRoutine =
    changes<WorkoutToRoutineInput, RoutineMade>(
        name = "save_workout_as_routine",
        title = "Make a routine from a workout",
        description =
            "A new routine with what was done in a workout: its exercises, supersets, rests, sets and weights.",
    ) { input ->
        val id = liora.history.saveAsRoutine(workout(input.workout).id, named(input.name, "name"))
        RoutineMade(id ?: cantDo("The workout is gone"))
    }

/** Reads a workout again, as it is now. */
private suspend fun Desk.shown(id: String): WorkoutShown = workoutReader(workouts()).full(workout(id))

internal fun named(
    name: String,
    field: String,
): String = name.trim().ifEmpty { cantDo("$field: missing") }

internal fun entryOf(exercise: WorkoutExercise) =
    Entry(
        id = exercise.id,
        exerciseId = exercise.exerciseId,
        superset = supersetLabel(exercise.supersetGroup),
        restSeconds = exercise.restSeconds,
        note = exercise.notes,
        sets = exercise.sets.map(::EntrySet),
    )

/**
 * The workout with [entries] for its exercises. New sets were done right after the ones before them or, with
 * [spread], evenly over the workout, as nobody knows better.
 */
internal fun FinishedWorkout.with(
    entries: List<Entry>,
    newId: () -> String,
    spread: Boolean = false,
): FinishedWorkout {
    val groups = supersetGroups(entries.map { it.superset })
    val step = if (spread) duration / entries.sumOf { it.sets.size }.coerceAtLeast(1) else 1.seconds
    var last = startedAt
    return copy(
        exercises =
            entries.mapIndexed { index, entry ->
                WorkoutExercise(
                    id = entry.id ?: newId(),
                    exerciseId = entry.exerciseId,
                    supersetGroup = groups[index],
                    restSeconds = entry.restSeconds,
                    notes = entry.note,
                    sets =
                        entry.sets.map { set ->
                            val doneAt = set.logged?.completedAt ?: (last + step)
                            last = doneAt
                            logged(set, newId, doneAt)
                        },
                )
            },
    )
}

private fun logged(
    set: EntrySet,
    newId: () -> String,
    doneAt: Instant,
): LoggedSet {
    if (set.reps?.isRange == true) cantDo("reps: a finished set has one number of reps, not ${repsText(set.reps)}")
    return (set.logged ?: LoggedSet(newId())).copy(
        type = set.type,
        weight = set.weight,
        // None at all is a number of reps too, though not one to aim for.
        reps = set.reps?.min ?: set.logged?.reps?.takeIf { it == 0 },
        duration = set.duration,
        distanceMeters = set.distanceMeters,
        rpe = set.rpe,
        completedAt = doneAt,
    )
}

private const val MOST_LISTED = 100
private const val MINUTE = 60
internal val LONGEST = (24 * 60).minutes

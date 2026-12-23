package app.liora.server.web

import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.Routine
import app.liora.core.model.RoutineSet
import app.liora.server.operations.Amount
import app.liora.server.operations.Desk
import app.liora.server.operations.ExerciseBook
import app.liora.server.operations.Rule
import app.liora.server.operations.SetKind
import app.liora.server.operations.Tracking
import app.liora.server.operations.supersetLabel
import kotlinx.serialization.Serializable
import java.security.MessageDigest

// Routines and workouts as they're edited: a page gets one whole, changes what it likes, and sends it back whole.
// These are answers and arguments at once, so like the answers they're written down in web/src/data/types.ts.

@Serializable
internal class RoutineDraft(
    /** None for a new one. */
    val id: String? = null,
    /** Another one once the routine was changed. */
    val version: String? = null,
    val name: String,
    val notes: String? = null,
    /** The id of its folder. */
    val folder: String? = null,
    val exercises: List<EntryDraft>,
)

@Serializable
internal class WorkoutDraft(
    /** None for a new one. */
    val id: String? = null,
    /** Another one once the workout was changed. */
    val version: String? = null,
    val name: String? = null,
    val notes: String? = null,
    val start: String,
    val minutes: Long,
    /** The id of the routine it followed. */
    val routine: String? = null,
    val exercises: List<EntryDraft>,
)

/** An exercise in a routine or a workout. */
@Serializable
internal class EntryDraft(
    /** None for a new one. */
    val id: String? = null,
    val exerciseId: String,
    val name: String,
    val picture: String? = null,
    val tracking: Tracking,
    /** Those next to each other with the same letter are a superset. */
    val superset: String? = null,
    /** Seconds; the exercise's own rest, or the usual, without it. */
    val rest: Int? = null,
    /** A routine's: there every time it's done in it. A workout's: what was written about it that day. */
    val note: String? = null,
    /** A routine's: how it moves on. */
    val progression: Rule? = null,
    val sets: List<SetDraft>,
)

@Serializable
internal class SetDraft(
    /** None for a new one. */
    val id: String? = null,
    val type: SetKind,
    val weight: Amount? = null,
    val minReps: Int? = null,
    /** The same as the least, unless a routine gives a range. */
    val maxReps: Int? = null,
    val seconds: Long? = null,
    val meters: Amount? = null,
    val rpe: Amount? = null,
)

internal fun routineDraft(
    routine: Routine,
    book: ExerciseBook,
) = RoutineDraft(
    id = routine.id,
    version = versionOf(routine),
    name = routine.name,
    notes = routine.notes,
    folder = routine.folderId,
    exercises =
        routine.exercises.map { exercise ->
            EntryDraft(
                id = exercise.id,
                exerciseId = exercise.exerciseId,
                name = book.nameOf(exercise.exerciseId),
                picture = book[exercise.exerciseId]?.tile,
                tracking = book.trackingOf(exercise.exerciseId),
                superset = supersetLabel(exercise.supersetGroup),
                rest = exercise.restSeconds,
                note = exercise.note,
                progression = exercise.progression,
                sets = exercise.sets.map(RoutineSet::draft),
            )
        },
)

internal fun Desk.workoutDraft(
    workout: FinishedWorkout,
    book: ExerciseBook,
) = WorkoutDraft(
    id = workout.id,
    version = versionOf(workout),
    name = workout.name,
    notes = workout.notes,
    start = clockTime(workout.startedAt),
    minutes = workout.minutes,
    routine = workout.routineId,
    exercises =
        workout.exercises.map { exercise ->
            EntryDraft(
                id = exercise.id,
                exerciseId = exercise.exerciseId,
                name = book.nameOf(exercise.exerciseId),
                picture = book[exercise.exerciseId]?.tile,
                tracking = book.trackingOf(exercise.exerciseId),
                superset = supersetLabel(exercise.supersetGroup),
                rest = exercise.restSeconds,
                note = exercise.notes,
                sets = exercise.sets.filter { it.isCompleted }.map(LoggedSet::draft),
            )
        },
)

private fun RoutineSet.draft() =
    SetDraft(
        id = id,
        type = type,
        weight = weight?.exact(),
        minReps = reps?.min,
        maxReps = reps?.max,
        seconds = duration?.inWholeSeconds,
        meters = distanceMeters?.exact(),
        rpe = rpe,
    )

internal fun LoggedSet.draft() =
    SetDraft(
        id = id,
        type = type,
        weight = weight?.exact(),
        minReps = reps,
        maxReps = reps,
        seconds = duration?.inWholeSeconds,
        meters = distanceMeters?.exact(),
        rpe = rpe,
    )

/** Another text for everything that differs in [thing], a routine or a workout. */
internal fun versionOf(thing: Any): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(thing.toString().encodeToByteArray())
        .take(VERSION_BYTES)
        .joinToString("") { "%02x".format(it) }

private const val VERSION_BYTES = 12

package app.liora.server.web

import app.liora.core.domain.LastTimeComparison
import app.liora.core.domain.MuscleTargets
import app.liora.core.domain.RecordHighlights
import app.liora.core.domain.SetPlaceholders
import app.liora.core.domain.setsPerMuscle
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.WorkoutExercise
import app.liora.server.operations.Desk
import app.liora.server.operations.ExerciseBook
import app.liora.server.operations.WorkoutReader
import app.liora.server.operations.supersetLabel
import app.liora.server.operations.workoutReader
import kotlinx.coroutines.flow.first

/** Every finished workout, newest first. */
internal suspend fun Desk.historyForWeb(): List<WorkoutBrief> {
    val all = workouts()
    val reader = workoutReader(all)
    return all.map { brief(it, reader) }
}

/** The workout with [id], each set beside the same one last time; null when it isn't there (any more). */
internal suspend fun Desk.workoutForWeb(id: String): Workout? {
    val all = workouts()
    val workout = all.firstOrNull { it.id == id } ?: return null
    val reader = workoutReader(all)
    val book = exercises()
    // What the app compares it with when it's corrected there.
    val previous =
        liora.history
            .edit(id)
            .previousSets
            .first()
    val against = LastTimeComparison.of(workout.exercises, previous, reader::trackingOf, settings().oneRepMaxFormula)
    return Workout(
        brief = brief(workout, reader),
        notes = workout.notes,
        exercises =
            workout.exercises.map { exercise ->
                val last = previous[exercise.exerciseId].orEmpty()
                ExerciseLogged(
                    id = exercise.exerciseId,
                    name = book.nameOf(exercise.exerciseId),
                    picture = book[exercise.exerciseId]?.tile,
                    tracking = reader.trackingOf(exercise.exerciseId),
                    superset = supersetLabel(exercise.supersetGroup),
                    note = exercise.notes,
                    sets =
                        exercise.sets.withIndex().filter { it.value.isCompleted }.map { (index, set) ->
                            SetLogged(
                                done = set.shown(),
                                before = SetPlaceholders.previousFor(exercise.sets, index, last)?.shown(),
                                versus = against.sets[set.id],
                                records =
                                    RecordHighlights
                                        .headline(reader.records[set.id].orEmpty())
                                        .map { RecordBroken(it.type, it.reps) },
                            )
                        },
                )
            },
        muscles = muscles(listOf(workout), book),
        volumeBefore =
            all.firstOrNull { it.startedAt < workout.startedAt && it.isSameRoutineAs(workout) }?.let(reader::volumeKg),
    )
}

/** The workout with [id] to correct it. */
internal suspend fun Desk.workoutDraftForWeb(id: String): WorkoutDraft? =
    workouts().firstOrNull { it.id == id }?.let { workoutDraft(it, exercises()) }

internal fun Desk.brief(
    workout: FinishedWorkout,
    reader: WorkoutReader,
) = WorkoutBrief(
    id = workout.id,
    name = workout.name,
    start = clockTime(workout.startedAt),
    minutes = workout.minutes,
    volume = reader.volumeKg(workout).exact(),
    // Counted like the app's history does: warm-ups are sets too, and a record counts once for its exercise.
    sets = workout.exercises.sumOf { exercise -> exercise.sets.count { it.isCompleted } },
    records =
        workout.exercises
            .groupBy(WorkoutExercise::exerciseId)
            .values
            .sumOf { places -> reader.recordsIn(places) },
)

private fun WorkoutReader.recordsIn(places: List<WorkoutExercise>): Int =
    RecordHighlights.headline(places.flatMap { it.sets }.flatMap { records[it.id].orEmpty() }).size

internal fun muscles(
    workouts: List<FinishedWorkout>,
    book: ExerciseBook,
) = setsPerMuscle(workouts) { id -> book[id]?.let { MuscleTargets(it.primaryMuscles, it.secondaryMuscles) } }.shown()

/** Started from the same routine, or without one, by the same name: history from another app only has names. */
private fun FinishedWorkout.isSameRoutineAs(other: FinishedWorkout): Boolean =
    if (other.routineId != null) routineId == other.routineId else name != null && name == other.name

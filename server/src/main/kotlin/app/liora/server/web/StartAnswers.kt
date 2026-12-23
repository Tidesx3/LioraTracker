package app.liora.server.web

import app.liora.core.data.progression.ExerciseProgression
import app.liora.core.domain.SetPlaceholders
import app.liora.core.domain.WarmupGenerator
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.RoutineExercise
import app.liora.core.model.SetType
import app.liora.server.operations.Desk
import app.liora.server.operations.supersetLabel
import kotlinx.coroutines.flow.first
import kotlin.time.Duration.Companion.minutes

// What the editors start with, as the phone would fill it in.

/** A workout to fill in: an empty one, or as starting the routine with [routineId] fills it in; null without that. */
internal suspend fun Desk.newWorkoutForWeb(routineId: String?): WorkoutDraft? {
    if (routineId == null) return emptyWorkout(USUAL_MINUTES)
    val routine = routines().firstOrNull { it.id == routineId } ?: return null
    val all = workouts()
    val book = exercises()
    val targets = liora.progression.targets(routine, now)
    val scope = scopeOf(routine)
    val minutes = all.firstOrNull { it.routineId == routineId }?.minutes ?: USUAL_MINUTES
    val empty = emptyWorkout(minutes)
    return WorkoutDraft(
        name = routine.name,
        start = empty.start,
        minutes = minutes,
        routine = routineId,
        exercises =
            routine.exercises.map { exercise ->
                EntryDraft(
                    exerciseId = exercise.exerciseId,
                    name = book.nameOf(exercise.exerciseId),
                    picture = book[exercise.exerciseId]?.tile,
                    tracking = book.trackingOf(exercise.exerciseId),
                    superset = supersetLabel(exercise.supersetGroup),
                    rest = exercise.restSeconds,
                    sets = filledIn(exercise, targets[exercise.id], lastSets(all, exercise.exerciseId, scope)),
                )
            },
    )
}

/** One that ends about now. */
private fun Desk.emptyWorkout(minutes: Long) =
    WorkoutDraft(start = clockTime(now - minutes.minutes), minutes = minutes, exercises = emptyList())

/** The sets with everything the logger's fields hold when the workout starts, hints included. */
private fun filledIn(
    exercise: RoutineExercise,
    progression: ExerciseProgression?,
    last: List<LoggedSet>,
): List<SetDraft> {
    val aims = progression?.target?.sets.orEmpty()
    val planned =
        exercise.sets.mapIndexed { index, set ->
            LoggedSet(
                id = set.id,
                type = set.type,
                weight = aims.getOrNull(index)?.weight ?: set.weight,
                reps = set.reps?.takeUnless { it.isRange }?.min,
                duration = set.duration,
                distanceMeters = set.distanceMeters,
                targetReps = set.reps,
                aimReps = aims.getOrNull(index)?.reps,
            )
        }
    return planned
        .indices
        .fold(planned) { sets, index ->
            val source = SetPlaceholders.sourceFor(sets, index, last)
            sets.toMutableList().apply { set(index, SetPlaceholders.fill(sets[index], source)) }
        }.map { it.newDraft() }
}

/** A set to start from, not one that's there. */
private fun LoggedSet.newDraft() =
    draft().let { SetDraft(null, it.type, it.weight, it.minReps, it.maxReps, it.seconds, it.meters) }

/** What to start from when the exercise with [id] is added to a workout: its last session's sets. */
internal suspend fun Desk.lastSetsForWeb(
    id: String,
    routineId: String?,
): LastSets {
    val scope = routines().firstOrNull { it.id == routineId }?.let { scopeOf(it) }
    return LastSets(lastSets(workouts(), id, scope).map { it.newDraft() })
}

/** A ramp of warm-ups up to [kilograms], as the gym in use can load it. */
internal suspend fun Desk.warmupsForWeb(
    id: String,
    kilograms: Double,
): LastSets? {
    val exercise = exercises()[id] ?: return null
    val ramp = WarmupGenerator.generate(Mass(kilograms), exercise.equipment, liora.gyms.active.first())
    return LastSets(
        ramp.map { SetDraft(type = SetType.Warmup, weight = it.weight.exact(), minReps = it.reps, maxReps = it.reps) },
    )
}

/** The sets of the exercise's last session, warm-ups too, in the routine with [routineId] or else anywhere. */
internal fun lastSets(
    all: List<FinishedWorkout>,
    exerciseId: String,
    routineId: String?,
): List<LoggedSet> {
    val sessions =
        all.asSequence().mapNotNull { workout ->
            workout.exercises
                .filter { it.exerciseId == exerciseId }
                .flatMap { it.sets }
                .filter { it.isCompleted }
                .takeIf { sets -> sets.any { it.isWorkingSet } }
                ?.let { workout.routineId to it }
        }
    val last = sessions.firstOrNull { routineId != null && it.first == routineId } ?: sessions.firstOrNull()
    return last?.second.orEmpty()
}

private const val USUAL_MINUTES = 60L

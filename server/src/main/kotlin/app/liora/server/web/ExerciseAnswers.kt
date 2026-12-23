package app.liora.server.web

import app.liora.core.domain.ExerciseProgress
import app.liora.core.domain.HistoryRecords
import app.liora.core.domain.PersonalRecords
import app.liora.core.domain.RecordType
import app.liora.core.domain.Stalls
import app.liora.core.domain.sessionsByExercise
import app.liora.core.domain.tellingRepMaxes
import app.liora.server.operations.Desk

/** Every exercise there is, but the hidden ones that were never trained. */
internal suspend fun Desk.exercisesForWeb(): List<ExerciseInList> {
    val sessions = sessionsByExercise(workouts())
    return exercises()
        .all
        .filter { !it.settings.archived || it.id in sessions }
        .map { exercise ->
            val done = sessions[exercise.id].orEmpty()
            ExerciseInList(
                id = exercise.id,
                name = exercise.name,
                also = exercise.searchTerms - exercise.name,
                primary = exercise.primaryMuscles.toList(),
                sessions = done.size,
                lastDone = done.lastOrNull()?.let { dayOf(it.startedAt).toString() },
            )
        }
}

/** The exercise with [id]: its curves, records and sessions; null when it isn't there (any more). */
internal suspend fun Desk.exerciseForWeb(id: String): ExercisePage? {
    val exercise = exercises()[id] ?: return null
    val settings = settings()
    val formula = settings.oneRepMaxFormula
    val tracking = exercise.trackingType
    val workouts = workouts().filter { workout -> workout.exercises.any { it.exerciseId == id } }
    val sessions = sessionsByExercise(workouts)[id].orEmpty()
    val broken = HistoryRecords.of(workouts, formula) { tracking }
    val best = PersonalRecords.compute(tracking, sessions.flatMap { it.sets }, formula).values
    return ExercisePage(
        id = id,
        name = exercise.name,
        tracking = tracking,
        equipment = exercise.equipment,
        primary = exercise.primaryMuscles.toList(),
        secondary = exercise.secondaryMuscles.toList(),
        note = exercise.settings.stickyNote,
        stalledWeeks = Stalls.of(tracking, sessions, now, settings.stallWindow, formula)?.weeks(now),
        metrics =
            ExerciseProgress
                .metricsFor(tracking)
                .map { Curve(it, shown(ExerciseProgress.series(tracking, sessions, it, formula))) }
                .filter { it.points.isNotEmpty() },
        records =
            best
                .filter { it.key.type != RecordType.RepMax }
                .sortedBy { it.key.type }
                .map { RecordHeld(it.key.type, it.value.exact(), dayOf(it.achievedAt).toString()) },
        repMaxes =
            best.tellingRepMaxes().map {
                RepMax(checkNotNull(it.key.reps), it.value.exact(), dayOf(it.achievedAt).toString())
            },
        sessions =
            sessions.reversed().map { session ->
                Session(
                    workoutId = session.workoutId,
                    workout = session.workoutName,
                    day = dayOf(session.startedAt).toString(),
                    sets = session.sets.map { it.shown() },
                    isRecord = session.sets.any { it.id in broken },
                )
            },
    )
}

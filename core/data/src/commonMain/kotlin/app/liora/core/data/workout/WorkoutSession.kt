package app.liora.core.data.workout

import app.liora.core.database.dao.ExerciseSetRow
import app.liora.core.database.dao.WorkoutDao
import app.liora.core.domain.LastTime
import app.liora.core.model.ActiveWorkout
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.WorkoutExercise
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * A workout open in the logger, with the tools that change it: the one in progress
 * ([ActiveWorkoutRepository]) or a finished one being corrected ([WorkoutHistoryRepository.edit]).
 * Both are logged the same way, and both look back at the sessions before them (see [EarlierSessions]).
 */
interface WorkoutSession {
    /** Last session's completed sets for each exercise of the workout, by exercise id. */
    val previousSets: Flow<Map<String, List<LoggedSet>>>

    /** Every completed set of the workout's exercises from earlier sessions, by exercise id. */
    val exerciseHistory: Flow<Map<String, List<LoggedSet>>>

    val editor: WorkoutEditor

    val sets: SetLogger

    /** Names the workout; blank goes back to the default name. */
    suspend fun rename(name: String)
}

/** Which workout a [WorkoutEditor] or [SetLogger] changes. */
internal sealed interface WorkoutTarget {
    suspend fun rows(workoutDao: WorkoutDao): WorkoutRows?

    /** The workout in progress. */
    data object Active : WorkoutTarget {
        override suspend fun rows(workoutDao: WorkoutDao): WorkoutRows? = workoutDao.activeRows()
    }

    /** A finished workout being corrected. */
    data class Finished(
        val workoutId: String,
    ) : WorkoutTarget {
        override suspend fun rows(workoutDao: WorkoutDao): WorkoutRows? = workoutDao.finishedRows(workoutId)
    }
}

/**
 * What "last time" means, as Settings have it ([LastTime], shared with progression); read each time it's
 * needed, so a change applies right away.
 */
internal typealias LastTimeSetting = suspend () -> LastTime

/** Settings' default: a routine's own last session. */
internal val sameRoutine: LastTimeSetting = { LastTime.SameRoutine }

/** The routine whose sessions "last time" prefers: [routineId], unless Settings say any session. */
internal fun LastTime.routine(routineId: String?): String? = routineId.takeIf { this == LastTime.SameRoutine }

/**
 * What the sessions before a workout depend on: which exercises it has, where "before" ends ([before],
 * an exclusive start time), and the routine whose own last session is "last time" ([routineId]; see
 * [WorkoutDao.lastSessionSets]).
 */
internal data class EarlierSessions(
    val exerciseIds: List<String>,
    val before: Long,
    val routineId: String? = null,
) {
    companion object {
        /** Before the workout in progress comes every finished workout, whatever the clock says. */
        fun ofActive(
            workout: ActiveWorkout,
            lastTime: LastTime,
        ) = EarlierSessions(idsOf(workout.exercises), Long.MAX_VALUE, lastTime.routine(workout.routineId))

        /** Before a finished workout come the ones that started earlier. */
        fun ofFinished(
            workout: FinishedWorkout,
            lastTime: LastTime,
        ) = EarlierSessions(
            idsOf(workout.exercises),
            workout.startedAt.toEpochMilliseconds(),
            lastTime.routine(workout.routineId),
        )

        private fun idsOf(exercises: List<WorkoutExercise>) = exercises.map { it.exerciseId }.distinct().sorted()
    }
}

/** Where the sessions before these rows' workout end; see [EarlierSessions]. */
internal val WorkoutRows.earlierThan: Long
    get() = if (workout.endedAt == null) Long.MAX_VALUE else workout.startedAt

/**
 * Each of [exerciseIds]' sets from its last session before these rows' workout, preferring the routine
 * the workout was started from unless [lastTime] says otherwise: what an empty set is filled from, and
 * how many sets an exercise added to it starts with.
 */
internal suspend fun WorkoutDao.lastSessionSets(
    rows: WorkoutRows,
    exerciseIds: List<String>,
    lastTime: LastTime,
): List<ExerciseSetRow> = lastSessionSets(exerciseIds, lastTime.routine(rows.workout.routineId), rows.earlierThan)

/** Sets from [query] by exercise id, re-queried as the workout's exercises come and go or it moves in time. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<EarlierSessions?>.sets(
    query: (EarlierSessions) -> Flow<List<ExerciseSetRow>>,
): Flow<Map<String, List<LoggedSet>>> =
    distinctUntilChanged()
        .flatMapLatest { earlier ->
            if (earlier == null || earlier.exerciseIds.isEmpty()) {
                flowOf(emptyMap())
            } else {
                query(earlier).map { rows ->
                    rows.groupBy({ it.exerciseId }, { it.set.toLoggedSet() })
                }
            }
        }.distinctUntilChanged()

/** "Last time" for every exercise of the workout; see [WorkoutDao.lastSessionSets]. */
internal fun Flow<EarlierSessions?>.lastSessionSets(workoutDao: WorkoutDao) =
    sets { workoutDao.observeLastSessionSets(it.exerciseIds, it.routineId, it.before) }

/** Every earlier set of the workout's exercises, in any routine or none: what records measure against. */
internal fun Flow<EarlierSessions?>.historySets(workoutDao: WorkoutDao) =
    sets { workoutDao.observeHistorySets(it.exerciseIds, it.before) }

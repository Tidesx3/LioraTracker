package app.liora.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Upsert
import app.liora.core.database.model.WorkoutEntity
import app.liora.core.database.model.WorkoutExerciseEntity
import app.liora.core.database.model.WorkoutSetEntity
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_WORKOUT =
    "SELECT * FROM workout WHERE ended_at IS NULL AND deleted_at IS NULL ORDER BY started_at DESC LIMIT 1"

private const val EXERCISES_OF_WORKOUT =
    "SELECT * FROM workout_exercise WHERE workout_id = :workoutId AND deleted_at IS NULL ORDER BY position"

private const val SETS_OF_WORKOUT =
    """
    SELECT s.* FROM workout_set s JOIN workout_exercise we ON we.id = s.workout_exercise_id
    WHERE we.workout_id = :workoutId AND s.deleted_at IS NULL AND we.deleted_at IS NULL
    ORDER BY s.position
    """

/**
 * The completed sets of each exercise's most recent finished session that started before `:before`:
 * the "previous" column and the values a set logs when ticked without typing. With a `:routineId`, the
 * last session in that routine comes first, so an exercise in two routines (heavy and light bench) keeps
 * each one's numbers apart; only an exercise the routine has never had falls back to its last session
 * anywhere.
 */
private const val LAST_SESSION_SETS =
    """
    SELECT we.exercise_id AS exercise_id, s.* FROM workout_set s
    JOIN workout_exercise we ON we.id = s.workout_exercise_id
    JOIN workout w ON w.id = we.workout_id
    WHERE we.exercise_id IN (:exerciseIds)
      AND s.completed_at IS NOT NULL AND s.deleted_at IS NULL AND we.deleted_at IS NULL
      AND w.ended_at IS NOT NULL AND w.deleted_at IS NULL
      AND w.id = (
        SELECT w2.id FROM workout w2
        JOIN workout_exercise we2 ON we2.workout_id = w2.id
        JOIN workout_set s2 ON s2.workout_exercise_id = we2.id
        WHERE we2.exercise_id = we.exercise_id
          AND s2.completed_at IS NOT NULL AND s2.deleted_at IS NULL AND we2.deleted_at IS NULL
          AND w2.ended_at IS NOT NULL AND w2.deleted_at IS NULL AND w2.started_at < :before
        ORDER BY CASE WHEN w2.routine_id = :routineId THEN 0 ELSE 1 END, w2.started_at DESC LIMIT 1
      )
    ORDER BY we.position, s.position
    """

/**
 * Every completed set of these exercises in finished workouts that started before `:before`: the
 * history personal records are measured against.
 */
private const val HISTORY_SETS =
    """
    SELECT we.exercise_id AS exercise_id, s.* FROM workout_set s
    JOIN workout_exercise we ON we.id = s.workout_exercise_id
    JOIN workout w ON w.id = we.workout_id
    WHERE we.exercise_id IN (:exerciseIds)
      AND s.completed_at IS NOT NULL AND s.deleted_at IS NULL AND we.deleted_at IS NULL
      AND w.ended_at IS NOT NULL AND w.deleted_at IS NULL AND w.started_at < :before
    """

/** One exercise's completed sets in finished workouts, with the workout each belongs to, oldest first. */
private const val SESSIONS_OF_EXERCISE =
    """
    SELECT w.id AS session_workout_id, w.name AS session_workout_name, w.started_at AS session_started_at, s.*
    FROM workout_set s
    JOIN workout_exercise we ON we.id = s.workout_exercise_id
    JOIN workout w ON w.id = we.workout_id
    WHERE we.exercise_id = :exerciseId
      AND s.completed_at IS NOT NULL AND s.deleted_at IS NULL AND we.deleted_at IS NULL
      AND w.ended_at IS NOT NULL AND w.deleted_at IS NULL
    ORDER BY w.started_at, we.position, s.position
    """

/**
 * One exercise's completed sets in its latest `:sessions` finished workouts that started before `:before`,
 * newest first; with a `:routineId`, only workouts started from that routine. What progression goes on.
 */
private const val RECENT_SESSIONS_OF_EXERCISE =
    """
    SELECT w.id AS session_workout_id, w.name AS session_workout_name, w.started_at AS session_started_at, s.*
    FROM workout_set s
    JOIN workout_exercise we ON we.id = s.workout_exercise_id
    JOIN workout w ON w.id = we.workout_id
    WHERE we.exercise_id = :exerciseId
      AND s.completed_at IS NOT NULL AND s.deleted_at IS NULL AND we.deleted_at IS NULL
      AND w.id IN (
        SELECT w2.id FROM workout w2
        JOIN workout_exercise we2 ON we2.workout_id = w2.id
        JOIN workout_set s2 ON s2.workout_exercise_id = we2.id
        WHERE we2.exercise_id = :exerciseId
          AND s2.completed_at IS NOT NULL AND s2.deleted_at IS NULL AND we2.deleted_at IS NULL
          AND w2.ended_at IS NOT NULL AND w2.deleted_at IS NULL AND w2.started_at < :before
          AND (:routineId IS NULL OR w2.routine_id = :routineId)
        GROUP BY w2.id
        ORDER BY w2.started_at DESC LIMIT :sessions
      )
    ORDER BY w.started_at DESC, we.position, s.position
    """

/**
 * The heaviest working set (no warm-ups) of an exercise in finished workouts that started from `:since`
 * up to `:before`, in kilograms: what the safety bound measures a target against.
 */
private const val HEAVIEST_SINCE =
    """
    SELECT MAX(s.weight_kg) FROM workout_set s
    JOIN workout_exercise we ON we.id = s.workout_exercise_id
    JOIN workout w ON w.id = we.workout_id
    WHERE we.exercise_id = :exerciseId AND s.set_type != 'warmup'
      AND s.completed_at IS NOT NULL AND s.deleted_at IS NULL AND we.deleted_at IS NULL
      AND w.ended_at IS NOT NULL AND w.deleted_at IS NULL AND w.started_at >= :since AND w.started_at < :before
    """

/** History: every finished workout, newest first. */
private const val FINISHED_WORKOUTS =
    "SELECT * FROM workout WHERE ended_at IS NOT NULL AND deleted_at IS NULL ORDER BY started_at DESC"

private const val EXERCISES_OF_FINISHED =
    """
    SELECT we.* FROM workout_exercise we JOIN workout w ON w.id = we.workout_id
    WHERE w.ended_at IS NOT NULL AND w.deleted_at IS NULL AND we.deleted_at IS NULL
    """

private const val SETS_OF_FINISHED =
    """
    SELECT s.* FROM workout_set s
    JOIN workout_exercise we ON we.id = s.workout_exercise_id
    JOIN workout w ON w.id = we.workout_id
    WHERE w.ended_at IS NOT NULL AND w.deleted_at IS NULL AND we.deleted_at IS NULL AND s.deleted_at IS NULL
    """

/** A set together with the exercise it was logged for. */
data class ExerciseSetRow(
    @ColumnInfo(name = "exercise_id") val exerciseId: String,
    @Embedded val set: WorkoutSetEntity,
)

/** A set together with the finished workout it was done in. */
data class SessionSetRow(
    @ColumnInfo(name = "session_workout_id") val workoutId: String,
    @ColumnInfo(name = "session_workout_name") val workoutName: String?,
    @ColumnInfo(name = "session_started_at") val startedAt: Long,
    @Embedded val set: WorkoutSetEntity,
)

@Dao
interface WorkoutDao {
    @Query(ACTIVE_WORKOUT)
    fun observeActive(): Flow<WorkoutEntity?>

    @Query(ACTIVE_WORKOUT)
    suspend fun getActive(): WorkoutEntity?

    @Query("SELECT * FROM workout WHERE id = :id")
    suspend fun get(id: String): WorkoutEntity?

    @Query("SELECT * FROM workout WHERE id = :id")
    fun observe(id: String): Flow<WorkoutEntity?>

    @Query(EXERCISES_OF_WORKOUT)
    fun observeExercises(workoutId: String): Flow<List<WorkoutExerciseEntity>>

    @Query(EXERCISES_OF_WORKOUT)
    suspend fun exercisesOf(workoutId: String): List<WorkoutExerciseEntity>

    @Query(SETS_OF_WORKOUT)
    fun observeSets(workoutId: String): Flow<List<WorkoutSetEntity>>

    @Query(SETS_OF_WORKOUT)
    suspend fun setsOf(workoutId: String): List<WorkoutSetEntity>

    @Query(LAST_SESSION_SETS)
    fun observeLastSessionSets(
        exerciseIds: List<String>,
        routineId: String?,
        before: Long,
    ): Flow<List<ExerciseSetRow>>

    @Query(LAST_SESSION_SETS)
    suspend fun lastSessionSets(
        exerciseIds: List<String>,
        routineId: String?,
        before: Long,
    ): List<ExerciseSetRow>

    @Query(HISTORY_SETS)
    fun observeHistorySets(
        exerciseIds: List<String>,
        before: Long,
    ): Flow<List<ExerciseSetRow>>

    @Query(SESSIONS_OF_EXERCISE)
    fun observeSessionSets(exerciseId: String): Flow<List<SessionSetRow>>

    @Query(RECENT_SESSIONS_OF_EXERCISE)
    suspend fun recentSessionSets(
        exerciseId: String,
        routineId: String?,
        before: Long,
        sessions: Int,
    ): List<SessionSetRow>

    @Query(HEAVIEST_SINCE)
    suspend fun heaviestKg(
        exerciseId: String,
        since: Long,
        before: Long,
    ): Double?

    @Query(FINISHED_WORKOUTS)
    fun observeFinished(): Flow<List<WorkoutEntity>>

    /** When each finished workout started: how an import knows the workouts that are here already. */
    @Query("SELECT started_at FROM workout WHERE ended_at IS NOT NULL AND deleted_at IS NULL")
    suspend fun finishedStarts(): List<Long>

    /** Every finished workout, deleted ones too. */
    @Query("SELECT * FROM workout WHERE ended_at IS NOT NULL")
    suspend fun finishedWithDeleted(): List<WorkoutEntity>

    @Query(EXERCISES_OF_FINISHED)
    fun observeFinishedExercises(): Flow<List<WorkoutExerciseEntity>>

    @Query(SETS_OF_FINISHED)
    fun observeFinishedSets(): Flow<List<WorkoutSetEntity>>

    @Upsert
    suspend fun upsert(workout: WorkoutEntity)

    @Upsert
    suspend fun upsertExercise(exercise: WorkoutExerciseEntity)

    @Upsert
    suspend fun upsertExercises(exercises: List<WorkoutExerciseEntity>)

    @Upsert
    suspend fun upsertSet(set: WorkoutSetEntity)

    @Upsert
    suspend fun upsertSets(sets: List<WorkoutSetEntity>)
}

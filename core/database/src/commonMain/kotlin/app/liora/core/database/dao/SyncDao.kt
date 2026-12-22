package app.liora.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * What's waiting to go to a store, and marking rows the store has. `store` is its bit in `dirty` (see
 * `SyncStore.bit`). Marking a row only counts while it still has the `hlc` the store has it with: a row changed
 * during a push stays dirty for the next.
 */
@Dao
@Suppress("TooManyFunctions") // one per synced table
interface SyncDao {
    /**
     * How many rows the next push to a store would send: what it hasn't got yet, deletions included. Built-in
     * exercises never go, and neither does the workout in progress (or one discarded) until it's finished.
     */
    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM exercise WHERE (dirty & :store) != 0 AND is_custom = 1) +
            (SELECT COUNT(*) FROM exercise_settings WHERE (dirty & :store) != 0) +
            (SELECT COUNT(*) FROM routine_folder WHERE (dirty & :store) != 0) +
            (SELECT COUNT(*) FROM routine WHERE (dirty & :store) != 0) +
            (SELECT COUNT(*) FROM routine_exercise WHERE (dirty & :store) != 0) +
            (SELECT COUNT(*) FROM routine_set WHERE (dirty & :store) != 0) +
            (SELECT COUNT(*) FROM workout WHERE (dirty & :store) != 0 AND ended_at IS NOT NULL) +
            (SELECT COUNT(*) FROM workout_exercise e JOIN workout w ON w.id = e.workout_id
                WHERE (e.dirty & :store) != 0 AND w.ended_at IS NOT NULL) +
            (SELECT COUNT(*) FROM workout_set s JOIN workout_exercise e ON e.id = s.workout_exercise_id
                JOIN workout w ON w.id = e.workout_id WHERE (s.dirty & :store) != 0 AND w.ended_at IS NOT NULL) +
            (SELECT COUNT(*) FROM measurement WHERE (dirty & :store) != 0) +
            (SELECT COUNT(*) FROM progress_photo WHERE (dirty & :store) != 0) +
            (SELECT COUNT(*) FROM gym_profile WHERE (dirty & :store) != 0) +
            (SELECT COUNT(*) FROM preference WHERE (dirty & :store) != 0)
        """,
    )
    fun observePending(store: Int): Flow<Int>

    @Query("UPDATE exercise SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedExercise(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE exercise_settings SET dirty = dirty & ~:store WHERE exercise_id = :exerciseId AND hlc = :hlc")
    suspend fun storedExerciseSettings(
        exerciseId: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE routine_folder SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedRoutineFolder(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE routine SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedRoutine(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE routine_exercise SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedRoutineExercise(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE routine_set SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedRoutineSet(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE workout SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedWorkout(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE workout_exercise SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedWorkoutExercise(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE workout_set SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedWorkoutSet(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE measurement SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedMeasurement(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE progress_photo SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedProgressPhoto(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE gym_profile SET dirty = dirty & ~:store WHERE id = :id AND hlc = :hlc")
    suspend fun storedGymProfile(
        id: String,
        hlc: String,
        store: Int,
    )

    @Query("UPDATE preference SET dirty = dirty & ~:store WHERE `key` = :key AND hlc = :hlc")
    suspend fun storedPreference(
        key: String,
        hlc: String,
        store: Int,
    )
}

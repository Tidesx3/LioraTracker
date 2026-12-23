package app.liora.core.database.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.liora.core.model.SetType

// No foreign-key constraints on synced tables: during a sync, children can arrive before their
// parents. Repositories keep references consistent and cascade tombstones.

@Entity(tableName = "routine_folder")
data class RoutineFolderEntity(
    @PrimaryKey override val id: String,
    val name: String,
    val position: Int,
    /** Its routines take turns in their order (schema v4, used from Phase 4b). */
    @ColumnInfo(defaultValue = "0") val rotation: Boolean = false,
    @Embedded override val sync: SyncMetadata,
) : SyncedRow

@Entity(tableName = "routine", indices = [Index("folder_id")])
data class RoutineEntity(
    @PrimaryKey override val id: String,
    @ColumnInfo(name = "folder_id") val folderId: String?,
    val name: String,
    val notes: String?,
    val position: Int,
    @Embedded override val sync: SyncMetadata,
) : SyncedRow

@Entity(tableName = "routine_exercise", indices = [Index("routine_id"), Index("exercise_id")])
data class RoutineExerciseEntity(
    @PrimaryKey override val id: String,
    @ColumnInfo(name = "routine_id") val routineId: String,
    @ColumnInfo(name = "exercise_id") val exerciseId: String,
    val position: Int,
    @ColumnInfo(name = "superset_group") val supersetGroup: Int?,
    @ColumnInfo(name = "rest_sec") val restSeconds: Int?,
    /** A note from before exercises had one of their own. Nothing is written here any more: see [note]. */
    val notes: String? = null,
    /**
     * The routine's note on the exercise, empty without one (schema v5). Not in [notes], which versions up to
     * 0.5.0 clear at every start, moving what they find to the exercise's own note.
     */
    @ColumnInfo(defaultValue = "") val note: String = "",
    /** How its targets move on, by `ProgressionRule.key`; null repeats last time (schema v4). */
    val progression: String? = null,
    @Embedded override val sync: SyncMetadata,
) : SyncedRow

@Entity(tableName = "routine_set", indices = [Index("routine_exercise_id")])
data class RoutineSetEntity(
    @PrimaryKey override val id: String,
    @ColumnInfo(name = "routine_exercise_id") val routineExerciseId: String,
    val position: Int,
    @ColumnInfo(name = "set_type") val setType: SetType,
    @ColumnInfo(name = "target_weight_kg") val targetWeightKg: Double?,
    @ColumnInfo(name = "target_reps_min") val targetRepsMin: Int?,
    @ColumnInfo(name = "target_reps_max") val targetRepsMax: Int?,
    @ColumnInfo(name = "target_duration_sec") val targetDurationSeconds: Int?,
    @ColumnInfo(name = "target_distance_m") val targetDistanceMeters: Double?,
    @ColumnInfo(name = "target_rpe") val targetRpe: Double?,
    @Embedded override val sync: SyncMetadata,
) : SyncedRow

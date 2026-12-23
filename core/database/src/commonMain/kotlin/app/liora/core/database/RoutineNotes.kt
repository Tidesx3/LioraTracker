package app.liora.core.database

import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Gives every routine the notes its exercises showed until now. They had one each, shared by all routines, and
 * nothing says which it was written for, so each gets it and can lose it on its own from then on.
 *
 * It's still the same version of the row, read by newer rules: every device works out the same, and the rows go to
 * the stores (a bit each, 3 is both there were) for those that upgrade later.
 */
internal class RoutineNotes : AutoMigrationSpec {
    override fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            UPDATE routine_exercise SET
                note = COALESCE(
                    NULLIF(TRIM(notes), ''),
                    (SELECT TRIM(sticky_note) FROM exercise_settings
                        WHERE exercise_settings.exercise_id = routine_exercise.exercise_id
                            AND exercise_settings.deleted_at IS NULL),
                    ''
                ),
                dirty = 3
            """.trimIndent(),
        )
    }
}

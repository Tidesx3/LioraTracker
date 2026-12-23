package app.liora.core.data.exercise

import app.liora.core.data.sync.SyncStamper
import app.liora.core.database.TransactionRunner
import app.liora.core.database.dao.ExerciseDao

/**
 * Moves the notes custom exercises used to keep themselves onto the exercise's own note
 * (`exercise_settings.sticky_note`), where every exercise has it now. A note there already stays first, and a
 * different one follows on a line of its own, so nothing is lost.
 *
 * The old place is cleared as its note moves, so a second run finds nothing. It runs at every start, which also
 * picks up notes from an older backup restored since.
 */
class LegacyNotes(
    private val exerciseDao: ExerciseDao,
    private val transactions: TransactionRunner,
    private val stamper: SyncStamper,
) {
    suspend fun move() =
        transactions.inTransaction {
            val custom = exerciseDao.customWithNotes()
            if (custom.isEmpty()) return@inTransaction
            custom.forEach { exercise ->
                val current = exerciseDao.getSettings(exercise.id)?.takeIf { it.sync.deletedAt == null }?.stickyNote
                val merged =
                    listOfNotNull(current, exercise.notes?.trim())
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString("\n")
                if (merged.isNotEmpty() && merged != current) {
                    editSettings(exerciseDao, stamper, exercise.id) { copy(stickyNote = merged) }
                }
            }
            exerciseDao.upsertExercises(custom.map { it.copy(notes = null, sync = stamper.touch(it.sync)) })
        }
}

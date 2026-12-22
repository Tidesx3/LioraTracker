package app.liora.core.data.sync

import app.liora.core.database.model.SyncMetadata
import app.liora.core.database.model.SyncedRow

/** Placeholder until [stamped] assigns the real stamp. */
internal val NO_SYNC = SyncMetadata(createdAt = 0, hlc = "")

/**
 * The writes that turn the [stored] rows into [rows]: new rows get a fresh sync stamp, changed ones
 * a touched stamp, and stored rows missing from [rows] become tombstones. Unchanged rows are left
 * out, so they are neither rewritten nor synced again.
 */
internal suspend inline fun <E : SyncedRow> stamped(
    stamper: SyncStamper,
    rows: List<E>,
    stored: List<E>,
    withSync: (E, SyncMetadata) -> E,
): List<E> {
    val storedById = stored.associateBy { it.id }
    val keptIds = rows.map { it.id }.toSet()
    val upserts =
        rows.mapNotNull { row ->
            val previous = storedById[row.id]
            when {
                previous == null -> withSync(row, stamper.newRow())
                withSync(row, previous.sync) == previous -> null
                else -> withSync(row, stamper.touch(previous.sync))
            }
        }
    val tombstones = stored.filter { it.id !in keptIds }.map { withSync(it, stamper.tombstone(it.sync)) }
    return upserts + tombstones
}

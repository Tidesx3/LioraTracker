package app.liora.core.database.model

import androidx.room.ColumnInfo
import app.liora.core.model.SyncStore

/**
 * Columns every synced row carries. Rows are never hard-deleted: [deletedAt] marks a tombstone so the
 * deletion itself can sync. [hlc] orders concurrent edits (last writer wins); [dirty] says which stores
 * don't have this version of the row yet, a [bit] each: [EVERY_STORE] after a change, [NO_STORE] once they all
 * have it.
 */
data class SyncMetadata(
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "hlc") val hlc: String,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    @ColumnInfo(name = "dirty") val dirty: Int = EVERY_STORE,
)

/** This store's bit in [SyncMetadata.dirty]. They're in every device's database, so they never change. */
val SyncStore.bit: Int
    get() =
        when (this) {
            // The first store there was: its bit is the 1 that used to mean "changed since the last push".
            SyncStore.GoogleDrive -> 1

            SyncStore.HomeServer -> 2
        }

/** [SyncMetadata.dirty] of a row no store has yet. */
val EVERY_STORE: Int = SyncStore.entries.fold(0) { bits, store -> bits or store.bit }

/** [SyncMetadata.dirty] of a row every store has, or that never syncs. */
const val NO_STORE = 0

/** A row that syncs, whatever its key. */
interface Syncable {
    val sync: SyncMetadata
}

/** A synced row with its own id, so repositories can diff and stamp rows generically. */
interface SyncedRow : Syncable {
    val id: String
}

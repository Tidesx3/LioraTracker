package app.liora.core.data.backup

import app.liora.core.data.sync.key
import app.liora.core.database.TransactionRunner
import app.liora.core.database.dao.LocalMetaDao
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.domain.copiesToKeep
import app.liora.core.model.SyncStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** How much a copy holds. */
data class CopyCounts(
    val workouts: Int = 0,
    val routines: Int = 0,
    val customExercises: Int = 0,
    val measurements: Int = 0,
    val photos: Int = 0,
)

/** A copy of everything on one day, as its store lists it. [fingerprint] tells whether anything changed since. */
data class DatedCopy(
    val id: String,
    val madeAt: Instant,
    val fingerprint: String,
    val counts: CopyCounts,
)

/**
 * Where a store keeps dated copies: beside what devices sync, which follows every change, the bad ones too. A
 * copy is a [Backup] with deletions, in the bytes sync batches have; photos are named in it, their images are
 * the store's own.
 */
interface CopyStore {
    suspend fun copies(): List<DatedCopy>

    /** What's in the copy called [id]; null when it's gone. */
    suspend fun read(id: String): ByteArray?

    suspend fun add(
        madeAt: Instant,
        fingerprint: String,
        counts: CopyCounts,
        content: ByteArray,
    )

    suspend fun delete(id: String)
}

/**
 * Makes the dated copies in the stores that leave it to the devices (Google Drive): one with the day's first
 * sync, when something changed since the last, whichever device made that. Older ones are thinned out (see
 * [copiesToKeep]).
 */
internal class DatedCopies(
    private val tables: SyncedTables,
    private val meta: LocalMetaDao,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: () -> TimeZone = TimeZone.Companion::currentSystemDefault,
) {
    // The periodic sync and one asked for can run at once, and one copy a day is enough.
    private val mutex = Mutex()

    /** Makes today's copy in [store], unless there is one already or nothing changed. */
    suspend fun makeIfDue(
        store: SyncStore,
        copies: CopyStore,
    ) = mutex.withLock {
        val zone = zone()
        val now = clock.now()
        val today = now.toLocalDateTime(zone).date
        if (meta.get(store.key(LOOKED_ON)) == today.toString()) return@withLock
        val newest = copies.copies().maxByOrNull { it.madeAt }
        if (newest == null || newest.madeAt.toLocalDateTime(zone).date != today) {
            val everything = transactions.inTransaction { tables.everything(now.toEpochMilliseconds()) }.backup
            val fingerprint = everything.fingerprint()
            // A phone with nothing on it has nothing to keep.
            if (everything.hlcs().any() && fingerprint != newest?.fingerprint) {
                val content =
                    withContext(Dispatchers.Default) { BackupJson.encodeCompact(everything).encodeToByteArray() }
                copies.add(now, fingerprint, everything.counts(), content)
                // Only now that the new one is there.
                val all = copies.copies()
                val kept = copiesToKeep(all, zone) { it.madeAt }.map { it.id }.toSet()
                all.filter { it.id !in kept }.forEach { copies.delete(it.id) }
            }
        }
        meta.put(LocalMetaEntity(store.key(LOOKED_ON), today.toString()))
    }

    /** Looks again with the next sync, for a store that's another account's now. */
    suspend fun startOver(store: SyncStore) = meta.delete(store.key(LOOKED_ON))

    private companion object {
        /** Kept in local_meta for each store: the day a copy was last made or found not to be needed. */
        const val LOOKED_ON = "copy_day"
    }
}

/** Every row, deletions too, photos named as the stores know their images. */
internal suspend fun SyncedTables.everything(madeAt: Long): Snapshot =
    snapshot(RowSelection.All, madeAt, imageName = { photoId -> photoId })

/**
 * Tells whether two copies hold the same versions of the same rows, on whichever device they were made: an
 * FNV-1a hash of every row's HLC, in order.
 */
internal fun Backup.fingerprint(): String {
    var hash = FNV_OFFSET
    for (hlc in hlcs().sorted()) {
        for (char in hlc) hash = (hash xor char.code.toULong()) * FNV_PRIME
        hash = (hash xor '\n'.code.toULong()) * FNV_PRIME
    }
    return hash.toString(HEX)
}

private const val FNV_OFFSET = 0xcbf29ce484222325uL
private const val FNV_PRIME = 0x100000001b3uL
private const val HEX = 16

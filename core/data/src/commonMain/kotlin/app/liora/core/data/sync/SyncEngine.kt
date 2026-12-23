package app.liora.core.data.sync

import app.liora.core.data.backup.Backup
import app.liora.core.data.backup.BackupJson
import app.liora.core.data.backup.NewerBackupException
import app.liora.core.data.backup.RowSelection
import app.liora.core.data.backup.SyncedTables
import app.liora.core.data.backup.hlcs
import app.liora.core.data.body.PhotoStorage
import app.liora.core.database.TransactionRunner
import app.liora.core.database.dao.LocalMetaDao
import app.liora.core.database.dao.SyncDao
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.database.model.bit
import app.liora.core.model.SyncStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Instant

/** What a sync did: rows merged from other devices, and rows pushed from this one. */
data class SyncResult(
    val pulled: Int,
    val pushed: Int,
)

/**
 * Keeps this device in step with each [SyncStore]. A sync pulls what other devices left there and merges it
 * row by row, the newer version of each row winning by HLC, then pushes what the store hasn't got as one batch.
 * Batches are in the backup format ([BackupJson]): the rows to send, each nested under its parents, deletions
 * included. The workout in progress stays here until it's finished.
 *
 * Every store has its own cursor and its own bit in each row's `dirty`, so they don't depend on each other, and
 * what's pulled from one is pushed to the others.
 */
class SyncEngine internal constructor(
    private val tables: SyncedTables,
    private val syncDao: SyncDao,
    private val meta: LocalMetaDao,
    private val device: DeviceIdentity,
    private val photoStorage: PhotoStorage,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    /** When the last sync with [store] finished, if one has. */
    fun lastSynced(store: SyncStore): Flow<Instant?> =
        meta.observe(store.key(LAST_SYNC)).map { it?.toLongOrNull()?.let(Instant::fromEpochMilliseconds) }

    /**
     * Pulls from [store] through [backend], then pushes, one sync at a time whatever the store. Throws
     * [NewerBackupException] when another device runs a newer Liora whose batches this one can't read, and
     * whatever [backend] throws when the store can't be reached. Nothing is lost either way: the next sync
     * picks up where this one stopped.
     */
    suspend fun sync(
        store: SyncStore,
        backend: SyncBackend,
    ): SyncResult =
        mutex.withLock {
            val deviceId = device.deviceId()
            val pulled = pull(store, backend, deviceId)
            val pushed = push(store, backend, deviceId)
            meta.put(LocalMetaEntity(store.key(LAST_SYNC), clock.now().toEpochMilliseconds().toString()))
            SyncResult(pulled, pushed)
        }

    /**
     * Makes the next sync with [store] start over, when it has nothing from this device yet: it pulls all
     * there is and pushes everything here, deletions too.
     */
    suspend fun startOver(store: SyncStore) =
        mutex.withLock {
            meta.delete(store.key(CURSOR))
            meta.put(LocalMetaEntity(store.key(PUSH_EVERYTHING), true.toString()))
        }

    private suspend fun pull(
        store: SyncStore,
        backend: SyncBackend,
        deviceId: String,
    ): Int {
        // After learning a new field, once from the start: what an older version read left it out.
        val cursor = meta.get(store.key(CURSOR)).takeIf { meta.get(store.key(READS)) == FIELDS.toString() }
        val pulled = backend.pull(deviceId, cursor)
        val batches =
            withContext(Dispatchers.Default) { pulled.batches.map { BackupJson.decode(it.decodeToString()) } }
        // Images first, so a photo never points at a file that isn't there yet.
        val wanted = buildMap { batches.forEach { putAll(tables.imagesWanted(it)) } }
        val images = mutableMapOf<String, String>()
        for ((name, id) in wanted) {
            backend.getBlob(name)?.let { bytes -> photoStorage.restore(id, bytes)?.let { images[id] = it } }
        }
        val merged =
            transactions.inTransaction {
                batches
                    .map { batch ->
                        // The store has all of these, also those another device got to first and that were here.
                        tables.merge(batch, images).also { markStored(store, batch) }
                    }.also {
                        pulled.cursor?.let { next -> meta.put(LocalMetaEntity(store.key(CURSOR), next)) }
                        meta.put(LocalMetaEntity(store.key(READS), FIELDS.toString()))
                    }
            }
        merged.flatMap { it.deletedImages }.forEach { photoStorage.delete(it) }
        return merged.sumOf { it.written }
    }

    private suspend fun push(
        store: SyncStore,
        backend: SyncBackend,
        deviceId: String,
    ): Int {
        val everything = meta.get(store.key(PUSH_EVERYTHING)) != null
        val selection = if (everything) RowSelection.All else RowSelection.UnsentTo(store)
        val snapshot =
            transactions.inTransaction {
                tables.snapshot(selection, clock.now().toEpochMilliseconds(), imageName = { photoId -> photoId })
            }
        val batch = snapshot.backup
        val rows = batch.hlcs().count()
        if (rows > 0) {
            // Images first, so whoever pulls a photo finds its image.
            for ((name, path) in snapshot.images) photoStorage.read(path)?.let { backend.putBlob(name, it) }
            backend.push(deviceId, encode(batch))
        }
        transactions.inTransaction {
            markStored(store, batch)
            meta.delete(store.key(PUSH_EVERYTHING))
        }
        if (backend.wantsSnapshot(deviceId)) {
            // Every image is in the store already: each went with the batch that first held its photo.
            val whole =
                transactions.inTransaction {
                    tables.snapshot(RowSelection.All, clock.now().toEpochMilliseconds(), imageName = { it })
                }
            backend.putSnapshot(deviceId, encode(whole.backup))
        }
        return rows
    }

    private suspend fun encode(batch: Backup): ByteArray =
        withContext(Dispatchers.Default) { BackupJson.encodeCompact(batch).encodeToByteArray() }

    /** Notes that [store] has the rows in [batch], unless they have changed here since. */
    private suspend fun markStored(
        store: SyncStore,
        batch: Backup,
    ) {
        val bit = store.bit
        batch.exercises.forEach { syncDao.storedExercise(it.id, it.hlc, bit) }
        batch.exerciseSettings.forEach { syncDao.storedExerciseSettings(it.exerciseId, it.hlc, bit) }
        batch.routineFolders.forEach { syncDao.storedRoutineFolder(it.id, it.hlc, bit) }
        batch.routines.forEach { routine ->
            syncDao.storedRoutine(routine.id, routine.hlc, bit)
            routine.exercises.forEach { exercise ->
                syncDao.storedRoutineExercise(exercise.id, exercise.hlc, bit)
                exercise.sets.forEach { syncDao.storedRoutineSet(it.id, it.hlc, bit) }
            }
        }
        batch.workouts.forEach { workout ->
            syncDao.storedWorkout(workout.id, workout.hlc, bit)
            workout.exercises.forEach { exercise ->
                syncDao.storedWorkoutExercise(exercise.id, exercise.hlc, bit)
                exercise.sets.forEach { syncDao.storedWorkoutSet(it.id, it.hlc, bit) }
            }
        }
        batch.measurements.forEach { syncDao.storedMeasurement(it.id, it.hlc, bit) }
        batch.photos.forEach { syncDao.storedProgressPhoto(it.id, it.hlc, bit) }
        batch.gyms.forEach { syncDao.storedGymProfile(it.id, it.hlc, bit) }
        batch.preferences.forEach { syncDao.storedPreference(it.key, it.hlc, bit) }
    }

    private companion object {
        // Kept in local_meta for each store: where to pull from next, a full push asked for, when the last sync
        // ended, and which fields were known by then.
        const val CURSOR = "cursor"
        const val PUSH_EVERYTHING = "push_everything"
        const val LAST_SYNC = "last"
        const val READS = "reads"

        /** Counts up when batches get a field that rows read before may be missing: 2 is a routine's notes (v5). */
        const val FIELDS = 2
    }
}

/** The `local_meta` key of what's kept about syncing with this store under [name]. */
internal fun SyncStore.key(name: String): String =
    when (this) {
        // The first store there was keeps the keys it had.
        SyncStore.GoogleDrive -> "sync_$name"

        SyncStore.HomeServer -> "sync_server_$name"
    }

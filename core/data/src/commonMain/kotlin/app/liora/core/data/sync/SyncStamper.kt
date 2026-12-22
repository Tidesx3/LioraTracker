package app.liora.core.data.sync

import app.liora.core.common.Hlc
import app.liora.core.common.HybridLogicalClock
import app.liora.core.common.IdGenerator
import app.liora.core.database.dao.LocalMetaDao
import app.liora.core.database.model.EVERY_STORE
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.database.model.SyncMetadata
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/** Stamps every local write so it can later sync: HLC for ordering, dirty for the stores that need it. */
class SyncStamper(
    private val hlc: HybridLogicalClock,
    private val clock: Clock,
) {
    fun nowMillis(): Long = clock.now().toEpochMilliseconds()

    suspend fun newRow(): SyncMetadata =
        SyncMetadata(createdAt = nowMillis(), hlc = hlc.now().encoded, dirty = EVERY_STORE)

    suspend fun touch(existing: SyncMetadata): SyncMetadata =
        existing.copy(hlc = hlc.now().encoded, dirty = EVERY_STORE)

    suspend fun tombstone(existing: SyncMetadata): SyncMetadata =
        existing.copy(deletedAt = nowMillis(), hlc = hlc.now().encoded, dirty = EVERY_STORE)

    /** A version newer than any seen, for a row put back to how it was. */
    suspend fun version(): String = hlc.now().encoded

    /**
     * A row from a backup or another device. It keeps the [hlc] it was written with, so it merges like any
     * other version of the row, and the clock moves past it, so edits made here afterwards still win. No
     * store is known to have it: the one it came from, if any, is marked afterwards.
     */
    suspend fun restored(
        createdAt: Long,
        hlc: String,
        deletedAt: Long?,
    ): SyncMetadata {
        this.hlc.receive(Hlc.parse(hlc))
        return SyncMetadata(createdAt = createdAt, hlc = hlc, deletedAt = deletedAt, dirty = EVERY_STORE)
    }
}

/**
 * The `local_meta` key of the newest HLC merged from a backup or another device. The clock starts past
 * it after a restart (see [HybridLogicalClock]).
 */
internal const val NEWEST_MERGED_HLC = "newest_merged_hlc"

/** This installation's stable id, used as the HLC node so concurrent edits from two devices never tie. */
class DeviceIdentity(
    private val meta: LocalMetaDao,
    private val ids: IdGenerator,
) {
    @Volatile
    private var cached: String? = null

    /** The database settles who's first, not a lock: whoever has the database may be asking for the id too. */
    suspend fun deviceId(): String = cached ?: (meta.get(KEY) ?: create()).also { cached = it }

    private suspend fun create(): String {
        meta.putIfAbsent(LocalMetaEntity(KEY, ids.newId()))
        return checkNotNull(meta.get(KEY)) { "No device id" }
    }

    private companion object {
        const val KEY = "device_id"
    }
}

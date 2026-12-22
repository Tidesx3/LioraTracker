package app.liora.server.store

import app.liora.core.common.gunzip
import app.liora.core.common.gzip
import app.liora.core.data.body.ImportedPhoto
import app.liora.core.data.body.PhotoStorage
import app.liora.core.data.body.exifDateTaken
import app.liora.core.data.sync.PulledBatches
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.sync.SyncUnreachableException
import app.liora.core.model.SyncStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import java.io.IOException
import kotlin.io.path.Path
import kotlin.io.path.readBytes

/**
 * The server's own way into its store. It's a device like the phones, with a Liora database of its own that syncs
 * with the store, so what it knows is merged by the same code as everywhere.
 */
class StoreAccess(
    private val batches: BatchStore,
) : SyncStoreAccess {
    override val store = SyncStore.HomeServer

    override fun open(account: String): SyncBackend = StoreBackend(batches)

    override suspend fun forget(account: String) = Unit
}

private class StoreBackend(
    private val store: BatchStore,
) : SyncBackend {
    override suspend fun push(
        deviceId: String,
        batch: ByteArray,
    ) = onDisk { store.add(deviceId, gzip(batch)) }.let {}

    override suspend fun pull(
        deviceId: String,
        cursor: String?,
    ): PulledBatches =
        onDisk {
            val new = store.newFor(deviceId, cursor?.toLongOrNull() ?: 0)
            PulledBatches(
                // One folded into a snapshot meanwhile is part of a later number, which the next sync reads.
                new.numbers.mapNotNull { number -> store.read(number)?.let(::gunzip) },
                new.cursor.toString(),
            )
        }

    override suspend fun putBlob(
        name: String,
        bytes: ByteArray,
    ) = onDisk { store.images.put(name, bytes) }

    override suspend fun getBlob(name: String): ByteArray? = onDisk { store.images.get(name) }

    override suspend fun wantsSnapshot(deviceId: String): Boolean = onDisk { store.wantsSnapshot(deviceId) }

    override suspend fun putSnapshot(
        deviceId: String,
        snapshot: ByteArray,
    ) = onDisk { store.replaceWithSnapshot(deviceId, gzip(snapshot)) }

    private inline fun <T> onDisk(block: () -> T): T =
        try {
            block()
        } catch (e: IOException) {
            throw SyncUnreachableException("The disk failed", e)
        }
}

/**
 * The photos' images for the server's own Liora: the store has them all, so there's no second set. A path is the
 * photo's id. Deleting a photo leaves its image, as in Google Drive: an earlier copy may still go back to it.
 */
class StorePhotos(
    private val store: BatchStore,
    private val zone: () -> TimeZone,
) : PhotoStorage {
    /** Takes in the image file at [source], sized as the phones do it. */
    override suspend fun import(
        source: String,
        id: String,
    ): ImportedPhoto? =
        withContext(Dispatchers.IO) {
            val bytes = Path(source).readBytes()
            val image = scaledJpeg(bytes, LONG_EDGE) ?: return@withContext null
            store.images.put(id, image)
            val exif = Exif.of(bytes)
            ImportedPhoto(path = id, takenAt = exifDateTaken(exif.takenAt, exif.offset, zone()))
        }

    override suspend fun delete(path: String) = Unit

    override suspend fun read(path: String): ByteArray? = store.images.get(path)

    override suspend fun restore(
        id: String,
        bytes: ByteArray,
    ): String {
        // It was just read from there.
        if (store.images.get(id) == null) store.images.put(id, bytes)
        return id
    }

    private companion object {
        /** Sharp on any phone, like the ones added there. */
        const val LONG_EDGE = 2_048
    }
}

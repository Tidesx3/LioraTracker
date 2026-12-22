package app.liora.core.data.backup

import app.liora.core.data.body.PhotoStorage
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncStamper
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.sync.connectedAccount
import app.liora.core.database.TransactionRunner
import app.liora.core.database.dao.LocalMetaDao
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.model.SyncStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Went back at [at], to the copy made at [to]. */
data class WentBack(
    val at: Instant,
    val to: Instant,
)

/** The copy isn't in its store any more: another device thinned it out, or the account changed. */
class CopyGoneException : Exception("The copy is gone")

/** An earlier copy, read and compared with what's here now: what it holds, and what going back to it changes. */
class EarlierCopy internal constructor(
    val madeAt: Instant,
    val counts: CopyCounts,
    /** What happens to each part; empty when everything is as it was. */
    val changes: List<PartChanges>,
    /** It's how things were before going back, and going back to it undoes that. */
    val undoes: Boolean,
    internal val backup: Backup,
    internal val images: ImageSource,
)

/** Hands over the images [wanted], names in the backup to photo ids, as far as it has them. */
internal typealias ImageSource = suspend (
    wanted: Map<String, String>,
    onImage: suspend (photoId: String, bytes: ByteArray) -> Unit,
) -> Unit

/**
 * Going back to how things were. Restoring a backup (see [BackupRepository]) keeps the newer version of
 * everything, so it can't undo a change; this puts back what's in the copy, as a new change that reaches every
 * device, and leaves alone what was made after it (see [goingBack]). It can be undone.
 */
interface CopyRepository {
    /**
     * The dated copies in [store], newest first; none when this device doesn't sync with it. Throws what its
     * [SyncBackend] throws when it can't be reached.
     */
    suspend fun copies(store: SyncStore): List<DatedCopy>

    /**
     * Reads [copy] and compares it with what's here. Throws [CopyGoneException] when it's gone,
     * [InvalidBackupException] when it's damaged, [NewerBackupException] when a newer app made it, and what the
     * [SyncBackend] throws when the store can't be reached.
     */
    suspend fun look(
        store: SyncStore,
        copy: DatedCopy,
    ): EarlierCopy

    /** Compares a backup file, read already, with what's here. */
    suspend fun look(contents: BackupContents): EarlierCopy

    /** The last time this device went back to a copy, while it can still be undone. */
    val wentBack: Flow<WentBack?>

    /** How things were before going back; null when there's nothing to undo. */
    suspend fun lookBefore(): EarlierCopy?

    /**
     * Goes back to [copy], and keeps what that replaces, so it can be undone: both happen or neither does. It
     * finishes even when the screen that asked for it closes. Returns how many photos stayed away because their
     * image is gone. Throws like [look] when images are needed that can't be fetched; nothing has changed then.
     */
    suspend fun goBack(copy: EarlierCopy): Int

    /** Lets go of an undo that's been there long enough. */
    suspend fun forgetOldUndo()
}

@Suppress("LongParameterList") // the store, the files and the database meet here
internal class OfflineCopyRepository(
    stores: List<SyncStoreAccess>,
    private val sync: SyncRepository,
    private val tables: SyncedTables,
    private val files: ExportFiles,
    private val photoStorage: PhotoStorage,
    private val meta: LocalMetaDao,
    private val stamper: SyncStamper,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) : CopyRepository {
    private val stores = stores.associateBy { it.store }

    override suspend fun copies(store: SyncStore): List<DatedCopy> =
        open(store)
            ?.copies
            ?.copies()
            .orEmpty()
            .sortedByDescending { it.madeAt }

    override suspend fun look(
        store: SyncStore,
        copy: DatedCopy,
    ): EarlierCopy {
        val backend = open(store) ?: throw CopyGoneException()
        val content = backend.copies?.read(copy.id) ?: throw CopyGoneException()
        val backup = withContext(Dispatchers.Default) { BackupJson.decode(content.decodeToString()) }
        return compare(backup, undoes = false) { wanted, onImage ->
            for ((name, id) in wanted) backend.getBlob(name)?.let { onImage(id, it) }
        }
    }

    override suspend fun look(contents: BackupContents): EarlierCopy =
        compare(contents.backup, undoes = false) { wanted, onImage ->
            files.readArchive(contents.source, wanted.keys) { file, bytes -> onImage(wanted.getValue(file), bytes) }
        }

    override val wentBack: Flow<WentBack?> = meta.observe(WENT_BACK).map { it?.let(::parseWentBack) }

    override suspend fun lookBefore(): EarlierCopy? {
        val before = meta.get(BEFORE) ?: return null
        val backup = withContext(Dispatchers.Default) { BackupJson.decode(before) }
        // A photo that went came from somewhere: its image is still in a store that had it.
        return compare(backup, undoes = true) { wanted, onImage ->
            val missing = wanted.toMutableMap()
            for (backend in SyncStore.entries.mapNotNull { open(it) }) {
                for ((name, id) in missing.toMap()) {
                    backend.getBlob(name)?.let {
                        onImage(id, it)
                        missing -= name
                    }
                }
            }
        }
    }

    private suspend fun compare(
        backup: Backup,
        undoes: Boolean,
        images: ImageSource,
    ): EarlierCopy {
        val now = everything()
        val changes =
            withContext(Dispatchers.Default) {
                // Photos that never had an image in the copy can't come back.
                val leaveOut =
                    backup
                        .photosToFetch(now)
                        .filter { it.file == null }
                        .map { it.id }
                        .toSet()
                goingBack(now.backup, backup, at = 0, leaveOut) { "" }.changes
            }
        return EarlierCopy(
            madeAt = Instant.fromEpochMilliseconds(backup.exportedAt),
            counts = backup.counts(),
            changes = changes,
            undoes = undoes,
            backup = backup,
            images = images,
        )
    }

    override suspend fun goBack(copy: EarlierCopy): Int =
        withContext(NonCancellable) {
            // Images first, so a photo that comes back never points at a file that isn't there yet.
            val toFetch = copy.backup.photosToFetch(everything())
            val images =
                tables
                    .imagesOf(
                        toFetch.map { it.id },
                    ).filterValues { photoStorage.read(it) != null }
                    .toMutableMap()
            val wanted =
                toFetch.filter { it.id !in images }.mapNotNull { photo -> photo.file?.let { it to photo.id } }.toMap()
            if (wanted.isNotEmpty()) {
                copy.images(wanted) { id, bytes -> photoStorage.restore(id, bytes)?.let { images[id] = it } }
            }
            val missing = toFetch.map { it.id }.toSet() - images.keys

            val merged =
                transactions.inTransaction {
                    val now = clock.now()
                    val back =
                        goingBack(
                            now = tables.everything(now.toEpochMilliseconds()).backup,
                            copy = copy.backup,
                            at = now.toEpochMilliseconds(),
                            leaveOut = missing,
                            version = stamper::version,
                        )
                    if (copy.undoes) {
                        forgetUndo()
                    } else if (back.changes.isNotEmpty()) {
                        meta.put(LocalMetaEntity(BEFORE, BackupJson.encodeCompact(back.before)))
                        meta.put(LocalMetaEntity(WENT_BACK, WentBack(now, copy.madeAt).encoded()))
                    }
                    // With versions of now, these win over what's here, and on every device they sync to.
                    tables.merge(back.rows, images)
                }
            merged.deletedImages.forEach { photoStorage.delete(it) }
            sync.syncNow()
            missing.size
        }

    override suspend fun forgetOldUndo() {
        val wentBack = meta.get(WENT_BACK)?.let(::parseWentBack) ?: return
        if (wentBack.at < clock.now() - UNDO_FOR) transactions.inTransaction { forgetUndo() }
    }

    private suspend fun forgetUndo() {
        meta.delete(BEFORE)
        meta.delete(WENT_BACK)
    }

    private suspend fun everything(): Snapshot =
        transactions.inTransaction { tables.everything(clock.now().toEpochMilliseconds()) }

    /** The way into [store], when this device syncs with it. */
    private suspend fun open(store: SyncStore): SyncBackend? =
        meta.connectedAccount(store)?.let { account -> stores[store]?.open(account) }

    private companion object {
        // Kept in local_meta: when this device went back and to what, and what that replaced, as a backup.
        const val WENT_BACK = "went_back"
        const val BEFORE = "went_back_before"

        /** As long as the copies from before an agent's changes. */
        val UNDO_FOR = 30.days
    }
}

/** The photos this backup has whose image isn't on this device [now]: those that would come back. */
private fun Backup.photosToFetch(now: Snapshot): List<BackupPhoto> {
    val here = now.images.keys
    return photos.filter { it.deletedAt == null && it.id !in here }
}

private fun WentBack.encoded() = "${at.toEpochMilliseconds()} ${to.toEpochMilliseconds()}"

private fun parseWentBack(encoded: String): WentBack? {
    val (at, to) = encoded.split(' ').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 2 } ?: return null
    return WentBack(Instant.fromEpochMilliseconds(at), Instant.fromEpochMilliseconds(to))
}

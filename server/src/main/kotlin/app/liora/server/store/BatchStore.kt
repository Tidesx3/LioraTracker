package app.liora.server.store

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText

/** The batches a device hasn't read, by their numbers, oldest first, and the number to go on from. */
data class NewBatches(
    val numbers: List<Long>,
    val cursor: Long,
)

/**
 * What devices leave for each other, as files in [root]: their batches, numbered in the order they arrive, and the
 * photos' images. It knows nothing of what's in them.
 * - `batches/<number>-<device>-changes.json.gz`: a batch.
 * - `batches/<number>-<device>-snapshot.json.gz`: everything a device had once its batches piled up, in place of
 *   those up to that number. It keeps the last one's number: who has read that far has it all already.
 * - `images/<photo id>`
 * - `id`: what tells this store from one started from nothing, whose numbers begin again.
 */
class BatchStore(
    private val root: Path,
    private val snapshotAfter: Int = SNAPSHOT_AFTER,
) {
    // Numbers are given out and files appear one at a time, so nobody reads past a batch that's still on its way.
    private val mutex = Mutex()
    private val batches = root.resolve("batches")

    /** The photos' images, by their photos' ids. */
    val images = ImageStore(root.resolve("images"))

    val id: String

    init {
        batches.createDirectories()
        batches.listDirectoryEntries("*$UNFINISHED").forEach { it.deleteIfExists() }
        val file = root.resolve("id")
        if (!file.exists()) writeWhole(file) { it.writeText(UUID.randomUUID().toString()) }
        id = file.readText().trim()
    }

    /** Adds [device]'s next batch, gzipped, and returns its number. */
    suspend fun add(
        device: String,
        content: ByteArray,
    ): Long =
        changing {
            val number = (all().maxOfOrNull { it.number } ?: 0) + 1
            writeWhole(file(number, device, CHANGES)) { it.writeBytes(content) }
            number
        }

    /** What other devices than [device] added after [cursor]. */
    suspend fun newFor(
        device: String,
        cursor: Long,
    ): NewBatches =
        changing {
            val all = all()
            NewBatches(
                numbers =
                    all
                        .filter { it.device != device && it.number > cursor }
                        .map { it.number }
                        .distinct()
                        .sorted(),
                cursor = maxOf(cursor, all.maxOfOrNull { it.number } ?: 0),
            )
        }

    /** The gzipped batch or snapshot with this [number]; null when there's none, as once a snapshot replaced it. */
    suspend fun read(number: Long): ByteArray? =
        changing {
            // Should a snapshot and the batch it replaces both be there, the snapshot has more.
            all()
                .filter { it.number == number }
                .maxByOrNull { it.kind == SNAPSHOT }
                ?.path
                ?.readBytes()
        }

    /** Whether [device]'s batches have piled up, so it should hand over everything it has in one. */
    suspend fun wantsSnapshot(device: String): Boolean =
        changing { all().count { it.device == device && it.kind == CHANGES } > snapshotAfter }

    /** Puts everything [device] has, gzipped, in place of its batches so far. */
    suspend fun replaceWithSnapshot(
        device: String,
        content: ByteArray,
    ) = changing {
        val own = all().filter { it.device == device }
        val last = own.maxOfOrNull { it.number } ?: return@changing
        val snapshot = file(last, device, SNAPSHOT)
        writeWhole(snapshot) { it.writeBytes(content) }
        own.filter { it.path != snapshot }.forEach { it.path.deleteIfExists() }
    }

    /** How much room it all takes, in bytes. */
    suspend fun usedBytes(): Long =
        changing { batches.listDirectoryEntries().sumOf { it.fileSize() } } + images.usedBytes()

    private suspend fun <T> changing(block: () -> T): T = withContext(Dispatchers.IO) { mutex.withLock { block() } }

    private fun all(): List<StoredBatch> = batches.listDirectoryEntries().mapNotNull { StoredBatch.of(it) }

    private fun file(
        number: Long,
        device: String,
        kind: String,
    ): Path {
        require(isSafeName(device)) { "Not a device id" }
        return batches.resolve("${number.toString().padStart(DIGITS, '0')}-$device-$kind$ENDING")
    }

    private class StoredBatch(
        val path: Path,
        val number: Long,
        val device: String,
        val kind: String,
    ) {
        companion object {
            private val NAME = Regex("""(\d+)-(.+)-($CHANGES|$SNAPSHOT)\.json\.gz""")

            fun of(path: Path): StoredBatch? =
                NAME.matchEntire(path.name)?.destructured?.let { (number, device, kind) ->
                    StoredBatch(path, number.toLong(), device, kind)
                }
        }
    }

    companion object {
        /** Some weeks of training; a phone that's new then reads one file instead of a hundred. */
        const val SNAPSHOT_AFTER = 100
        private const val CHANGES = "changes"
        private const val SNAPSHOT = "snapshot"
        private const val ENDING = ".json.gz"
        private const val DIGITS = 10
        private val SAFE_NAME = Regex("[A-Za-z0-9_-]{1,64}")

        /** Ids come from outside and become file names: nothing that could lead out of the folder. */
        fun isSafeName(name: String): Boolean = SAFE_NAME.matches(name)
    }
}

package app.liora.sync.gdrive

import app.liora.core.common.gunzip
import app.liora.core.data.backup.CopyCounts
import app.liora.core.data.backup.DatedCopy
import app.liora.core.data.sync.SyncUnreachableException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** The app data folder's layout: each device's batches in order, snapshots in their place, and blobs. */
class DriveSyncBackendTest {
    private val folder = InMemoryFolder()
    private val drive = DriveSyncBackend(folder, snapshotAfter = 3)

    @Test
    fun aDeviceReadsTheOthersBatchesInOrderAndOnlyOnce() =
        runTest {
            drive.push(PHONE, "1".encodeToByteArray())
            drive.push(PHONE, "2".encodeToByteArray())
            drive.push(TABLET, "mine".encodeToByteArray())

            val first = drive.pull(TABLET, cursor = null)
            assertEquals(listOf("1", "2"), first.texts())

            drive.push(PHONE, "3".encodeToByteArray())
            val second = drive.pull(TABLET, first.cursor)
            assertEquals(listOf("3"), second.texts())
            assertEquals(emptyList(), drive.pull(TABLET, second.cursor).texts())
        }

    @Test
    fun batchesAreGzippedAndNamedByDeviceAndNumber() =
        runTest {
            drive.push(PHONE, "{}".encodeToByteArray())
            val file = folder.files.values.single()
            assertEquals("changes-$PHONE-00000001.json.gz", file.name)
            assertEquals(mapOf("kind" to "changes", "device" to PHONE, "seq" to "1"), file.properties)
            assertContentEquals("{}".encodeToByteArray(), gunzip(folder.contents.getValue(file.id)))
        }

    @Test
    fun aSnapshotStandsInForTheBatchesItReplaced() =
        runTest {
            repeat(3) { drive.push(PHONE, "batch ${it + 1}".encodeToByteArray()) }
            val readOne = drive.pull(TABLET, null).cursor.let { cursor -> cursor }
            assertFalse(drive.wantsSnapshot(PHONE))
            drive.push(PHONE, "batch 4".encodeToByteArray())
            assertTrue(drive.wantsSnapshot(PHONE))

            drive.putSnapshot(PHONE, "everything".encodeToByteArray())
            assertEquals(listOf("snapshot-$PHONE-00000004.json.gz"), folder.files.values.map { it.name })
            assertFalse(drive.wantsSnapshot(PHONE))

            // A new device reads the snapshot; one that read up to batch 3 reads it too, for batch 4.
            assertEquals(listOf("everything"), drive.pull(LAPTOP, null).texts())
            assertEquals(listOf("everything"), drive.pull(TABLET, readOne).texts())

            // Batches after the snapshot follow it, numbered on.
            drive.push(PHONE, "batch 5".encodeToByteArray())
            val fresh = drive.pull(LAPTOP, null)
            assertEquals(listOf("everything", "batch 5"), fresh.texts())
            assertEquals(emptyList(), drive.pull(LAPTOP, fresh.cursor).texts())
        }

    @Test
    fun aMissingBatchHoldsBackTheOnesAfterIt() =
        runTest {
            repeat(3) { drive.push(PHONE, "batch ${it + 1}".encodeToByteArray()) }
            folder.files.values
                .single { it.properties["seq"] == "2" }
                .let { folder.delete(it.id) }

            val pulled = drive.pull(TABLET, null)
            assertEquals(listOf("batch 1"), pulled.texts())
            assertEquals("""{"$PHONE":1}""", pulled.cursor)
        }

    @Test
    fun blobsAreStoredByNameAndReplaced() =
        runTest {
            assertNull(drive.getBlob("photo-1"))
            drive.putBlob("photo-1", byteArrayOf(1, 2))
            drive.putBlob("photo-1", byteArrayOf(3))
            drive.putBlob("photo-2", byteArrayOf(4))

            assertContentEquals(byteArrayOf(3), drive.getBlob("photo-1"))
            assertContentEquals(byteArrayOf(4), drive.getBlob("photo-2"))
            assertEquals(2, folder.files.size)
            // Blobs aren't batches.
            assertEquals(emptyList(), drive.pull(TABLET, null).texts())
        }

    @Test
    fun theSpaceTakenIsEveryFileTogether() =
        runTest {
            drive.push(PHONE, "batch".encodeToByteArray())
            drive.putBlob("photo-1", ByteArray(1_000))
            drive.putBlob("photo-1", ByteArray(2_500))

            assertEquals(folder.contents.values.sumOf { it.size.toLong() }, drive.usedBytes())
            assertTrue(drive.usedBytes() > 2_500)
        }

    @Test
    fun datedCopiesSayWhatsInThemAndLeaveSyncingAlone() =
        runTest {
            val copies = drive.copies
            val at = Instant.parse("2026-12-22T07:15:00.250Z")
            val counts = CopyCounts(workouts = 214, routines = 12, customExercises = 3, measurements = 90, photos = 4)
            repeat(4) { drive.push(PHONE, "batch ${it + 1}".encodeToByteArray()) }
            copies.add(at, "f1", counts, "everything".encodeToByteArray())
            copies.add(at + 1.days, "f2", CopyCounts(), "more".encodeToByteArray())

            val (first, second) = copies.copies()
            assertEquals(DatedCopy(first.id, at, "f1", counts), first)
            assertEquals("everything", copies.read(first.id)?.decodeToString())
            assertEquals("copy-2026-12-22T07-15-00Z.json.gz", folder.files.getValue(first.id).name)
            // Drive takes at most 124 bytes for each.
            assertTrue(
                folder.files.getValue(first.id).properties.all { (key, value) ->
                    key.length + value.length < 124
                },
            )

            // Devices never pull them, and a snapshot folds batches only.
            assertEquals(4, drive.pull(TABLET, null).batches.size)
            drive.putSnapshot(PHONE, "snapshot".encodeToByteArray())
            assertEquals(listOf("snapshot"), drive.pull(TABLET, null).texts())
            copies.delete(second.id)
            assertEquals(listOf(first), copies.copies())
        }

    @Test
    fun aCopyDriveDoesntHaveAnyMoreIsNull() =
        runTest {
            var status = 404
            val refusing =
                object : AppDataFolder by folder {
                    override suspend fun download(id: String): ByteArray = throw DriveException(status, "")
                }
            assertNull(DriveCopyStore(refusing).read("gone"))
            status = 400
            assertFailsWith<SyncUnreachableException> { DriveCopyStore(refusing).read("refused") }
        }

    private fun app.liora.core.data.sync.PulledBatches.texts() = batches.map { gunzipped(it) }

    /** Pulled batches are unzipped already. */
    private fun gunzipped(bytes: ByteArray) = bytes.decodeToString()

    /** Files in memory, in the order they were made; it doesn't search, so the backend's own checks are tested. */
    private class InMemoryFolder : AppDataFolder {
        val files = linkedMapOf<String, DriveFile>()
        val contents = mutableMapOf<String, ByteArray>()
        private var next = 0

        override suspend fun list(query: String): List<DriveFile> = files.values.toList()

        override suspend fun download(id: String): ByteArray = contents.getValue(id)

        override suspend fun create(
            name: String,
            properties: Map<String, String>,
            content: ByteArray,
        ): DriveFile {
            val file = DriveFile("file-${next++}", name, properties, size = content.size.toString())
            files[file.id] = file
            contents[file.id] = content
            return file
        }

        override suspend fun update(
            id: String,
            content: ByteArray,
        ) {
            contents[id] = content
            files[id] = files.getValue(id).copy(size = content.size.toString())
        }

        override suspend fun delete(id: String) {
            files -= id
            contents -= id
        }
    }

    private companion object {
        const val PHONE = "phone"
        const val TABLET = "tablet"
        const val LAPTOP = "laptop"
    }
}

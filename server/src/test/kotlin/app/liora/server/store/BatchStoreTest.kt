package app.liora.server.store

import app.liora.server.inFolder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Batches numbered in the order they arrive, for every device but the one they're from. */
class BatchStoreTest {
    @Test
    fun aDeviceReadsWhatTheOthersAddedInOrder() =
        with { store ->
            store.add("phone", "a")
            store.add("tablet", "b")
            store.add("phone", "c")

            assertEquals(NewBatches(listOf(1, 3), cursor = 3), store.newFor("tablet", 0))
            assertEquals(NewBatches(listOf(2), cursor = 3), store.newFor("phone", 0))
            assertEquals("c", store.read(3)?.decodeToString())
            // Its own don't come back, and it doesn't look at them again either.
            store.add("phone", "d")
            assertEquals(NewBatches(emptyList(), cursor = 4), store.newFor("phone", 3))
        }

    @Test
    fun numbersGoOnAfterARestart() =
        inFolder { folder ->
            runBlocking {
                val before = BatchStore(folder)
                before.add("phone", "a")
                val after = BatchStore(folder)
                assertEquals(before.id, after.id)
                assertEquals(2, after.add("phone", "b"))
            }
        }

    @Test
    fun aSnapshotStandsInForWhatItReplacesWithoutBeingReadTwice() =
        with(snapshotAfter = 2) { store ->
            store.add("phone", "a")
            store.add("tablet", "x")
            store.add("phone", "b")
            assertFalse(store.wantsSnapshot("phone"))
            store.add("phone", "c")
            assertTrue(store.wantsSnapshot("phone"))

            store.replaceWithSnapshot("phone", "abc".encodeToByteArray())
            assertFalse(store.wantsSnapshot("phone"))
            // Someone new reads one file for all of them.
            assertEquals(NewBatches(listOf(2, 4), cursor = 4), store.newFor("new", 0))
            assertEquals("abc", store.read(4)?.decodeToString())
            assertNull(store.read(1))
            // Someone who had read some of them gets the rest with it, and who had them all gets nothing.
            assertEquals(listOf(4L), store.newFor("tablet", 1).numbers)
            assertEquals(emptyList(), store.newFor("tablet", 4).numbers)
            // The next batch goes on from there, and so does the next snapshot.
            assertEquals(5, store.add("phone", "d"))
            store.replaceWithSnapshot("phone", "abcd".encodeToByteArray())
            assertEquals(listOf(2L, 5L), store.newFor("new", 0).numbers)
        }

    @Test
    fun aSnapshotCutOffBeforeItsBatchesWereGoneStillReadsRight() =
        inFolder { folder ->
            runBlocking {
                val store = BatchStore(folder)
                store.add("phone", "a")
                // As if the power went after the snapshot was written.
                folder.resolve("batches/0000000001-phone-snapshot.json.gz").writeText("whole")
                assertEquals(listOf(1L), store.newFor("tablet", 0).numbers)
                assertEquals("whole", store.read(1)?.decodeToString())
            }
        }

    @Test
    fun manyAtOnceEachGetANumber() =
        with { store ->
            val numbers = List(40) { async { store.add("phone-${it % 4}", "batch $it") } }.awaitAll()
            assertEquals((1L..40L).toSet(), numbers.toSet())
        }

    @Test
    fun halfWrittenFilesAreClearedAwayAndNeverRead() =
        inFolder { folder ->
            runBlocking {
                BatchStore(folder).add("phone", "a")
                folder.resolve("batches/0000000002-phone-changes.json.gz.part").writeText("hal")
                val store = BatchStore(folder)
                assertEquals(listOf(1L), store.newFor("tablet", 0).numbers)
                assertEquals(1, folder.resolve("batches").listDirectoryEntries().size)
            }
        }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun aStoreStartedFromNothingIsAnother() =
        inFolder { folder ->
            val before = BatchStore(folder.resolve("store")).id
            folder.resolve("store").deleteRecursively()
            assertNotEquals(before, BatchStore(folder.resolve("store")).id)
        }

    @Test
    fun namesCantLeadOutOfTheFolder() =
        with { store ->
            assertFailsWith<IllegalArgumentException> { store.images.put("../outside", ByteArray(1)) }
            assertFailsWith<IllegalArgumentException> { store.add("../../etc", "a") }
            assertNull(store.images.get("nothing-here"))
        }

    @Test
    fun imagesAreReplacedAndCounted() =
        with { store ->
            store.images.put("photo-1", ByteArray(10))
            store.images.put("photo-1", ByteArray(4))
            assertEquals(4, store.images.get("photo-1")?.size)
            assertEquals(4, store.usedBytes())
            assertEquals(
                listOf("photo-1"),
                store.folder
                    .resolve("images")
                    .listDirectoryEntries()
                    .map { it.name },
            )
        }

    private class Folder(
        val store: BatchStore,
        val folder: Path,
    )

    private val BatchStore.folder: Path get() = folders.first { it.store === this }.folder
    private val folders = mutableListOf<Folder>()

    private suspend fun BatchStore.add(
        device: String,
        content: String,
    ) = add(device, content.encodeToByteArray())

    private fun with(
        snapshotAfter: Int = 100,
        test: suspend kotlinx.coroutines.CoroutineScope.(BatchStore) -> Unit,
    ) = inFolder { folder ->
        val store = BatchStore(folder, snapshotAfter).also { folders += Folder(it, folder) }
        runBlocking { test(store) }
    }
}

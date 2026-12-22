package app.liora.core.data

import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncUnreachableException
import app.liora.core.model.MeasurementType
import app.liora.core.model.PhotoPose
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * A phone that syncs with a home server and with Google Drive: each gets everything, neither waits for the
 * other, and what changes in one reaches the other through the phone.
 */
class SyncStoresTest {
    private val home = InMemoryStore()
    private val drive = InMemoryStore()
    private val phone = TestPhone("phone")

    /** The server's own copy, where the web app and agents make their changes. It only knows its own store. */
    private val server = TestPhone("server")

    /** A second phone that only syncs with Drive. */
    private val tablet = TestPhone("tablet")

    @AfterTest
    fun tearDown() = listOf(phone, server, tablet).forEach { it.database.close() }

    @Test
    fun bothStoresGetEverything() =
        runTest {
            phone.trainForAWhile()
            phone.syncBoth()

            server.syncHome()
            tablet.syncDrive()
            phone.assertSameAs(server)
            phone.assertSameAs(tablet)
        }

    @Test
    fun aChangeInOneStoreReachesTheOtherThroughThePhone() =
        runTest {
            phone.trainForAWhile()
            phone.syncBoth()
            server.syncHome()
            tablet.syncDrive()

            // On the server, an agent renames a routine, a workout is deleted and a photo added.
            server.clock.now = phone.clock.now + 1.hours
            server.renamePush("Push (agent)")
            val legs =
                server.history.workouts
                    .first()
                    .single { it.name == "Legs" }
            server.history.delete(legs.id)
            server.photos.add("back.jpg", PhotoPose.Back)
            server.syncHome()
            phone.syncBoth()
            tablet.syncDrive()

            assertEquals("Push (agent)", tablet.routines.get("push")?.name)
            tablet.assertSameAs(server)
            val back =
                tablet.photos.photos
                    .first()
                    .single { it.pose == PhotoPose.Back }
            assertContentEquals("back.jpg".encodeToByteArray(), tablet.storage.files[back.path])

            // And the other way: the tablet's change reaches the server.
            tablet.clock.now = server.clock.now + 1.hours
            tablet.renamePush("Push (tablet)")
            tablet.syncDrive()
            phone.syncDrive()
            phone.syncHome()
            server.syncHome()
            assertEquals("Push (tablet)", server.routines.get("push")?.name)
        }

    @Test
    fun nothingGoesRoundInCircles() =
        runTest {
            val fold = TestPhone("fold")
            phone.trainForAWhile()
            // Both phones sync with both stores. The second finds in Drive what it got from the server.
            phone.syncBoth()
            fold.syncBoth()
            assertEquals(1, home.batches.size)
            assertEquals(1, drive.batches.size)

            server.syncHome()
            server.clock.now = phone.clock.now + 1.hours
            server.renamePush("Push (agent)")
            server.syncHome()
            phone.syncBoth()
            fold.syncBoth()
            repeat(3) {
                phone.syncBoth()
                fold.syncBoth()
            }

            // One batch with the change in each store: the server's own, and the one of whichever phone passed it on.
            assertEquals(2, home.batches.size)
            assertEquals(2, drive.batches.size)
            fold.assertSameAs(server)
            fold.database.close()
        }

    @Test
    fun aStoreOutOfReachGetsWhatItMissedLater() =
        runTest {
            phone.syncBoth()
            phone.weighIn(82.0)
            val away =
                object : SyncBackend by home {
                    override suspend fun push(
                        deviceId: String,
                        batch: ByteArray,
                    ) = throw SyncUnreachableException("away from home")
                }
            assertFailsWith<SyncUnreachableException> { phone.sync.sync(SyncStore.HomeServer, away) }
            phone.syncDrive()
            tablet.syncDrive()
            assertEquals(82.0, tablet.weight())

            phone.syncHome()
            server.syncHome()
            assertEquals(82.0, server.weight())
        }

    @Test
    fun aRowChangedWhileOneStoreGetsItGoesToBoth() =
        runTest {
            phone.syncBoth()
            phone.weighIn(82.0)
            home.beforePush = {
                phone.clock.advance(1.minutes)
                phone.weighIn(82.4)
            }
            phone.syncHome()
            home.beforePush = {}

            phone.syncBoth()
            server.syncHome()
            tablet.syncDrive()
            assertEquals(82.4, server.weight())
            assertEquals(82.4, tablet.weight())
        }

    @Test
    fun startingOverWithOneStoreLeavesTheOther() =
        runTest {
            phone.trainForAWhile()
            phone.syncBoth()

            phone.sync.startOver(SyncStore.HomeServer)
            assertNotNull(phone.sync.lastSynced(SyncStore.GoogleDrive).first())
            assertEquals(0, phone.syncDrive().pushed)
            val newServer = InMemoryStore()
            assertTrue(phone.sync.sync(SyncStore.HomeServer, newServer).pushed > 0)
            server.sync.sync(SyncStore.HomeServer, newServer)
            phone.assertSameAs(server)
        }

    @Test
    fun everyDeviceEndsUpTheSameWhateverTheOrder() =
        runTest {
            repeat(RUNS) { seed -> shuffled(Random(seed)) }
        }

    /** Devices edit and sync in any order for a while; once everyone has synced, they all show the same. */
    private suspend fun shuffled(random: Random) {
        val home = InMemoryStore()
        val drive = InMemoryStore()
        val server = TestPhone("server")
        val phone = TestPhone("phone")
        val fold = TestPhone("fold")
        val tablet = TestPhone("tablet")
        val stores =
            mapOf(
                server to listOf(SyncStore.HomeServer to home),
                phone to listOf(SyncStore.HomeServer to home, SyncStore.GoogleDrive to drive),
                fold to listOf(SyncStore.GoogleDrive to drive, SyncStore.HomeServer to home),
                tablet to listOf(SyncStore.GoogleDrive to drive),
            )
        val devices = stores.keys.toList()
        phone.trainForAWhile()
        repeat(STEPS) {
            val device = devices.random(random)
            // Their clocks don't agree.
            device.clock.advance(random.nextInt(1, 90).minutes)
            when (random.nextInt(5)) {
                0 -> {
                    if (device.routines.get("push") != null) device.renamePush("Push $it")
                }

                1 -> {
                    device.weighIn(80.0 + it / 10.0)
                }

                2 -> {
                    device.history.workouts
                        .first()
                        .randomOrNull(random)
                        ?.let { workout -> device.history.delete(workout.id) }
                }

                else -> {
                    stores.getValue(device).random(random).let { (store, backend) -> device.sync.sync(store, backend) }
                }
            }
        }
        // As far as a change can have to go: tablet, Drive, a phone, home, the server.
        repeat(3) {
            stores.forEach { (device, all) -> all.forEach { (store, backend) -> device.sync.sync(store, backend) } }
        }
        devices.drop(1).forEach { it.assertSameAs(server) }
        val batches = home.batches.size to drive.batches.size
        stores.forEach { (device, all) -> all.forEach { (store, backend) -> device.sync.sync(store, backend) } }
        assertEquals(
            batches,
            home.batches.size to drive.batches.size,
            "Everyone is up to date, so nothing more is sent",
        )
        devices.forEach { it.database.close() }
    }

    private suspend fun TestPhone.syncHome() = sync.sync(SyncStore.HomeServer, home)

    private suspend fun TestPhone.syncDrive() = sync.sync(SyncStore.GoogleDrive, drive)

    private suspend fun TestPhone.syncBoth() {
        syncHome()
        syncDrive()
    }

    private suspend fun TestPhone.renamePush(name: String) =
        routines.save(checkNotNull(routines.get("push")).copy(name = name))

    private suspend fun TestPhone.weighIn(kilograms: Double) =
        body.saveDay(LocalDate(2026, 9, 29), mapOf(MeasurementType.Bodyweight to kilograms), TestPhone.ZONE)

    private suspend fun TestPhone.weight(): Double? =
        body.measurements
            .first()
            .singleOrNull { it.type == MeasurementType.Bodyweight }
            ?.value

    private companion object {
        const val RUNS = 12
        const val STEPS = 40
    }
}

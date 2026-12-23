package app.liora.core.data

import app.liora.core.data.backup.DatedCopies
import app.liora.core.data.sync.OfflineSyncRepository
import app.liora.core.data.sync.PulledBatches
import app.liora.core.data.sync.SyncAnswer
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncOutcome
import app.liora.core.data.sync.SyncProblem
import app.liora.core.data.sync.SyncScheduler
import app.liora.core.data.sync.SyncSignInNeededException
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.sync.SyncUnreachableException
import app.liora.core.data.sync.key
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.database.model.MeasurementEntity
import app.liora.core.database.model.NO_STORE
import app.liora.core.database.model.SyncMetadata
import app.liora.core.model.MeasurementType
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Turning sync on and off, and what the background work makes of each sync. */
class SyncRepositoryTest {
    private val phone = TestPhone("phone")
    private val drive = InMemoryStore()
    private val home = InMemoryStore()
    private val driveAccess = FakeAccess(DRIVE, drive)
    private val homeAccess = FakeAccess(HOME, home)
    private val scheduler = FakeScheduler()
    private val repository = phone.syncing(listOf(driveAccess, homeAccess), scheduler)

    @AfterTest
    fun tearDown() = phone.database.close()

    @Test
    fun connectingSendsEverythingAndKeepsSyncing() =
        runTest {
            phone.trainForAWhile()
            // Synced somewhere else before: a new account still gets everything.
            phone.sync.sync(InMemoryStore())

            repository.connect(DRIVE, ACCOUNT)
            assertEquals(setOf(DRIVE), scheduler.started)
            assertEquals(listOf(DRIVE), scheduler.asked)
            assertEquals(ACCOUNT, repository.state(DRIVE).first().account)

            assertEquals(SyncOutcome.Done, repository.sync(DRIVE))
            val tablet = TestPhone("tablet")
            tablet.sync.sync(drive)
            assertEquals(phone.history.workouts.first(), tablet.history.workouts.first())
            assertTrue(repository.state(DRIVE).first().lastSynced != null)
            // How much of the Drive it takes, as the store says after the sync.
            assertEquals(drive.usedBytes(), repository.state(DRIVE).first().usedBytes)
            tablet.database.close()
        }

    @Test
    fun signingInAgainCarriesOnWhereItStopped() =
        runTest {
            phone.trainForAWhile()
            repository.connect(DRIVE, ACCOUNT)
            repository.sync(DRIVE)
            driveAccess.failure = SyncSignInNeededException()
            assertEquals(SyncOutcome.Stopped, repository.sync(DRIVE))
            assertEquals(SyncProblem.SignInNeeded, repository.state(DRIVE).first().problem)

            driveAccess.failure = null
            repository.connect(DRIVE, ACCOUNT)
            assertNull(repository.state(DRIVE).first().problem)
            repository.sync(DRIVE)
            // Nothing changed since the first sync, so there's nothing to send again.
            assertEquals(1, drive.batches.size)
        }

    @Test
    fun aServerIsShownByItsAddressAndCanMove() =
        runTest {
            phone.trainForAWhile()
            repository.connect(HOME, "server-1", shownAs = "http://192.168.1.10:5467")
            assertEquals("http://192.168.1.10:5467", repository.state(HOME).first().account)
            repository.sync(HOME)

            // The same server at another address: only what changed since goes over.
            repository.connect(HOME, "server-1", shownAs = "https://liora.example")
            assertEquals("https://liora.example", repository.state(HOME).first().account)
            repository.sync(HOME)
            assertEquals(1, home.batches.size)

            // Off, and on again without an address of its own: the old one is gone.
            repository.disconnect(HOME)
            assertNull(repository.state(HOME).first().account)
            repository.connect(HOME, "server-1")
            assertEquals("server-1", repository.state(HOME).first().account)
        }

    @Test
    fun whatHasntGoneUpYetIsCounted() =
        runTest {
            repository.connect(DRIVE, ACCOUNT)
            phone.trainForAWhile()
            val waiting = repository.state(DRIVE).first().pending
            assertTrue(waiting > 0)

            repository.sync(DRIVE)
            // Everything went, but the workout still going: it waits to be finished.
            assertEquals(0, repository.state(DRIVE).first().pending)
            phone.workouts.finish()
            assertTrue(repository.state(DRIVE).first().pending > 0)
        }

    @Test
    fun onlyAProblemTheUserCanSolveNeedsThem() =
        runTest {
            repository.connect(DRIVE, ACCOUNT)
            driveAccess.failure = SyncUnreachableException("offline")
            repository.sync(DRIVE)
            assertFalse(repository.state(DRIVE).first().needsYou)

            driveAccess.failure = SyncSignInNeededException()
            repository.sync(DRIVE)
            assertTrue(repository.state(DRIVE).first().needsYou)
        }

    @Test
    fun anUnreachableStoreIsTriedAgainLater() =
        runTest {
            repository.connect(DRIVE, ACCOUNT)
            driveAccess.failure = SyncUnreachableException("offline")
            assertEquals(SyncOutcome.TryLater, repository.sync(DRIVE))
            assertEquals(SyncProblem.Unreachable, repository.state(DRIVE).first().problem)

            driveAccess.failure = null
            assertEquals(SyncOutcome.Done, repository.sync(DRIVE))
            assertNull(repository.state(DRIVE).first().problem)
        }

    @Test
    fun disconnectingStopsSyncingAndGivesAccessBack() =
        runTest {
            repository.connect(DRIVE, ACCOUNT)
            repository.disconnect(DRIVE)

            assertTrue(scheduler.started.isEmpty())
            assertEquals(listOf(ACCOUNT), driveAccess.forgotten)
            assertNull(repository.state(DRIVE).first().account)
            assertNull(repository.state(DRIVE).first().usedBytes)
            driveAccess.failure = SyncUnreachableException("not used")
            assertEquals(SyncOutcome.Done, repository.sync(DRIVE))
            repository.syncNow()
            assertEquals(listOf(DRIVE), scheduler.asked)
        }

    @Test
    fun aHomeServerOutOfReachDoesntHoldUpDrive() =
        runTest {
            repository.connect(HOME, SERVER)
            repository.connect(DRIVE, ACCOUNT)
            homeAccess.failure = SyncUnreachableException("away from home")
            weighIn(82.0)

            assertEquals(SyncOutcome.TryLater, repository.sync(HOME))
            assertEquals(SyncOutcome.Done, repository.sync(DRIVE))
            assertEquals(SyncProblem.Unreachable, repository.state(HOME).first().problem)
            assertNull(repository.state(DRIVE).first().problem)
            // Drive has it all, and the server is still owed the same.
            assertEquals(0, repository.state(DRIVE).first().pending)
            assertEquals(1, repository.state(HOME).first().pending)

            homeAccess.failure = null
            assertEquals(SyncOutcome.Done, repository.sync(HOME))
            assertEquals(0, repository.state(HOME).first().pending)
            assertEquals(1, home.batches.size)
        }

    @Test
    fun whatComesInFromOneStoreIsAskedToGoToTheOther() =
        runTest {
            repository.connect(HOME, SERVER)
            repository.connect(DRIVE, ACCOUNT)
            repository.sync(HOME)
            repository.sync(DRIVE)
            // Something changes at home, such as a routine an agent made on the server.
            val server = TestPhone("server")
            server.trainForAWhile()
            server.sync.sync(home)
            scheduler.asked.clear()

            repository.sync(HOME)
            assertEquals(listOf(DRIVE), scheduler.asked)
            assertTrue(repository.state(DRIVE).first().pending > 0)

            // Drive has nothing new to say, so it ends there.
            scheduler.asked.clear()
            repository.sync(DRIVE)
            assertTrue(scheduler.asked.isEmpty())
            assertEquals(0, repository.state(DRIVE).first().pending)
            server.database.close()
        }

    @Test
    fun disconnectingOneStoreLeavesTheOther() =
        runTest {
            repository.connect(HOME, SERVER)
            repository.connect(DRIVE, ACCOUNT)
            repository.disconnect(DRIVE)

            assertEquals(setOf(HOME), scheduler.started)
            assertEquals(SERVER, repository.state(HOME).first().account)
            assertNull(repository.state(DRIVE).first().account)
            assertTrue(homeAccess.forgotten.isEmpty())
            scheduler.asked.clear()
            repository.syncNow()
            assertEquals(listOf(HOME), scheduler.asked)
        }

    @Test
    fun anyStoreCanNeedTheUser() =
        runTest {
            repository.connect(HOME, SERVER)
            repository.connect(DRIVE, ACCOUNT)
            assertFalse(repository.needsYou.first())

            homeAccess.failure = SyncSignInNeededException()
            repository.sync(HOME)
            repository.sync(DRIVE)
            assertTrue(repository.needsYou.first())
        }

    @Test
    fun comingBackSyncsUnlessItJustDid() =
        runTest {
            // Off: nothing to sync with.
            repository.catchUp()
            assertTrue(scheduler.asked.isEmpty())

            repository.connect(HOME, SERVER)
            repository.connect(DRIVE, ACCOUNT)
            repository.sync(DRIVE)
            scheduler.asked.clear()
            phone.clock.advance(30.seconds)
            // The server hasn't synced yet, and Drive just did.
            repository.catchUp()
            assertEquals(listOf(HOME), scheduler.asked)

            scheduler.asked.clear()
            phone.clock.advance(5.minutes)
            repository.catchUp()
            // The server first.
            assertEquals(listOf(HOME, DRIVE), scheduler.asked)
        }

    @Test
    fun whoeverWaitsForASyncHearsHowItWent() =
        runTest {
            assertFalse(repository.isOn.first())
            assertEquals(emptyMap(), repository.syncAndWait())

            repository.connect(HOME, SERVER)
            repository.connect(DRIVE, ACCOUNT)
            assertTrue(repository.isOn.first())
            // The background work, as soon as it's asked.
            scheduler.onAsked = { repository.sync(it) }
            assertEquals(mapOf(HOME to SyncAnswer.Done, DRIVE to SyncAnswer.Done), repository.syncAndWait())

            // The second time out of reach is news as well, though nothing about its state changes.
            homeAccess.failure = SyncUnreachableException("away from home")
            repeat(2) {
                assertEquals(mapOf(HOME to SyncAnswer.Unreachable, DRIVE to SyncAnswer.Done), repository.syncAndWait())
            }
            driveAccess.failure = SyncSignInNeededException()
            assertEquals(SyncAnswer.NeedsYou, repository.syncAndWait()[DRIVE])
        }

    @Test
    fun aPhoneThatSyncedWithDriveBeforeTheUpdateCarriesOn() =
        runTest {
            val meta = phone.database.localMetaDao()
            // As 0.4.12 left them: 1 for a change that hasn't gone to Drive, 0 for one that has.
            phone.database.measurementDao().upsertAll(
                listOf(measurement("waiting", dirty = 1), measurement("synced", dirty = NO_STORE)),
            )
            meta.put(LocalMetaEntity("sync_account", ACCOUNT))
            meta.put(LocalMetaEntity("sync_cursor", "0"))
            meta.put(LocalMetaEntity("sync_last", TestClock.START.toEpochMilliseconds().toString()))
            assertEquals("sync_account", DRIVE.key("account"))

            val state = repository.state(DRIVE).first()
            assertEquals(ACCOUNT, state.account)
            assertEquals(TestClock.START, state.lastSynced)
            assertEquals(1, state.pending)
            repository.sync(DRIVE)
            assertEquals(1, drive.batches.size)
            val sent =
                drive.batches
                    .single()
                    .second
                    .decodeToString()
            assertTrue("waiting" in sent && "synced" !in sent)

            // The server is new to it, so that gets both.
            repository.connect(HOME, SERVER)
            repository.sync(HOME)
            val all =
                home.batches
                    .single()
                    .second
                    .decodeToString()
            assertTrue("waiting" in all && "synced" in all)
        }

    private suspend fun weighIn(kilograms: Double) =
        phone.body.saveDay(LocalDate(2026, 9, 29), mapOf(MeasurementType.Bodyweight to kilograms), TestPhone.ZONE)

    private fun measurement(
        id: String,
        dirty: Int,
    ) = MeasurementEntity(
        id = id,
        type = MeasurementType.Bodyweight.key,
        value = 82.0,
        takenAt = 0,
        sync = SyncMetadata(createdAt = 0, hlc = "0000000000001:0000:phone", dirty = dirty),
    )

    private companion object {
        const val ACCOUNT = "lifter@example.com"
        const val SERVER = "https://liora.home.test"
        val DRIVE = SyncStore.GoogleDrive
        val HOME = SyncStore.HomeServer
    }
}

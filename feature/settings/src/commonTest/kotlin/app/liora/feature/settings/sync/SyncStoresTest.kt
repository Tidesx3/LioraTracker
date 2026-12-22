package app.liora.feature.settings.sync

import app.liora.core.data.sync.SyncProblem
import app.liora.core.data.sync.SyncState
import app.liora.core.model.SyncStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** What the one line in Settings says about syncing with two places. */
class SyncStoresTest {
    private val morning = SyncState(account = "here", lastSynced = Instant.fromEpochSeconds(1_000))
    private val evening = SyncState(account = "here", lastSynced = Instant.fromEpochSeconds(2_000))
    private val away = morning.copy(problem = SyncProblem.Unreachable)
    private val signedOut = evening.copy(problem = SyncProblem.SignInNeeded)

    @Test
    fun nothingConnectedHasNothingToTell() {
        assertNull(stores(SyncState(), SyncState()).telling)
        assertTrue(stores(SyncState(), SyncState()).connected.isEmpty())
    }

    @Test
    fun onlyTheConnectedOneCounts() {
        assertEquals(SyncStore.GoogleDrive, stores(SyncState(), evening).telling?.first)
        assertEquals(SyncStore.HomeServer, stores(morning, SyncState()).telling?.first)
    }

    @Test
    fun theOneThatSyncedLongestAgoSaysHowOldTheCopiesAre() {
        assertEquals(SyncStore.HomeServer, stores(morning, evening).telling?.first)
        assertEquals(SyncStore.GoogleDrive, stores(evening, morning).telling?.first)
        // One that never did is older still.
        assertEquals(SyncStore.GoogleDrive, stores(morning, SyncState(account = "here")).telling?.first)
    }

    @Test
    fun aServerLeftAtHomeIsNoNewsWhileDriveSyncs() {
        val stores = stores(away, evening)
        assertEquals(SyncStore.GoogleDrive, stores.telling?.first)
        assertFalse(stores.needsYou)
        // On its own it's all there is to say.
        assertEquals(SyncStore.HomeServer, stores(away, SyncState()).telling?.first)
    }

    @Test
    fun whatNeedsTheUserComesFirst() {
        val stores = stores(morning.copy(running = true), signedOut)
        assertEquals(SyncStore.GoogleDrive, stores.telling?.first)
        assertTrue(stores.needsYou)
        assertEquals(SyncStore.HomeServer, stores(morning.copy(running = true), evening).telling?.first)
    }

    private fun stores(
        server: SyncState,
        drive: SyncState,
    ) = SyncStores(mapOf(SyncStore.HomeServer to server, SyncStore.GoogleDrive to drive))
}

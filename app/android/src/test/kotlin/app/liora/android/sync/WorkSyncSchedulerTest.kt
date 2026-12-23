package app.liora.android.sync

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import app.liora.core.data.sync.SyncAnswer
import app.liora.core.data.sync.SyncOutcome
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncState
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Each store's syncs as work of their own. Nothing runs by itself here: WorkManager's test driver never says
 * there's a network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class WorkSyncSchedulerTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val repository = FakeRepository()
    private lateinit var work: WorkManager
    private lateinit var scheduler: WorkSyncScheduler

    @Before
    fun setUp() {
        val configuration = Configuration.Builder().setExecutor(SynchronousExecutor()).build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration)
        work = WorkManager.getInstance(context)
        scheduler = WorkSyncScheduler(context)
        startKoin { modules(module { single<SyncRepository> { repository } }) }
    }

    @After
    fun tearDown() = stopKoin()

    @Test
    fun eachStoreHasItsOwnWork() =
        runBlocking {
            SyncStore.entries.forEach {
                scheduler.start(it)
                scheduler.syncNow(it)
            }
            // Drive's names are the ones phones have scheduled since before there was a server.
            listOf("sync", "sync-periodic", "sync-server", "sync-server-periodic").forEach {
                assertEquals(it, WorkInfo.State.ENQUEUED, infos(it).single().state)
            }

            scheduler.stop(SyncStore.HomeServer)
            assertEquals(WorkInfo.State.CANCELLED, infos("sync-server").single().state)
            assertEquals(WorkInfo.State.CANCELLED, infos("sync-server-periodic").single().state)
            assertEquals(WorkInfo.State.ENQUEUED, infos("sync").single().state)
            assertEquals(WorkInfo.State.ENQUEUED, infos("sync-periodic").single().state)
        }

    @Test
    fun askingAgainDoesntWaitForTheNextTry() =
        runBlocking {
            scheduler.syncNow(SyncStore.HomeServer)
            val waiting = infos("sync-server").single()
            scheduler.syncNow(SyncStore.HomeServer)
            // A new one in its place, without the wait the first had built up.
            assertNotEquals(waiting.id, infos("sync-server").single().id)
        }

    @Test
    fun aWorkerSyncsTheStoreItsFor() {
        assertEquals(ListenableWorker.Result.success(), run(SyncStore.HomeServer.name))
        assertEquals(listOf(SyncStore.HomeServer), repository.synced)

        // Work an older Liora scheduled doesn't name a store.
        repository.synced.clear()
        repository.outcome = SyncOutcome.TryLater
        assertEquals(ListenableWorker.Result.retry(), run(store = null))
        assertEquals(listOf(SyncStore.GoogleDrive), repository.synced)

        repository.outcome = SyncOutcome.Stopped
        assertTrue(run(SyncStore.GoogleDrive.name) is ListenableWorker.Result.Failure)
    }

    private fun infos(name: String): List<WorkInfo> = work.getWorkInfosForUniqueWork(name).get()

    private fun run(store: String?): ListenableWorker.Result =
        runBlocking {
            val input = if (store == null) workDataOf() else workDataOf(SyncWorker.STORE to store)
            TestListenableWorkerBuilder<SyncWorker>(context).setInputData(input).build().doWork()
        }

    private class FakeRepository : SyncRepository {
        val synced = mutableListOf<SyncStore>()
        var outcome = SyncOutcome.Done
        override val isOn: Flow<Boolean> = flowOf(true)
        override val needsYou: Flow<Boolean> = flowOf(false)

        override fun state(store: SyncStore): Flow<SyncState> = flowOf(SyncState())

        override suspend fun connect(
            store: SyncStore,
            account: String,
            shownAs: String,
        ) = Unit

        override suspend fun disconnect(store: SyncStore) = Unit

        override suspend fun syncNow() = Unit

        override suspend fun syncAndWait(): Map<SyncStore, SyncAnswer> = emptyMap()

        override suspend fun catchUp() = Unit

        override suspend fun sync(store: SyncStore): SyncOutcome {
            synced += store
            return outcome
        }
    }
}

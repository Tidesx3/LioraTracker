package app.liora.android.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.liora.core.data.sync.SyncOutcome
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncScheduler
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/**
 * Syncs with WorkManager, which waits for a network, retries with backoff, and runs even after Liora
 * has closed: twice a day while sync is on, and once whenever asked. Each store has work of its own, so a home
 * server that's out of reach and waiting for its next try never holds up Google Drive.
 */
class WorkSyncScheduler(
    context: Context,
) : SyncScheduler {
    private val work = WorkManager.getInstance(context)
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    override fun running(store: SyncStore): Flow<Boolean> =
        combine(
            work.getWorkInfosForUniqueWorkFlow(store.now),
            work.getWorkInfosForUniqueWorkFlow(store.periodic),
        ) { now, periodic ->
            (now + periodic).any { it.state == WorkInfo.State.RUNNING }
        }

    override fun start(store: SyncStore) {
        val request =
            PeriodicWorkRequestBuilder<SyncWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(online)
                .setInputData(workDataOf(SyncWorker.STORE to store.name))
                .build()
        work.enqueueUniquePeriodicWork(store.periodic, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override suspend fun syncNow(store: SyncStore) {
        val request =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(online)
                .setInputData(workDataOf(SyncWorker.STORE to store.name))
                .build()
        // One that's running is enough. One that's waiting makes room: it may be hours from its next try, and
        // the store may be back within reach now.
        val running =
            work.getWorkInfosForUniqueWorkFlow(store.now).first().any { it.state == WorkInfo.State.RUNNING }
        val policy = if (running) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE
        work.enqueueUniqueWork(store.now, policy, request)
    }

    override fun stop(store: SyncStore) {
        work.cancelUniqueWork(store.now)
        work.cancelUniqueWork(store.periodic)
    }

    // The names Google Drive's work had when it was the only store: what's scheduled on a phone goes on.
    private val SyncStore.now: String
        get() =
            when (this) {
                SyncStore.GoogleDrive -> "sync"
                SyncStore.HomeServer -> "sync-server"
            }

    private val SyncStore.periodic: String get() = "$now-periodic"

    private companion object {
        const val PERIOD_HOURS = 12L
    }
}

/** One sync with one store, as WorkManager runs it. */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params),
    KoinComponent {
    private val sync: SyncRepository by inject()

    /** Work from before there were several stores doesn't say which: it's Google Drive's. */
    private val store: SyncStore
        get() {
            val name = inputData.getString(STORE)
            return SyncStore.entries.firstOrNull { it.name == name } ?: SyncStore.GoogleDrive
        }

    override suspend fun doWork(): Result =
        when (sync.sync(store)) {
            SyncOutcome.Done -> Result.success()

            SyncOutcome.TryLater -> Result.retry()

            // Waits for the user (signing in again, an update); the next periodic run looks again.
            SyncOutcome.Stopped -> Result.failure()
        }

    internal companion object {
        /** The input that says which store, by its name. */
        const val STORE = "store"
    }
}

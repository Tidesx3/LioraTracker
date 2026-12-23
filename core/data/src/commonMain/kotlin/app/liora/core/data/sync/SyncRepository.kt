package app.liora.core.data.sync

import app.liora.core.data.backup.DatedCopies
import app.liora.core.data.backup.NewerBackupException
import app.liora.core.database.dao.LocalMetaDao
import app.liora.core.database.dao.SyncDao
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.database.model.bit
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** Why the last sync didn't go through. */
enum class SyncProblem {
    /** The store couldn't be reached. Syncing tries again by itself. */
    Unreachable,

    /** The user has to sign in again. */
    SignInNeeded,

    /** The store is out of space. */
    StoreFull,

    /** Another device runs a newer Liora, whose changes this one can't read. */
    NewerApp,
}

/** Whether this device syncs with a store, to which account, and how the last sync went. */
data class SyncState(
    /** The account synced to, as it's shown (Google's email, the server's address); null while sync is off. */
    val account: String? = null,
    val lastSynced: Instant? = null,
    val problem: SyncProblem? = null,
    /** A sync is running right now. */
    val running: Boolean = false,
    /** How much of the user's space the store took after the last sync, in bytes, when it said. */
    val usedBytes: Long? = null,
    /** How many changes here haven't gone to the store yet. */
    val pending: Int = 0,
) {
    /** Syncing has stopped until the user does something: sign in again, make room, update Liora. */
    val needsYou: Boolean get() = account != null && problem != null && problem != SyncProblem.Unreachable
}

/** How one sync ended, for the background work that ran it. */
enum class SyncOutcome {
    Done,

    /** It couldn't reach the store; try again after a while. */
    TryLater,

    /** It can't go on until the user does something (see [SyncState.problem]). */
    Stopped,
}

/**
 * Runs syncs in the background (WorkManager on Android), each store's apart: one waiting to try again
 * doesn't keep another from syncing.
 */
interface SyncScheduler {
    /** Whether a sync with [store] is running right now. */
    fun running(store: SyncStore): Flow<Boolean>

    /** Syncs with [store] now and then from here on, until [stop]. */
    fun start(store: SyncStore)

    /** Syncs with [store] as soon as there's a network, also when it was waiting to try again later. */
    suspend fun syncNow(store: SyncStore)

    fun stop(store: SyncStore)
}

/** The way into one [store]: each account's place in it. */
interface SyncStoreAccess {
    val store: SyncStore

    fun open(account: String): SyncBackend

    /** Gives back this app's access to [account]'s place. What's stored there stays. */
    suspend fun forget(account: String)
}

/** Syncing this device's data with the user's own stores, in the background and each on its own. */
interface SyncRepository {
    /** How syncing with [store] stands. */
    fun state(store: SyncStore): Flow<SyncState>

    /** This device syncs with some store. */
    val isOn: Flow<Boolean>

    /** Some store has stopped syncing until the user does something (see [SyncState.needsYou]). */
    val needsYou: Flow<Boolean>

    /**
     * Syncs with [store] from now on, to [account] there, which is shown as [shownAs]. A new account starts
     * over: it gets everything here, and this device gets everything there. The same account again (after
     * signing in again, or a server that moved to another address) carries on where it stopped.
     */
    suspend fun connect(
        store: SyncStore,
        account: String,
        shownAs: String = account,
    )

    /** Stops syncing with [store] and gives back access to it. Nothing is deleted, here or there. */
    suspend fun disconnect(store: SyncStore)

    /** Syncs with every connected store as soon as there's a network. */
    suspend fun syncNow()

    /**
     * Like [syncNow], for someone who wants to see it done: comes back with how it went with each connected
     * store, or after a while with what's known by then. The syncs go on in the background either way.
     */
    suspend fun syncAndWait(): Map<SyncStore, SyncAnswer>

    /**
     * Like [syncNow], for when Liora comes to the front: something may have changed elsewhere meanwhile. Stores
     * that synced a moment ago are left alone, so switching back and forth between apps doesn't keep syncing.
     */
    suspend fun catchUp()

    /**
     * Runs one sync with [store], as the background work does, and keeps how it went. When it brought
     * something in, the other stores are due a sync too.
     */
    suspend fun sync(store: SyncStore): SyncOutcome
}

internal class OfflineSyncRepository(
    private val engine: SyncEngine,
    private val copies: DatedCopies,
    stores: List<SyncStoreAccess>,
    private val scheduler: SyncScheduler,
    private val meta: LocalMetaDao,
    private val syncDao: SyncDao,
    private val clock: Clock,
) : SyncRepository {
    /** The stores this app can reach, in the order they sync. */
    private val stores = stores.sortedBy { it.store }.associateBy { it.store }

    override fun state(store: SyncStore): Flow<SyncState> =
        combine(
            // An account that's shown as something else has a name of its own.
            combine(meta.observe(store.key(ACCOUNT)), meta.observe(store.key(SHOWN_AS))) { account, shownAs ->
                account?.let { shownAs ?: it }
            },
            engine.lastSynced(store),
            meta.observe(store.key(PROBLEM)),
            scheduler.running(store),
            meta.observe(store.key(USED_BYTES)),
        ) { account, lastSynced, problem, running, usedBytes ->
            SyncState(
                account = account,
                lastSynced = lastSynced,
                problem = SyncProblem.entries.firstOrNull { it.name == problem },
                running = running,
                usedBytes = usedBytes?.toLongOrNull(),
            )
        }.combine(syncDao.observePending(store.bit)) { state, pending -> state.copy(pending = pending) }

    private val runs = SyncRuns()

    override val isOn: Flow<Boolean> =
        combine(this.stores.keys.map { meta.observe(it.key(ACCOUNT)) }) { accounts -> accounts.any { it != null } }

    override val needsYou: Flow<Boolean> =
        combine(this.stores.keys.map { state(it) }) { states -> states.any { it.needsYou } }

    override suspend fun connect(
        store: SyncStore,
        account: String,
        shownAs: String,
    ) {
        if (meta.connectedAccount(store) != account) {
            engine.startOver(store)
            copies.startOver(store)
        }
        if (shownAs == account) {
            meta.delete(store.key(SHOWN_AS))
        } else {
            meta.put(LocalMetaEntity(store.key(SHOWN_AS), shownAs))
        }
        meta.put(LocalMetaEntity(store.key(ACCOUNT), account))
        meta.delete(store.key(PROBLEM))
        scheduler.start(store)
        scheduler.syncNow(store)
    }

    override suspend fun disconnect(store: SyncStore) {
        val account = meta.connectedAccount(store) ?: return
        scheduler.stop(store)
        meta.delete(store.key(ACCOUNT))
        meta.delete(store.key(SHOWN_AS))
        meta.delete(store.key(PROBLEM))
        meta.delete(store.key(USED_BYTES))
        try {
            stores.getValue(store).forget(account)
        } catch (_: SyncUnreachableException) {
            // Offline: syncing has stopped anyway, and the account's own settings can still revoke access.
        }
    }

    override suspend fun syncNow() = connected().forEach { scheduler.syncNow(it) }

    override suspend fun syncAndWait(): Map<SyncStore, SyncAnswer> {
        val stores = connected()
        return runs.answers(stores) { stores.forEach { scheduler.syncNow(it) } }
    }

    override suspend fun catchUp() {
        val justNow = clock.now() - JUST_NOW
        connected()
            .filter { store -> engine.lastSynced(store).first().let { it == null || it < justNow } }
            .forEach { scheduler.syncNow(it) }
    }

    override suspend fun sync(store: SyncStore): SyncOutcome {
        runs.began(store)
        // Stopped halfway, as Android may do, it's as if the store had gone out of reach.
        var problem: SyncProblem? = SyncProblem.Unreachable
        try {
            problem = syncOnce(store)
        } finally {
            runs.ended(store, problem)
        }
        return when (problem) {
            null -> SyncOutcome.Done
            SyncProblem.Unreachable -> SyncOutcome.TryLater
            else -> SyncOutcome.Stopped
        }
    }

    /** One sync with [store]; what kept it from going through, if anything did. */
    private suspend fun syncOnce(store: SyncStore): SyncProblem? {
        val account = meta.connectedAccount(store) ?: return null
        val backend = stores.getValue(store).open(account)
        var pulled = 0
        val problem =
            try {
                pulled = engine.sync(store, backend).pulled
                backend.copies?.let { copies.makeIfDue(store, it) }
                null
            } catch (_: SyncUnreachableException) {
                SyncProblem.Unreachable
            } catch (_: SyncSignInNeededException) {
                SyncProblem.SignInNeeded
            } catch (_: SyncStoreFullException) {
                SyncProblem.StoreFull
            } catch (_: NewerBackupException) {
                SyncProblem.NewerApp
            }
        // What came in goes on to the other stores. Theirs bring nothing new back, so this ends there.
        if (pulled > 0) connected().filter { it != store }.forEach { scheduler.syncNow(it) }
        // Disconnected while it ran: there's nothing to report to.
        if (meta.connectedAccount(store) != account) return null
        if (problem == null) {
            meta.delete(store.key(PROBLEM))
            rememberUsedBytes(store, backend)
        } else {
            meta.put(LocalMetaEntity(store.key(PROBLEM), problem.name))
        }
        return problem
    }

    /** The stores this device syncs with. */
    private suspend fun connected(): List<SyncStore> = stores.keys.filter { meta.connectedAccount(it) != null }

    /** Asks the store how much space it takes now; a store that can't say right now keeps the last answer. */
    private suspend fun rememberUsedBytes(
        store: SyncStore,
        backend: SyncBackend,
    ) {
        val used =
            try {
                backend.usedBytes()
            } catch (_: SyncUnreachableException) {
                null
            } ?: return
        meta.put(LocalMetaEntity(store.key(USED_BYTES), used.toString()))
    }

    private companion object {
        // Kept in local_meta for each store: how the last sync went.
        const val PROBLEM = "problem"
        const val SHOWN_AS = "shown_as"
        const val USED_BYTES = "used_bytes"

        /** How long after a sync coming back to Liora doesn't start another. */
        val JUST_NOW = 1.minutes
    }
}

/** Kept in local_meta for each store: each device chooses for itself whether and where it syncs. */
private const val ACCOUNT = "account"

/** The account this device syncs with in [store]; null while it doesn't. */
internal suspend fun LocalMetaDao.connectedAccount(store: SyncStore): String? = get(store.key(ACCOUNT))

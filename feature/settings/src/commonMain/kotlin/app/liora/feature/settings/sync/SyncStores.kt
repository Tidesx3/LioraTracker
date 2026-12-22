package app.liora.feature.settings.sync

import app.liora.core.data.sync.SyncProblem
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncState
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlin.time.Instant

/** How syncing goes with each store. */
internal data class SyncStores(
    val all: Map<SyncStore, SyncState>,
) {
    /** The ones Liora syncs with. */
    val connected: Map<SyncStore, SyncState> get() = all.filterValues { it.account != null }

    val needsYou: Boolean get() = all.values.any { it.needsYou }

    /**
     * The one whose news say most about all of them: one that needs the user, then one that's syncing, then the
     * one that went through longest ago. One out of reach comes last: away from home the server always is.
     */
    val telling: Pair<SyncStore, SyncState>?
        get() =
            connected.entries
                .minWithOrNull(
                    compareBy(
                        { (_, state) -> !state.needsYou },
                        { (_, state) -> !state.running },
                        { (_, state) -> state.problem == SyncProblem.Unreachable },
                        { (_, state) -> state.lastSynced ?: Instant.DISTANT_PAST },
                    ),
                )?.toPair()
}

internal fun SyncRepository.stores(): Flow<SyncStores> =
    combine(SyncStore.entries.map { store -> state(store).map { store to it } }) { SyncStores(it.toMap()) }

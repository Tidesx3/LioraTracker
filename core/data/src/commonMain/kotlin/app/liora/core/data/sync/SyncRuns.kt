package app.liora.core.data.sync

import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** What came of asking a store for a sync now, for someone waiting to see it. */
enum class SyncAnswer {
    /** Everything is in step. */
    Done,

    /** The store couldn't be reached. Syncing tries again by itself. */
    Unreachable,

    /** It hasn't begun: there's no network. It will once there is one. */
    Waiting,

    /** It takes longer than anyone wants to watch, and goes on in the background. */
    StillGoing,

    /** It can't go on until the user does something (see [SyncState.problem]). */
    NeedsYou,
}

/**
 * The syncs this process has begun and ended with each store. They run in the background, asked for by
 * whoever, so waiting for one means watching these: a sync that was already running answers as well.
 */
internal class SyncRuns {
    private val runs = MutableStateFlow(emptyMap<SyncStore, Runs>())

    fun began(store: SyncStore) = change(store) { it.copy(begun = it.begun + 1) }

    fun ended(
        store: SyncStore,
        problem: SyncProblem?,
    ) = change(store) { it.copy(ended = it.ended + 1, problem = problem) }

    /** Runs [ask], which asks the [stores] for a sync, and waits for how each goes. */
    suspend fun answers(
        stores: List<SyncStore>,
        ask: suspend () -> Unit,
    ): Map<SyncStore, SyncAnswer> {
        val before = runs.value

        fun Map<SyncStore, Runs>.of(store: SyncStore) = this[store] ?: Runs()

        fun Map<SyncStore, Runs>.hasEnded(store: SyncStore) = of(store).ended > before.of(store).ended

        fun Map<SyncStore, Runs>.hasBegun(store: SyncStore) = of(store).going || hasEnded(store)
        ask()
        withTimeoutOrNull(TO_BEGIN) { runs.first { now -> stores.all { now.hasBegun(it) } } }
        val begun = stores.filter { runs.value.hasBegun(it) }
        withTimeoutOrNull(TO_END) {
            // With one in step, the others don't get long: away from home the server never answers.
            runs.first { now ->
                begun.any { now.hasEnded(it) && now.of(it).problem == null } || begun.all { now.hasEnded(it) }
            }
            withTimeoutOrNull(FOR_THE_REST) { runs.first { now -> begun.all { now.hasEnded(it) } } }
        }
        val now = runs.value
        return stores.associateWith { store ->
            when {
                now.hasEnded(store) -> now.of(store).problem.answer()
                store in begun -> SyncAnswer.StillGoing
                else -> SyncAnswer.Waiting
            }
        }
    }

    private fun change(
        store: SyncStore,
        by: (Runs) -> Runs,
    ) = runs.update { it + (store to by(it[store] ?: Runs())) }

    /** How many syncs have begun and ended, and what kept the last one from going through. */
    private data class Runs(
        val begun: Int = 0,
        val ended: Int = 0,
        val problem: SyncProblem? = null,
    ) {
        val going: Boolean get() = begun > ended
    }

    private companion object {
        /** With a network, the background work begins at once. */
        val TO_BEGIN = 3.seconds
        val TO_END = 20.seconds
        val FOR_THE_REST = 4.seconds
    }
}

private fun SyncProblem?.answer(): SyncAnswer =
    when (this) {
        null -> SyncAnswer.Done
        SyncProblem.Unreachable -> SyncAnswer.Unreachable
        SyncProblem.SignInNeeded, SyncProblem.StoreFull, SyncProblem.NewerApp -> SyncAnswer.NeedsYou
    }

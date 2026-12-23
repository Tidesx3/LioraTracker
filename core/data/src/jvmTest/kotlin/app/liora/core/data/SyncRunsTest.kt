package app.liora.core.data

import app.liora.core.data.sync.SyncAnswer
import app.liora.core.data.sync.SyncProblem
import app.liora.core.data.sync.SyncRuns
import app.liora.core.model.SyncStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Waiting for syncs that run in the background: how they went, and how long anyone waits for them. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncRunsTest {
    private val runs = SyncRuns()

    @Test
    fun itAnswersOnceEveryStoreHas() =
        runTest {
            val answers =
                ask {
                    sync(HOME, takes = 2.seconds)
                    sync(DRIVE, takes = 1.seconds)
                }
            assertEquals(mapOf(HOME to SyncAnswer.Done, DRIVE to SyncAnswer.Done), answers)
            assertEquals(2, currentTime / 1_000)
        }

    @Test
    fun offlineNothingBegins() =
        runTest {
            // The background work only begins with a network.
            assertEquals(mapOf(HOME to SyncAnswer.Waiting, DRIVE to SyncAnswer.Waiting), ask {})
            assertEquals(3, currentTime / 1_000)
        }

    @Test
    fun aServerAwayFromHomeDoesntHoldUpDrivesAnswer() =
        runTest {
            val answers =
                ask {
                    sync(HOME, takes = 10.seconds, SyncProblem.Unreachable)
                    sync(DRIVE, takes = 1.seconds)
                }
            assertEquals(mapOf(HOME to SyncAnswer.StillGoing, DRIVE to SyncAnswer.Done), answers)
            assertEquals(5, currentTime / 1_000)
        }

    @Test
    fun outOfReachAtOnceWaitsForTheOther() =
        runTest {
            val answers =
                ask {
                    sync(HOME, takes = 1.seconds, SyncProblem.Unreachable)
                    sync(DRIVE, takes = 9.seconds)
                }
            assertEquals(mapOf(HOME to SyncAnswer.Unreachable, DRIVE to SyncAnswer.Done), answers)
            assertEquals(9, currentTime / 1_000)
        }

    @Test
    fun aLongSyncGoesOnWithoutAnyoneWatching() =
        runTest {
            val answers = ask(DRIVE) { sync(DRIVE, takes = 5.minutes) }
            assertEquals(mapOf(DRIVE to SyncAnswer.StillGoing), answers)
            assertEquals(20, currentTime / 1_000)
        }

    @Test
    fun oneThatWasAlreadyRunningAnswersToo() =
        runTest {
            sync(DRIVE, takes = 2.seconds)
            testScheduler.runCurrent()
            assertEquals(mapOf(DRIVE to SyncAnswer.Done), ask(DRIVE) {})
            assertEquals(2, currentTime / 1_000)
        }

    @Test
    fun howItWentBeforeIsNoAnswer() =
        runTest {
            runs.began(DRIVE)
            runs.ended(DRIVE, null)
            assertEquals(
                mapOf(DRIVE to SyncAnswer.NeedsYou),
                ask(DRIVE) { sync(DRIVE, takes = 1.seconds, SyncProblem.StoreFull) },
            )
        }

    private suspend fun ask(
        vararg stores: SyncStore = arrayOf(HOME, DRIVE),
        ask: suspend () -> Unit,
    ) = runs.answers(stores.toList(), ask)

    /** A sync in the background. */
    private fun TestScope.sync(
        store: SyncStore,
        takes: Duration,
        problem: SyncProblem? = null,
    ) {
        backgroundScope.launch {
            runs.began(store)
            delay(takes)
            runs.ended(store, problem)
        }
    }

    private companion object {
        val DRIVE = SyncStore.GoogleDrive
        val HOME = SyncStore.HomeServer
    }
}

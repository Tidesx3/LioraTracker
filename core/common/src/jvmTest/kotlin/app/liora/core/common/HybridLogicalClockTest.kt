package app.liora.core.common

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class HybridLogicalClockTest {
    private var wallMillis = 1_790_000_000_000
    private val clock =
        object : Clock {
            override fun now() = Instant.fromEpochMilliseconds(wallMillis)
        }
    private val hlc = HybridLogicalClock(clock) { "device-a" }

    @Test
    fun whoeverWaitsForTheDatabaseDoesntHoldUpWhoHasIt() =
        runTest {
            val database = CompletableDeferred<Unit>()
            var readers = 0
            // The first to start the clock has to wait for the database, which the second one has.
            val starting =
                HybridLogicalClock(clock) {
                    if (readers++ == 0) database.await()
                    "device-a"
                }
            val waiting = async { starting.now() }
            runCurrent()
            val first = starting.now()
            database.complete(Unit)
            assertTrue(waiting.await() > first)
        }

    @Test
    fun timestampsIncreaseWithinTheSameMillisecond() =
        runTest {
            val first = hlc.now()
            val second = hlc.now()
            assertEquals(first.millis, second.millis)
            assertEquals(first.counter + 1, second.counter)
            assertTrue(first.encoded < second.encoded)
        }

    @Test
    fun timestampsNeverGoBackwardsWhenTheWallClockDoes() =
        runTest {
            val before = hlc.now()
            wallMillis -= 5_000
            val after = hlc.now()
            assertTrue(after > before)
            assertTrue(after.encoded > before.encoded)
        }

    @Test
    fun receivingAFutureRemoteTimestampPushesLocalTimePastIt() =
        runTest {
            val remote = Hlc(millis = wallMillis + 60_000, counter = 3, node = "device-b")
            hlc.receive(remote)
            val local = hlc.now()
            assertTrue(local > remote)
            assertEquals("device-a", local.node)
        }

    @Test
    fun aRestartedClockStartsPastWhatItHadSeen() =
        runTest {
            val remote = Hlc(millis = wallMillis + 60_000, counter = 3, node = "device-b")
            val restarted = HybridLogicalClock(clock, seen = { remote }) { "device-a" }
            val local = restarted.now()
            assertTrue(local > remote)
            assertEquals("device-a", local.node)
        }

    @Test
    fun receivingAFullCounterMovesToTheNextMillisecond() =
        runTest {
            val remote = Hlc(millis = wallMillis + 60_000, counter = 0xFFFF, node = "device-b")
            hlc.receive(remote)
            val local = hlc.now()
            assertTrue(local > remote)
            assertTrue(local.encoded > remote.encoded)
        }

    @Test
    fun encodingRoundTripsAndSortsLikeComparison() {
        val stamps =
            listOf(
                Hlc(1_790_000_000_000, 0, "b"),
                Hlc(1_790_000_000_000, 10, "a"),
                Hlc(1_790_000_000_001, 0, "a"),
                Hlc(999, 0xFFFF, "z"),
            )
        stamps.forEach { assertEquals(it, Hlc.parse(it.encoded)) }
        assertEquals(stamps.sorted(), stamps.sortedBy { it.encoded })
    }
}

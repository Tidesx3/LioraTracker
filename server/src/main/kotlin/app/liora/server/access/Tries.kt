package app.liora.server.access

import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** Counts wrong tries per address, so nobody can go through passwords or codes one after the other. */
class Tries(
    private val clock: Clock,
) {
    private val wrong = mutableMapOf<String, List<Instant>>()

    @Synchronized
    fun mayTry(address: String): Boolean = recent(address).size < MAX

    @Synchronized
    fun failed(address: String) {
        // Whoever makes up addresses mustn't fill the memory with them.
        if (wrong.size > MAX_ADDRESSES) wrong.keys.toList().forEach { if (recent(it).isEmpty()) wrong -= it }
        wrong[address] = recent(address) + clock.now()
    }

    @Synchronized
    fun succeeded(address: String) {
        wrong -= address
    }

    private fun recent(address: String): List<Instant> {
        val since = clock.now() - WITHIN
        return wrong[address].orEmpty().filter { it > since }
    }

    companion object {
        const val MAX = 10
        val WITHIN = 10.minutes
        private const val MAX_ADDRESSES = 1_000
    }
}

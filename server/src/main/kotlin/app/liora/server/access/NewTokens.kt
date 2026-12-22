package app.liora.server.access

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * The tokens agents just got, for the page that shows them once. They're in memory only, for a few minutes, and only
 * for the browser that let the agent in: everywhere else there are just their hashes.
 */
class NewTokens(
    private val clock: Clock,
) {
    private val tokens = ConcurrentHashMap<String, NewToken>()

    fun keep(
        agent: String,
        browser: String,
        token: String,
    ) {
        forgetOld()
        tokens[agent] = NewToken(browser, token, until = clock.now() + SHOWN_FOR)
    }

    fun find(
        agent: String,
        browser: String,
    ): String? {
        forgetOld()
        return tokens[agent]?.takeIf { it.browser == browser }?.token
    }

    fun forget(agent: String) {
        tokens.remove(agent)
    }

    private fun forgetOld() {
        val now = clock.now()
        tokens.values.removeIf { it.until <= now }
    }

    private class NewToken(
        val browser: String,
        val token: String,
        val until: Instant,
    )

    private companion object {
        val SHOWN_FOR = 10.minutes
    }
}

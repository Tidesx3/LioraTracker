package app.liora.server.access

import app.liora.sync.server.ServerProtocol
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

/** A code to show, and until when it's good for. */
data class ShownCode(
    val text: String,
    val until: Instant,
)

/**
 * A code that lets someone in once: a phone (from the server's page), or the person setting the password (from the
 * server's log). There's one at a time, only from when it's shown, and a few wrong tries end it.
 */
class OneTimeCode(
    private val validFor: Duration,
    private val clock: Clock,
    private val random: SecureRandom = SecureRandom(),
) {
    private var code: ShownCode? = null
    private var wrongTries = 0

    /** The code to show: the current one, or a new one when that was used or is about to run out. */
    @Synchronized
    fun show(): ShownCode {
        val now = clock.now()
        return code?.takeIf { it.until - now > validFor / 2 } ?: ShownCode(newCode(), now + validFor).also {
            code = it
            wrongTries = 0
        }
    }

    /** Whether [typed] is the code; if so, it's used up. */
    @Synchronized
    fun use(typed: String): Boolean {
        val current = code?.takeIf { it.until > clock.now() } ?: return false
        val right = sameText(ServerProtocol.plainCode(typed), ServerProtocol.plainCode(current.text))
        if (!right) wrongTries++
        if (right || wrongTries >= MAX_TRIES) code = null
        return right
    }

    private fun newCode(): String {
        val letters = List(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        return letters.chunked(LENGTH / 2).joinToString("-")
    }

    private companion object {
        /** Without the letters and digits people mix up: 0 and O, 1, I and L. */
        const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
        const val LENGTH = 8
        const val MAX_TRIES = 5
    }
}

/** Compares without giving away, by how long it takes, how much of it was right. */
internal fun sameText(
    one: String,
    other: String,
): Boolean = MessageDigest.isEqual(one.encodeToByteArray(), other.encodeToByteArray())

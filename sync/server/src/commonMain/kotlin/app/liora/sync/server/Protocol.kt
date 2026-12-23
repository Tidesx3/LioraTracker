package app.liora.sync.server

import app.liora.core.common.hmacSha256
import app.liora.core.common.sha256
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What a phone and the server at home say to each other, for both sides.
 *
 * A phone is let in with a one-time code ([PairRequest]) and gets a token, which goes with every request. The
 * server keeps only the token's hash. Before a phone sends anything, it asks the server to prove it's the one it
 * paired with ([HELLO], [proof]): a home address like 192.168.1.10 is someone else's machine on another network,
 * and that one shouldn't get the token, let alone the training.
 */
object ServerProtocol {
    const val ROOT = "/api/sync/v1"
    const val PAIR = "$ROOT/pair"
    const val HELLO = "$ROOT/hello"
    const val STATUS = "$ROOT/status"
    const val BATCHES = "$ROOT/batches"
    const val SNAPSHOT = "$ROOT/snapshot"
    const val IMAGES = "$ROOT/images"
    const val DEVICE = "$ROOT/device"

    const val AFTER = "after"
    const val DEVICE_ID = "device"
    const val NONCE = "nonce"

    /** The page the QR code opens in a browser, with the code after the `#`, which browsers keep to themselves. */
    const val PAIR_PAGE = "/pair"

    val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    /** What the server keeps of a [token]: enough to recognize it, not to use it. */
    fun hash(token: String): ByteArray = sha256(token.encodeToByteArray())

    /** What only a server that knows the token's [hash] can answer to a [nonce]. */
    fun proof(
        hash: ByteArray,
        nonce: String,
    ): String = hmacSha256(hash, "$PROOF$nonce".encodeToByteArray()).toHexString()

    /** A code as it's compared: people type it with or without the dash, and in small letters. */
    fun plainCode(typed: String): String = typed.uppercase().filter { it.isLetterOrDigit() }

    private const val PROOF = "liora-server:"
}

@Serializable
data class PairRequest(
    val code: String,
    /** The phone's own id, which its batches carry too. */
    val device: String,
    /** What it's called in the server's list. */
    val name: String,
    /** The phone's language tag, like "de-DE": where its weeks start, they start for the server too. */
    val language: String? = null,
)

@Serializable
data class PairResponse(
    /** The server's id: the same wherever it moves to, another once it starts from nothing. */
    val server: String,
    val token: String,
)

@Serializable
data class HelloResponse(
    val server: String,
    val proof: String,
)

/** The batches a phone hasn't read, by their numbers, oldest first, and the cursor once it has. */
@Serializable
data class BatchList(
    val batches: List<Long>,
    val cursor: Long,
)

@Serializable
data class StatusResponse(
    val usedBytes: Long,
    val wantsSnapshot: Boolean,
)

/** Why the server said no, so a phone can tell Liora's server from whatever else answers at an address. */
@Serializable
data class ErrorResponse(
    val liora: Reason,
) {
    @Serializable
    enum class Reason { UnknownDevice, WrongCode, TooManyTries, Invalid, NotFound, TooLarge, Full }
}

package app.liora.core.data.sync

/** How pairing this device with the user's own server went. */
sealed interface PairingResult {
    /** The server let this device in. [server] tells it from any other, wherever it moves to. */
    data class Paired(
        val server: String,
        val address: String,
    ) : PairingResult

    /** The code is wrong, was used, or is too old. */
    data object WrongCode : PairingResult

    /** No Liora server answers there. */
    data object Unreachable : PairingResult

    /** This isn't an address Liora connects to, or would send the training unprotected over the internet. */
    data class BadAddress(
        val reason: Reason,
    ) : PairingResult {
        enum class Reason { NotAnAddress, NeedsHttps }
    }
}

/** An address and a one-time code, as the server's QR code holds them. */
data class PairingCode(
    val address: String,
    val code: String,
)

/** Pairs this device with the user's own Liora server, which then is a store to sync with. */
interface HomeServerPairing {
    /** What a scanned QR code says; null when it isn't one of a Liora server's. */
    fun read(scanned: String): PairingCode?

    /** Whether [address] is likely in the home network, for which Android 17 wants the user's permission first. */
    fun isAtHome(address: String): Boolean

    /** Asks the server at [address] to let this device in, with the [code] it shows. */
    suspend fun pair(
        address: String,
        code: String,
    ): PairingResult
}

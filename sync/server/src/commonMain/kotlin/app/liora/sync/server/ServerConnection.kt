package app.liora.sync.server

import kotlinx.serialization.Serializable

/** How this phone gets into the server it's paired with; kept as the store's secret, on this phone only. */
@Serializable
internal data class ServerConnection(
    val address: String,
    /** The server's id, so a server started from nothing isn't taken for the one before it. */
    val server: String,
    val device: String,
    val token: String,
)

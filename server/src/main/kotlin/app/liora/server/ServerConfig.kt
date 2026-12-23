package app.liora.server

import java.nio.file.Path
import kotlin.io.path.Path

/** Where the server keeps everything and how it's reached, from the environment (docs/server.md). */
data class ServerConfig(
    /** One folder for everything, on a local disk: SQLite doesn't belong on a network share. */
    val data: Path,
    val port: Int = DEFAULT_PORT,
    /** The address phones use, when it isn't the one the page was opened at. */
    val url: String? = null,
) {
    val database: Path get() = data.resolve("liora.db")
    val serverDatabase: Path get() = data.resolve("server.db")
    val store: Path get() = data.resolve("store")
    val backups: Path get() = data.resolve("backups")

    /** The exercises' pictures, which are fetched again when they're gone. */
    val pictures: Path get() = data.resolve("pictures")

    /** Copies from before an agent changed something. */
    val copiesBeforeAgents: Path get() = backups.resolve("before-agents")

    companion object {
        /** LIOR on a phone's keys. */
        const val DEFAULT_PORT = 5467

        fun from(environment: Map<String, String>): ServerConfig =
            ServerConfig(
                data = Path(environment["LIORA_DATA"]?.takeIf { it.isNotBlank() } ?: "data"),
                port =
                    environment["LIORA_PORT"]?.takeIf { it.isNotBlank() }?.let { port ->
                        requireNotNull(port.toIntOrNull()) { "LIORA_PORT isn't a port: $port" }
                    } ?: DEFAULT_PORT,
                url = environment["LIORA_URL"]?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() },
            )
    }
}

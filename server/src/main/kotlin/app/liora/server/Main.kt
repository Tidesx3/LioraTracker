package app.liora.server

import app.liora.server.access.AccessKind
import app.liora.server.access.Password
import app.liora.server.access.ServerDatabase
import app.liora.server.http.liora
import io.ktor.server.application.ServerReady
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import java.net.BindException
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.system.exitProcess

/** Runs the server, or `reset-password` when it's been forgotten. */
fun main(args: Array<String>) {
    val config = ServerConfig.from(System.getenv())
    when (args.firstOrNull()) {
        null -> {
            serve(config)
        }

        "reset-password" -> {
            resetPassword(config)
        }

        else -> {
            System.err.println("Usage: liora-server [reset-password]")
            exitProcess(2)
        }
    }
}

private val log = LoggerFactory.getLogger("app.liora.server")

private fun serve(config: ServerConfig) {
    // Two servers on one folder would hand out the same numbers twice.
    val lock =
        try {
            FileChannel.open(config.data.createDirectories().resolve("lock"), CREATE, WRITE).tryLock()
        } catch (_: AccessDeniedException) {
            // In Docker that's a folder of the host's that belongs to someone else.
            System.err.println(
                "Liora may not write to ${config.data}. It has to belong to the user the server runs as.",
            )
            exitProcess(1)
        }
    if (lock == null) {
        System.err.println("Another Liora server is using ${config.data}.")
        exitProcess(1)
    }
    val server = LioraServer(config)
    val http = embeddedServer(CIO, port = config.port, host = "0.0.0.0") { liora(server) }
    Runtime.getRuntime().addShutdownHook(
        Thread {
            http.stop(GRACE_MS, STOP_MS)
            server.close()
            lock.release()
        },
    )
    http.monitor.subscribe(ServerReady) {
        log.info("Liora {} listens on port {} and keeps everything in {}", version(), config.port, config.data)
        server.start()
    }
    try {
        http.start(wait = true)
    } catch (e: CancellationException) {
        if (e.cause !is BindException) throw e
        System.err.println("Port ${config.port} is taken by another program. LIORA_PORT sets a different one.")
        exitProcess(1)
    }
}

/** Takes the password away and signs every browser out; the server then asks for a new one. It may be running. */
private fun resetPassword(config: ServerConfig) {
    if (!config.serverDatabase.exists()) {
        System.err.println("There's no server in ${config.data}.")
        exitProcess(1)
    }
    val database = ServerDatabase.open(config.serverDatabase)
    runBlocking {
        Password(database.settingDao()).forget()
        database.accessDao().removeAll(AccessKind.Browser)
    }
    database.close()
    println("The password is gone. Open the server's page to set a new one; the code for it is in the server's log.")
}

/** Liora's version, the app's too. */
internal fun version(): String =
    checkNotNull(LioraServer::class.java.getResourceAsStream("/version.txt")) { "version.txt is missing" }
        .bufferedReader()
        .use { it.readText().trim() }

private const val GRACE_MS = 1_000L
private const val STOP_MS = 5_000L

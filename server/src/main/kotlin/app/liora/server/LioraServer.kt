package app.liora.server

import app.liora.server.access.Access
import app.liora.server.access.OneTimeCode
import app.liora.server.access.Password
import app.liora.server.access.ServerDatabase
import app.liora.server.access.ShownCode
import app.liora.server.access.Tries
import app.liora.server.agents.Changes
import app.liora.server.agents.CopiesBeforeAgents
import app.liora.server.backup.NightlyBackups
import app.liora.server.liora.ServerLiora
import app.liora.server.store.BatchStore
import app.liora.server.store.ExercisePictures
import app.liora.server.store.downloaded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import org.slf4j.LoggerFactory
import kotlin.io.path.createDirectories
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/** Everything the server is made of, over the folder in [config]. */
class LioraServer(
    val config: ServerConfig,
    val clock: Clock = Clock.System,
    snapshotAfter: Int = BatchStore.SNAPSHOT_AFTER,
    /** Where the days here begin and end: the container's time zone (docs/server.md). */
    val zone: () -> TimeZone = TimeZone.Companion::currentSystemDefault,
    /** Gets what's at an address on the internet; null when nothing is there. */
    download: suspend (url: String) -> ByteArray? = ::downloaded,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Before anything opens a file in it. */
    private val folder = config.data.createDirectories()
    private val database = ServerDatabase.open(config.serverDatabase)

    val store = BatchStore(folder.resolve("store"), snapshotAfter)
    val liora = ServerLiora(config.database, store, clock, zone)
    val pictures = ExercisePictures(config.pictures, clock, download)
    val access = Access(database.accessDao(), clock)
    val password = Password(database.settingDao())
    val tries = Tries(clock)

    /** Lets a phone in. */
    val pairingCode = OneTimeCode(PAIRING_CODE_FOR, clock)

    /** Lets whoever runs the server set its password: it's only in the log. */
    val setupCode = OneTimeCode(SETUP_CODE_FOR, clock)
    val backups =
        NightlyBackups(
            path = config.backups,
            liora = liora.backups,
            settings = database.settingDao(),
            copyServer = { ServerDatabase.copy(config.serverDatabase, it) },
            clock = clock,
            zone = zone,
        )

    val copiesBeforeAgents = CopiesBeforeAgents(config.copiesBeforeAgents, liora.backups, clock, zone)

    /** What agents change. */
    val changes =
        Changes(
            liora = liora,
            log = database.changeDao(),
            copies = copiesBeforeAgents,
            clock = clock,
        )

    fun start() {
        liora.start(scope)
        scope.launch { backups.run() }
        scope.launch { changes.keepTidy() }
        scope.launch {
            access.forgetOldBrowsers()
            if (!password.isSet()) showSetupCode()
        }
    }

    private var logged: ShownCode? = null

    /** Writes the code for setting the password to the log, unless the one that's there is still good. */
    @Synchronized
    fun showSetupCode() {
        val code = setupCode.show()
        if (code == logged) return
        logged = code
        log.info("Open the server's page (port {}) and set its password with this code: {}", config.port, code.text)
    }

    /** Everything stops first: a database closed under someone still reading it takes the whole process down. */
    override fun close() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        liora.close()
        database.close()
    }

    private companion object {
        val PAIRING_CODE_FOR = 20.minutes
        val SETUP_CODE_FOR = 2.days
        val log = LoggerFactory.getLogger(LioraServer::class.java)
    }
}

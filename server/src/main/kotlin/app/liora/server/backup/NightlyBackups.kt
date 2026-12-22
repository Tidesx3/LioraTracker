package app.liora.server.backup

import app.liora.core.data.backup.BackupRepository
import app.liora.core.data.backup.ExportFileException
import app.liora.core.data.backup.InvalidBackupException
import app.liora.server.access.ServerSettingDao
import app.liora.server.access.ServerSettingEntity
import app.liora.server.store.UNFINISHED
import app.liora.server.store.moveIntoPlace
import app.liora.server.store.writeWhole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.fileSize
import kotlin.io.path.name
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Backups in [path], every night when something changed (see [BackupFolder]). The phone's own backup file doesn't hold
 * who's let in to the server: [copyServer] copies that beside it.
 */
class NightlyBackups(
    path: Path,
    private val liora: BackupRepository,
    private val settings: ServerSettingDao,
    private val copyServer: (Path) -> Unit,
    private val clock: Clock,
    private val zone: () -> TimeZone = TimeZone.Companion::currentSystemDefault,
) {
    private val folder = BackupFolder(path, zone)
    private val mutex = Mutex()

    /** Whether the last try failed, for the server's page: a backup nobody notices is missing is no use. */
    @Volatile
    var failed: Boolean = false
        private set

    /** The backups there are, newest first. */
    suspend fun all(): List<BackupFile> = withContext(Dispatchers.IO) { folder.all() }

    /** Where the backup called [name] is; null when there's none. */
    suspend fun find(name: String): Path? = withContext(Dispatchers.IO) { folder.find(name) }

    /**
     * Looks every few minutes whether the night's backup is due, so one missed while the server was off is made up
     * for.
     */
    suspend fun run() {
        while (true) {
            makeIfDue()
            delay(LOOK_EVERY)
        }
    }

    /** Makes the night's backup, unless it's been made or nothing changed since the last. */
    suspend fun makeIfDue() {
        val lookedAt = settings.get(LOOKED_AT)?.toLongOrNull()?.let(Instant::fromEpochMilliseconds)
        if (lookedAt != null && lookedAt >= lastNight()) return
        val fingerprint = liora.fingerprint()
        if (fingerprint == null || (fingerprint == settings.get(FINGERPRINT) && all().isNotEmpty())) {
            looked()
        } else {
            make()
        }
    }

    /** Makes a backup now; null when there's nothing to back up yet, or it failed. */
    suspend fun make(): BackupFile? =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val fingerprint = liora.fingerprint() ?: return@withContext null
                    val made = write()
                    // Only now that the new one is there.
                    folder.thinOut()
                    settings.put(ServerSettingEntity(FINGERPRINT, fingerprint))
                    looked()
                    failed = false
                    log.info("Backed up to {}", made.name)
                    made
                } catch (e: IOException) {
                    gaveUp(e)
                } catch (e: ExportFileException) {
                    gaveUp(e)
                } catch (e: InvalidBackupException) {
                    gaveUp(e)
                }
            }
        }

    private fun gaveUp(cause: Exception): BackupFile? {
        failed = true
        log.error("The backup failed", cause)
        return null
    }

    private suspend fun write(): BackupFile {
        val files = folder.next(clock.now())
        val unfinished = files.phones.resolveSibling(files.phones.name + UNFINISHED).absolutePathString()
        liora.backUp(unfinished)
        // One that can't be read back is no backup.
        liora.read(unfinished)
        writeWhole(files.server) { copyServer(it) }
        moveIntoPlace(Path(unfinished), files.phones)
        return BackupFile(files.phones.name, files.madeAt, files.phones.fileSize())
    }

    private suspend fun looked() =
        settings.put(ServerSettingEntity(LOOKED_AT, clock.now().toEpochMilliseconds().toString()))

    /** The last time it was [AT] o'clock. */
    private fun lastNight(): Instant {
        val zone = zone()
        val now = clock.now()
        val today = now.toLocalDateTime(zone).date
        return today.atTime(AT).toInstant(zone).takeIf { it <= now }
            ?: today.minus(1, DateTimeUnit.DAY).atTime(AT).toInstant(zone)
    }

    companion object {
        /** When everyone's asleep, and after the clocks have changed on the nights they do. */
        val AT = LocalTime(3, 0)
        private val LOOK_EVERY = 10.minutes
        private const val FINGERPRINT = "backup_fingerprint"
        private const val LOOKED_AT = "backup_looked_at"
        private val log = LoggerFactory.getLogger(NightlyBackups::class.java)
    }
}

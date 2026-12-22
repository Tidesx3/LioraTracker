package app.liora.server.agents

import app.liora.core.data.backup.BackupRepository
import app.liora.core.data.backup.ExportFileException
import app.liora.server.backup.BackupFile
import app.liora.server.backup.BackupFolder
import app.liora.server.store.UNFINISHED
import app.liora.server.store.moveIntoPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.name
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/** The copy from before a change couldn't be made, so the change wasn't either. */
class NoCopyException(
    cause: Exception,
) : Exception("No copy could be made", cause)

/**
 * Copies of everything from before an agent changed something, in [path], apart from the nightly backups so neither
 * thins out the other. They're the same files without the photos' images, which the server never deletes.
 */
class CopiesBeforeAgents(
    path: Path,
    private val liora: BackupRepository,
    private val clock: Clock,
    zone: () -> TimeZone,
) {
    private val folder = BackupFolder(path, zone)

    /** The copies there are, newest first. */
    suspend fun all(): List<BackupFile> = withContext(Dispatchers.IO) { folder.all() }

    /** Where the copy called [name] is; null when there's none. */
    suspend fun find(name: String): Path? = withContext(Dispatchers.IO) { folder.find(name) }

    /**
     * Makes sure there's a copy from before what an agent is about to change; what it does in one go shares one.
     * Throws [NoCopyException] when it can't be made.
     */
    suspend fun ensure() =
        withContext(Dispatchers.IO) {
            try {
                val now = clock.now()
                val newest = folder.all().firstOrNull()
                // One from the future is from before the clock was set right.
                if (newest != null && newest.madeAt <= now && now - newest.madeAt < SHARED_FOR) return@withContext
                val target = folder.next(now).phones
                val unfinished = target.resolveSibling(target.name + UNFINISHED).absolutePathString()
                liora.backUp(unfinished, images = false)
                moveIntoPlace(Path(unfinished), target)
            } catch (e: IOException) {
                throw NoCopyException(e)
            } catch (e: ExportFileException) {
                throw NoCopyException(e)
            }
        }

    suspend fun deleteOld() =
        withContext(Dispatchers.IO) {
            val since = clock.now() - KEPT_FOR
            folder.thinOut { all -> all.filter { it.madeAt >= since } }
        }

    companion object {
        val SHARED_FOR = 10.minutes
        val KEPT_FOR = 30.days
    }
}

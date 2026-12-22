package app.liora.server.backup

import app.liora.core.domain.copiesToKeep
import app.liora.server.store.UNFINISHED
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format
import kotlinx.datetime.format.char
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.time.Instant

/** A backup on the server's disk: a ZIP that restores on any phone. */
data class BackupFile(
    val name: String,
    val madeAt: Instant,
    val bytes: Long,
)

/** The two files a backup made at [madeAt] goes into. */
internal class BackupFiles(
    val madeAt: Instant,
    /** The phone's own backup file. */
    val phones: Path,
    /** What that doesn't hold: who's let in to the server. */
    val server: Path,
)

/**
 * The backups in [path], named after when they were made: `liora-<day>-<time>.zip`, and `server-<day>-<time>.db`
 * beside it. They're thinned out like the copies in Google Drive (see [copiesToKeep]).
 */
internal class BackupFolder(
    private val path: Path,
    private val zone: () -> TimeZone,
) {
    /** The backups there are, newest first. */
    fun all(): List<BackupFile> {
        if (!path.exists()) return emptyList()
        return path
            .listDirectoryEntries("$PHONES*.zip")
            .mapNotNull { file ->
                val madeAt = file.name.stamp()?.let { STAMP.parseOrNull(it) } ?: return@mapNotNull null
                BackupFile(file.name, madeAt.toInstant(zone()), file.fileSize())
            }.sortedByDescending { it.madeAt }
    }

    /** Where the backup called [name] is; null when there's none, whatever else has that name. */
    fun find(name: String): Path? = all().firstOrNull { it.name == name }?.let { path.resolve(it.name) }

    /** Where a backup made at [now] goes. What an earlier one left unfinished is cleared away. */
    fun next(now: Instant): BackupFiles {
        path.createDirectories()
        path.listDirectoryEntries("*$UNFINISHED").forEach { it.deleteIfExists() }
        val stamp = now.toLocalDateTime(zone()).format(STAMP)
        return BackupFiles(now, phones = path.resolve("$PHONES$stamp.zip"), server = path.resolve("$SERVER$stamp.db"))
    }

    /** Deletes the ones not worth [keeping]: neither recent nor the one kept for their week or month. */
    fun thinOut(keeping: (List<BackupFile>) -> List<BackupFile> = { all -> copiesToKeep(all, zone()) { it.madeAt } }) {
        if (!path.exists()) return
        val kept = keeping(all()).map { it.name.stamp() }.toSet()
        for (file in path.listDirectoryEntries()) {
            val stamp = file.name.stamp() ?: continue
            if (stamp !in kept) file.deleteIfExists()
        }
    }

    /** The day and time in a backup's name; null for files that aren't one. */
    private fun String.stamp(): String? = NAME.matchEntire(this)?.groupValues?.get(1)

    private companion object {
        const val PHONES = "liora-"
        const val SERVER = "server-"
        val NAME = Regex("(?:$PHONES|$SERVER)(\\d{4}-\\d{2}-\\d{2}-\\d{4})\\.(?:zip|db)")
        val STAMP =
            LocalDateTime.Format {
                year()
                char('-')
                monthNumber()
                char('-')
                day()
                char('-')
                hour()
                minute()
            }
    }
}

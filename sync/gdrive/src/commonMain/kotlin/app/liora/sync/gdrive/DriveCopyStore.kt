package app.liora.sync.gdrive

import app.liora.core.common.gunzip
import app.liora.core.common.gzip
import app.liora.core.data.backup.CopyCounts
import app.liora.core.data.backup.CopyStore
import app.liora.core.data.backup.DatedCopy
import app.liora.core.data.sync.SyncUnreachableException
import kotlin.time.Instant

/**
 * Dated copies in the app data folder, beside the batches: `copy-<when>.json.gz`, e.g.
 * `copy-2026-12-22T07-15-00Z.json.gz`. What's in one is in its properties, so listing them reads no file.
 */
internal class DriveCopyStore(
    private val folder: AppDataFolder,
) : CopyStore {
    override suspend fun copies(): List<DatedCopy> =
        reading { folder.list("${has(KIND, COPY)} and trashed = false") }.mapNotNull { it.datedCopy() }

    override suspend fun read(id: String): ByteArray? =
        try {
            reading { gunzip(folder.download(id)) }
        } catch (_: MissingFileException) {
            null
        }

    override suspend fun add(
        madeAt: Instant,
        fingerprint: String,
        counts: CopyCounts,
        content: ByteArray,
    ) {
        val at = Instant.fromEpochSeconds(madeAt.epochSeconds).toString().replace(':', '-')
        val properties =
            mapOf(
                KIND to COPY,
                MADE_AT to madeAt.toEpochMilliseconds().toString(),
                FINGERPRINT to fingerprint,
                WORKOUTS to counts.workouts.toString(),
                ROUTINES to counts.routines.toString(),
                EXERCISES to counts.customExercises.toString(),
                MEASUREMENTS to counts.measurements.toString(),
                PHOTOS to counts.photos.toString(),
            )
        folder.create("$COPY-$at.json.gz", properties, gzip(content))
    }

    override suspend fun delete(id: String) = folder.delete(id)

    /**
     * Someone is looking at the copies here, not a background sync: whatever Drive has against it, it couldn't
     * be reached.
     */
    private suspend fun <T> reading(block: suspend () -> T): T =
        try {
            block()
        } catch (e: DriveException) {
            throw if (e.status == NOT_FOUND) MissingFileException() else SyncUnreachableException("Drive refused", e)
        }

    private class MissingFileException : Exception()

    private companion object {
        const val COPY = "copy"
        const val MADE_AT = "madeAt"
        const val FINGERPRINT = "fingerprint"
        const val WORKOUTS = "workouts"
        const val ROUTINES = "routines"
        const val EXERCISES = "exercises"
        const val MEASUREMENTS = "measurements"
        const val PHOTOS = "photos"
        const val NOT_FOUND = 404

        fun DriveFile.datedCopy(): DatedCopy? {
            val madeAt = properties[MADE_AT]?.toLongOrNull()
            if (properties[KIND] != COPY || madeAt == null) return null

            fun count(key: String) = properties[key]?.toIntOrNull() ?: 0
            return DatedCopy(
                id = id,
                madeAt = Instant.fromEpochMilliseconds(madeAt),
                fingerprint = properties[FINGERPRINT].orEmpty(),
                counts =
                    CopyCounts(
                        workouts = count(WORKOUTS),
                        routines = count(ROUTINES),
                        customExercises = count(EXERCISES),
                        measurements = count(MEASUREMENTS),
                        photos = count(PHOTOS),
                    ),
            )
        }
    }
}

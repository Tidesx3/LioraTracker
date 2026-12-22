package app.liora.server.store

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import kotlin.io.path.deleteIfExists
import kotlin.io.path.moveTo

/** Ends the names of files still being written. */
internal const val UNFINISHED = ".part"

/**
 * Writes [target] by way of a file beside it, so it's there whole or not at all, and only once it's really on the
 * disk: a phone told that its workout has arrived never sends it again, and the power may go a second later.
 */
internal inline fun writeWhole(
    target: Path,
    write: (Path) -> Unit,
) {
    val unfinished = target.resolveSibling(target.fileName.toString() + UNFINISHED)
    try {
        write(unfinished)
        moveIntoPlace(unfinished, target)
    } finally {
        unfinished.deleteIfExists()
    }
}

/** Puts a finished file where it belongs; see [writeWhole]. */
internal fun moveIntoPlace(
    finished: Path,
    target: Path,
) {
    FileChannel.open(finished, WRITE).use { it.force(true) }
    finished.moveTo(target, ATOMIC_MOVE, REPLACE_EXISTING)
    try {
        FileChannel.open(target.parent, READ).use { it.force(true) }
    } catch (_: IOException) {
        // Windows doesn't open folders; there the name is as safe as it gets.
    }
}

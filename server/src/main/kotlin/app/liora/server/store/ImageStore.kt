package app.liora.server.store

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.fileSize
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes

/** Images as files in [folder], each under a name of its own. */
class ImageStore(
    private val folder: Path,
) {
    private val mutex = Mutex()

    init {
        folder.createDirectories()
        folder.listDirectoryEntries("*$UNFINISHED").forEach { it.deleteIfExists() }
    }

    suspend fun put(
        name: String,
        content: ByteArray,
    ) = changing { writeWhole(file(name)) { it.writeBytes(content) } }

    /** The image called [name]; null when there's none. */
    suspend fun get(name: String): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                file(name).readBytes()
            } catch (_: NoSuchFileException) {
                null
            }
        }

    suspend fun usedBytes(): Long = changing { folder.listDirectoryEntries().sumOf { it.fileSize() } }

    private suspend fun <T> changing(block: () -> T): T = withContext(Dispatchers.IO) { mutex.withLock { block() } }

    private fun file(name: String): Path {
        require(BatchStore.isSafeName(name)) { "Not an image's name" }
        return folder.resolve(name)
    }
}

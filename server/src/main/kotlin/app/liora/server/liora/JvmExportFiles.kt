package app.liora.server.liora

import app.liora.core.data.backup.ArchiveWriter
import app.liora.core.data.backup.ExportFileException
import app.liora.core.data.backup.ExportFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.io.path.Path
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Backups as files on the server's disk, by their paths, in the same ZIP the phone writes. */
internal class JvmExportFiles : ExportFiles {
    override suspend fun writeText(
        destination: String,
        text: String,
    ) = io { Path(destination).writeText(text) }

    override suspend fun readText(source: String): String = io { Path(source).readText() }

    override suspend fun writeArchive(
        destination: String,
        entries: suspend ArchiveWriter.() -> Unit,
    ) = io {
        ZipOutputStream(Path(destination).outputStream().buffered()).use { zip ->
            ArchiveWriter { name, bytes -> zip.putEntry(name, bytes) }.entries()
        }
    }

    override suspend fun readArchive(
        source: String,
        names: Set<String>,
        onEntry: suspend (name: String, bytes: ByteArray) -> Unit,
    ) = io {
        val remaining = names.toMutableSet()
        ZipInputStream(Path(source).inputStream().buffered()).use { zip ->
            while (remaining.isNotEmpty()) {
                val entry = zip.nextEntryOrNull() ?: break
                if (remaining.remove(entry.name)) onEntry(entry.name, zip.readBytes())
            }
        }
    }

    private suspend fun <T> io(block: suspend () -> T): T =
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: IOException) {
                throw ExportFileException(e)
            }
        }
}

private fun ZipOutputStream.putEntry(
    name: String,
    bytes: ByteArray,
) {
    val entry = ZipEntry(name)
    if (name.endsWith(".jpg")) {
        // JPEGs are compressed already; deflating them again only costs time.
        entry.method = ZipEntry.STORED
        entry.size = bytes.size.toLong()
        entry.compressedSize = bytes.size.toLong()
        entry.crc = CRC32().apply { update(bytes) }.value
    }
    putNextEntry(entry)
    write(bytes)
    closeEntry()
}

/** The next entry; null at the end, and for a file that isn't a ZIP archive at all. */
private fun ZipInputStream.nextEntryOrNull(): ZipEntry? =
    try {
        nextEntry
    } catch (_: ZipException) {
        null
    }

package app.liora.core.data

import app.liora.core.data.backup.ArchiveWriter
import app.liora.core.data.backup.CopyCounts
import app.liora.core.data.backup.CopyStore
import app.liora.core.data.backup.DatedCopy
import app.liora.core.data.backup.ExportFileException
import app.liora.core.data.backup.ExportFiles
import app.liora.core.data.sync.PulledBatches
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncScheduler
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Instant

/** The way into [backend]; [failure] is thrown by pulls while it's set. */
internal class FakeAccess(
    override val store: SyncStore,
    private val backend: InMemoryStore,
) : SyncStoreAccess {
    var failure: Exception? = null
    val forgotten = mutableListOf<String>()

    override fun open(account: String): SyncBackend =
        failure?.let { error ->
            object : SyncBackend by backend {
                override suspend fun pull(
                    deviceId: String,
                    cursor: String?,
                ): PulledBatches = throw error
            }
        } ?: backend

    override suspend fun forget(account: String) {
        forgotten += account
    }
}

/** Notes the syncs asked for: tests run them themselves. */
internal class FakeScheduler : SyncScheduler {
    val started = mutableSetOf<SyncStore>()
    val asked = mutableListOf<SyncStore>()

    /** What asking for a sync sets off, if anything. */
    var onAsked: suspend (SyncStore) -> Unit = {}

    override fun running(store: SyncStore) = MutableStateFlow(false)

    override fun start(store: SyncStore) {
        started += store
    }

    override suspend fun syncNow(store: SyncStore) {
        asked += store
        onAsked(store)
    }

    override fun stop(store: SyncStore) {
        started -= store
    }
}

/** Backups saved in memory, by where they were saved. */
internal class InMemoryFiles : ExportFiles {
    val archives = mutableMapOf<String, List<Pair<String, ByteArray>>>()

    fun save(
        name: String,
        json: String,
    ) {
        archives[name] = listOf("liora.json" to json.encodeToByteArray())
    }

    override suspend fun writeText(
        destination: String,
        text: String,
    ) = error("Backups are archives")

    override suspend fun readText(source: String) = error("Backups are archives")

    override suspend fun writeArchive(
        destination: String,
        entries: suspend ArchiveWriter.() -> Unit,
    ) {
        val written = mutableListOf<Pair<String, ByteArray>>()
        ArchiveWriter { name, bytes -> written += name to bytes }.entries()
        archives[destination] = written
    }

    override suspend fun readArchive(
        source: String,
        names: Set<String>,
        onEntry: suspend (name: String, bytes: ByteArray) -> Unit,
    ) {
        val archive = archives[source] ?: throw ExportFileException(IllegalStateException("No file at $source"))
        archive.filter { it.first in names }.forEach { (name, bytes) -> onEntry(name, bytes) }
    }
}

/** Dated copies in memory. */
internal class InMemoryCopies : CopyStore {
    val all = mutableListOf<Pair<DatedCopy, ByteArray>>()
    private var next = 0

    override suspend fun copies(): List<DatedCopy> = all.map { it.first }

    override suspend fun read(id: String): ByteArray? = all.firstOrNull { it.first.id == id }?.second

    override suspend fun add(
        madeAt: Instant,
        fingerprint: String,
        counts: CopyCounts,
        content: ByteArray,
    ) {
        all += DatedCopy("copy-${next++}", madeAt, fingerprint, counts) to content
    }

    override suspend fun delete(id: String) {
        all.removeAll { it.first.id == id }
    }
}

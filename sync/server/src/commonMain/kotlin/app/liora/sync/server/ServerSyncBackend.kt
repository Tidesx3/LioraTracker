package app.liora.sync.server

import app.liora.core.common.gunzip
import app.liora.core.common.gzip
import app.liora.core.data.sync.PulledBatches
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncSignInNeededException
import app.liora.core.data.sync.SyncUnreachableException

/**
 * The sync store on the user's own server. The server numbers batches in the order they arrive, so the cursor is
 * the last number this phone has read. Which phone is asking the server knows from its token. It keeps backups of
 * its own, so there are no dated copies for the phones to make.
 */
internal class ServerSyncBackend(
    private val api: suspend () -> ServerApi,
) : SyncBackend {
    private var opened: ServerApi? = null

    override suspend fun push(
        deviceId: String,
        batch: ByteArray,
    ) = asking { addBatch(gzip(batch)) }

    override suspend fun pull(
        deviceId: String,
        cursor: String?,
    ): PulledBatches =
        asking {
            val list = batches(after = cursor?.toLongOrNull() ?: 0)
            PulledBatches(list.batches.map { gunzip(batch(it)) }, list.cursor.toString())
        }

    override suspend fun putBlob(
        name: String,
        bytes: ByteArray,
    ) = asking { putImage(name, bytes) }

    override suspend fun getBlob(name: String): ByteArray? = asking { image(name) }

    override suspend fun usedBytes(): Long = asking { status().usedBytes }

    override suspend fun wantsSnapshot(deviceId: String): Boolean = asking { status().wantsSnapshot }

    override suspend fun putSnapshot(
        deviceId: String,
        snapshot: ByteArray,
    ) = asking { putSnapshot(gzip(snapshot)) }

    private suspend fun <T> asking(request: suspend ServerApi.() -> T): T {
        val api = opened ?: api().also { opened = it }
        return try {
            api.request()
        } catch (e: ServerRefusedException) {
            throw SyncUnreachableException("The server turned a request down", e)
        }
    }
}

/** For a store that was never paired, or whose token is gone. */
internal fun notPaired(): Nothing = throw SyncSignInNeededException()

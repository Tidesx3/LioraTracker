package app.liora.core.data.sync

import app.liora.core.database.dao.LocalMetaDao
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.model.SyncStore

/**
 * What a store wants to see before it lets this device in, where the platform doesn't keep it: the home server's
 * address and token. It stays in this device's own database, and never goes into a sync or a backup.
 */
interface SyncSecrets {
    suspend fun get(store: SyncStore): String?

    suspend fun put(
        store: SyncStore,
        secret: String,
    )

    suspend fun forget(store: SyncStore)
}

internal class LocalSyncSecrets(
    private val meta: LocalMetaDao,
) : SyncSecrets {
    override suspend fun get(store: SyncStore): String? = meta.get(store.key(SECRET))

    override suspend fun put(
        store: SyncStore,
        secret: String,
    ) = meta.put(LocalMetaEntity(store.key(SECRET), secret))

    override suspend fun forget(store: SyncStore) = meta.delete(store.key(SECRET))

    private companion object {
        const val SECRET = "secret"
    }
}

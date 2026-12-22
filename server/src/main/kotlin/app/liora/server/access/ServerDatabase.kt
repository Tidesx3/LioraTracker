package app.liora.server.access

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import java.nio.file.Path
import kotlin.io.path.absolutePathString

/** Who can be let in. */
enum class AccessKind {
    /** A phone that syncs. Its id is the phone's own, which its batches carry too. */
    Device,

    /** A browser signed in with the password. */
    Browser,
}

/** Someone who's let in, by a token of which only the hash is kept. */
@Entity(tableName = "access", indices = [Index("token_hash", unique = true)])
class AccessEntity(
    @PrimaryKey val id: String,
    val kind: AccessKind,
    val name: String,
    @ColumnInfo(name = "token_hash") val tokenHash: ByteArray,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "last_seen_at") val lastSeenAt: Long,
)

/** What the server remembers about itself: its password's hash, what the last backup held. */
@Entity(tableName = "setting")
class ServerSettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)

@Dao
interface AccessDao {
    @Upsert
    suspend fun put(access: AccessEntity)

    @Query("SELECT * FROM access WHERE token_hash = :hash")
    suspend fun byToken(hash: ByteArray): AccessEntity?

    @Query("SELECT * FROM access WHERE id = :id AND kind = :kind")
    suspend fun get(
        id: String,
        kind: AccessKind,
    ): AccessEntity?

    @Query("SELECT * FROM access WHERE kind = :kind ORDER BY created_at")
    fun observe(kind: AccessKind): Flow<List<AccessEntity>>

    @Query("UPDATE access SET last_seen_at = :at WHERE id = :id")
    suspend fun seen(
        id: String,
        at: Long,
    )

    @Query("DELETE FROM access WHERE id = :id AND kind = :kind")
    suspend fun remove(
        id: String,
        kind: AccessKind,
    )

    @Query("DELETE FROM access WHERE kind = :kind AND last_seen_at < :before")
    suspend fun removeUnseen(
        kind: AccessKind,
        before: Long,
    )

    @Query("DELETE FROM access WHERE kind = :kind")
    suspend fun removeAll(kind: AccessKind)
}

@Dao
interface ServerSettingDao {
    @Query("SELECT value FROM setting WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(setting: ServerSettingEntity)

    @Query("DELETE FROM setting WHERE `key` = :key")
    suspend fun remove(key: String)
}

/** What belongs to the server and not to anyone's training, apart from Liora's own database. */
@Database(entities = [AccessEntity::class, ServerSettingEntity::class], version = 1)
abstract class ServerDatabase : RoomDatabase() {
    abstract fun accessDao(): AccessDao

    abstract fun settingDao(): ServerSettingDao

    companion object {
        /** The database in [file], or in memory for tests. */
        fun open(file: Path?): ServerDatabase =
            (
                if (file == null) {
                    Room.inMemoryDatabaseBuilder<ServerDatabase>()
                } else {
                    Room.databaseBuilder<ServerDatabase>(name = file.absolutePathString())
                }
            ).setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()

        /** Copies the database in [file], which may be in use, to [destination] in one piece. */
        fun copy(
            file: Path,
            destination: Path,
        ) {
            // Never the file itself: caught in the middle of a write, a copy of it can be broken.
            val connection = BundledSQLiteDriver().open(file.absolutePathString())
            try {
                connection.prepare("VACUUM INTO ?").use { statement ->
                    statement.bindText(1, destination.absolutePathString())
                    statement.step()
                }
            } finally {
                connection.close()
            }
        }
    }
}

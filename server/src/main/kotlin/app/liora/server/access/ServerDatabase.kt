package app.liora.server.access

import androidx.room.AutoMigration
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

    /** An AI agent, over MCP or the API. */
    Agent,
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
    /** Whether it may change anything, or only read. Phones and browsers always may. */
    @ColumnInfo(name = "may_write", defaultValue = "1") val mayWrite: Boolean = true,
    /**
     * The language tag of a phone, or of the page an agent was let in on, like "de-DE": for exercise names, and where
     * weeks start.
     */
    val language: String? = null,
) {
    /** Whether it has used its token since it got it. */
    val hasBeenHere: Boolean get() = lastSeenAt > createdAt
}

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
@Database(
    entities = [AccessEntity::class, ServerSettingEntity::class, ChangeEntity::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class ServerDatabase : RoomDatabase() {
    abstract fun accessDao(): AccessDao

    abstract fun settingDao(): ServerSettingDao

    abstract fun changeDao(): ChangeDao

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

package app.liora.server.access

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Something an agent changed, and how to undo it, or make it again once it's undone. */
@Entity(tableName = "change", indices = [Index("at")])
class ChangeEntity(
    @PrimaryKey val id: String,
    val at: Long,
    @ColumnInfo(name = "agent_id") val agentId: String,
    /** Its name then: an agent that's gone still has one. */
    @ColumnInfo(name = "agent_name") val agentName: String,
    /** What it asked for, by the operation's name. */
    val operation: String,
    /** What that touched, as a JSON list of `ChangedThing`s, in the versions its making or undoing left them. */
    val things: String,
    /** How those were before it was last made or undone, gzipped, to go back to; null once it's too long ago. */
    val before: ByteArray?,
    /** When it was undone, and by whom; null while it stands. */
    @ColumnInfo(name = "undone_at") val undoneAt: Long? = null,
    @ColumnInfo(name = "undone_by") val undoneBy: String? = null,
    /** Undoing it took back later changes with it, so making it again brought those back too. */
    @ColumnInfo(name = "took_more", defaultValue = "0") val tookMore: Boolean = false,
)

/** A change as lists show it, without how things were before. */
@Suppress("LongParameterList") // one per column
class ChangeLine(
    val id: String,
    val at: Long,
    @ColumnInfo(name = "agent_id") val agentId: String,
    @ColumnInfo(name = "agent_name") val agentName: String,
    val operation: String,
    val things: String,
    @ColumnInfo(name = "undone_at") val undoneAt: Long?,
    @ColumnInfo(name = "undone_by") val undoneBy: String?,
    @ColumnInfo(name = "is_kept") val isKept: Boolean,
)

/** What undoing a change, or making it again, does to its line in the log. */
class ChangeTurn(
    val id: String,
    val things: String,
    val before: ByteArray,
    @ColumnInfo(name = "undone_at") val undoneAt: Long?,
    @ColumnInfo(name = "undone_by") val undoneBy: String?,
    @ColumnInfo(name = "took_more") val tookMore: Boolean,
)

@Dao
interface ChangeDao {
    @Insert
    suspend fun add(change: ChangeEntity)

    @Query("SELECT * FROM `change` WHERE id = :id")
    suspend fun get(id: String): ChangeEntity?

    /** The last [limit] changes, newest first. */
    @Query(
        "SELECT id, at, agent_id, agent_name, operation, things, undone_at, undone_by, before IS NOT NULL AS is_kept " +
            "FROM `change` ORDER BY at DESC, rowid DESC LIMIT :limit",
    )
    fun observeLast(limit: Int): Flow<List<ChangeLine>>

    /** Reads differently once anything was changed, undone or made again. */
    @Query(
        "SELECT COUNT(*) || ' ' || COALESCE(MAX(at), 0) || ' ' || COUNT(undone_at) || ' ' || " +
            "COALESCE(MAX(undone_at), 0) FROM `change`",
    )
    suspend fun state(): String

    /** Notes that a change was undone, or made again. */
    @Update(entity = ChangeEntity::class)
    suspend fun update(turn: ChangeTurn)

    /** Lets go of what was before the changes made before [at]. */
    @Query("UPDATE `change` SET before = NULL WHERE at < :at")
    suspend fun forgetBefore(at: Long)

    @Query("DELETE FROM `change` WHERE at < :at")
    suspend fun deleteUntil(at: Long)
}

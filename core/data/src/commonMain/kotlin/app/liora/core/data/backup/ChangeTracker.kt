package app.liora.core.data.backup

import app.liora.core.data.body.PhotoStorage
import app.liora.core.data.sync.SyncStamper
import app.liora.core.database.TransactionRunner
import kotlinx.serialization.Serializable
import kotlin.time.Clock

/** What a change did to a [ChangedThing]. */
enum class ChangeKind { Added, Changed, Deleted }

/** Something the user knows by itself that a change touched, such as a routine, a workout or a setting. */
@Serializable
data class ChangedThing(
    val part: CopyPart,
    val id: String,
    val kind: ChangeKind,
    /** What it's called now, or was before it was deleted; null for what has no name of its own. */
    val name: String? = null,
    /** When a workout, a measurement or a photo is from, in milliseconds. */
    val at: Long? = null,
    /** The newest version of anything in it as the change left it: whether it was changed since shows by that. */
    val version: String,
)

/** What a change did, and [before], how the things it touched were until then, which [ChangeTracker.putBack] takes. */
class TrackedChange(
    val things: List<ChangedThing>,
    val before: ByteArray,
)

/**
 * Changes made in one go and kept, so each can be undone on its own: how the home server makes what an AI agent asks
 * for. Whatever the change is made of, the repositories make it, as for the app's screens.
 */
interface ChangeTracker {
    /**
     * Runs [change] in one transaction, all of it or none, and hands what it did to [keep], still inside: a change
     * that can't be kept isn't made either. Reads inside see what was written so far; reading flows takes a database
     * that runs one query at a time, like the server's.
     */
    suspend fun <T> track(
        keep: suspend (result: T, done: TrackedChange) -> Unit,
        change: suspend () -> T,
    ): T

    /** Those of [things] that were changed again since a tracked change left them so. */
    suspend fun changedSince(things: List<ChangedThing>): List<ChangedThing>

    /**
     * Puts the things in [before] back to how they were, as a new change that reaches every device, whatever happened
     * to them since. Photos come back only where their images are still stored, as on the server. Run it in [track], so
     * it can be undone too.
     */
    suspend fun putBack(before: ByteArray)
}

internal class OfflineChangeTracker(
    private val tables: SyncedTables,
    private val photoStorage: PhotoStorage,
    private val transactions: TransactionRunner,
    private val stamper: SyncStamper,
    private val clock: Clock,
) : ChangeTracker {
    override suspend fun <T> track(
        keep: suspend (result: T, done: TrackedChange) -> Unit,
        change: suspend () -> T,
    ): T =
        transactions.inTransaction {
            val now = clock.now().toEpochMilliseconds()
            val before = tables.everything(now).backup
            val result = change()
            val after = tables.everything(now).backup
            // Going from before to after is the change itself, and what that replaces is the way back.
            val done = goingBack(now = before, copy = after, at = now) { "" }
            keep(result, TrackedChange(done.things(after), BackupJson.encodeCompact(done.before).encodeToByteArray()))
            result
        }

    override suspend fun changedSince(things: List<ChangedThing>): List<ChangedThing> {
        val now = transactions.inTransaction { tables.everything(clock.now().toEpochMilliseconds()) }.backup
        val versions = now.versions()
        return things.filter { thing -> versions[thing.part to thing.id]?.let { it > thing.version } == true }
    }

    override suspend fun putBack(before: ByteArray) {
        val now = clock.now().toEpochMilliseconds()
        val back =
            goingBack(
                now = tables.everything(now).backup,
                copy = BackupJson.decode(before.decodeToString()),
                at = now,
                version = stamper::version,
            )
        tables.merge(back.rows, images = emptyMap()).deletedImages.forEach { photoStorage.delete(it) }
    }
}

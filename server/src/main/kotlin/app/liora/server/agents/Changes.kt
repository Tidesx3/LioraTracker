package app.liora.server.agents

import app.liora.core.common.gunzip
import app.liora.core.common.gzip
import app.liora.core.data.backup.ChangedThing
import app.liora.core.data.backup.TrackedChange
import app.liora.server.access.AccessEntity
import app.liora.server.access.ChangeDao
import app.liora.server.access.ChangeEntity
import app.liora.server.access.ChangeLine
import app.liora.server.access.ChangeTurn
import app.liora.server.liora.ServerLiora
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** Someone who changes things here, as the log names them. */
data class Changer(
    val id: String,
    val name: String,
) {
    constructor(access: AccessEntity) : this(access.id, access.name)

    companion object {
        /** Whoever is signed in on the server's page. */
        val ThePage = Changer("page", "the user, on the server’s page")
    }
}

/** A change in the log. */
data class LoggedChange(
    val id: String,
    val at: Instant,
    val by: Changer,
    val operation: String,
    val things: List<ChangedThing>,
    /** When it was undone, and by whom; null while it stands. */
    val undone: Undone?,
    /** Whether it can still be undone, or made again. */
    val canTurn: Boolean,
)

/** That a change was undone. */
data class Undone(
    val at: Instant,
    val by: String,
)

/** What came of a change: its place in the log, when it did anything, and what it returned. */
class Made<T>(
    val result: T,
    val things: List<ChangedThing>,
    val id: String?,
)

/** Why a change can't be undone, or made again. */
sealed class CantUndoException(
    message: String,
) : Exception(message) {
    class Unknown : CantUndoException("There's no such change")

    /** It's undone already, or it stands already. */
    class Already : CantUndoException("It's that way already")

    class TooLongAgo : CantUndoException("What was there before is no longer kept")

    /** [things] were changed again since, which would be lost too. */
    class ChangedSince(
        val things: List<ChangedThing>,
    ) : CantUndoException("Something was changed again since")
}

/**
 * Everything agents change goes through here, one change at a time: first a copy of everything, then the change, all
 * of it or none, with what was there before in the log. Nobody can leave any of that out.
 */
class Changes(
    private val liora: ServerLiora,
    private val log: ChangeDao,
    private val copies: CopiesBeforeAgents,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    /** The last [limit] changes, newest first. */
    fun last(limit: Int): Flow<List<LoggedChange>> = log.observeLast(limit).map { it.map(ChangeLine::toLogged) }

    /** Tells whether anything was changed, undone or made again since it last read the same. */
    suspend fun state(): String = log.state()

    /**
     * Makes [change] for [by], who asked for [operation]. Throws [NoCopyException] when there's no copy to go back
     * to, and what [change] throws; nothing has changed then. A [trial] does it all and takes it back again.
     */
    suspend fun <T> make(
        by: Changer,
        operation: String,
        trial: Boolean = false,
        change: suspend () -> T,
    ): Made<T> =
        mutex.withLock {
            if (trial) return@withLock attempt(change)
            kept(change) { done ->
                if (done.things.isEmpty()) return@kept null
                val id = liora.ids.newId()
                val now = clock.now().toEpochMilliseconds()
                val things = json.encodeToString(done.things)
                log.add(ChangeEntity(id, now, by.id, by.name, operation, things, gzip(done.before)))
                id
            }
        }

    /**
     * Puts back what the change [id] replaced; with [again], makes an undone one again. Throws a [CantUndoException]
     * when it can't, also when something it touched was changed again since, unless [force] says to lose that too.
     */
    suspend fun undo(
        by: Changer,
        id: String,
        again: Boolean = false,
        force: Boolean = false,
        trial: Boolean = false,
    ): Made<Unit> =
        mutex.withLock {
            val change = log.get(id) ?: throw CantUndoException.Unknown()
            if ((change.undoneAt == null) == again) throw CantUndoException.Already()
            val before = change.before ?: throw CantUndoException.TooLongAgo()
            val things = things(change.things)
            val since = if (change.tookMore && !again) things else liora.changes.changedSince(things)
            if (since.isNotEmpty() && !force) throw CantUndoException.ChangedSince(since)
            val putBack = suspend { liora.changes.putBack(withContext(Dispatchers.Default) { gunzip(before) }) }
            if (trial) return@withLock attempt(putBack)
            kept(putBack) { done ->
                log.update(
                    ChangeTurn(
                        id = id,
                        things = json.encodeToString(things.asLeftBy(done)),
                        before = gzip(done.before),
                        undoneAt = if (again) null else clock.now().toEpochMilliseconds(),
                        undoneBy = if (again) null else by.name,
                        tookMore = change.tookMore || since.isNotEmpty(),
                    ),
                )
                id
            }
        }

    /** Makes [change] once there's a copy from before it, and has [keep] write it down, which returns its id there. */
    private suspend fun <T> kept(
        change: suspend () -> T,
        keep: suspend (TrackedChange) -> String?,
    ): Made<T> {
        copies.ensure()
        var made: Made<T>? = null
        liora.changes.track(keep = { result, done -> made = Made(result, done.things, keep(done)) }, change = change)
        // The phones hear of it with the sync this starts.
        liora.somethingNew()
        return checkNotNull(made)
    }

    /** Runs [change] and takes it back, to tell what it would do. */
    private suspend fun <T> attempt(change: suspend () -> T): Made<T> {
        var made: Made<T>? = null
        try {
            liora.changes.track(
                keep = { result, done ->
                    made = Made(result, done.things, id = null)
                    throw TrialOverException()
                },
                change = change,
            )
        } catch (_: TrialOverException) {
            // That was the point.
        }
        return checkNotNull(made)
    }

    /** Lets go of old copies, of what was before old changes, and at last of the changes' lines in the log. */
    suspend fun keepTidy() {
        while (true) {
            tidy()
            delay(TIDY_EVERY)
        }
    }

    suspend fun tidy() {
        val now = clock.now()
        log.forgetBefore((now - CopiesBeforeAgents.KEPT_FOR).toEpochMilliseconds())
        log.deleteUntil((now - LOG_KEPT_FOR).toEpochMilliseconds())
        try {
            copies.deleteOld()
        } catch (e: IOException) {
            logger.warn("Old copies couldn't be deleted", e)
        }
    }

    private class TrialOverException : Exception()

    companion object {
        private val LOG_KEPT_FOR = 365.days
        private val TIDY_EVERY = 12.hours
        private val logger = LoggerFactory.getLogger(Changes::class.java)
    }
}

private val json = Json { ignoreUnknownKeys = true }

private fun things(text: String): List<ChangedThing> = json.decodeFromString(text)

/** The same things, in the versions [done] left them. */
private fun List<ChangedThing>.asLeftBy(done: TrackedChange): List<ChangedThing> {
    val versions = done.things.associate { (it.part to it.id) to it.version }
    return map { it.copy(version = versions[it.part to it.id] ?: it.version) }
}

private fun ChangeLine.toLogged() =
    LoggedChange(
        id = id,
        at = Instant.fromEpochMilliseconds(at),
        by = Changer(agentId, agentName),
        operation = operation,
        things = things(things),
        undone = undoneAt?.let { Undone(Instant.fromEpochMilliseconds(it), undoneBy.orEmpty()) },
        canTurn = isKept,
    )

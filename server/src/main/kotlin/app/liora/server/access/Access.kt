package app.liora.server.access

import app.liora.sync.server.ServerProtocol
import kotlinx.coroutines.flow.Flow
import java.security.SecureRandom
import java.util.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/**
 * Who may talk to the server: phones, signed-in browsers and AI agents, each by a token of its own that can be taken
 * back without touching the others.
 */
class Access(
    private val dao: AccessDao,
    private val clock: Clock,
    private val random: SecureRandom = SecureRandom(),
) {
    val devices: Flow<List<AccessEntity>> = dao.observe(AccessKind.Device)
    val agents: Flow<List<AccessEntity>> = dao.observe(AccessKind.Agent)

    /**
     * Lets [name] in from now on, and returns its token, which nobody can read again. An [id] let in before gets a
     * new one. [mayWrite] is for agents, [language] for them and phones.
     */
    suspend fun letIn(
        kind: AccessKind,
        id: String,
        name: String,
        mayWrite: Boolean = true,
        language: String? = null,
    ): String {
        val token =
            Base64.getUrlEncoder().withoutPadding().encodeToString(
                ByteArray(TOKEN_BYTES).also(random::nextBytes),
            )
        val now = clock.now().toEpochMilliseconds()
        val hash = ServerProtocol.hash(token)
        dao.put(AccessEntity(id, kind, name, hash, createdAt = now, lastSeenAt = now, mayWrite, language))
        return token
    }

    /** Who holds this [token], if it's one of a [kind] that's still let in. */
    suspend fun whose(
        token: String,
        kind: AccessKind,
    ): AccessEntity? {
        val access = dao.byToken(ServerProtocol.hash(token))?.takeIf { it.kind == kind } ?: return null
        val now = clock.now().toEpochMilliseconds()
        if (kind == AccessKind.Browser && access.lastSeenAt < now - SIGNED_IN_FOR.inWholeMilliseconds) {
            dao.remove(access.id, kind)
            return null
        }
        // Once a minute is close enough, and spares the disk. The first time always counts: someone waits for it.
        val isNew = !access.hasBeenHere && now > access.createdAt
        if (isNew || now - access.lastSeenAt > SEEN_AGAIN.inWholeMilliseconds) dao.seen(access.id, now)
        return access
    }

    /** The hash of the token [device] was given; null when it isn't let in. */
    suspend fun tokenHash(device: String): ByteArray? = dao.get(device, AccessKind.Device)?.tokenHash

    suspend fun remove(
        kind: AccessKind,
        id: String,
    ) = dao.remove(id, kind)

    /** Signs every browser out, and forgets those that haven't been back in a while. */
    suspend fun signOutEverywhere() = dao.removeAll(AccessKind.Browser)

    suspend fun forgetOldBrowsers() =
        dao.removeUnseen(AccessKind.Browser, (clock.now() - SIGNED_IN_FOR).toEpochMilliseconds())

    companion object {
        /** How long a browser stays signed in without coming back. */
        val SIGNED_IN_FOR = 30.days
        private val SEEN_AGAIN = 1.minutes
        private const val TOKEN_BYTES = 32
    }
}

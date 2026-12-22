package app.liora.server.access

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** The password for the server's page, kept as an Argon2id hash with a salt of its own. */
class Password(
    private val settings: ServerSettingDao,
    private val random: SecureRandom = SecureRandom(),
) {
    // Each try takes memory and time on purpose: one at a time, so many at once can't bring the server down.
    private val mutex = Mutex()

    suspend fun isSet(): Boolean = settings.get(KEY) != null

    suspend fun set(password: String) {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val hash = hashing { hash(password, salt, MEMORY_KB, PASSES) }
        val parts = listOf(NAME, MEMORY_KB, PASSES, encoder.encodeToString(salt), encoder.encodeToString(hash))
        settings.put(ServerSettingEntity(KEY, parts.joinToString(SEPARATOR)))
    }

    suspend fun check(password: String): Boolean {
        val parts = settings.get(KEY)?.split(SEPARATOR) ?: return false
        val (memory, passes) = parts.drop(1).take(2).map { it.toInt() }
        val (salt, hash) = parts.takeLast(2).map { decoder.decode(it) }
        // With what it was made with, so stronger settings later don't lock anyone out.
        val typed = hashing { hash(password, salt, memory, passes) }
        return MessageDigest.isEqual(typed, hash)
    }

    /** Forgets it, so the server asks for a new one, with a code from its log. */
    suspend fun forget() = settings.remove(KEY)

    private suspend fun hashing(work: () -> ByteArray): ByteArray =
        mutex.withLock { withContext(Dispatchers.Default) { work() } }

    private fun hash(
        password: String,
        salt: ByteArray,
        memoryKb: Int,
        passes: Int,
    ): ByteArray {
        val parameters =
            Argon2Parameters
                .Builder(Argon2Parameters.ARGON2_id)
                .withSalt(salt)
                .withMemoryAsKB(memoryKb)
                .withIterations(passes)
                .withParallelism(1)
                .build()
        return ByteArray(HASH_BYTES).also { out ->
            Argon2BytesGenerator().apply { init(parameters) }.generateBytes(password.toCharArray(), out)
        }
    }

    companion object {
        const val MIN_LENGTH = 10
        const val MAX_LENGTH = 200
        private const val KEY = "password"
        private const val NAME = "argon2id"
        private const val SEPARATOR = "$"

        // OWASP's recommendation for Argon2id.
        private const val MEMORY_KB = 19_456
        private const val PASSES = 2
        private const val SALT_BYTES = 16
        private const val HASH_BYTES = 32
        private val encoder = Base64.getEncoder().withoutPadding()
        private val decoder = Base64.getDecoder()
    }
}

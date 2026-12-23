package app.liora.server.store

import app.liora.core.data.exercise.CATALOG_PICTURES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Path
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaDuration

/**
 * The catalog's photos of how exercises are done, in [folder]. One is fetched from where the app gets it when a page
 * first shows it, and kept from then on, so browsers ask nobody but this server.
 */
class ExercisePictures(
    folder: Path,
    private val clock: Clock,
    private val download: suspend (url: String) -> ByteArray?,
) {
    private val kept = ImageStore(folder)
    private val downloads = Semaphore(AT_ONCE)

    /** No use in having every picture of a page wait for an answer that isn't coming. */
    @Volatile
    private var unreachableUntil = Instant.DISTANT_PAST

    /** The photo at [path], as [pathOf] gives it; null when there's none, or it can't be had right now. */
    suspend fun picture(path: String): ByteArray? = find(path, "")

    /** The same, small enough for a list. */
    suspend fun tile(path: String): ByteArray? = find(path, TILE)

    private suspend fun find(
        path: String,
        size: String,
    ): ByteArray? {
        if (!PATH.matches(path)) return null
        val name = path.removeSuffix(".jpg").replace('/', '-')
        return kept.get(name + size) ?: downloads.withPermit {
            // Another one may have waited for the same picture and got it.
            kept.get(name + size) ?: if (fetch(path, name)) kept.get(name + size) else null
        }
    }

    private suspend fun fetch(
        path: String,
        name: String,
    ): Boolean {
        val picture = if (clock.now() < unreachableUntil) null else downloadedOrNull(path)
        if (picture == null) return false
        // What can't be made smaller isn't a picture.
        val tile = withContext(Dispatchers.Default) { scaledJpeg(picture, TILE_EDGE) } ?: return false
        kept.put(name, picture)
        kept.put(name + TILE, tile)
        return true
    }

    private suspend fun downloadedOrNull(path: String): ByteArray? =
        try {
            download(CATALOG_PICTURES + path)
        } catch (e: IOException) {
            unreachableUntil = clock.now() + TRY_AGAIN
            log.warn("Pictures of exercises can't be fetched right now: {}", e.toString())
            null
        }

    companion object {
        /** Where in the catalog [url] is; null for a picture from anywhere else, which the server doesn't fetch. */
        fun pathOf(url: String): String? =
            url.takeIf { it.startsWith(CATALOG_PICTURES) }?.removePrefix(CATALOG_PICTURES)?.takeIf(PATH::matches)

        private val PATH = Regex("[A-Za-z0-9_-]{1,60}/[0-9]\\.jpg")
        private const val TILE = "-s"
        private const val TILE_EDGE = 200
        private const val AT_ONCE = 6
        private val TRY_AGAIN = 1.minutes
        private val log = LoggerFactory.getLogger(ExercisePictures::class.java)
    }
}

/** What's at [url]; null when nothing is there. */
internal suspend fun downloaded(url: String): ByteArray? =
    runInterruptible(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(URI(url)).timeout(ANSWER_IN).build()
        val answer = internet.send(request, BodyHandlers.ofByteArray())
        when (answer.statusCode()) {
            OK -> answer.body()
            NOT_FOUND -> null
            else -> throw IOException("${request.uri().host} answered ${answer.statusCode()}")
        }
    }

private val internet by lazy { HttpClient.newBuilder().connectTimeout(CONNECT_IN).build() }
private val CONNECT_IN = 5.seconds.toJavaDuration()
private val ANSWER_IN = 15.seconds.toJavaDuration()
private const val OK = 200
private const val NOT_FOUND = 404

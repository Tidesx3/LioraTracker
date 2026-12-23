package app.liora.server.web

import app.liora.core.data.exercise.CATALOG_PICTURES
import app.liora.server.TestClock
import app.liora.server.agents.SampleTraining.BENCH
import app.liora.server.agents.at
import app.liora.server.agents.text
import app.liora.server.eventually
import app.liora.server.http.browser
import app.liora.server.http.signedIn
import app.liora.server.withServer
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonArray
import java.io.IOException
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** How exercises are done: their steps and photos, which the server gets from the catalog and keeps. */
class ExercisePicturesTest {
    private val clock = TestClock()
    private val asked = mutableListOf<String>()

    @Test
    fun anExerciseShowsHowItIsDone() =
        withServer(clock, download = { url -> picture(850, 567).also { asked += url } }) { server ->
            val browser = signedIn(server)
            eventually { (browser.ask("exercises") as JsonArray).isNotEmpty() }
            val bench = browser.ask("exercises/$BENCH")
            assertTrue(bench.text("howTo.0").orEmpty().startsWith("Lie back on a flat bench"), "${bench.at("howTo")}")
            val (start, end) = listOf(bench.text("pictures.0"), bench.text("pictures.1")).map(::checkNotNull)

            val shown = browser.get(start)
            assertEquals(850, shown.width())
            assertTrue("immutable" in shown.headers[HttpHeaders.CacheControl].orEmpty())
            assertEquals(listOf(start.replace("/app/pictures/", CATALOG_PICTURES)), asked)

            // In a list it's small, and what's here isn't fetched again.
            val listed = (browser.ask("exercises") as JsonArray).single { it.text("id") == BENCH }
            assertEquals(200, browser.get(checkNotNull(listed.text("picture"))).width())
            assertEquals(850, browser.get(start).width())
            assertEquals(1, asked.size)
            assertEquals(850, browser.get(end).width())
            assertEquals(2, asked.size)
            assertEquals(HttpStatusCode.Unauthorized, browser().get(start).status)
        }

    @Test
    fun anExerciseOfTheUsersOwnHasThoseOfWhatItVaries() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            eventually { (browser.ask("exercises") as JsonArray).isNotEmpty() }
            browser.change("do/create_exercise", """{"name": "Sled drag", "tracking": "weight_distance"}""")
            browser.change("do/create_exercise", """{"name": "Slow bench", "variationOf": "$BENCH"}""")
            val own = (browser.ask("exercises") as JsonArray).filter { it.text("own") == "true" }
            val (sled, bench) = listOf("Sled drag", "Slow bench").map { name -> own.single { it.text("name") == name } }
            assertNull(sled.at("picture"))
            assertEquals(0, browser.ask("exercises/${sled.text("id")}").size("pictures"))
            assertEquals(
                browser.ask("exercises/$BENCH").text("pictures.0"),
                bench.text("picture")?.replace("tiles", "pictures"),
            )
        }

    @Test
    fun withoutTheInternetThereAreNoneForNow() {
        var isOnline = false
        val download: suspend (String) -> ByteArray? = {
            asked += it
            if (isOnline) picture(850, 567) else throw IOException("No route to host")
        }
        withServer(clock, download = download) { server ->
            val browser = signedIn(server)
            val missing = browser.get("/app/tiles/$SQUAT/0.jpg")
            assertEquals(HttpStatusCode.NotFound, missing.status)
            assertEquals("no-store", missing.headers[HttpHeaders.CacheControl])
            // The others on the page don't wait for the same answer.
            isOnline = true
            assertEquals(HttpStatusCode.NotFound, browser.get("/app/tiles/$SQUAT/1.jpg").status)
            assertEquals(1, asked.size)
            clock.advance(2.minutes)
            assertEquals(200, browser.get("/app/tiles/$SQUAT/0.jpg").width())
        }
    }

    @Test
    fun onlyPicturesOfTheCatalogAreFetched() =
        withServer(clock, download = { url -> "<html>".encodeToByteArray().also { asked += url } }) { server ->
            val browser = signedIn(server)
            for (path in listOf("..%2F..%2Fother/0.jpg", "$SQUAT/exercise.json", "$SQUAT/..%2F0.jpg", "a%20b/0.jpg")) {
                assertEquals(HttpStatusCode.NotFound, browser.get("/app/pictures/$path").status, path)
            }
            assertEquals(emptyList(), asked)
            // And what comes back has to be one.
            assertEquals(HttpStatusCode.NotFound, browser.get("/app/pictures/$SQUAT/0.jpg").status)
            assertEquals(1, asked.size)
        }

    private suspend fun HttpResponse.width(): Int {
        assertEquals(HttpStatusCode.OK, status)
        return ImageIO.read(readRawBytes().inputStream()).width
    }

    private companion object {
        const val SQUAT = "Barbell_Squat"
    }
}

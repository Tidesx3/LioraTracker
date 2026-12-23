package app.liora.server.http

import app.liora.server.TestClock
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/** The server's own pages: setting the password and signing in. */
class PagesTest {
    private val clock = TestClock()

    @Test
    fun theFirstVisitSetsThePasswordWithTheCodeFromTheLog() =
        withServer(clock) { server ->
            val browser = browser()
            assertTrue("Welcome home" in browser.get("/").bodyAsText())

            val wrong = browser.setUp("2222-2222")
            assertEquals(HttpStatusCode.UnprocessableEntity, wrong.status)
            assertTrue("not the setup code" in wrong.bodyAsText())
            assertTrue("at least 10" in browser.setUp(server.setupCode.show().text, "short").bodyAsText())
            assertTrue(
                "aren’t the same" in browser.setUp(server.setupCode.show().text, repeat = "another one").bodyAsText(),
            )

            // On to connecting a phone, the first thing to do here.
            assertEquals("/#server", browser.setUp(server.setupCode.show().text).headers[HttpHeaders.Location])
            assertTrue(browser.isIn())
            assertEquals("/#server", browser.get("/server").headers[HttpHeaders.Location])
            // Set once: nobody else gets to.
            browser().setUp(server.setupCode.show().text, "someone else's")
            assertTrue(server.password.check(PASSWORD))
        }

    @Test
    fun onlyThePasswordSignsIn() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            val browser = browser()
            assertTrue("Good to see you" in browser.get("/").bodyAsText())
            assertTrue("That’s not the password." in browser.signIn("nope").bodyAsText())
            assertFalse(browser.isIn())
            browser.signIn()
            assertTrue(browser.isIn())

            val elsewhere = browser.submitForm("/sign-out") { header(HttpHeaders.Origin, "https://example.com") }
            assertEquals(HttpStatusCode.Forbidden, elsewhere.status)
            assertTrue(browser.isIn())
            browser.submitForm("/sign-out")
            assertTrue("Good to see you" in browser.get("/").bodyAsText())
        }

    @Test
    fun guessingThePasswordHasToWait() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            val browser = browser()
            repeat(10) { browser.signIn("guess $it") }
            assertTrue("Too many wrong tries" in browser.signIn().bodyAsText())
            clock.advance(11.minutes)
            assertEquals(HttpStatusCode.SeeOther, browser.signIn().status)
        }

    @Test
    fun aBrowserThatHasntBeenBackInAMonthIsSignedOut() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            val browser = browser()
            browser.signIn()
            clock.advance(20.days)
            assertTrue(browser.isIn())
            clock.advance(31.days)
            assertTrue("Good to see you" in browser.get("/").bodyAsText())
        }

    @Test
    fun germanBrowsersGetGerman() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            val page = browser().get("/") { header(HttpHeaders.AcceptLanguage, "de-DE,de;q=0.9,en;q=0.5") }.bodyAsText()
            assertTrue("Schön, dass du da bist" in page)
            assertTrue("lang=\"de\"" in page)
            assertTrue(
                "Good to see you" in browser().get("/") { header(HttpHeaders.AcceptLanguage, "fr") }.bodyAsText(),
            )
        }

    @Test
    fun theLookIsServedAndNothingElse() =
        withServer(clock) {
            for (file in listOf("style.css", "sora.ttf", "logo.png")) {
                assertEquals(HttpStatusCode.OK, client.get("/web/$file").status, file)
            }
            for (path in listOf("/web/../seed/exercises.json", "/web/..%2Fversion.txt", "/web/nothing")) {
                assertTrue(client.get(path).status.value in 400..404, path)
            }
            assertEquals("ok", client.get("/health").bodyAsText())
            assertNotNull(client.get("/").headers["Content-Security-Policy"])
        }

    /** Whether it gets to see the training. */
    private suspend fun HttpClient.isIn() = "id=\"root\"" in get("/").bodyAsText()

    private suspend fun HttpClient.setUp(
        code: String,
        password: String = PASSWORD,
        repeat: String = password,
    ): HttpResponse =
        submitForm(
            "/setup",
            parameters {
                append("code", code)
                append("password", password)
                append("repeat", repeat)
            },
        )
}

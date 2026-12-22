package app.liora.server.http

import app.liora.core.model.Routine
import app.liora.server.LioraServer
import app.liora.server.TestClock
import app.liora.server.access.AccessKind
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.flow.first
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/** The server's pages: setting the password, signing in, and what's on the home page. */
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

            assertEquals(HttpStatusCode.SeeOther, browser.setUp(server.setupCode.show().text).status)
            assertTrue("Connect a phone" in browser.get("/").bodyAsText())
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
            assertFalse("Connect a phone" in browser.get("/").bodyAsText())
            browser.signIn()
            assertTrue("Connect a phone" in browser.get("/").bodyAsText())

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
            assertTrue("Connect a phone" in browser.get("/").bodyAsText())
            clock.advance(31.days)
            assertTrue("Good to see you" in browser.get("/").bodyAsText())
        }

    @Test
    fun theHomePageShowsWhereToConnectAndWhoIs() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            val home =
                browser
                    .get("/") {
                        header(HttpHeaders.XForwardedProto, "https")
                        header(HttpHeaders.XForwardedHost, "liora.example.ts.net")
                    }.bodyAsText()
            assertTrue("https://liora.example.ts.net" in home)
            assertTrue(server.pairingCode.show().text in home)
            assertTrue("None yet" in home)
            // Opened on the server itself, the address would lead a phone to itself.
            assertTrue("can’t reach the server as “localhost”" in browser.get("/").bodyAsText())

            val before = browser.get("/state").bodyAsText()
            assertEquals(before, browser.get("/state").bodyAsText())
            server.access.letIn(AccessKind.Device, "phone", "<b>Fold</b>")
            assertTrue(before != browser.get("/state").bodyAsText())
            assertTrue("&lt;b&gt;Fold&lt;/b&gt;" in browser.get("/").bodyAsText())

            browser.submitForm("/devices/phone/disconnect")
            assertTrue(
                server.access.devices
                    .first()
                    .isEmpty(),
            )
        }

    @Test
    fun backupsAreMadeAndDownloaded() =
        withServer(clock) { server ->
            server.liora.routines.save(Routine(id = "push", name = "Push"))
            val browser = signedIn(server)
            browser.submitForm("/backups")
            val name =
                server.backups
                    .all()
                    .single()
                    .name
            assertTrue("/backups/$name" in browser.get("/").bodyAsText())
            val file = browser.get("/backups/$name")
            assertTrue(name in assertNotNull(file.headers[HttpHeaders.ContentDisposition]))
            assertEquals(
                "PK",
                file
                    .readRawBytes()
                    .take(2)
                    .toByteArray()
                    .decodeToString(),
            )

            assertEquals(HttpStatusCode.NotFound, browser.get("/backups/server.db").status)
            // Not for just anyone.
            assertFalse("PK" in browser().get("/backups/$name").bodyAsText())
        }

    @Test
    fun otherSitesCantPressTheButtons() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            server.access.letIn(AccessKind.Device, "phone", "Fold")
            val answer =
                browser.submitForm(
                    "/devices/phone/disconnect",
                ) { header(HttpHeaders.Origin, "http://localhost:3000") }
            assertEquals(HttpStatusCode.Forbidden, answer.status)
            assertEquals(
                1,
                server.access.devices
                    .first()
                    .size,
            )
        }

    @Test
    fun strangersChangeNothing() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            server.liora.routines.save(Routine(id = "push", name = "Push"))
            server.access.letIn(AccessKind.Device, "phone", "Fold")
            val stranger = browser()
            stranger.submitForm("/devices/phone/disconnect")
            stranger.submitForm("/backups")
            assertEquals(
                1,
                server.access.devices
                    .first()
                    .size,
            )
            assertTrue(server.backups.all().isEmpty())
            assertEquals(HttpStatusCode.Unauthorized, stranger.get("/state").status)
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
            for (file in listOf("style.css", "home.js", "sora.ttf", "logo.png")) {
                assertEquals(HttpStatusCode.OK, client.get("/web/$file").status, file)
            }
            for (path in listOf("/web/../seed/exercises.json", "/web/..%2Fversion.txt", "/web/nothing")) {
                assertTrue(client.get(path).status.value in 400..404, path)
            }
            assertEquals("ok", client.get("/health").bodyAsText())
            assertNotNull(client.get("/").headers["Content-Security-Policy"])
        }

    private fun ApplicationTestBuilder.browser() =
        createClient {
            install(HttpCookies)
            followRedirects = false
        }

    private suspend fun ApplicationTestBuilder.signedIn(server: LioraServer): HttpClient {
        server.password.set(PASSWORD)
        return browser().also { it.signIn() }
    }

    private suspend fun HttpClient.signIn(password: String = PASSWORD): HttpResponse =
        submitForm("/sign-in", parameters { append("password", password) })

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

    private companion object {
        const val PASSWORD = "correct horse"
    }
}

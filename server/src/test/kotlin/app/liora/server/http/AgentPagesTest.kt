package app.liora.server.http

import app.liora.server.LioraServer
import app.liora.server.TestClock
import app.liora.server.agents.SampleTraining
import app.liora.server.agents.TestAgent
import app.liora.server.agents.text
import app.liora.server.eventually
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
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

/** Letting agents in on the server's page, and undoing what they did. */
class AgentPagesTest {
    private val clock = TestClock()

    private fun ApplicationTestBuilder.browser() =
        createClient {
            install(HttpCookies)
            followRedirects = false
        }

    private suspend fun ApplicationTestBuilder.signedIn(server: LioraServer): HttpClient {
        server.password.set("correct horse")
        return browser().also { it.submitForm("/sign-in", parameters { append("password", "correct horse") }) }
    }

    /** Lets an agent in like the page does, and returns where its token is. */
    private suspend fun HttpClient.connect(
        name: String,
        may: String = MAY_WRITE,
    ): String {
        val form =
            parameters {
                append("name", name)
                append(MAY, may)
            }
        return assertNotNull(submitForm("/agents", form).headers[HttpHeaders.Location])
    }

    private suspend fun HttpClient.text(
        path: String,
        language: String = "en",
    ) = get(path) { header(HttpHeaders.AcceptLanguage, language) }.bodyAsText()

    private suspend fun HttpClient.agent(
        name: String,
        may: String,
        caller: HttpClient,
    ) = TestAgent(caller, tokenIn(text(connect(name, may))))

    private fun tokenIn(page: String) = assertNotNull(Regex("Bearer ([\\w-]+)").find(page)).groupValues[1]

    private suspend fun HttpClient.undo(
        change: String?,
        force: Boolean = false,
    ): HttpResponse = submitForm("/changes/$change/undo", parameters { if (force) append(FORCE, "true") })

    @Test
    fun anAgentIsLetInWithATokenThatIsShownOnlyNow() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            assertTrue("Let Claude, Hermes or another agent" in browser.text("/"))
            val at = browser.connect("Claude <3")
            val page = browser.text(at)
            assertTrue("Connect Claude &lt;3" in page && "claude mcp add" in page && "mcp_servers:" in page)
            assertTrue("Claude &lt;3 verbinden" in browser.text(at, "de"))
            assertEquals("waiting", browser.text("$at/state"))

            clock.advance(1.minutes)
            val agent = TestAgent(client, tokenIn(page))
            agent.call("get_overview")
            assertEquals("here", browser.text("$at/state"))
            assertTrue("Claude &lt;3 is here" in browser.text(at))

            // Neither another browser nor a later look gets to see it.
            assertEquals(302, signedIn(server).get(at).status.value)
            clock.advance(11.minutes)
            assertEquals(302, browser.get(at).status.value)

            browser.submitForm("$at/disconnect")
            assertEquals(401, agent.ask("get_overview").status.value)
        }

    @Test
    fun onlyWhoWasGivenTheRightMayChange() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            for (may in listOf(MAY_READ, "everything")) {
                val reader = browser.agent("Reader", may, client)
                assertEquals(403, reader.ask("update_settings", """{"weeklyGoal": 3}""").status.value)
            }
            browser.agent("Writer", MAY_WRITE, client).call("update_settings", """{"weeklyGoal": 3}""")
            val home = browser.text("/")
            assertTrue("Only reads" in home && "Reads and changes" in home)
        }

    @Test
    fun changesAreUndoneOnThePageInBothLanguages() =
        withServer(clock) { server ->
            eventually {
                server.liora.exercises
                    .observeExercises("en")
                    .first()
                    .isNotEmpty()
            }
            SampleTraining.fill(server)
            val browser = signedIn(server)
            assertFalse("What agents changed" in browser.text("/"))
            val agent = browser.agent("Claude", MAY_WRITE, client)
            val first = agent.call("edit_routine", """{"routines": ["Push"], "name": "Chest"}""").text("changeId")
            val second = agent.call("edit_routine", """{"routines": ["Pull"], "notes": "Slow"}""").text("changeId")
            agent.call("edit_routine", """{"routines": ["Chest"], "notes": null}""")
            assertTrue("Routine “Chest” changed" in browser.text("/"))
            assertTrue("Routine „Chest“ geändert" in browser.text("/", "de"))

            val since = browser.undo(first)
            assertEquals(409, since.status.value)
            assertTrue("Changed again since" in since.bodyAsText())
            assertEquals(
                "Chest",
                server.liora.routines
                    .get("push")
                    ?.name,
            )
            assertEquals(303, browser.undo(first, force = true).status.value)
            assertEquals(
                "Push",
                server.liora.routines
                    .get("push")
                    ?.name,
            )
            assertTrue("· undone" in browser.text("/") && "/changes/$first/redo" in browser.text("/"))
            assertTrue("· rückgängig gemacht" in browser.text("/", "de"))
            assertEquals(303, browser.submitForm("/changes/$first/redo").status.value)
            assertEquals(
                "Chest",
                server.liora.routines
                    .get("push")
                    ?.name,
            )

            clock.advance(31.days)
            server.changes.tidy()
            assertEquals(410, signedIn(server).undo(second).status.value)
        }

    @Test
    fun strangersAndOtherSitesLetNobodyIn() =
        withServer(clock) { server ->
            val stranger = browser()
            val mallory = parameters { append("name", "Mallory") }
            stranger.submitForm("/agents", mallory)
            assertEquals(401, stranger.get("/agents/x/state").status.value)
            val elsewhere =
                signedIn(server).submitForm("/agents", mallory) { header(HttpHeaders.Origin, "https://example.com") }
            assertEquals(403, elsewhere.status.value)
            assertEquals(emptyList(), server.access.agents.first())
        }
}

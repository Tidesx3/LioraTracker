package app.liora.server.web

import app.liora.core.model.Routine
import app.liora.server.TestClock
import app.liora.server.access.AccessKind
import app.liora.server.agents.TestAgent
import app.liora.server.agents.at
import app.liora.server.agents.each
import app.liora.server.agents.text
import app.liora.server.http.PASSWORD
import app.liora.server.http.browser
import app.liora.server.http.signedIn
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** The page about the server itself: connecting phones and agents, what was changed, and the backups. */
class ServerPageTest {
    private val clock = TestClock()

    @Test
    fun itSaysWhereToConnectAndWhoIs() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            val behindTailscale =
                browser
                    .get("/app/server") {
                        header(HttpHeaders.XForwardedProto, "https")
                        header(HttpHeaders.XForwardedHost, "liora.example.ts.net")
                    }.bodyAsText()
                    .let(Json::parseToJsonElement)
            assertEquals("https://liora.example.ts.net", behindTailscale.text("address"))
            assertEquals(server.pairingCode.show().text, behindTailscale.text("code"))
            assertTrue(behindTailscale.text("qr.path").orEmpty().startsWith("M0 0h7"))
            // Opened on the server itself, the address would lead a phone to itself.
            assertNull(browser.ask("server").at("qr"))

            server.access.letIn(AccessKind.Device, "phone", "Fold")
            assertEquals("Fold", browser.ask("server").text("phones.0.name"))
            browser.change("phones/phone/disconnect")
            assertEquals(0, browser.ask("server").size("phones"))
        }

    @Test
    fun anAgentIsLetInWithATokenThatIsAnsweredOnce() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            val made = browser.change("agents?language=de", """{"name": " Claude ", "mayWrite": true}""")
            val id = assertNotNull(made.text("id"))
            val agent = TestAgent(client, assertNotNull(made.text("token")))
            assertEquals("Claude", browser.ask("server").text("agents.0.name"))
            assertNull(browser.ask("server").at("agents.0.seen"))
            assertEquals(
                "de",
                server.access.agents
                    .first()
                    .single()
                    .language,
            )

            clock.advance(1.minutes)
            agent.call("update_settings", """{"weeklyGoal": 3}""")
            val page = browser.ask("server")
            assertEquals("2026-12-22T17:01", page.text("agents.0.seen"))
            assertFalse(made.text("token").orEmpty() in "$page")
            assertEquals("Claude", page.text("changes.0.by"))
            assertEquals("settings", page.text("changes.0.things.0.what"))
            assertNull(page.at("changes.0.things.0.name"))

            browser.change("agents/$id/disconnect")
            assertEquals(HttpStatusCode.Unauthorized, agent.ask("get_overview").status)
        }

    @Test
    fun anAgentOnlyReadsUnlessItsToldItMayChange() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            for (rights in listOf("", """, "mayWrite": false""")) {
                val token = browser.change("agents", """{"name": "Reader"$rights}""").text("token")
                val reader = TestAgent(client, checkNotNull(token))
                assertEquals(HttpStatusCode.Forbidden, reader.ask("update_settings", """{"weeklyGoal": 3}""").status)
            }
            assertEquals(listOf<String?>("false", "false"), browser.ask("server").at("agents").each("mayWrite"))
            assertEquals("other", browser.refused("agents", """{"name": " "}"""))
        }

    @Test
    fun whatWasChangedIsNamedInThePagesLanguage() =
        withTraining(clock) { server, browser ->
            val mine = browser.change("do/copy_routine", """{"routine": "push", "name": "Push B"}""")
            browser.change("do/delete_workout", """{"workouts": ["push-0", "pull-0"]}""")
            val changes = browser.ask("server").at("changes")
            assertEquals(listOf<String?>("deleted", "deleted"), changes.at("0.things").each("did"))
            assertEquals("2026-11-02", changes.at("0.things").find("push-0").text("day"))
            assertNull(changes.at("1.by"))
            assertEquals("Push B", changes.text("1.things.0.name"))
            assertEquals("true", changes.text("1.canTurn"))

            val before = browser.ask("status").text("state")
            browser.change("do/undo_change", """{"change": "${mine.text("changeId")}"}""")
            assertEquals("true", browser.ask("server").text("changes.1.undone"))
            // The other pages open in a browser hear of it too.
            assertTrue(before != browser.ask("status").text("state"))
            assertEquals(
                2,
                server.liora.routines.routines
                    .first()
                    .size,
            )
        }

    @Test
    fun backupsAreMadeAndDownloaded() =
        withServer(clock) { server ->
            server.liora.routines.save(Routine(id = "push", name = "Push"))
            val browser = signedIn(server)
            browser.change("backups")
            val name = browser.ask("server").text("backups.0.name")
            val file = browser.get("/backups/$name")
            assertTrue(name.orEmpty() in assertNotNull(file.headers[HttpHeaders.ContentDisposition]))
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
    fun strangersAndOtherSitesChangeNothing() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            server.access.letIn(AccessKind.Device, "phone", "Fold")
            val paths = listOf("agents", "phones/phone/disconnect", "backups")
            val stranger = browser()
            for (path in paths) assertEquals(HttpStatusCode.Unauthorized, stranger.send(path, MALLORY).status, path)
            val browser = signedIn(server)
            for (path in paths) assertEquals(HttpStatusCode.Forbidden, browser.sendFromElsewhere(path), path)
            assertEquals(
                1,
                server.access.devices
                    .first()
                    .size,
            )
            assertEquals(emptyList(), server.access.agents.first())
            assertTrue(server.backups.all().isEmpty())
        }

    private suspend fun HttpClient.sendFromElsewhere(path: String) =
        post("/app/$path") { header(HttpHeaders.Origin, "http://localhost:3000") }.status

    private companion object {
        const val MALLORY = """{"name": "Mallory", "mayWrite": true}"""
    }
}

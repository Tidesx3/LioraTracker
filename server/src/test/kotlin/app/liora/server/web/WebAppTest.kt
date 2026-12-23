package app.liora.server.web

import app.liora.core.domain.WeeklyGoals
import app.liora.core.model.DistanceUnit
import app.liora.core.model.LengthUnit
import app.liora.core.model.Units
import app.liora.core.model.WeightUnit
import app.liora.server.LioraServer
import app.liora.server.Phone
import app.liora.server.TestClock
import app.liora.server.access.AccessKind
import app.liora.server.agents.SampleTraining
import app.liora.server.agents.SampleTraining.BENCH
import app.liora.server.agents.SampleTraining.PULL_UP
import app.liora.server.agents.SampleTraining.ROW
import app.liora.server.agents.at
import app.liora.server.agents.each
import app.liora.server.agents.text
import app.liora.server.eventually
import app.liora.server.http.PASSWORD
import app.liora.server.http.browser
import app.liora.server.http.signIn
import app.liora.server.http.signedIn
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** The web app: who gets it, and what its pages are answered. Today is Tuesday, December 22, 2026. */
class WebAppTest {
    private val clock = TestClock()

    @Test
    fun itsPageIsForThoseSignedInAndNothingKeepsIt() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            val browser = browser()
            assertTrue("Good to see you" in browser.get("/").bodyAsText())
            // Once signed in, the training is what's there.
            assertEquals("/", browser.signIn().headers[HttpHeaders.Location])
            val answer = browser.get("/")
            assertEquals("no-store", answer.headers[HttpHeaders.CacheControl])
            val page = answer.bodyAsText()
            assertTrue("id=\"root\"" in page)

            val files = Regex("""(?:src|href)="\./(assets/[^"]+)"""").findAll(page).map { it.groupValues[1] }.toList()
            assertTrue(files.any { it.endsWith(".js") } && files.any { it.endsWith(".css") }, "$files")
            for (file in files) {
                val asset = browser.get("/$file")
                assertEquals(HttpStatusCode.OK, asset.status, file)
                assertTrue("max-age=31536000" in asset.headers[HttpHeaders.CacheControl].orEmpty(), file)
            }
            // The made-up training is for designing, and stays there.
            assertTrue(files.none { "Romanian Deadlift" in browser.get("/$it").bodyAsText() })
        }

    @Test
    fun itsAnswersAreForThoseSignedIn() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            val agent = server.access.letIn(AccessKind.Agent, "claude", "Claude")
            for (path in PATHS) {
                assertEquals(HttpStatusCode.Unauthorized, browser().get("/app/$path").status, path)
                // Agents have a way in of their own, and what they do there is written down.
                assertEquals(HttpStatusCode.Unauthorized, client.get("/app/$path") { bearerAuth(agent) }.status, path)
            }
        }

    @Test
    fun beforeTheFirstWorkoutThereIsNothingToShow() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            val overview = browser.ask("overview")
            assertEquals(0, overview.size("lately"))
            assertNull(overview.at("next"))
            assertNull(overview.at("week.goal"))
            assertEquals("0", overview.text("week.streak"))
            assertEquals(0, browser.ask("workouts").size())
            assertEquals(0, browser.ask("progress").size("bests"))
            assertEquals(0, browser.ask("body").size("measurements"))
            assertNull(browser.ask("status").at("phone"))
            for (path in listOf("workouts/gone", "exercises/gone", "photos/gone")) {
                assertEquals(HttpStatusCode.NotFound, browser.get("/app/$path").status, path)
            }
        }

    @Test
    fun theOverviewShowsTheWeekWhatsNextAndWhatMoved() =
        withTraining { server, browser ->
            server.liora.settings.update { it.copy(weeklyGoals = WeeklyGoals().withGoal(3, LocalDate(2026, 11, 2))) }
            val overview = browser.ask("overview")
            assertEquals("2026-12-21", overview.text("week.from"))
            assertEquals("3", overview.text("week.goal"))
            assertEquals(listOf<String?>("2026-12-21"), overview.at("week.days").values())
            assertEquals("Push", overview.text("week.workouts.0.name"))
            assertEquals("2026-12-21T17:00", overview.text("week.workouts.0.start"))
            assertEquals("60", overview.text("week.workouts.0.minutes"))
            // 87.5 kg for 8, 7 and 6 reps, and 25 kg for 12 twice.
            assertEquals("2437.5", overview.text("week.totals.volume"))
            assertEquals("5", overview.text("week.totals.sets"))
            assertEquals("2", overview.text("week.before.workouts"))
            assertEquals("3", overview.text("week.muscles.chest"))
            assertEquals(listOf<String?>("push-7", "pull-6", "push-6", "pull-5"), overview.at("lately").each("id"))

            assertEquals("Pull", overview.text("next.routine"))
            assertEquals("2026-12-17", overview.text("next.lastDone"))
            val (pullUp, row) = listOf(overview.at("next.exercises.0"), overview.at("next.exercises.1"))
            assertEquals("bodyweight_reps", pullUp.text("tracking"))
            assertEquals("8", pullUp.text("minReps"))
            assertNull(pullUp.at("plates"))
            assertEquals("60", row.text("weight"))
            assertEquals(listOf<String?>("20"), row.at("plates").values())
            assertEquals("kg", row.text("plateUnit"))

            // The newest: one more pull-up each week.
            assertEquals(PULL_UP, overview.text("records.0.exerciseId"))
            assertEquals("most_reps", overview.text("records.0.kind"))
            assertEquals("12", overview.text("records.0.value"))
            assertEquals("11", overview.text("records.0.before"))
            // Four weeks since the bench moved, on November 23.
            val bench = (overview.at("stalled") as JsonArray).single { it.text("exerciseId") == BENCH }
            assertEquals("4", bench.text("weeks"))
            assertEquals(listOf<String?>("82", "80.5"), overview.at("bodyweight").each("value"))
        }

    @Test
    fun whatProgressionEarnedIsInWhatsNext() =
        withTraining { server, browser ->
            // After the pull day it's push again, and the bench's target comes from its rule.
            server.liora.history.save(
                assertNotNull(
                    server.liora.history.workouts
                        .first()
                        .find { it.id == "pull-6" },
                ).copy(id = "pull-7", startedAt = clock.now - 60.minutes, endedAt = clock.now, exercises = emptyList()),
            )
            val next = browser.ask("overview").at("next")
            assertEquals("Push", next.text("routine"))
            // The warm-up isn't one of its sets.
            assertEquals("3", next.text("exercises.0.sets"))
            assertEquals("6", next.text("exercises.0.minReps"))
            assertEquals("8", next.text("exercises.0.maxReps"))
            assertEquals("87.5", next.text("exercises.0.weight"))
        }

    @Test
    fun aWorkoutIsSetAgainstTheOneBefore() =
        withTraining { _, browser ->
            val push = browser.ask("workouts/push-3")
            assertEquals("Push", push.text("brief.name"))
            assertEquals("2385", push.text("volumeBefore"))
            assertEquals(BENCH, push.text("exercises.0.id"))
            assertEquals("87.5", push.text("exercises.0.sets.0.done.weight"))
            assertEquals("85", push.text("exercises.0.sets.0.before.weight"))
            assertEquals("ahead", push.text("exercises.0.sets.0.versus"))
            assertTrue("heaviest_weight" in push.at("exercises.0.sets.0.records").each("kind"))
            assertEquals("level", push.text("exercises.1.sets.0.versus"))
            assertEquals(push.text("brief.records"), browser.ask("workouts").find("push-3").text("records"))

            val first = browser.ask("workouts/push-0")
            assertNull(first.at("volumeBefore"))
            assertNull(first.at("exercises.0.sets.0.before"))
            assertEquals("Shoulder felt odd", browser.ask("workouts/push-2").text("notes"))
        }

    @Test
    fun everyKindOfSetArrivesWhole() =
        withTraining { server, browser ->
            VariedTraining.fill(server)
            val exercises = browser.ask("workouts/varied-1").at("exercises") as JsonArray
            val byId = exercises.associateBy { it.text("id") }
            val run = byId[VariedTraining.RUN]
            assertEquals("distance_duration", run.text("tracking"))
            assertEquals("5000", run.text("sets.0.done.meters"))
            assertEquals("1530", run.text("sets.0.done.seconds"))
            assertEquals("4500", run.text("sets.0.before.meters"))

            val curl = byId[VariedTraining.CURL]
            assertEquals("A", curl.text("superset"))
            assertEquals("Elbows in", curl.text("note"))
            assertEquals(listOf<String?>("warmup", "normal", "failure", "drop"), curl.at("sets").each("done.type"))
            assertEquals("8.5", curl.text("sets.1.done.rpe"))
            assertEquals("A", byId[VariedTraining.PUSHDOWN].text("superset"))
            assertNull(run.at("superset"))
            // Less help than last time is more done.
            assertEquals("ahead", byId[VariedTraining.ASSISTED].text("sets.0.versus"))

            val evening = browser.ask("workouts/evening")
            assertNull(evening.at("brief.name"))
            assertEquals("1", evening.text("brief.minutes"))
            // Two workouts, one day: the goal counts days.
            assertEquals(
                listOf<String?>("2026-12-21", "2026-12-22"),
                browser.ask("overview").at("week.days").values(),
            )
            val today = (browser.ask("progress").at("days") as JsonArray).last()
            assertEquals(listOf<String?>("varied-1", "evening"), today.at("workouts").each("id"))

            val assisted = browser.ask("exercises/${VariedTraining.ASSISTED}")
            assertEquals("least_assistance", assisted.text("records.0.kind"))
            assertEquals("15", assisted.text("records.0.value"))
            assertEquals("Squeeze everything", browser.ask("exercises/${VariedTraining.PLANK}").text("note"))
        }

    @Test
    fun progressGoesBackAYearAndListsEveryBest() =
        withTraining { _, browser ->
            val progress = browser.ask("progress")
            val weeks = progress.at("weeks") as JsonArray
            assertEquals(53, weeks.size)
            assertEquals("2025-12-22", weeks.first().text("from"))
            assertEquals("2026-12-21", weeks.last().text("from"))
            assertEquals("1", weeks.last().text("workouts"))
            // Without a goal, or before the first week trained, there's nothing to reach.
            assertNull(weeks.first().at("result"))
            assertEquals(15, progress.size("days"))

            assertEquals(4, progress.size("bests"))
            val bench = (progress.at("bests") as JsonArray).single { it.text("exerciseId") == BENCH }
            assertEquals("estimated_1rm", bench.text("metric"))
            assertEquals("2026-11-23", bench.text("day"))
            assertEquals("chest", bench.text("muscle"))
            assertEquals("4", bench.text("stalledWeeks"))
            assertNull(bench.at("change"))
            assertEquals(8, bench.size("points"))
        }

    @Test
    fun exercisesAreNamedInTheLanguageAskedFor() =
        withTraining { server, browser ->
            assertEquals("Barbell Bench Press", browser.ask("exercises").find(BENCH).text("name"))
            val german = browser.ask("exercises?language=de").find(BENCH)
            assertEquals("Bankdrücken (Langhantel)", german.text("name"))
            assertEquals("8", german.text("sessions"))
            assertEquals("2026-12-21", german.text("lastDone"))
            assertEquals(
                "Bankdrücken (Langhantel)",
                browser.ask("workouts/push-0?language=de").text("exercises.0.name"),
            )

            // Hidden and never trained is gone; what was trained stays with its history.
            server.liora.exercises.setArchived(BENCH, true)
            server.liora.exercises.setArchived(VariedTraining.PINCH, true)
            val left = browser.ask("exercises").each("id")
            assertTrue(BENCH in left && VariedTraining.PINCH !in left)
        }

    @Test
    fun anExerciseHasItsCurvesRecordsAndSessions() =
        withTraining { _, browser ->
            val bench = browser.ask("exercises/$BENCH")
            assertEquals("barbell", bench.text("equipment"))
            assertEquals("estimated_1rm", bench.text("metrics.0.metric"))
            assertEquals(8, bench.size("metrics.0.points"))
            val heaviest = (bench.at("records") as JsonArray).single { it.text("kind") == "heaviest_weight" }
            assertEquals("87.5", heaviest.text("value"))
            assertEquals("2026-11-23", heaviest.text("day"))
            assertTrue("rep_max" !in bench.at("records").each("kind"))
            // 87.5 kg for 8 says all there is to say about 7 and 6.
            assertEquals(listOf<String?>("8"), bench.at("repMaxes").each("reps"))
            assertEquals("push-7", bench.text("sessions.0.workoutId"))
            assertEquals("false", bench.text("sessions.0.isRecord"))
            assertEquals("true", bench.text("sessions.4.isRecord"))
            // Never trained, and still there to look at.
            assertEquals(0, browser.ask("exercises/${VariedTraining.WALK}").size("sessions"))
        }

    @Test
    fun valuesTravelAsStoredAndTheUnitsBesideThem() =
        withTraining { server, browser ->
            server.liora.settings.update {
                it.copy(units = Units(WeightUnit.Pound, DistanceUnit.Mile, LengthUnit.Inch))
            }
            val units = browser.ask("status").at("units")
            assertEquals(listOf("lb", "in", "mi"), listOf("weight", "length", "distance").map(units::text))
            assertEquals("60", browser.ask("exercises/$ROW").text("records.0.value"))
        }

    @Test
    fun weeksStartWhereThePhoneIs() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            assertEquals("1", browser.ask("status").text("weekStartsOn"))
            server.access.letIn(AccessKind.Device, "phone", "Fold", language = "en-US")
            assertEquals("7", browser.ask("status").text("weekStartsOn"))
            assertEquals("2026-12-20", browser.ask("overview").text("week.from"))
        }

    @Test
    fun thePagesHearWhenThereIsSomethingNew() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            Phone("Fold", client, clock).use { phone ->
                phone.train("Push")
                phone.pair(server)
                clock.advance(5.minutes)
                val before = browser.ask("status")
                assertEquals("Fold", before.text("phone.name"))
                assertEquals("2026-12-22T17:00", before.text("phone.seen"))
                assertEquals("2026-12-22T17:05", before.text("now"))
                phone.syncs()
                eventually { browser.ask("workouts").size() == 1 }
                eventually { browser.ask("status").text("state") != before.text("state") }

                // With nothing new, there's no reason to ask everything again.
                val after = browser.ask("status").text("state")
                assertEquals(after, browser.ask("status").text("state"))
                assertNotEquals(before.text("state"), after)
            }
        }

    @Test
    fun photosAreShownToTheirOwnerOnly() =
        withServer(clock) { server ->
            val browser = signedIn(server)
            Phone("Fold", client, clock).use { phone ->
                val photo = assertNotNull(phone.photograph("front"))
                phone.images[photo.id] = picture(3_000, 4_000)
                phone.pair(server)
                phone.syncs()
                eventually { browser.ask("body").size("photos") == 1 }
                val shown = browser.ask("body")
                assertEquals(photo.id, shown.text("photos.0.id"))
                assertEquals("front", shown.text("photos.0.pose"))
                eventually { browser.get("/app/photos/${photo.id}").status == HttpStatusCode.OK }
                val answer = browser.get("/app/photos/${photo.id}")
                assertEquals("no-store", answer.headers[HttpHeaders.CacheControl])
                assertEquals("same-origin", answer.headers["Cross-Origin-Resource-Policy"])
                // Small enough for a page.
                assertEquals(1_200, ImageIO.read(answer.readRawBytes().inputStream()).height)
                assertEquals(HttpStatusCode.Unauthorized, browser().get("/app/photos/${photo.id}").status)
            }
        }

    private fun withTraining(test: suspend ApplicationTestBuilder.(LioraServer, HttpClient) -> Unit) =
        withServer(clock) { server ->
            eventually {
                server.liora.exercises
                    .observeExercises("en")
                    .first()
                    .isNotEmpty()
            }
            SampleTraining.fill(server)
            test(server, signedIn(server))
        }

    private suspend fun HttpClient.ask(path: String): JsonElement {
        val answer = get("/app/$path")
        val body = answer.bodyAsText()
        assertEquals(HttpStatusCode.OK, answer.status, "$path: $body")
        assertEquals("no-store", answer.headers[HttpHeaders.CacheControl], path)
        return Json.parseToJsonElement(body)
    }

    private fun JsonElement?.size(path: String? = null): Int = ((path?.let { at(it) } ?: this) as JsonArray).size

    private fun JsonElement?.values(): List<String?> = (this as JsonArray).map { it.text() }

    private fun JsonElement.find(id: String): JsonElement = (this as JsonArray).single { it.text("id") == id }

    private fun picture(
        width: Int,
        height: Int,
    ) = ByteArrayOutputStream()
        .also { ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpg", it) }
        .toByteArray()

    private companion object {
        val PATHS =
            listOf(
                "status",
                "overview",
                "workouts",
                "workouts/x",
                "progress",
                "exercises",
                "exercises/x",
                "body",
                "photos/x",
            )
    }
}

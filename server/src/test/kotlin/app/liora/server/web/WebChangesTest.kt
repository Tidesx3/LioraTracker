package app.liora.server.web

import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.server.LioraServer
import app.liora.server.TestClock
import app.liora.server.access.AccessKind
import app.liora.server.agents.SampleTraining.BENCH
import app.liora.server.agents.SampleTraining.PULL_UP
import app.liora.server.agents.SampleTraining.PUSHDOWN
import app.liora.server.agents.SampleTraining.ROW
import app.liora.server.agents.at
import app.liora.server.agents.each
import app.liora.server.agents.lastOne
import app.liora.server.agents.text
import app.liora.server.http.PASSWORD
import app.liora.server.http.browser
import app.liora.server.http.signedIn
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** What the web app changes. Today is Tuesday, December 22, 2026, at five in the afternoon. */
class WebChangesTest {
    private val clock = TestClock()

    @Test
    fun aRoutineIsSavedAsTheEditorHasIt() =
        withTraining(clock) { server, browser ->
            val page = browser.ask("routines/push")
            assertEquals("8", page.text("times"))
            assertEquals("Push Pull", page.text("folder"))
            val draft = checkNotNull(page.at("routine"))
            assertEquals(listOf<String?>("warmup", "normal", "normal", "normal"), draft.sets(0).each("type"))
            assertEquals("double", draft.text("exercises.0.progression"))
            // Saved as it came, nothing changes, so there's nothing to undo.
            assertNull(browser.saveRoutine(draft).at("changeId"))
            assertEquals(
                6,
                server.liora.routines
                    .get("push")
                    ?.exercises
                    ?.sumOf { it.sets.size },
            )
        }

    @Test
    fun whatStaysInARoutineKeepsItsRows() =
        withTraining(clock) { server, browser ->
            val draft = checkNotNull(browser.ask("routines/push").at("routine"))
            val bench = draft.at("exercises.0")
            val changed =
                draft.with(
                    "name" to text("Push A"),
                    "exercises" to
                        JsonArray(
                            listOf(
                                draft.at("exercises.1").with("superset" to text("A")),
                                bench.with(
                                    "superset" to text("A"),
                                    "rest" to JsonPrimitive(150),
                                    "sets" to JsonArray((bench.at("sets") as JsonArray).drop(1) + set(60.0, 10, 12)),
                                ),
                                exercise(PULL_UP, set(null, 8, 8)),
                            ),
                        ),
                )
            val saved = browser.saveRoutine(changed)
            assertEquals("push", saved.text("id"))
            val now = assertNotNull(server.liora.routines.get("push"))
            assertEquals("Push A", now.name)
            assertEquals(listOf(PUSHDOWN, BENCH, PULL_UP), now.exercises.map { it.exerciseId })
            assertEquals(listOf<Int?>(1, 1, null), now.exercises.map { it.supersetGroup })
            // What stayed is still the same row, so other devices see what really changed.
            assertEquals("push-bench", now.exercises[1].id)
            assertEquals(
                List(3) { "push-bench-${it + 1}" },
                now.exercises[1]
                    .sets
                    .take(3)
                    .map { it.id },
            )
            assertEquals(150, now.exercises[1].restSeconds)
            assertEquals(
                10..12,
                now.exercises[1]
                    .sets
                    .last()
                    .reps
                    ?.let { it.min..it.max },
            )
            assertEquals("Push Pull", browser.ask("routines/push").text("folder"))
        }

    @Test
    fun aRoutinesNotesAreEditedWithIt() =
        withTraining(clock) { server, browser ->
            val first = checkNotNull(browser.ask("routines/push").at("routine.exercises.0"))
            assertNull((first as JsonObject)["note"])
            val draft = checkNotNull(browser.ask("routines/push").at("routine"))
            val others = (draft.at("exercises") as JsonArray).drop(1)
            val noted = first.with("note" to text(" Seat 4 "))
            browser.saveRoutine(draft.with("exercises" to JsonArray(listOf(noted) + others)))
            assertEquals("Seat 4", browser.ask("routines/push").text("routine.exercises.0.note"))
            val exercises = assertNotNull(server.liora.routines.get("push")).exercises
            assertEquals("Seat 4", exercises[0].note)
            assertEquals(others.map { null }, exercises.drop(1).map { it.note })
        }

    @Test
    fun whatWasSavedIsInTheLogAndGoesBack() =
        withTraining(clock) { server, browser ->
            val draft = checkNotNull(browser.ask("routines/push").at("routine"))
            val saved =
                browser.saveRoutine(
                    draft.with(
                        "name" to text("Push A"),
                        "exercises" to JsonArray((draft.at("exercises") as JsonArray).drop(1)),
                    ),
                )
            assertEquals("Push A", browser.ask("routines/push").text("routine.name"))
            // It's the user's own, and goes back like an agent's.
            val change = assertNotNull(server.changes.lastOne())
            assertEquals("page", change.by.id)
            assertEquals(change.id, saved.text("changeId"))
            browser.change("do/undo_change", """{"change": "${change.id}"}""")
            assertEquals(
                "Push",
                server.liora.routines
                    .get("push")
                    ?.name,
            )
            assertEquals(
                4,
                server.liora.routines
                    .get("push")
                    ?.exercises
                    ?.first()
                    ?.sets
                    ?.size,
            )
        }

    @Test
    fun whatWasChangedMeanwhileIsntLost() =
        withTraining(clock) { server, browser ->
            val draft = browser.ask("routines/pull").at("routine").with("name" to text("Pull B"))
            val now = assertNotNull(server.liora.routines.get("pull"))
            server.liora.routines.save(now.copy(notes = "From the phone"))
            assertEquals("changed_since", browser.refused("do/save_routine", routine(draft)))
            assertEquals(
                "Pull",
                server.liora.routines
                    .get("pull")
                    ?.name,
            )
            browser.change("do/save_routine", routine(draft, force = true))
            assertEquals(
                "Pull B",
                server.liora.routines
                    .get("pull")
                    ?.name,
            )
            assertNull(
                server.liora.routines
                    .get("pull")
                    ?.notes,
            )

            server.liora.routines.delete("pull")
            assertEquals("gone", browser.refused("do/save_routine", routine(draft)))
            // Saved as a new one, it's all there again, under ids of its own.
            val anew = JsonObject(draft.jsonObject - "id" - "version")
            val id = assertNotNull(browser.saveRoutine(anew).text("id"))
            assertNotEquals("pull", id)
            assertEquals(
                listOf(PULL_UP, ROW),
                server.liora.routines
                    .get(id)
                    ?.exercises
                    ?.map { it.exerciseId },
            )
        }

    @Test
    fun aNewRoutineStartsInItsFolderAndMovesToAnother() =
        withTraining(clock) { server, browser ->
            val folder = browser.ask("routines").text("folders.0.id")
            val leg =
                buildJsonObject {
                    put("name", "Legs")
                    put("folder", folder)
                    put("exercises", JsonArray(emptyList()))
                }
            val id = browser.saveRoutine(leg).text("id")
            val list = browser.ask("routines")
            assertEquals("pull", list.text("folders.0.next"))
            assertEquals(listOf<String?>("Push", "Pull", "Legs"), list.at("routines").each("name"))
            assertEquals(folder, list.at("routines").find(checkNotNull(id)).text("folder"))
            assertEquals("2026-12-21", list.at("routines").find("push").text("lastDone"))
            assertEquals("5", list.at("routines").find("push").text("sets"))

            val draft = checkNotNull(browser.ask("routines/$id").at("routine"))
            assertEquals("other", browser.refused("do/save_routine", routine(draft.with("name" to text(" ")))))
            browser.saveRoutine(JsonObject(draft.jsonObject.toMap() - "folder"))
            assertNull(
                server.liora.routines
                    .get(checkNotNull(id))
                    ?.folderId,
            )
        }

    @Test
    fun aWorkoutIsCorrectedToTheGram() =
        withTraining(clock) { server, browser ->
            val before = server.workout("push-7")
            // Lifted in pounds: more digits than a page shows.
            val pounds = Mass(61.23496995)
            server.liora.history.save(
                before.copy(
                    startedAt = before.startedAt + 12.seconds,
                    exercises =
                        before.exercises.map { exercise ->
                            exercise.copy(sets = exercise.sets.map { it.copy(weight = pounds) })
                        },
                ),
            )
            val draft = browser.ask("workouts/push-7/draft")
            assertEquals("2026-12-21T17:00", draft.text("start"))
            assertEquals("61.23497", draft.text("exercises.0.sets.0.weight"))
            val sets = draft.sets(0)
            val changed =
                draft.with(
                    "notes" to text("Slept badly"),
                    "exercises" to
                        JsonArray(
                            listOf(
                                draft.at("exercises.0").with(
                                    "note" to text("Paused"),
                                    "sets" to
                                        JsonArray(
                                            listOf(
                                                sets[0].with("rpe" to JsonPrimitive(8.5)),
                                                sets[1].with("minReps" to number(0), "maxReps" to number(0)),
                                            ),
                                        ),
                                ),
                            ),
                        ),
                )
            browser.change("do/save_workout", workout(changed))
            val now = server.workout("push-7")
            assertEquals(before.startedAt + 12.seconds, now.startedAt)
            assertEquals(before.endedAt, now.endedAt)
            assertEquals("Slept badly", now.notes)
            val bench = now.exercises.single()
            assertEquals("Paused", bench.notes)
            assertEquals(listOf(pounds, pounds), bench.sets.map { it.weight })
            assertEquals(listOf<Double?>(8.5, null), bench.sets.map { it.rpe })
            // A try that failed is a set with no reps.
            assertEquals(listOf<Int?>(8, 0), bench.sets.map { it.reps })
            assertEquals("push", now.routineId)
        }

    @Test
    fun aWorkoutMovesWithItsSets() =
        withTraining(clock) { server, browser ->
            val before = server.workout("push-6")
            val draft = browser.ask("workouts/push-6/draft")
            val moved = draft.with("start" to text("2026-12-13T18:30"), "minutes" to JsonPrimitive(45))
            browser.change("do/save_workout", workout(moved))
            val now = server.workout("push-6")
            assertEquals(before.startedAt - 1.days + 90.minutes, now.startedAt)
            assertEquals(45.minutes, now.duration)
            assertEquals(
                now.startedAt,
                now.exercises
                    .first()
                    .sets
                    .first()
                    .completedAt,
            )

            val again = browser.ask("workouts/push-6/draft")
            val tomorrow = again.with("start" to text("2026-12-23T18:30"))
            assertEquals("not_yet", browser.refused("do/save_workout", workout(tomorrow)))
            val empty = again.with("exercises" to JsonArray(emptyList()))
            assertEquals("other", browser.refused("do/save_workout", workout(empty)))
            val heavy = again.with("exercises" to JsonArray(listOf(exercise(BENCH, set(1_200.0, 1, 1)))))
            assertEquals("other", browser.refused("do/save_workout", workout(heavy)))
        }

    @Test
    fun aForgottenWorkoutIsFilledInLikeItsRoutineStarts() =
        withTraining(clock) { server, browser ->
            val draft = browser.ask("new-workout?routine=push")
            assertEquals("Push", draft.text("name"))
            // An hour, like last time, up to now.
            assertEquals("2026-12-22T16:00", draft.text("start"))
            assertEquals("60", draft.text("minutes"))
            // The bench as its rule has it, the pushdowns as planned.
            assertEquals(listOf<String?>("40", "87.5", "87.5", "87.5"), draft.sets(0).each("weight"))
            assertEquals(listOf<String?>("25", "25"), draft.sets(1).each("weight"))
            assertEquals(listOf<String?>("12", "12"), draft.sets(1).each("minReps"))

            val saved = browser.change("do/save_workout", workout(draft))
            val now = server.workout(checkNotNull(saved.text("id")))
            assertEquals("push", now.routineId)
            assertEquals(
                4,
                now.exercises
                    .first()
                    .sets
                    .count { it.isCompleted },
            )
            assertEquals(0, browser.ask("new-workout").size("exercises"))
            assertEquals(HttpStatusCode.NotFound, browser.get("/app/new-workout?routine=x").status)
        }

    @Test
    fun exercisesAreFoundAsOnThePhone() =
        withTraining(clock) { _, browser ->
            assertEquals(BENCH, browser.ask("exercises/search?for=bankdrueken").text("ids.0"))
            assertEquals(BENCH, browser.ask("exercises/search?for=barbell+bench+pres").text("ids.0"))
            assertEquals(0, browser.ask("exercises/search?for=xyzzy").size("ids"))
        }

    @Test
    fun anAddedExerciseStartsWithItsLastSetsAndARamp() =
        withTraining(clock) { _, browser ->
            val last = browser.ask("exercises/$ROW/last-sets")
            assertEquals(listOf<String?>("60", "60", "60"), last.at("sets").each("weight"))
            assertNull(last.at("sets.0.id"))
            val ramp = browser.ask("exercises/$BENCH/warmups?weight=80").at("sets")
            assertEquals("20", ramp.text("0.weight"))
            assertEquals("warmup", ramp.text("0.type"))
        }

    @Test
    fun exercisesFoldersAndBodyAreTheAgentsOperations() =
        withTraining(clock) { server, browser ->
            browser.change("do/edit_exercise", """{"exercise": "$BENCH", "note": "Slow down", "rest": 200}""")
            val bench = browser.ask("exercises/$BENCH")
            assertEquals(listOf("Slow down", "200", "false"), listOf("note", "rest", "own").map(bench::text))
            assertEquals("push", bench.text("routines.0.id"))
            val own = """{"name": "Cave Curl", "tracking": "weight_reps", "equipment": "dumbbell"}"""
            val made = browser.change("do/create_exercise", own).text("id")
            assertEquals("true", browser.ask("exercises").find(checkNotNull(made)).text("own"))
            assertEquals("name_taken", browser.refused("do/create_exercise", own))
            assertEquals("in_use", browser.usedAndDeleted(server, made))

            browser.change(
                "do/save_body_measurements",
                """{"days": [{"day": "2026-12-22", "values": {"bodyweight": "80 kg", "waist": "82 cm"}}]}""",
            )
            val weights = browser.ask("body").at("measurements").let { all -> (all as JsonArray).first() }
            assertEquals("bodyweight", weights.text("what"))
            assertEquals("80", (weights.at("days") as JsonArray).last().text("value"))
            assertEquals(
                1,
                server.liora.body.measurements
                    .first()
                    .count { it.type == MeasurementType.Waist },
            )
            val tomorrow = """{"days": [{"day": "2026-12-23", "values": {"bodyweight": 80}}]}"""
            assertEquals("not_yet", browser.refused("do/save_body_measurements", tomorrow))
            assertEquals("not_a_photo", browser.refused("do/save_photo", """{"image": "bm9wZQ==", "pose": "front"}"""))
        }

    @Test
    fun undoingWhatWasChangedSinceAsksFirst() =
        withTraining(clock) { server, browser ->
            val first = browser.change("do/copy_routine", """{"routine": "push", "name": "Push B"}""")
            val id = checkNotNull(first.text("routineId"))
            browser.change("do/edit_routine", """{"routines": ["$id"], "name": "Push C", "steps": []}""")
            val undo = """{"change": "${first.text("changeId")}"}"""
            assertEquals("changed_since", browser.refused("do/undo_change", undo))
            browser.change("do/undo_change", undo.replace("}", """, "force": true}"""))
            assertNull(server.liora.routines.get(id))
            assertEquals("already", browser.refused("do/undo_change", undo))
            clock.advance(31.days)
            server.changes.tidy()
            // So long after, that browser is signed out too.
            assertEquals(
                "too_long_ago",
                signedIn(server).refused("do/undo_change", undo.replace("}", """, "redo": true}""")),
            )
        }

    @Test
    fun onlyASignedInBrowserOnThisPageChangesAnything() =
        withServer(clock) { server ->
            server.password.set(PASSWORD)
            val agent = server.access.letIn(AccessKind.Agent, "claude", "Claude")
            val folder = """{"name": "Mallory"}"""
            assertEquals(HttpStatusCode.Unauthorized, browser().send("do/save_folder", folder).status)
            val asAgent =
                client.post("/app/do/save_folder") {
                    bearerAuth(agent)
                    setBody(folder)
                }
            assertEquals(HttpStatusCode.Unauthorized, asAgent.status)
            val browser = signedIn(server)
            val fromElsewhere =
                browser.post("/app/do/save_folder") {
                    header(HttpHeaders.Origin, "https://example.com")
                    setBody(folder)
                }
            assertEquals(HttpStatusCode.Forbidden, fromElsewhere.status)
            assertEquals(HttpStatusCode.BadRequest, browser.send("do/save_folder", "nonsense").status)
            assertEquals("other", browser.refused("do/get_overview", "{}"))
            assertEquals(
                emptyList(),
                server.liora.routines.folders
                    .first(),
            )
        }

    /** What deleting an exercise says that a routine has. */
    private suspend fun HttpClient.usedAndDeleted(
        server: LioraServer,
        id: String,
    ): String? {
        val pull = checkNotNull(server.liora.routines.get("pull"))
        val first = pull.exercises.first()
        server.liora.routines.save(pull.copy(exercises = listOf(first.copy(exerciseId = id))))
        return refused("do/delete_exercise", """{"exercise": "$id"}""")
    }

    private suspend fun LioraServer.workout(id: String) =
        liora.history.workouts
            .first()
            .single { it.id == id }

    private suspend fun HttpClient.saveRoutine(draft: JsonElement) = change("do/save_routine", routine(draft))

    private fun routine(
        draft: JsonElement,
        force: Boolean = false,
    ) = """{"routine": $draft, "force": $force}"""

    private fun workout(draft: JsonElement) = """{"workout": $draft}"""

    private fun JsonElement?.sets(exercise: Int) = at("exercises.$exercise.sets") as JsonArray

    private fun JsonElement?.with(vararg changes: Pair<String, JsonElement>) =
        JsonObject(checkNotNull(this).jsonObject + changes)

    private fun text(value: String) = JsonPrimitive(value)

    private fun number(value: Number) = JsonPrimitive(value)

    private fun set(
        weight: Double?,
        minReps: Int,
        maxReps: Int,
    ) = buildJsonObject {
        put("type", "normal")
        weight?.let { put("weight", it) }
        put("minReps", minReps)
        put("maxReps", maxReps)
    }

    private fun exercise(
        id: String,
        vararg sets: JsonObject,
    ) = buildJsonObject {
        put("exerciseId", id)
        put("name", "Whatever it’s called")
        put("tracking", "weight_reps")
        put("sets", JsonArray(sets.toList()))
    }
}

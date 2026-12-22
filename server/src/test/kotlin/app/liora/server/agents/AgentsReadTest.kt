package app.liora.server.agents

import app.liora.core.model.WeightUnit
import app.liora.server.access.AccessKind
import app.liora.server.withServer
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What agents see of the training here. */
class AgentsReadTest {
    @Test
    fun theOverviewSaysHowThingsAre() =
        withAgent { agent, _ ->
            val overview = agent.call("get_overview")
            assertEquals("2026-12-22T17:00", overview.text("now"))
            assertEquals("kg", overview.text("units.weight"))
            assertEquals("Pull", overview.text("upNext.0.routine"))
            assertEquals("push-7", overview.text("lastWorkouts.0.id"))
            assertEquals("87.5 kg × 8", overview.text("lastWorkouts.0.exercises.0.best"))
            assertEquals("80.5", overview.text("bodyweight.value"))
            assertEquals("15", overview.text("counts.workouts"))
            assertEquals("true", overview.text("mayChange"))
        }

    @Test
    fun aWeekIsHeldAgainstTheOneBefore() =
        withAgent { agent, _ ->
            val week = agent.call("get_training_summary", """{"day": "2026-12-15"}""")
            assertEquals("2026-12-14" to "2026-12-20", week.text("from") to week.text("to"))
            assertEquals("false", week.text("stillRunning"))
            assertEquals("2" to "11", week.text("totals.workouts") to week.text("totals.sets"))
            assertEquals("2026-12-07", week.text("before.from"))
            assertEquals("0", week.text("before.volumeChangePercent"))
            assertEquals(listOf("most reps: 12"), week.at("records.0.records")?.jsonArray?.map { it.text() })
            // Bench: 3 sets, its helpers count half.
            val muscles = week.at("setsPerMuscle")
            val sets = muscles.each("muscle").zip(muscles.each("sets")).toMap()
            assertEquals("3", sets["chest"])
            assertEquals("3.5", sets["triceps"])

            val now = agent.call("get_training_summary")
            assertEquals("2026-12-21" to "true", now.text("from") to now.text("stillRunning"))
            assertTrue("Barbell Bench Press" in now.at("stalled").each("exercise"))
        }

    @Test
    fun monthsAndAnyDaysHaveASummaryToo() =
        withAgent { agent, _ ->
            val november = agent.call("get_training_summary", """{"period": "month", "day": "2026-11-20"}""")
            assertEquals("2026-11-01" to "2026-11-30", november.text("from") to november.text("to"))
            assertEquals("9", november.text("totals.workouts"))
            val days = agent.call("get_training_summary", """{"from": "2026-11-02", "to": "2026-11-05"}""")
            assertEquals("2", days.text("totals.workouts"))
        }

    @Test
    fun workoutsAreFoundByWhatIsInThem() =
        withAgent { agent, _ ->
            suspend fun found(arguments: String) = agent.call("list_workouts", arguments).at("workouts").each("id")
            assertEquals(listOf("push-7", "pull-6"), found("""{"limit": 2}"""))
            assertEquals(listOf("push-2"), found("""{"text": "shoulder"}"""))
            assertEquals(listOf("pull-1", "pull-0"), found("""{"exercise": "pull ups", "to": "2026-11-13"}"""))
            assertEquals("8", agent.call("list_workouts", """{"routine": "push"}""").text("found"))

            val workout = agent.call("get_workout", """{"workout": "push-2"}""")
            assertEquals("Shoulder felt odd", workout.text("notes"))
            assertEquals(
                "85" to "8",
                workout.text("exercises.0.sets.0.weight") to workout.text("exercises.0.sets.0.reps"),
            )
            assertEquals("heaviest", workout.text("exercises.0.sets.0.records.0"))
        }

    @Test
    fun progressShowsRecordsAndWhatToExpect() =
        withAgent { agent, _ ->
            val bench = agent.call("get_exercise_progress", """{"exercise": "bench press"}""")
            assertEquals("8", bench.text("sessionsInAll"))
            assertEquals("2026-11-23", bench.text("stalledSince"))
            assertEquals("heaviest" to "87.5 kg", bench.text("records.0.record") to bench.text("records.0.value"))
            assertEquals("87.5", bench.text("estimatedWeights.8"))
            assertEquals("87.5 kg × 8", bench.text("latest.0.sets.0"))
        }

    @Test
    fun aRoutineSaysWhatComesNextAndWhy() =
        withAgent { agent, _ ->
            val push = agent.call("get_routine", """{"routine": "Push"}""")
            assertEquals("double", push.text("exercises.0.progression"))
            assertEquals("6-8", push.text("exercises.0.sets.1.reps"))
            assertEquals("87.5 kg × 7", push.text("exercises.0.nextTime.sets.2"))
            assertTrue("Not at the top yet" in push.text("exercises.0.nextTime.why").orEmpty())
        }

    @Test
    fun aGermanAgentHearsGermanNames() =
        withAgent(language = "de-DE") { agent, _ ->
            val push = agent.call("get_routine", """{"routine": "Push"}""")
            assertEquals("Bankdrücken (Langhantel)", push.text("exercises.0.exercise"))
            // English names are understood all the same.
            val same = agent.call("get_exercise", """{"exercise": "Bench Press"}""")
            assertEquals(SampleTraining.BENCH, same.text("id"))
        }

    @Test
    fun weightsAreInTheUsersUnit() =
        withAgent { agent, server ->
            server.liora.settings.update { it.copy(units = it.units.copy(weight = WeightUnit.Pound)) }
            val workout = agent.call("get_workout", """{"workout": "push-7"}""")
            assertEquals("lb" to "192.9", workout.text("units.weight") to workout.text("exercises.0.sets.0.weight"))
        }

    @Test
    fun anEmptyServerAnswersToo() =
        withAgent(training = false) { agent, _ ->
            assertEquals("0", agent.call("get_overview").text("counts.workouts"))
            assertEquals("0", agent.call("get_training_summary").text("totals.workouts"))
            assertEquals("0", agent.call("get_exercise_progress", """{"exercise": "Squat"}""").text("sessionsInAll"))
            for (operation in listOf(
                "list_workouts",
                "list_routines",
                "get_body",
                "get_settings",
                "list_changes",
                "list_copies",
            )) {
                agent.call(operation)
            }
        }

    @Test
    fun wrongArgumentsAreNamedAllAtOnce() =
        withAgent { agent, _ ->
            val why = agent.refused("list_workouts", """{"limit": "many", "exercize": "Squat"}""")
            assertTrue("limit" in why && "exercize" in why, why)
            assertTrue("isn’t a day" in agent.refused("get_training_summary", """{"day": "yesterday"}"""))
            val unknown = agent.refused("get_exercise_progress", """{"exercise": "bench pres machine thing"}""")
            assertTrue("Did you mean" in unknown || "search_exercises" in unknown, unknown)
        }

    @Test
    fun whoMayOnlyReadDoesntChangeAnything() =
        withServer { server ->
            val token = server.access.letIn(AccessKind.Agent, "reader", "Reader", mayWrite = false)
            val agent = TestAgent(client, token)
            assertEquals("false", agent.call("get_overview").text("mayChange"))
            assertEquals(403, agent.ask("update_settings", """{"weeklyGoal": 3}""").status.value)
            assertNull(server.changes.lastOne())
        }

    @Test
    fun bodyMeasurementsComeByDay() =
        withAgent { agent, _ ->
            val body: JsonObject = agent.call("get_body", """{"from": "${LocalDate(2026, 12, 1)}"}""")
            assertEquals(listOf<String?>("2026-12-21"), body.at("measurements.0.days").each("day"))
            assertEquals("-1.5", body.text("measurements.0.change.by"))
        }
}

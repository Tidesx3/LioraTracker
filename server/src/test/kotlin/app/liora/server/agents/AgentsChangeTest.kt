package app.liora.server.agents

import app.liora.core.model.FinishedWorkout
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.ProgressionRule
import app.liora.core.model.RepRange
import app.liora.core.model.Routine
import app.liora.core.model.SetType
import app.liora.server.LioraServer
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** What agents can do to the training here, tool by tool. */
class AgentsChangeTest {
    private suspend fun LioraServer.routine(name: String): Routine =
        liora.routines.routines
            .first()
            .single { it.name == name }

    private suspend fun LioraServer.workout(id: String): FinishedWorkout =
        liora.history.workouts
            .first()
            .single { it.id == id }

    @Test
    fun aProgramIsWrittenInOneGo() =
        withAgent { agent, server ->
            val saved =
                agent.call(
                    "save_routines",
                    """
                    {
                      "newFolder": {"name": "Upper Lower", "rotation": true},
                      "customExercises": [{"name": "Sled Push", "tracking": "distance_duration"}],
                      "routines": [
                        {"name": "Upper", "exercises": [
                          {"exercise": "Bench Press", "progression": "double", "rest": "3:00", "sets": [
                            {"type": "warmup", "weight": 40, "reps": 8}, {"count": 3, "weight": 85, "reps": "6-8"}]}]},
                        {"name": "Lower", "notes": "Slow down", "exercises": [
                          {"exercise": "Leg Press", "superset": "A", "rest": 0, "sets": [{"reps": 12, "rpe": 8.5}]},
                          {"exercise": "Lying Leg Curl", "superset": "A", "sets": [{"reps": 12}]},
                          {"exercise": "Sled Push", "sets": [{"distance": "20 m"}]}]}
                      ]
                    }
                    """,
                )
            assertEquals(listOf<String?>("Upper", "Lower"), saved.at("routines").each("name"))
            assertEquals("Sled Push", saved.text("newExercises.0"))
            val upper = server.routine("Upper").exercises.single()
            assertEquals(SampleTraining.BENCH, upper.exerciseId)
            assertEquals(180 to ProgressionRule.DoubleProgression, upper.restSeconds to upper.progression)
            assertEquals(listOf(SetType.Warmup) + List(3) { SetType.Normal }, upper.sets.map { it.type })
            assertEquals(RepRange(6, 8) to Mass(85.0), upper.sets.last().let { it.reps to it.weight })
            val lower = server.routine("Lower")
            assertEquals(listOf(1, 1, null), lower.exercises.map { it.supersetGroup })
            assertEquals(
                20.0,
                lower.exercises
                    .last()
                    .sets
                    .single()
                    .distanceMeters,
            )
            val folder =
                server.liora.routines.folders
                    .first()
                    .single { it.name == "Upper Lower" }
            assertTrue(folder.rotation && lower.folderId == folder.id)
        }

    @Test
    fun namesNobodyKnowsAreRefusedAndNothingIsSaved() =
        withAgent { agent, server ->
            val why =
                agent.refused(
                    "save_routines",
                    """
                    {"routines": [{"name": "Odd", "exercises": [
                      {"exercise": "Glorp Extension", "sets": [{"reps": 8}]}]}]}
                    """,
                )
            assertTrue("Glorp Extension" in why && "search_exercises" in why, why)
            assertEquals(
                2,
                server.liora.routines.routines
                    .first()
                    .size,
            )
            assertNull(server.changes.lastOne())
        }

    @Test
    fun aRoutineChangesStepByStepAndTheRestStays() =
        withAgent { agent, server ->
            val before = server.routine("Push")
            val answer =
                agent.call(
                    "edit_routine",
                    """
                    {"routines": ["push"], "notes": null, "steps": [
                      {"action": "change_sets", "exercise": "Bench Press", "values": {"addWeight": 5, "rpe": 8}},
                      {"action": "add_sets", "exercise": "Triceps Pushdown",
                       "sets": [{"type": "drop", "weight": 15, "reps": 15}]},
                      {"action": "add", "exercise": "Dips", "place": 2, "sets": [{"count": 2, "reps": 10}], "rest": 90},
                      {"action": "replace", "exercise": "Triceps Pushdown", "with": "EZ-Bar Skullcrusher"},
                      {"action": "remove_sets", "exercise": "bench press", "setNumbers": [4]}
                    ]}
                    """,
                )
            val after = server.routine("Push")
            assertNull(after.notes)
            assertEquals(before.id to before.folderId, after.id to after.folderId)
            assertEquals(
                listOf("push-bench", null, "push-pushdown"),
                after.exercises.map {
                    it.id.takeIf { id ->
                        id.startsWith("push")
                    }
                },
            )
            val bench = after.exercises.first()
            // The warm-up keeps its weight: a change without set numbers is for the working sets.
            assertEquals(listOf(40.0, 85.0, 85.0), bench.sets.map { it.weight?.kilograms })
            assertEquals(listOf(null, 8.0, 8.0), bench.sets.map { it.rpe })
            assertEquals(
                before.exercises
                    .first()
                    .sets
                    .take(3)
                    .map { it.id },
                bench.sets.map { it.id },
            )
            assertEquals(
                listOf(25.0, 25.0, 15.0),
                after.exercises
                    .last()
                    .sets
                    .map { it.weight?.kilograms },
            )
            assertEquals("Push", answer.text("routines.0.name"))
        }

    @Test
    fun aRoutinesNoteOnAnExerciseIsItsOwn() =
        withAgent { agent, server ->
            agent.call("copy_routine", """{"routine": "Push", "name": "Upper"}""")
            agent.call("edit_exercise", """{"exercise": "Bench Press", "note": "Belt"}""")
            val answer =
                agent.call(
                    "edit_routine",
                    """
                    {"routines": ["Push"], "steps": [
                      {"action": "change", "exercise": "Bench Press", "note": "Seat 4"},
                      {"action": "change", "exercise": "Triceps Pushdown", "note": "Rope"}
                    ]}
                    """,
                )
            assertEquals("Seat 4", answer.text("routines.0.exercises.0.note"))
            assertEquals(listOf("Seat 4", "Rope"), server.routine("Push").exercises.map { it.note })
            assertEquals(listOf(null, null), server.routine("Upper").exercises.map { it.note })

            // Its other values can change without it, and another exercise in its place starts without one.
            agent.call(
                "edit_routine",
                """
                {"routines": ["Push"], "steps": [
                  {"action": "change", "exercise": "Bench Press", "rest": 200},
                  {"action": "replace", "exercise": "Triceps Pushdown", "with": "EZ-Bar Skullcrusher"}
                ]}
                """,
            )
            assertEquals(listOf("Seat 4", null), server.routine("Push").exercises.map { it.note })
            agent.call(
                "edit_routine",
                """{"routines": ["Push"], "steps": [{"action": "change", "exercise": "Bench Press", "note": null}]}""",
            )
            assertNull(server.routine("Push").exercises[0].note)
        }

    @Test
    fun aStepThatFitsNothingChangesNothing() =
        withAgent { agent, server ->
            val before = server.routine("Push")
            val why =
                agent.refused(
                    "edit_routine",
                    """
                    {"routines": ["Push"], "name": "Other", "steps": [
                      {"action": "remove", "exercise": "Triceps Pushdown"}, {"action": "remove", "exercise": "Squat"}]}
                    """,
                )
            assertTrue("steps[2].exercise" in why, why)
            assertEquals(before, server.routine("Push"))
            assertTrue("no weight" in agent.refused("edit_routine", PLANK_WITH_WEIGHT))
        }

    @Test
    fun foldersAndOrder() =
        withAgent { agent, server ->
            agent.call("copy_routine", """{"routine": "Push", "name": "Push B"}""")
            agent.call("save_folder", """{"name": "Old", "routines": ["Push B"]}""")
            agent.call(
                "save_folder",
                """{"folder": "Push Pull", "name": "PP", "rotation": false, "routines": ["Pull", "Push"]}""",
            )
            val folders =
                server.liora.routines.folders
                    .first()
            assertEquals(listOf("PP" to false, "Old" to false), folders.map { it.name to it.rotation })
            assertEquals(folders[1].id, server.routine("Push B").folderId)
            val order = agent.call("arrange_routines", """{"routines": ["Push B", "Push"], "folders": ["Old"]}""")
            assertEquals(
                listOf("Push B", "Push", "Pull"),
                server.liora.routines.routines
                    .first()
                    .map { it.name },
            )
            assertEquals("Old", order.text("folders.0"))
            agent.call("delete_folder", """{"folder": "Old"}""")
            assertNull(server.routine("Push B").folderId)
            agent.call("delete_routine", """{"routines": ["Push B", "Pull"]}""")
            assertEquals(
                listOf("Push"),
                server.liora.routines.routines
                    .first()
                    .map { it.name },
            )
        }

    @Test
    fun aWorkoutIsLoggedCorrectedAndMadeARoutine() =
        withAgent { agent, server ->
            val logged =
                agent.call(
                    "log_workout",
                    """
                    {"start": "2026-12-20T10:00", "minutes": 45, "routine": "Pull", "notes": "At the park", "exercises": [
                      {"exercise": "Pull-Up", "note": "Wide grip", "sets": [{"count": 3, "reps": 13}]},
                      {"exercise": "Running", "sets": [{"distance": "5 km", "duration": "25:00"}]}]}
                    """,
                )
            val id = assertNotNull(logged.text("workouts.0.id"))
            assertEquals("most reps", logged.text("workouts.0.exercises.0.sets.0.records.0"))
            val workout = server.workout(id)
            assertEquals("Pull" to "pull", workout.name to workout.routineId)
            assertEquals(45.minutes, workout.duration)
            assertTrue(
                workout.exercises.flatMap { it.sets }.all {
                    it.completedAt!! in
                        workout.startedAt..workout.endedAt
                },
            )
            assertEquals(
                1_500.seconds to 5_000.0,
                workout.exercises[1].sets.single().let {
                    it.duration to
                        it.distanceMeters
                },
            )

            agent.call(
                "edit_workout",
                """
                {"workouts": ["$id"], "name": "Park", "start": "2026-12-19T10:00", "steps": [
                  {"action": "change", "exercise": "Pull-Up", "note": null, "superset": "A"},
                  {"action": "change", "exercise": "Running", "superset": "A"},
                  {"action": "change_sets", "exercise": "Pull-Up", "setNumbers": [3], "values": {"reps": 9, "type": "failure"}}]}
                """,
            )
            val corrected = server.workout(id)
            assertEquals("Park" to Instant.parse("2026-12-19T10:00:00Z"), corrected.name to corrected.startedAt)
            assertEquals(45.minutes, corrected.duration)
            assertEquals(listOf(1, 1), corrected.exercises.map { it.supersetGroup })
            assertEquals(listOf(13, 13, 9), corrected.exercises[0].sets.map { it.reps })
            assertEquals(workout.exercises[0].sets.map { it.id }, corrected.exercises[0].sets.map { it.id })
            assertNull(corrected.exercises[0].notes)

            agent.call("save_workout_as_routine", """{"workout": "$id", "name": "Park day"}""")
            assertEquals(2, server.routine("Park day").exercises.size)
            agent.call("delete_workout", """{"workouts": ["$id"]}""")
            assertTrue(
                server.liora.history.workouts
                    .first()
                    .none { it.id == id },
            )
            assertTrue("hasn’t been yet" in agent.refused("log_workout", TOMORROW))
        }

    @Test
    fun severalWorkoutsAreCorrectedAtOnce() =
        withAgent { agent, server ->
            agent.call(
                "edit_workout",
                """
                {"workouts": ["push-6", "push-7"], "steps": [
                  {"action": "change_sets", "exercise": "Bench Press", "values": {"weight": "185 lb"}}]}
                """,
            )
            for (id in listOf("push-6", "push-7")) {
                val weights =
                    server
                        .workout(id)
                        .exercises[0]
                        .sets
                        .map { it.weight?.kilograms ?: 0.0 }
                assertTrue(weights.all { it in 83.8..84.0 }, "$weights")
            }
        }

    @Test
    fun exercisesAreMadeChangedSwappedAndDeleted() =
        withAgent { agent, server ->
            suspend fun exercise(name: String) =
                server.liora.exercises.observeExercises("en").first().single {
                    it.name ==
                        name
                }
            val made =
                agent.call(
                    "create_exercise",
                    """
                    {"name": "Cable Bench Press", "variationOf": "Bench Press", "equipment": "cable",
                     "note": "Seat 4", "rest": 90}
                    """,
                )
            assertEquals("chest", made.text("primaryMuscles.0"))
            agent.call(
                "edit_exercise",
                """{"exercise": "Cable Bench Press", "name": "Cable Press", "note": null, "loadStep": "2.5 kg"}""",
            )
            val cable = exercise("Cable Press")
            assertNull(cable.settings.stickyNote)
            assertEquals(90 to Mass(2.5), cable.settings.restWorkingSeconds to cable.settings.loadStep)

            agent.call("replace_exercise", """{"exercise": "Bench Press", "with": "Cable Press"}""")
            assertEquals(cable.id, server.routine("Push").exercises[0].exerciseId)
            assertEquals(SampleTraining.BENCH, server.workout("push-0").exercises[0].exerciseId)
            agent.call("replace_exercise", """{"exercise": "Bench Press", "with": "Cable Press", "inWorkouts": true}""")
            assertEquals(cable.id, server.workout("push-0").exercises[0].exerciseId)

            assertTrue("built in" in agent.refused("edit_exercise", """{"exercise": "Squat", "name": "Kneebend"}"""))
            agent.call("edit_exercise", """{"exercise": "Squat", "note": "Belt from 120", "archived": true}""")
            assertEquals("Belt from 120", exercise("Barbell Squat").settings.stickyNote)
        }

    @Test
    fun measurementsAreWrittenAndRemoved() =
        withAgent { agent, server ->
            agent.call(
                "save_body_measurements",
                """
                {"days": [
                  {"values": {"bodyweight": "177 lb", "waist": 82, "body_fat": 15}},
                  {"day": "2026-11-20", "values": {"bodyweight": null}}]}
                """,
            )
            val here =
                server.liora.body.measurements
                    .first()
            assertEquals(1, here.count { it.type == MeasurementType.Waist && it.value in 0.8199..0.8201 })
            assertEquals(2, here.count { it.type == MeasurementType.Bodyweight })
            assertTrue(
                "can’t be right" in
                    agent.refused("save_body_measurements", """{"days": [{"values": {"bodyweight": 900}}]}"""),
            )
        }

    @Test
    fun gymsAndWhatTheyLoad() =
        withAgent { agent, server ->
            val home =
                agent.call(
                    "save_gym",
                    """
                    {"name": "Garage", "unit": "lb", "barbell": 45, "plates": [{"weight": 45, "pairs": 2}],
                     "dumbbells": []}
                    """,
                )
            // The first gym is the one in use, as on a phone; another one isn't until someone says so.
            assertEquals("45" to "true", home.text("plates.0.weight") to home.text("usedHere"))
            assertNull(agent.call("save_gym", """{"name": "City"}""").text("usedHere")?.takeIf { it == "true" })
            assertEquals(
                "Garage",
                server.liora.gyms.active
                    .first()
                    .name,
            )
            agent.call("save_gym", """{"gym": "City", "useHere": true}""")
            assertEquals(
                "City",
                server.liora.gyms.active
                    .first()
                    .name,
            )
            agent.call("delete_gym", """{"gym": "City"}""")
            agent.call("save_gym", """{"gym": "Garage", "name": "Basement", "stackStep": 10, "useHere": true}""")
            val gym =
                server.liora.gyms.active
                    .first()
            assertEquals("Basement" to 1, gym.name to gym.plates.size)
            agent.call("delete_gym", """{"gym": "Basement"}""")
            assertTrue(
                server.liora.gyms.profiles
                    .first()
                    .isEmpty(),
            )
        }

    @Test
    fun anExportFromHevyComesIn() =
        withAgent(training = false) { agent, server ->
            val csv = JsonPrimitive(HEVY)
            val trial = agent.call("import_csv", """{"csv": $csv, "trial": true}""")
            assertEquals("Barbell Bench Press", trial.at("exercises").text("Bench Press (Barbell)"))
            assertTrue(
                server.liora.history.workouts
                    .first()
                    .isEmpty(),
            )
            assertEquals("1", agent.call("import_csv", """{"csv": $csv}""").text("workouts"))
            assertEquals("1", agent.call("import_csv", """{"csv": $csv}""").text("alreadyHere"))
            assertEquals(
                1,
                server.liora.history.workouts
                    .first()
                    .size,
            )
        }

    private companion object {
        const val PLANK_WITH_WEIGHT =
            """{"routines": ["Push"], "steps": [{"action": "add", "exercise": "Plank", "sets": [{"weight": 20}]}]}"""
        const val TOMORROW =
            """
            {"start": "2026-12-23T10:00", "minutes": 45, "exercises": [
              {"exercise": "Plank", "sets": [{"duration": 60}]}]}
            """
        const val HEVY =
            "\"title\",\"start_time\",\"end_time\",\"description\",\"exercise_title\",\"superset_id\"," +
                "\"exercise_notes\",\"set_index\",\"set_type\",\"weight_kg\",\"reps\",\"distance_km\"," +
                "\"duration_seconds\",\"rpe\"\n" +
                "\"Morning\",\"1 Dec 2026, 08:00\",\"1 Dec 2026, 09:00\",\"\",\"Bench Press (Barbell)\",\"\"," +
                "\"\",0,\"normal\",80,8,\"\",\"\",\"\""
    }
}

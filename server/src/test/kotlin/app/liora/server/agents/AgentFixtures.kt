package app.liora.server.agents

import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.ProgressionRule
import app.liora.core.model.RepRange
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.RoutineSet
import app.liora.core.model.SetType
import app.liora.core.model.WorkoutExercise
import app.liora.server.LioraServer
import app.liora.server.TestClock
import app.liora.server.access.AccessKind
import app.liora.server.eventually
import app.liora.server.withServer
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** An agent that was let in, asking for things over the API. */
class TestAgent(
    private val http: HttpClient,
    private val token: String,
) {
    suspend fun ask(
        operation: String,
        arguments: String = "{}",
    ): HttpResponse =
        http.post("/api/v1/$operation") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(arguments)
        }

    /** What [operation] answers. */
    suspend fun call(
        operation: String,
        arguments: String = "{}",
    ): JsonObject {
        val response = ask(operation, arguments)
        val body = response.bodyAsText()
        assertEquals(HttpStatusCode.OK, response.status, "$operation: $body")
        return Json.parseToJsonElement(body).jsonObject
    }

    /** Why [operation] can't be done. */
    suspend fun refused(
        operation: String,
        arguments: String,
    ): String {
        val response = ask(operation, arguments)
        val body = response.bodyAsText()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status, "$operation: $body")
        return Json
            .parseToJsonElement(body)
            .jsonObject["error"]
            .text()
            .orEmpty()
    }
}

/** Where a path like `exercises.0.sets` leads in an answer. */
fun JsonElement?.at(path: String): JsonElement? =
    path.split('.').fold(this) { element, step ->
        when (element) {
            is JsonObject -> element[step]
            is JsonArray -> element.getOrNull(step.toInt())
            else -> null
        }
    }

fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

fun JsonElement?.text(path: String): String? = at(path).text()

/** The value at [path] in each entry of a list. */
fun JsonElement?.each(path: String): List<String?> = (this as JsonArray).map { it.text(path) }

/** Runs [test] with an agent and [SampleTraining] on the server. */
fun withAgent(
    clock: TestClock = TestClock(),
    training: Boolean = true,
    language: String? = "en",
    test: suspend (TestAgent, LioraServer) -> Unit,
) = withServer(clock) { server ->
    eventually {
        server.liora.exercises
            .observeExercises("en")
            .first()
            .isNotEmpty()
    }
    if (training) SampleTraining.fill(server)
    val token = server.access.letIn(AccessKind.Agent, "claude", "Claude", language = language)
    test(TestAgent(client, token), server)
}

/**
 * Made-up training, from Monday, November 2, 2026, to today, Tuesday, December 22: push on Mondays, pull on
 * Thursdays, the bench stuck since the end of November.
 */
object SampleTraining {
    const val BENCH = "fedb.Barbell_Bench_Press_-_Medium_Grip"
    const val PUSHDOWN = "fedb.Triceps_Pushdown"
    const val PULL_UP = "fedb.Pullups"
    const val ROW = "fedb.Bent_Over_Barbell_Row"
    private val start = Instant.parse("2026-11-02T17:00:00Z")
    private val bench = listOf(80.0, 82.5, 85.0, 87.5, 87.5, 87.5, 87.5, 87.5)

    suspend fun fill(server: LioraServer) {
        val liora = server.liora
        val folder = liora.routines.createFolder("Push Pull")
        liora.routines.setRotation(folder, rotation = true)
        liora.routines.save(push)
        liora.routines.save(pull)
        listOf("push", "pull").forEach { liora.routines.moveToFolder(it, folder) }
        bench.forEachIndexed { week, weight ->
            liora.history.save(pushDay(week, weight))
            if (week < bench.lastIndex) liora.history.save(pullDay(week))
        }
        liora.body.saveDay(LocalDate(2026, 11, 20), mapOf(MeasurementType.Bodyweight to 82.0), TimeZone.UTC)
        liora.body.saveDay(LocalDate(2026, 12, 21), mapOf(MeasurementType.Bodyweight to 80.5), TimeZone.UTC)
    }

    private val push =
        Routine(
            id = "push",
            name = "Push",
            notes = "Bench first",
            exercises =
                listOf(
                    RoutineExercise(
                        id = "push-bench",
                        exerciseId = BENCH,
                        restSeconds = 180,
                        progression = ProgressionRule.DoubleProgression,
                        sets =
                            listOf(RoutineSet("push-bench-0", SetType.Warmup, Mass(40.0), RepRange(8))) +
                                List(
                                    3,
                                ) { RoutineSet("push-bench-${it + 1}", weight = Mass(80.0), reps = RepRange(6, 8)) },
                    ),
                    RoutineExercise(
                        id = "push-pushdown",
                        exerciseId = PUSHDOWN,
                        sets = List(2) { RoutineSet("push-pushdown-$it", weight = Mass(25.0), reps = RepRange(12)) },
                    ),
                ),
        )

    private val pull =
        Routine(
            id = "pull",
            name = "Pull",
            exercises =
                listOf(
                    RoutineExercise(
                        id = "pull-up",
                        exerciseId = PULL_UP,
                        sets = List(3) { RoutineSet("pull-up-$it", reps = RepRange(8)) },
                    ),
                    RoutineExercise(
                        id = "pull-row",
                        exerciseId = ROW,
                        sets = List(3) { RoutineSet("pull-row-$it", weight = Mass(60.0), reps = RepRange(10)) },
                    ),
                ),
        )

    private fun pushDay(
        week: Int,
        weight: Double,
    ): FinishedWorkout {
        val at = start + (week * 7).days
        return FinishedWorkout(
            id = "push-$week",
            name = "Push",
            startedAt = at,
            endedAt = at + 60.minutes,
            routineId = "push",
            notes = "Shoulder felt odd".takeIf { week == 2 },
            exercises =
                listOf(
                    exercise("push-$week-bench", BENCH, at, List(3) { Mass(weight) to 8 - it }),
                    exercise("push-$week-pushdown", PUSHDOWN, at + 30.minutes, List(2) { Mass(25.0) to 12 }),
                ),
        )
    }

    private fun pullDay(week: Int): FinishedWorkout {
        val at = start + (week * 7 + 3).days
        return FinishedWorkout(
            id = "pull-$week",
            name = "Pull",
            startedAt = at,
            endedAt = at + 50.minutes,
            routineId = "pull",
            exercises =
                listOf(
                    exercise("pull-$week-up", PULL_UP, at, List(3) { null to 6 + week }),
                    exercise("pull-$week-row", ROW, at + 25.minutes, List(3) { Mass(60.0) to 10 }),
                ),
        )
    }

    private fun exercise(
        id: String,
        exerciseId: String,
        at: Instant,
        sets: List<Pair<Mass?, Int>>,
    ) = WorkoutExercise(
        id = id,
        exerciseId = exerciseId,
        sets =
            sets.mapIndexed { index, (weight, reps) ->
                LoggedSet("$id-$index", weight = weight, reps = reps, completedAt = at + (index * 3).minutes)
            },
    )
}

suspend fun Changes.lastOne(): LoggedChange? = last(1).first().firstOrNull()

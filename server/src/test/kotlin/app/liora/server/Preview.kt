package app.liora.server

import app.liora.core.domain.WeeklyGoals
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.WorkoutExercise
import app.liora.server.access.AccessKind
import app.liora.server.agents.SampleTraining
import app.liora.server.http.liora
import app.liora.server.web.VariedTraining
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.math.sin
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TimeSource

/**
 * A server with made-up training on this computer only, to look at the web app with what the real rules answer:
 * `./gradlew :server:preview`, then http://localhost:5480, password "preview preview". It forgets everything when it
 * stops. With "empty" it's as after setting up; a number is for how many years of training there are.
 */
fun main(args: Array<String>) =
    inFolder { folder ->
        val clock = TestClock()
        val began = TimeSource.Monotonic.markNow()
        // The day is always the same, but time goes on: what just happened is "just now", then a minute ago.
        val running =
            object : Clock {
                override fun now() = clock.now + began.elapsedNow()
            }
        LioraServer(ServerConfig(folder), running, zone = { TimeZone.UTC }).use { server ->
            server.start()
            runBlocking {
                server.password.set("preview preview")
                if ("empty" !in args) fill(server, clock, years = args.firstNotNullOfOrNull(String::toIntOrNull) ?: 1)
            }
            println("Ready: http://localhost:$PORT")
            embeddedServer(CIO, port = PORT, host = "127.0.0.1") { liora(server) }.start(wait = true)
        }
    }

private suspend fun fill(
    server: LioraServer,
    clock: TestClock,
    years: Int,
) {
    eventually {
        server.liora.exercises
            .observeExercises("en")
            .first()
            .isNotEmpty()
    }
    val first = Instant.parse("2026-11-02T17:00:00Z") - (years * WEEKS_A_YEAR * DAYS_A_WEEK).days
    repeat(years * WEEKS_A_YEAR) { week ->
        // A week off now and then.
        if (week % 13 != 7) {
            earlier.forEachIndexed { nth, (name, exercises) ->
                server.liora.history.save(workout(first + (week * DAYS_A_WEEK + nth * 2).days, week, name, exercises))
            }
        }
        server.liora.body.saveDay(
            LocalDate.fromEpochDays((first.epochSeconds / SECONDS_A_DAY).toInt() + week * DAYS_A_WEEK),
            mapOf(
                MeasurementType.Bodyweight to 82 + 3 * sin(week / 9.0),
                MeasurementType.Waist to 0.86 - week * 0.0008,
                MeasurementType.BodyFat to 18.0 - week * 0.05,
            ),
            TimeZone.UTC,
        )
    }
    SampleTraining.fill(server)
    VariedTraining.fill(server)
    server.liora.settings.update {
        it.copy(
            weeklyGoals =
                WeeklyGoals().withGoal(
                    2,
                    LocalDate.fromEpochDays((first.epochSeconds / SECONDS_A_DAY).toInt()),
                ),
        )
    }
    server.access.letIn(AccessKind.Device, "phone", "Phone", language = "en-GB")
    clock.advance(4.minutes)
}

private val earlier =
    listOf(
        "Push" to listOf(SampleTraining.BENCH to 50.0, SampleTraining.PUSHDOWN to 15.0),
        "Pull" to listOf(SampleTraining.ROW to 40.0, VariedTraining.CURL to 20.0),
        "Legs" to listOf("fedb.Barbell_Squat" to 60.0, "fedb.Leg_Press" to 100.0, "fedb.Lying_Leg_Curls" to 25.0),
    )

private fun workout(
    at: Instant,
    week: Int,
    name: String,
    exercises: List<Pair<String, Double>>,
) = FinishedWorkout(
    id = "$name-${at.epochSeconds}",
    name = name,
    startedAt = at,
    endedAt = at + (50 + week % 20).minutes,
    exercises =
        exercises.map { (exercise, weight) ->
            WorkoutExercise(
                id = "$exercise-${at.epochSeconds}",
                exerciseId = exercise,
                sets =
                    List(4) {
                        LoggedSet(
                            id = "$exercise-${at.epochSeconds}-$it",
                            weight = Mass(weight + week / 6 * 2.5),
                            reps = 6 + week % 6 - it / 2,
                            completedAt = at + (it * 3).minutes,
                        )
                    },
            )
        },
)

private const val PORT = 5480
private const val WEEKS_A_YEAR = 52
private const val DAYS_A_WEEK = 7
private const val SECONDS_A_DAY = 86_400

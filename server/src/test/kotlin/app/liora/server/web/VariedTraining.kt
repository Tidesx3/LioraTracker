package app.liora.server.web

import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.SetType
import app.liora.core.model.WorkoutExercise
import app.liora.server.LioraServer
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Made-up workouts with a set of every kind: what the web app has to say in other words than "80 kg × 8". */
object VariedTraining {
    const val RUN = "liora.running"
    const val WALK = "fedb.Farmers_Walk"
    const val PLANK = "fedb.Plank"
    const val ASSISTED = "liora.assisted_pull_up_machine"
    const val WEIGHTED = "fedb.Weighted_Pull_Ups"
    const val PINCH = "fedb.Plate_Pinch"
    const val CURL = "fedb.Barbell_Curl"
    const val PUSHDOWN = "fedb.Triceps_Pushdown"

    suspend fun fill(server: LioraServer) {
        server.liora.exercises.setNote(PLANK, "Squeeze everything")
        evenings.forEach { server.liora.history.save(it) }
    }

    private val evenings =
        listOf(
            workout("varied-0", "2026-12-15T18:00:00Z", less = 1),
            workout("varied-1", "2026-12-22T07:30:00Z", less = 0),
            // The same day once more, without a name.
            FinishedWorkout(
                id = "evening",
                name = null,
                startedAt = Instant.parse("2026-12-22T16:00:00Z"),
                endedAt = Instant.parse("2026-12-22T16:00:40Z"),
                exercises = listOf(logged("evening-plank", PLANK, LoggedSet("0", duration = 100.seconds))),
            ),
        )

    private fun workout(
        id: String,
        at: String,
        less: Int,
    ) = FinishedWorkout(
        id = id,
        name = "A bit of everything",
        startedAt = Instant.parse(at),
        endedAt = Instant.parse(at) + 75.minutes,
        exercises =
            listOf(
                logged(
                    "$id-run",
                    RUN,
                    LoggedSet("0", distanceMeters = 5_000.0 - less * 500, duration = (1_530 - less * 60).seconds),
                ),
                logged(
                    "$id-curl",
                    CURL,
                    LoggedSet("0", SetType.Warmup, Mass(20.0), reps = 10),
                    LoggedSet("1", weight = Mass(32.5), reps = 10 - less, rpe = 8.5),
                    LoggedSet("2", SetType.Failure, Mass(32.5), reps = 8 - less, rpe = 10.0),
                    LoggedSet("3", SetType.Drop, Mass(22.5), reps = 9),
                ).copy(supersetGroup = 1, notes = "Elbows in"),
                logged("$id-down", PUSHDOWN, LoggedSet("0", weight = Mass(27.5), reps = 12)).copy(supersetGroup = 1),
                logged("$id-walk", WALK, LoggedSet("0", weight = Mass(60.0), distanceMeters = 40.0)),
                logged("$id-help", ASSISTED, LoggedSet("0", weight = Mass(15.0 + less * 5), reps = 8)),
                logged("$id-more", WEIGHTED, LoggedSet("0", weight = Mass(10.0), reps = 5)),
                logged("$id-pinch", PINCH, LoggedSet("0", weight = Mass(10.0), duration = 45.seconds)),
                logged("$id-plank", PLANK, LoggedSet("0", duration = (90 - less * 15).seconds)),
            ),
    )

    private fun logged(
        id: String,
        exerciseId: String,
        vararg sets: LoggedSet,
    ) = WorkoutExercise(
        id = id,
        exerciseId = exerciseId,
        sets = sets.map { it.copy(id = "$id-${it.id}", completedAt = Instant.parse("2026-12-22T16:30:00Z")) },
    )
}

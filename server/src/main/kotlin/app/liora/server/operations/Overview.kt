package app.liora.server.operations

import app.liora.core.domain.BodyMeasurements
import app.liora.core.domain.PastWorkout
import app.liora.core.domain.RotationTurn
import app.liora.core.domain.Rotations
import app.liora.core.domain.WeekProgress
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.MeasurementType
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.toKotlinDayOfWeek
import kotlinx.serialization.Serializable
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.time.Instant

@Serializable
internal class OverviewShown(
    val now: String,
    val timeZone: String,
    val units: UnitsUsed,
    /** When the phones last talked to the server: what was logged since isn't here yet. */
    val phones: List<PhoneShown>,
    val thisWeek: WeekShown,
    /** What rotations have next. */
    val upNext: List<TurnShown>,
    val lastWorkouts: List<WorkoutBrief>,
    val routines: List<RoutineBrief>,
    val bodyweight: DayAmount?,
    val counts: Counts,
    val mayChange: Boolean,
)

@Serializable
internal class PhoneShown(
    val name: String,
    val lastSeen: String,
)

@Serializable
internal class WeekShown(
    val from: String,
    val trainedOn: List<String>,
    /** Training days a week to aim for; null when none was chosen. */
    val goal: Int?,
    val reached: Boolean?,
    /** Weeks in a row that reached the goal. */
    val streakWeeks: Int,
    /** Weeks that may fall short without ending the streak. */
    val restWeeksInHand: Int,
)

@Serializable
internal class TurnShown(
    val rotation: String,
    val routine: String,
    val routineId: String,
    val lastTrained: String?,
)

@Serializable
internal class RoutineBrief(
    val id: String,
    val name: String,
    val folder: String?,
    val lastDone: String?,
    val exercises: List<String>? = null,
)

@Serializable
internal class DayAmount(
    val day: String,
    val value: Amount,
)

@Serializable
internal class Counts(
    val workouts: Int,
    val routines: Int,
    val customExercises: Int,
    val photos: Int,
)

internal val getOverview =
    reads<NoInput, OverviewShown>(
        name = "get_overview",
        title = "Overview",
        description =
            "Where the user’s training stands right now: this week against the goal, what’s next, the last workouts, " +
                "the routines, units, time zone, and when the phone last synced. Start here.",
    ) {
        val all = workouts()
        val routines = routines()
        val folders = folders().associateBy { it.id }
        val measures = measures()
        val book = exercises()
        val lastDone = liora.history.lastDoneByRoutine.first()
        val weights =
            BodyMeasurements.daily(liora.body.measurements.first(), MeasurementType.Bodyweight, zone)
        OverviewShown(
            now = clockTime(now),
            timeZone = zone.id,
            units = measures.used,
            phones =
                server.access.devices.first().map {
                    PhoneShown(it.name, clockTime(Instant.fromEpochMilliseconds(it.lastSeenAt)))
                },
            thisWeek = shown(weekProgress()),
            upNext =
                turns(all).map { turn ->
                    TurnShown(
                        rotation = folders.getValue(turn.folderId).name,
                        routine = routines.first { it.id == turn.nextRoutineId }.name,
                        routineId = turn.nextRoutineId,
                        lastTrained = turn.lastTrainedAt?.let(::dayOf)?.toString(),
                    )
                },
            lastWorkouts = workoutReader(all).let { reader -> all.take(LAST_WORKOUTS).map(reader::brief) },
            routines =
                routines.map {
                    RoutineBrief(
                        id = it.id,
                        name = it.name,
                        folder = it.folderId?.let(folders::get)?.name,
                        lastDone = lastDone[it.id]?.let(::dayOf)?.toString(),
                    )
                },
            bodyweight =
                weights.lastOrNull()?.let {
                    DayAmount(
                        it.day.toString(),
                        measures.weight(
                            app.liora.core.model
                                .Mass(it.value),
                        ),
                    )
                },
            counts =
                Counts(
                    workouts = all.size,
                    routines = routines.size,
                    customExercises = book.all.count { it.isCustom },
                    photos =
                        liora.photos.photos
                            .first()
                            .size,
                ),
            mayChange = agent.mayWrite,
        )
    }

/** Whose turn it is in each rotation. */
internal suspend fun Desk.turns(all: List<FinishedWorkout>): List<RotationTurn> {
    val past = all.map { PastWorkout(it.routineId, it.name, it.startedAt) }
    val routines = routines()
    return Rotations.order(
        folders().filter { it.rotation }.mapNotNull { folder ->
            Rotations.turn(folder.id, routines.filter { it.folderId == folder.id }, past)
        },
    )
}

internal suspend fun Desk.weekProgress(): WeekProgress = liora.week.progress(firstDayOfWeek()).first()

/**
 * Where weeks start: as on the phone last seen, so the streak is the same everywhere. A phone that didn't say leaves
 * it to where the agent was let in from; without a country to go by, it's Monday.
 */
internal suspend fun Desk.firstDayOfWeek(): DayOfWeek {
    val phones = server.access.devices.first()
    val phone = phones.sortedByDescending { it.lastSeenAt }.firstNotNullOfOrNull { it.language }
    val country = listOfNotNull(phone?.let(Locale::forLanguageTag), locale).firstOrNull { it.country.isNotEmpty() }
    return country?.let { WeekFields.of(it).firstDayOfWeek.toKotlinDayOfWeek() } ?: DayOfWeek.MONDAY
}

private fun shown(week: WeekProgress) =
    WeekShown(
        from = week.weekStart.toString(),
        trainedOn = week.days.sorted().map { it.toString() },
        goal = week.goal.takeIf { week.goalSet },
        reached = week.met.takeIf { week.goalSet },
        streakWeeks = week.streak,
        restWeeksInHand = week.restWeeks,
    )

private const val LAST_WORKOUTS = 3

package app.liora.server.operations

import app.liora.core.domain.ExerciseProgress
import app.liora.core.domain.LoadRounding
import app.liora.core.domain.PersonalRecords
import app.liora.core.domain.ProgressMetric
import app.liora.core.domain.RecordHighlights
import app.liora.core.domain.RecordType
import app.liora.core.domain.Settings
import app.liora.core.domain.Stalls
import app.liora.core.domain.estimateOneRepMax
import app.liora.core.model.Exercise
import app.liora.core.model.ExerciseSession
import app.liora.core.model.GymProfile
import app.liora.core.model.Mass
import app.liora.core.model.TrackingType
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
internal class ProgressInput(
    @Doc("The exercise, by name (any common one, English or German) or id") val exercise: String,
    @Doc("Only sessions from this day on, such as 2026-09-01") val from: String? = null,
    @Doc("At most this many of the latest sessions with their sets, 1 to 50; 10 unless given") val sessions: Int = 10,
)

@Serializable
internal class ProgressShown(
    val exercise: String,
    val exerciseId: String,
    val units: UnitsUsed,
    val sessionsInAll: Int,
    val firstTrained: String?,
    /** Its standing bests, and when they were set. */
    val records: List<RecordShown>,
    /** Its best by the measure that tells its progress hasn't moved since then, for longer than Settings allow. */
    val stalledSince: String?,
    /** The measure that tells its progress, session by session, oldest first. */
    val trend: Trend?,
    /** What it can likely be done with for so many reps right now, rounded down to what the gym loads. */
    val estimatedWeights: Map<String, Amount>?,
    /** The latest sessions, newest first. */
    val latest: List<SessionShown>,
)

@Serializable
internal class RecordShown(
    val record: String,
    val value: String,
    val day: String,
)

@Serializable
internal class Trend(
    val measure: String,
    val points: List<DayText>,
)

@Serializable
internal class DayText(
    val day: String,
    val value: String,
)

@Serializable
internal class SessionShown(
    val day: String,
    val workoutId: String,
    val workout: String?,
    val sets: List<String>,
)

internal val getExerciseProgress =
    reads<ProgressInput, ProgressShown>(
        name = "get_exercise_progress",
        title = "An exercise’s progress",
        description =
            "How an exercise is going: its records, its trend, whether it’s stalled, its latest sessions set by set, " +
                "and the weights the user can likely do for 5, 8, 10 or 12 reps. Look here before suggesting a weight.",
    ) { input ->
        if (input.sessions !in 1..MOST_SESSIONS) cantDo("sessions: from 1 to $MOST_SESSIONS")
        val exercise = exercises().find(input.exercise)
        val from = input.from?.let { startOf(day(it, "from")) }
        val all = liora.history.sessionsOf(exercise.id).first()
        val gym = liora.gyms.active.first()
        ProgressReader(this, exercise, all, settings(), measures(), gym).read(from, input.sessions)
    }

private class ProgressReader(
    private val desk: Desk,
    private val exercise: Exercise,
    private val all: List<ExerciseSession>,
    private val settings: Settings,
    private val measures: Measures,
    private val gym: GymProfile,
) {
    private val tracking = exercise.trackingType
    private val formula = settings.oneRepMaxFormula

    fun read(
        from: Instant?,
        most: Int,
    ): ProgressShown {
        val sessions = if (from == null) all else all.filter { it.startedAt >= from }
        val metric = ExerciseProgress.metricsFor(tracking).first()
        val stall = Stalls.of(tracking, all, desk.now, settings.stallWindow, formula)
        return ProgressShown(
            exercise = exercise.name,
            exerciseId = exercise.id,
            units = measures.used,
            sessionsInAll = all.size,
            firstTrained = all.firstOrNull()?.let { day(it.startedAt) },
            records = records(),
            stalledSince = stall?.let { day(it.best.at) },
            trend = trend(sessions, metric),
            estimatedWeights = estimates(),
            latest =
                sessions.takeLast(most).reversed().map { session ->
                    SessionShown(
                        day = day(session.startedAt),
                        workoutId = session.workoutId,
                        workout = session.workoutName,
                        sets =
                            session.sets.map { set ->
                                val kind = set.type.key.takeIf { it != "normal" }
                                val effort = set.rpe?.let { "RPE ${plain(it)}" }
                                val rest = listOfNotNull(kind, effort).joinToString().ifEmpty { null }
                                measures.inShort(set) + rest?.let { " ($it)" }.orEmpty()
                            },
                    )
                },
        )
    }

    private fun day(at: Instant) = desk.dayOf(at).toString()

    private fun records(): List<RecordShown> {
        val best = PersonalRecords.compute(tracking, all.flatMap { it.sets }, formula)
        // The rep maxes one by one say little beside the estimate; a few tell the shape of it.
        val keys = RecordHighlights.headline(best.keys) + best.keys.filter { it.reps in TELLING_REPS }
        return keys
            .distinct()
            .filter { it.type != RecordType.BestSetVolume }
            .map { key ->
                val record = best.getValue(key)
                RecordShown(key.type.words(key), measures.recordText(key, record.value), day(record.achievedAt))
            }
    }

    private fun trend(
        sessions: List<ExerciseSession>,
        metric: ProgressMetric,
    ): Trend? {
        val points = ExerciseProgress.series(tracking, sessions, metric, formula).takeLast(MOST_POINTS)
        if (points.isEmpty()) return null
        return Trend(metric.words, points.map { DayText(day(it.at), measures.metricValue(metric, it.value)) })
    }

    /** From the best estimate of the last weeks: what it was before says little about now. */
    private fun estimates(): Map<String, Amount>? {
        if (tracking != TrackingType.WeightReps) return null
        val lately = all.filter { it.startedAt >= desk.now - LATELY }.flatMap { it.sets }
        val max =
            ExerciseProgress.valueOf(tracking, lately, ProgressMetric.EstimatedOneRepMax, formula) ?: return null
        return TELLING_REPS
            .mapNotNull { reps ->
                // Both formulas grow with the weight, so one estimate at 1 kg gives the rest.
                val perKilogram = checkNotNull(estimateOneRepMax(Mass(1.0), reps, formula)).kilograms
                LoadRounding
                    .roundDown(Mass(max / perKilogram), exercise.equipment, gym)
                    ?.let { reps.toString() to measures.weight(it) }
            }.toMap()
            .ifEmpty { null }
    }

    private companion object {
        val TELLING_REPS = listOf(5, 8, 10, 12)
        const val MOST_POINTS = 40
    }
}

private const val MOST_SESSIONS = 50

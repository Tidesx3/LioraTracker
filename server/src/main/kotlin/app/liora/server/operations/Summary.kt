package app.liora.server.operations

import app.liora.core.domain.Earned
import app.liora.core.domain.ExerciseProgress
import app.liora.core.domain.MuscleTargets
import app.liora.core.domain.ProgressMetric
import app.liora.core.domain.RecordsBoard
import app.liora.core.domain.TrainingCalendar
import app.liora.core.domain.WeekResult
import app.liora.core.domain.sessionsByExercise
import app.liora.core.domain.setsPerMuscle
import app.liora.core.domain.volumeOf
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.Mass
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal enum class PeriodKind {
    @SerialName("week")
    Week,

    @SerialName("month")
    Month,
}

@Serializable
internal class SummaryInput(
    @Doc("week or month; week unless given") val period: PeriodKind = PeriodKind.Week,
    @Doc("Any day in it, such as 2026-12-21; today unless given") val day: String? = null,
    @Doc("Instead of period and day: the first day of a span of your own") val from: String? = null,
    @Doc("With from: its last day; today unless given") val to: String? = null,
)

@Serializable
internal class SummaryShown(
    val from: String,
    val to: String,
    /** The period isn't over: compare its numbers with the one before with that in mind. */
    val stillRunning: Boolean,
    val units: UnitsUsed,
    val totals: TotalsShown,
    val before: BeforeShown,
    /** The weeks in it against the weekly goal. */
    val weeks: List<WeekOutcome>?,
    val workouts: List<WorkoutBrief>,
    /** Hard sets: full for a primary muscle, half for a secondary one. */
    val setsPerMuscle: List<MuscleSets>,
    val exercises: List<ExerciseChange>,
    val records: List<RecordsShown>,
    /** Still trained, but their best hasn't moved for the stall window chosen in Settings. */
    val stalled: List<StallShown>?,
    /** Double progression earned these more weight for next time. */
    val stepsUp: List<StepShown>?,
    val streakWeeks: Int?,
)

@Serializable
internal class TotalsShown(
    val workouts: Int,
    val trainingDays: Int,
    val minutes: Long,
    val sets: Int,
    val volume: Long,
)

@Serializable
internal class BeforeShown(
    val from: String,
    val to: String,
    val totals: TotalsShown,
    /** How far the volume moved from it, in percent. */
    val volumeChangePercent: Int?,
)

@Serializable
internal class WeekOutcome(
    val from: String,
    val trainingDays: Int,
    val goal: Int?,
    /** met, rested (a rest week kept the streak), missed, or running. */
    val result: String?,
)

@Serializable
internal class MuscleSets(
    val muscle: MuscleName,
    val sets: Amount,
    val before: Amount,
)

@Serializable
internal class ExerciseChange(
    val exercise: String,
    val exerciseId: String,
    val sets: Int,
    val volume: Long?,
    /** Its best by the measure that tells its progress, such as "estimated 1RM: 102.5 kg". */
    val best: String?,
    val bestBefore: String?,
)

@Serializable
internal class RecordsShown(
    val exercise: String,
    val day: String,
    val records: List<String>,
)

@Serializable
internal class StallShown(
    val exercise: String,
    val exerciseId: String,
    val best: String,
    val since: String,
)

@Serializable
internal class StepShown(
    val exercise: String,
    val routine: String,
    val from: String,
    val to: String?,
)

internal val getTrainingSummary =
    reads<SummaryInput, SummaryShown>(
        name = "get_training_summary",
        title = "Training summary",
        description =
            "A week or a month of training added up, beside the one before: workouts, volume, sets per muscle, " +
                "records, the weekly goal, stalls, and weight steps earned. Everything a weekly review needs, in one " +
                "call.",
    ) { input -> Summary(this, input).make() }

/** The days from the first to the last, both included. */
private class Span(
    val first: LocalDate,
    val last: LocalDate,
) {
    operator fun contains(day: LocalDate) = day in first..last
}

@Suppress("TooManyFunctions") // one per part of the summary
private class Summary(
    private val desk: Desk,
    private val input: SummaryInput,
) {
    suspend fun make(): SummaryShown {
        val all = desk.workouts()
        val reader = desk.workoutReader(all)
        val book = desk.exercises()
        val measures = desk.measures()
        val (span, before) = spans()
        val now = all.filter { desk.dayOf(it.startedAt) in span }
        val then = all.filter { desk.dayOf(it.startedAt) in before }
        val totals = totals(now, reader, measures)
        val totalsThen = totals(then, reader, measures)
        val running = desk.today in span
        return SummaryShown(
            from = span.first.toString(),
            to = span.last.toString(),
            stillRunning = running,
            units = measures.used,
            totals = totals,
            before =
                BeforeShown(
                    from = before.first.toString(),
                    to = before.last.toString(),
                    totals = totalsThen,
                    volumeChangePercent = percentChange(totalsThen.volume.toDouble(), totals.volume.toDouble()),
                ),
            weeks = weeks(span, now),
            workouts = now.sortedBy { it.startedAt }.map(reader::brief),
            setsPerMuscle = muscles(now, then, book),
            exercises = exercises(now, then, reader, book, measures),
            records = records(now, reader, book),
            stalled = if (running) stalled(all, reader, book, measures) else null,
            stepsUp = stepsUp(now, book, measures),
            streakWeeks = desk.weekProgress().streak.takeIf { running },
        )
    }

    /** The days asked for, and as many before them. */
    private suspend fun spans(): Pair<Span, Span> {
        if (input.from != null) {
            val first = desk.day(input.from, "from")
            val last = input.to?.let { desk.day(it, "to") } ?: desk.today
            if (last < first) cantDo("to: $last is before $first")
            val days = first.daysUntilInclusive(last)
            return Span(first, last) to Span(first.minus(days, DateTimeUnit.DAY), first.minus(1, DateTimeUnit.DAY))
        }
        val day = input.day?.let { desk.day(it, "day") } ?: desk.today
        return when (input.period) {
            PeriodKind.Week -> {
                val start = TrainingCalendar.weekStart(day, desk.firstDayOfWeek())
                week(start) to week(start.minus(DAYS_PER_WEEK, DateTimeUnit.DAY))
            }

            PeriodKind.Month -> {
                month(day.yearMonth) to month(day.yearMonth.minusMonth())
            }
        }
    }

    private fun week(start: LocalDate) = Span(start, start.plus(DAYS_PER_WEEK - 1, DateTimeUnit.DAY))

    private fun month(month: YearMonth) = Span(month.firstDay, month.lastDay)

    private fun totals(
        workouts: List<FinishedWorkout>,
        reader: WorkoutReader,
        measures: Measures,
    ) = TotalsShown(
        workouts = workouts.size,
        trainingDays = workouts.map { desk.dayOf(it.startedAt) }.distinct().size,
        minutes = workouts.sumOf { it.duration.inWholeMinutes },
        sets = workouts.sumOf { workout -> workout.exercises.sumOf { it.sets.count { set -> set.isWorkingSet } } },
        volume = measures.volume(workouts.sumOf(reader::volumeKg)),
    )

    private suspend fun weeks(
        span: Span,
        workouts: List<FinishedWorkout>,
    ): List<WeekOutcome>? {
        val goals = desk.settings().weeklyGoals
        val progress = desk.weekProgress()
        val first = TrainingCalendar.weekStart(span.first, desk.firstDayOfWeek())
        val days = workouts.map { desk.dayOf(it.startedAt) }.toSet()
        return generateSequence(first) { it.plus(DAYS_PER_WEEK, DateTimeUnit.DAY) }
            .takeWhile { it <= span.last && it <= desk.today }
            // A week half outside is judged with the days outside, so it isn't this period's.
            .filter { week(it).let { week -> week.first in span && week.last in span } }
            .map { start ->
                WeekOutcome(
                    from = start.toString(),
                    trainingDays = days.count { it in week(start) },
                    goal = goals.forWeek(start).takeIf { goals.isSet },
                    result =
                        when (progress.weeks[start]) {
                            WeekResult.Met -> "met"
                            WeekResult.Rested -> "rested"
                            WeekResult.Missed -> "missed"
                            null -> "running".takeIf { start == progress.weekStart }
                        },
                )
            }.toList()
            .ifEmpty { null }
    }

    private fun muscles(
        now: List<FinishedWorkout>,
        then: List<FinishedWorkout>,
        book: ExerciseBook,
    ): List<MuscleSets> {
        val targets = { id: String -> book[id]?.let { MuscleTargets(it.primaryMuscles, it.secondaryMuscles) } }
        val sets = setsPerMuscle(now, targets)
        val before = setsPerMuscle(then, targets)
        return (sets.keys + before.keys)
            .map { MuscleSets(it, sets[it] ?: 0.0, before[it] ?: 0.0) }
            .sortedByDescending { it.sets }
    }

    private suspend fun exercises(
        now: List<FinishedWorkout>,
        then: List<FinishedWorkout>,
        reader: WorkoutReader,
        book: ExerciseBook,
        measures: Measures,
    ): List<ExerciseChange> {
        val formula = desk.settings().oneRepMaxFormula
        val earlier = sessionsByExercise(then)
        return sessionsByExercise(now)
            .map { (id, sessions) ->
                val tracking = reader.trackingOf(id)
                val metric = ExerciseProgress.metricsFor(tracking).first()
                val best = { sets: List<app.liora.core.model.ExerciseSession> ->
                    ExerciseProgress
                        .valueOf(tracking, sets.flatMap { it.sets }, metric, formula)
                        ?.let { measures.metricText(metric, it) }
                }
                val sets = sessions.flatMap { it.sets }
                ExerciseChange(
                    exercise = book.nameOf(id),
                    exerciseId = id,
                    sets = sets.count { it.isWorkingSet },
                    volume = measures.volume(volumeOf(tracking, sets)).takeIf { it > 0 },
                    best = best(sessions),
                    bestBefore = earlier[id]?.let(best),
                )
            }.sortedByDescending { it.sets }
    }

    private fun records(
        workouts: List<FinishedWorkout>,
        reader: WorkoutReader,
        book: ExerciseBook,
    ): List<RecordsShown> =
        workouts.sortedBy { it.startedAt }.flatMap { workout ->
            workout.exercises.groupBy { it.exerciseId }.mapNotNull { (id, instances) ->
                reader.headlines(id, instances)?.let {
                    RecordsShown(book.nameOf(id), desk.dayOf(workout.startedAt).toString(), it)
                }
            }
        }

    private suspend fun stalled(
        all: List<FinishedWorkout>,
        reader: WorkoutReader,
        book: ExerciseBook,
        measures: Measures,
    ): List<StallShown> {
        val settings = desk.settings()
        return RecordsBoard
            .of(all, reader::trackingOf, desk.now, settings.oneRepMaxFormula, settings.stallWindow)
            .mapNotNull { entry ->
                entry.stall?.let {
                    StallShown(
                        exercise = book.nameOf(entry.exerciseId),
                        exerciseId = entry.exerciseId,
                        best = measures.metricText(it.metric, it.best.value),
                        since = desk.dayOf(it.best.at).toString(),
                    )
                }
            }
    }

    private suspend fun stepsUp(
        workouts: List<FinishedWorkout>,
        book: ExerciseBook,
        measures: Measures,
    ): List<StepShown> {
        val routines = desk.routines().associateBy { it.id }
        // The last time in the period says what's next.
        return workouts.sortedByDescending { it.startedAt }.distinctBy { it.routineId }.flatMap { workout ->
            val routine = workout.routineId?.let(routines::get) ?: return@flatMap emptyList()
            desk.liora.progression.earned(routine, workout.exercises).steps.map { (id, earned) ->
                when (earned) {
                    is Earned.StepUp -> {
                        StepShown(
                            book.nameOf(id),
                            routine.name,
                            measures.weightText(earned.from),
                            measures.weightText(earned.to),
                        )
                    }

                    is Earned.TopOfTheStack -> {
                        StepShown(book.nameOf(id), routine.name, measures.weightText(earned.weight), to = null)
                    }
                }
            }
        }
    }

    private fun LocalDate.daysUntilInclusive(last: LocalDate): Int = (last.toEpochDays() - toEpochDays()).toInt() + 1

    private companion object {
        const val DAYS_PER_WEEK = 7
    }
}

/** What a metric measures, in words. */
internal val ProgressMetric.words: String
    get() =
        when (this) {
            ProgressMetric.EstimatedOneRepMax -> "estimated 1RM"
            ProgressMetric.HeaviestWeight -> "heaviest"
            ProgressMetric.Volume -> "volume"
            ProgressMetric.MostReps -> "most reps"
            ProgressMetric.TotalReps -> "total reps"
            ProgressMetric.LongestDuration -> "longest"
            ProgressMetric.TotalDuration -> "total time"
            ProgressMetric.LongestDistance -> "farthest"
            ProgressMetric.BestPace -> "best pace"
            ProgressMetric.LeastAssistance -> "least assistance"
        }

/** A metric with its value: "estimated 1RM: 102.5 kg". */
internal fun Measures.metricText(
    metric: ProgressMetric,
    value: Double,
): String = "${metric.words}: ${metricValue(metric, value)}"

internal fun Measures.metricValue(
    metric: ProgressMetric,
    value: Double,
): String =
    when (metric) {
        ProgressMetric.EstimatedOneRepMax -> {
            estimateText(Mass(value))
        }

        ProgressMetric.HeaviestWeight, ProgressMetric.LeastAssistance -> {
            weightText(Mass(value))
        }

        ProgressMetric.Volume -> {
            "${volume(value)} ${units.weight.symbol}"
        }

        ProgressMetric.MostReps, ProgressMetric.TotalReps -> {
            value.toInt().toString()
        }

        ProgressMetric.LongestDuration, ProgressMetric.TotalDuration -> {
            clockText(value.toLong())
        }

        ProgressMetric.LongestDistance -> {
            distance(value)
        }

        ProgressMetric.BestPace -> {
            paceText(value)
        }
    }

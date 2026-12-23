package app.liora.server.web

import app.liora.core.domain.BoardEntry
import app.liora.core.domain.ExerciseProgress
import app.liora.core.domain.RecordsBoard
import app.liora.core.domain.WeekProgress
import app.liora.core.domain.sessionsByExercise
import app.liora.core.model.Exercise
import app.liora.core.model.ExerciseSession
import app.liora.core.model.FinishedWorkout
import app.liora.server.operations.Desk
import app.liora.server.operations.ExerciseBook
import app.liora.server.operations.weekProgress
import app.liora.server.operations.workoutReader
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.time.Duration.Companion.days
import app.liora.core.domain.WeekResult as Result

/** The last year week by week, and every exercise's best. */
internal suspend fun Desk.progressForWeb(): Progress {
    val all = workouts()
    val book = exercises()
    val week = weekProgress()
    val from = week.weekStart.minus((WEEKS - 1) * DAYS_PER_WEEK, DateTimeUnit.DAY)
    val days = all.filter { dayOf(it.startedAt) >= from }.groupBy { dayOf(it.startedAt) }
    return Progress(
        streak = week.streak,
        restWeeks = week.restWeeks,
        weeks = weeks(all, book, week),
        days =
            days.entries.sortedBy { it.key }.map { (day, workouts) ->
                val onDay = workouts.sortedBy { it.startedAt }
                TrainedDay(
                    day = day.toString(),
                    sets =
                        onDay.sumOf { workout ->
                            workout.exercises.sumOf { it.sets.count { set -> set.isWorkingSet } }
                        },
                    workouts = onDay.map { WorkoutNamed(it.id, it.name) },
                )
            },
        bests = bests(all, book),
    )
}

private suspend fun Desk.weeks(
    all: List<FinishedWorkout>,
    book: ExerciseBook,
    progress: WeekProgress,
): List<WeekSum> {
    val reader = workoutReader(all)
    val firstDay = progress.weekStart.dayOfWeek
    val byWeek =
        all.groupBy {
            app.liora.core.domain.TrainingCalendar
                .weekStart(dayOf(it.startedAt), firstDay)
        }
    return (WEEKS - 1 downTo 0).map { ago ->
        val from = progress.weekStart.minus(ago * DAYS_PER_WEEK, DateTimeUnit.DAY)
        val workouts = byWeek[from].orEmpty()
        val totals = totals(workouts, reader)
        WeekSum(
            from = from.toString(),
            workouts = totals.workouts,
            volume = totals.volume,
            sets = totals.sets,
            muscles = muscles(workouts, book),
            result = if (ago > 0) progress.weeks[from] else Result.Met.takeIf { progress.met },
        )
    }
}

private suspend fun Desk.bests(
    all: List<FinishedWorkout>,
    book: ExerciseBook,
): List<Best> {
    val settings = settings()
    val sessions = sessionsByExercise(all)
    return RecordsBoard
        .of(all, { book[it]?.trackingType }, now, settings.oneRepMaxFormula, settings.stallWindow)
        .mapNotNull { entry -> book[entry.exerciseId]?.let { best(entry, it, sessions.getValue(it.id)) } }
}

private suspend fun Desk.best(
    entry: BoardEntry,
    exercise: Exercise,
    sessions: List<ExerciseSession>,
): Best {
    val metric = entry.metric
    val points = ExerciseProgress.series(exercise.trackingType, sessions, metric, settings().oneRepMaxFormula)
    val before =
        points
            .filter { it.at < now - CHANGE_OVER }
            .map { it.value }
            .reduceOrNull { best, value -> if (ExerciseProgress.improves(metric, value, best)) value else best }
    return Best(
        exerciseId = exercise.id,
        exercise = exercise.name,
        picture = exercise.tile,
        tracking = exercise.trackingType,
        muscle = exercise.primaryMuscles.firstOrNull(),
        metric = metric,
        value = entry.best.value.exact(),
        day = dayOf(entry.best.at).toString(),
        change = before?.let { (entry.best.value - it).exact() },
        points = shown(points.takeLast(POINTS)),
        stalledWeeks = entry.stall?.weeks(now),
    )
}

private const val WEEKS = 53
private const val POINTS = 26
private val CHANGE_OVER = 91.days

package app.liora.server.web

import app.liora.core.data.progression.ExerciseProgression
import app.liora.core.domain.BodyMeasurements
import app.liora.core.domain.ExerciseProgress
import app.liora.core.domain.LastTime
import app.liora.core.domain.LoadRounding
import app.liora.core.domain.PersonalRecords
import app.liora.core.domain.ProgressionReason
import app.liora.core.domain.RecordHighlights
import app.liora.core.domain.RecordKey
import app.liora.core.domain.RecordsBoard
import app.liora.core.domain.sessionsByExercise
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.GymProfile
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.RoutineExercise
import app.liora.core.model.SetType
import app.liora.core.model.TrackingType
import app.liora.server.operations.Desk
import app.liora.server.operations.ExerciseBook
import app.liora.server.operations.WorkoutReader
import app.liora.server.operations.turns
import app.liora.server.operations.weekProgress
import app.liora.server.operations.workoutReader
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

internal suspend fun Desk.overviewForWeb(): Overview {
    val all = workouts()
    val book = exercises()
    val reader = workoutReader(all)
    val weights = BodyMeasurements.daily(liora.body.measurements.first(), MeasurementType.Bodyweight, zone)
    val since = today.minus(THREE_MONTHS, DateTimeUnit.DAY)
    return Overview(
        week = week(all, reader, book),
        next = next(all, book),
        records = latestRecords(all, reader, book),
        lately = all.take(LATELY).map { brief(it, reader) },
        stalled = stalled(all, book),
        bodyweight = weights.filter { it.day >= since }.map { DayValue(it.day.toString(), it.value.exact()) },
    )
}

private suspend fun Desk.week(
    all: List<FinishedWorkout>,
    reader: WorkoutReader,
    book: ExerciseBook,
): Week {
    val progress = weekProgress()
    val before = progress.weekStart.minus(DAYS_PER_WEEK, DateTimeUnit.DAY)
    val now = all.filter { dayOf(it.startedAt) >= progress.weekStart }
    return Week(
        from = progress.weekStart.toString(),
        goal = progress.goal.takeIf { progress.goalSet },
        days = progress.days.sorted().map(LocalDate::toString),
        streak = progress.streak,
        restWeeks = progress.restWeeks,
        workouts = now.reversed().map { brief(it, reader) },
        totals = totals(now, reader),
        before = totals(all.filter { dayOf(it.startedAt) in before..<progress.weekStart }, reader),
        muscles = muscles(now, book),
    )
}

internal fun totals(
    workouts: List<FinishedWorkout>,
    reader: WorkoutReader,
) = Totals(
    workouts = workouts.size,
    minutes = workouts.sumOf { it.minutes },
    volume = workouts.sumOf(reader::volumeKg).exact(),
    sets = workouts.sumOf { workout -> workout.exercises.sumOf { it.sets.count { set -> set.isWorkingSet } } },
)

/** The routine whose turn it is in the rotation trained last, filled in the way starting it does. */
private suspend fun Desk.next(
    all: List<FinishedWorkout>,
    book: ExerciseBook,
): NextUp? {
    val turn = turns(all).firstOrNull() ?: return null
    val routine = routines().firstOrNull { it.id == turn.nextRoutineId } ?: return null
    val targets = liora.progression.targets(routine, now)
    val gym = liora.gyms.active.first()
    // "Last time" is the same routine's, unless Settings say wherever it was.
    val scope = routine.id.takeIf { settings().progression.lastTime == LastTime.SameRoutine }
    val lastDone =
        liora.history.lastDoneByRoutine
            .first()[routine.id]
    return NextUp(
        routine = routine.name,
        lastDone = lastDone?.let(::dayOf)?.toString(),
        exercises =
            routine.exercises.map { exercise ->
                val lastWeight = lastSets(all, exercise.exerciseId, scope).mapNotNull { it.weight }.maxOrNull()
                planned(exercise, book, targets[exercise.id], lastWeight, gym)
            },
    )
}

private fun planned(
    exercise: RoutineExercise,
    book: ExerciseBook,
    progression: ExerciseProgression?,
    lastWeight: Mass?,
    gym: GymProfile,
): Planned {
    val known = book[exercise.exerciseId]
    val working = exercise.sets.withIndex().filter { it.value.type != SetType.Warmup }
    val aims = progression?.target?.sets.orEmpty()
    val weight = working.mapNotNull { (index, set) -> aims.getOrNull(index)?.weight ?: set.weight }.maxOrNull()
    val lifted = (weight ?: lastWeight)?.takeIf { it > Mass.Zero }
    val reps = working.mapNotNull { it.value.reps }
    val plates = if (known != null && lifted != null) LoadRounding.plates(lifted, known.equipment, gym) else null
    return Planned(
        id = exercise.exerciseId,
        name = book.nameOf(exercise.exerciseId),
        tracking = known?.trackingType ?: TrackingType.WeightReps,
        sets = working.size,
        minReps = reps.minOfOrNull { it.min },
        maxReps = reps.maxOfOrNull { it.max },
        seconds = working.mapNotNull { it.value.duration }.maxOrNull()?.inWholeSeconds,
        meters = working.mapNotNull { it.value.distanceMeters }.maxOrNull()?.exact(),
        weight = lifted?.exact(),
        step = progression?.target?.reason?.step(),
        plates = plates?.perSide?.map { Mass.of(it, gym.unit).exact() },
        plateUnit = plates?.let { gym.unit },
    )
}

/** How far up progression goes from last time, if it does. */
private fun ProgressionReason.step(): Double? =
    when (this) {
        is ProgressionReason.TopReached -> (to - from).exact()
        is ProgressionReason.TotalReached -> (to - from).exact()
        is ProgressionReason.FirstSetReached -> (to - from).exact()
        else -> null
    }

/** The working sets of the exercise's last session, in the routine with [routineId] or else anywhere. */
private fun lastSets(
    all: List<FinishedWorkout>,
    exerciseId: String,
    routineId: String?,
): List<LoggedSet> {
    val sessions =
        all.asSequence().mapNotNull { workout ->
            workout.exercises
                .filter { it.exerciseId == exerciseId }
                .flatMap { it.sets }
                .filter { it.isWorkingSet }
                .takeIf { it.isNotEmpty() }
                ?.let { workout.routineId to it }
        }
    val last = sessions.firstOrNull { it.first == routineId } ?: sessions.firstOrNull()
    return last?.second.orEmpty()
}

/** For each exercise the most telling record it last broke, the newest first. */
private fun Desk.latestRecords(
    all: List<FinishedWorkout>,
    reader: WorkoutReader,
    book: ExerciseBook,
): List<RecordSet> =
    all
        .asSequence()
        .flatMap { workout ->
            workout.exercises.groupBy { it.exerciseId }.entries.asSequence().mapNotNull { (id, places) ->
                RecordHighlights
                    .of(places.flatMap { it.sets }, reader.records, reader.trackingOf(id), reader.formula)
                    .firstOrNull()
                    ?.let { Triple(workout, id, it) }
            }
        }.distinctBy { (_, id) -> id }
        .take(RECORDS)
        .map { (workout, id, record) ->
            RecordSet(
                exerciseId = id,
                exercise = book.nameOf(id),
                tracking = reader.trackingOf(id),
                kind = record.key.type,
                reps = record.key.reps,
                value = record.value.exact(),
                before = best(all.filter { it.startedAt < workout.startedAt }, id, record.key, reader)?.exact(),
                day = dayOf(workout.startedAt).toString(),
                workoutId = workout.id,
            )
        }.toList()

private fun best(
    workouts: List<FinishedWorkout>,
    exerciseId: String,
    key: RecordKey,
    reader: WorkoutReader,
): Double? {
    val sets = workouts.flatMap { it.exercises }.filter { it.exerciseId == exerciseId }.flatMap { it.sets }
    return PersonalRecords.compute(reader.trackingOf(exerciseId), sets, reader.formula)[key]?.value
}

/** What hasn't got better for a while, the longest stuck first. */
private suspend fun Desk.stalled(
    all: List<FinishedWorkout>,
    book: ExerciseBook,
): List<StalledLift> {
    val settings = settings()
    val sessions = sessionsByExercise(all)
    return RecordsBoard
        .of(all, { book[it]?.trackingType }, now, settings.oneRepMaxFormula, settings.stallWindow)
        .mapNotNull { entry -> entry.stall?.let { entry to it } }
        .sortedBy { (_, stall) -> stall.best.at }
        .take(STALLED)
        .map { (entry, stall) ->
            val id = entry.exerciseId
            val tracking = book[id]?.trackingType ?: TrackingType.WeightReps
            val points =
                ExerciseProgress.series(tracking, sessions.getValue(id), entry.metric, settings.oneRepMaxFormula)
            StalledLift(id, book.nameOf(id), stall.weeks(now), shown(points.takeLast(STALLED_POINTS)))
        }
}

private const val LATELY = 4
private const val RECORDS = 5
private const val STALLED = 4
private const val STALLED_POINTS = 16
private const val THREE_MONTHS = 91
internal const val DAYS_PER_WEEK = 7

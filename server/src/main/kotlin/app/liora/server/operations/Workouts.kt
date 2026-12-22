package app.liora.server.operations

import app.liora.core.domain.ExerciseProgress
import app.liora.core.domain.HistoryRecords
import app.liora.core.domain.OneRepMaxFormula
import app.liora.core.domain.RecordHighlights
import app.liora.core.domain.RecordKey
import app.liora.core.domain.RecordType
import app.liora.core.domain.volumeOf
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.Mass
import app.liora.core.model.TrackingType
import app.liora.core.model.WorkoutExercise
import kotlinx.serialization.Serializable

/** Looks at workouts for answers: their volume, their records, and what they come to in a line. */
internal class WorkoutReader(
    private val desk: Desk,
    private val book: ExerciseBook,
    private val measures: Measures,
    private val formula: OneRepMaxFormula,
    all: List<FinishedWorkout>,
    private val routineNames: Map<String, String>,
) {
    /** The records each set broke when it was logged, by set id. */
    val records: Map<String, Set<RecordKey>> by lazy { HistoryRecords.of(all, formula, ::trackingOf) }

    fun trackingOf(exerciseId: String): TrackingType = book[exerciseId]?.trackingType ?: TrackingType.WeightReps

    fun volumeKg(workout: FinishedWorkout): Double = workout.exercises.sumOf(::volumeKg)

    fun volumeKg(exercise: WorkoutExercise): Double = volumeOf(trackingOf(exercise.exerciseId), exercise.sets)

    fun brief(workout: FinishedWorkout) =
        WorkoutBrief(
            id = workout.id,
            name = workout.name,
            start = desk.clockTime(workout.startedAt),
            minutes = workout.duration.inWholeMinutes,
            routine = workout.routineId?.let(routineNames::get),
            sets = workout.exercises.sumOf { exercise -> exercise.sets.count { it.isWorkingSet } },
            volume = measures.volume(volumeKg(workout)),
            exercises =
                workout.exercises.groupBy { it.exerciseId }.map { (id, instances) ->
                    val sets = instances.flatMap { it.sets }
                    ExerciseBrief(
                        exercise = book.nameOf(id),
                        sets = sets.count { it.isWorkingSet },
                        best = ExerciseProgress.bestSet(trackingOf(id), sets, formula)?.let(measures::inShort),
                        records = headlines(id, instances),
                    )
                },
        )

    fun full(workout: FinishedWorkout) =
        WorkoutShown(
            id = workout.id,
            name = workout.name,
            start = desk.clockTime(workout.startedAt),
            end = desk.clockTime(workout.endedAt),
            routine = workout.routineId?.let(routineNames::get),
            routineId = workout.routineId,
            notes = workout.notes,
            volume = measures.volume(volumeKg(workout)),
            exercises =
                workout.exercises.map { exercise ->
                    ExerciseLogged(
                        exercise = book.nameOf(exercise.exerciseId),
                        exerciseId = exercise.exerciseId,
                        superset = supersetLabel(exercise.supersetGroup),
                        note = exercise.notes,
                        volume = measures.volume(volumeKg(exercise)).takeIf { it > 0 },
                        sets =
                            exercise.sets.map { set ->
                                val broken = RecordHighlights.headline(records[set.id].orEmpty())
                                measures.show(EntrySet(set), broken.map { it.type.words(it) }.ifEmpty { null })
                            },
                    )
                },
            units = measures.used,
        )

    /** What records an exercise's sets broke that day, with their values. */
    fun headlines(
        exerciseId: String,
        instances: List<WorkoutExercise>,
    ): List<String>? =
        RecordHighlights
            .of(instances.flatMap { it.sets }, records, trackingOf(exerciseId), formula)
            .map { "${it.key.type.words(it.key)}: ${measures.recordText(it.key, it.value)}" }
            .ifEmpty { null }
}

internal suspend fun Desk.workoutReader(all: List<FinishedWorkout>) =
    WorkoutReader(
        desk = this,
        book = exercises(),
        measures = measures(),
        formula = settings().oneRepMaxFormula,
        all = all,
        routineNames = routines().associate { it.id to it.name },
    )

internal fun RecordType.words(key: RecordKey): String =
    when (this) {
        RecordType.HeaviestWeight -> "heaviest"
        RecordType.LeastAssistance -> "least assistance"
        RecordType.EstimatedOneRepMax -> "estimated 1RM"
        RecordType.BestSetVolume -> "best set by volume"
        RecordType.RepMax -> "${key.reps}-rep max"
        RecordType.MostReps -> "most reps"
        RecordType.LongestDuration -> "longest"
        RecordType.LongestDistance -> "farthest"
        RecordType.BestPace -> "best pace"
    }

/** A record's value as people say it, in the user's units. */
internal fun Measures.recordText(
    key: RecordKey,
    value: Double,
): String =
    when (key.type) {
        RecordType.MostReps -> {
            value.toInt().toString()
        }

        RecordType.LongestDuration -> {
            clockText(value.toLong())
        }

        RecordType.LongestDistance -> {
            distance(value)
        }

        RecordType.BestPace -> {
            paceText(value)
        }

        RecordType.BestSetVolume -> {
            "${volume(value)} ${units.weight.symbol}"
        }

        RecordType.EstimatedOneRepMax -> {
            estimateText(Mass(value))
        }

        RecordType.RepMax, RecordType.HeaviestWeight, RecordType.LeastAssistance -> {
            weightText(Mass(value))
        }
    }

/** Seconds a kilometre, as the user counts distances. */
internal fun Measures.paceText(secondsPerKm: Double): String {
    val unit = units.distance.long
    return "${clockText((secondsPerKm * unit.metersPerUnit / METERS_PER_KM).toLong())} /${unit.symbol}"
}

/** A workout in a list. */
@Serializable
internal class WorkoutBrief(
    val id: String,
    val name: String?,
    val start: String,
    val minutes: Long,
    val routine: String?,
    val sets: Int,
    val volume: Long,
    val exercises: List<ExerciseBrief>,
)

@Serializable
internal class ExerciseBrief(
    val exercise: String,
    val sets: Int,
    val best: String?,
    val records: List<String>?,
)

/** A workout with every set. */
@Serializable
internal class WorkoutShown(
    val id: String,
    val name: String?,
    val start: String,
    val end: String,
    val routine: String?,
    val routineId: String?,
    val notes: String?,
    val volume: Long,
    val exercises: List<ExerciseLogged>,
    val units: UnitsUsed,
)

@Serializable
internal class ExerciseLogged(
    val exercise: String,
    val exerciseId: String,
    val superset: String?,
    val note: String?,
    val volume: Long?,
    val sets: List<SetShown>,
)

private const val METERS_PER_KM = 1_000.0

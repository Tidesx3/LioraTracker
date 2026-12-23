package app.liora.server.web

import app.liora.core.domain.ProgressMetric
import app.liora.core.domain.RecordType
import app.liora.core.domain.VersusLastTime
import app.liora.core.model.DistanceUnit
import app.liora.core.model.LengthUnit
import app.liora.server.operations.Amount
import app.liora.server.operations.EquipmentKind
import app.liora.server.operations.KeySerializer
import app.liora.server.operations.Measured
import app.liora.server.operations.MuscleName
import app.liora.server.operations.Pose
import app.liora.server.operations.SetKind
import app.liora.server.operations.Tracking
import app.liora.server.operations.UnitOfWeight
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import app.liora.core.domain.WeekResult as Result

// What the web app's pages are answered with. The same shapes are written down for it in web/src/data/types.ts, and
// WebTypesTest compares the two. Weights are kilograms, lengths and distances metres, times seconds, as Liora stores
// them: the pages write them in the user's units. Days are "2026-12-23" and moments "2026-12-23T18:05", where the
// server is.

/** What every page needs to know, and whether there's anything new for them. */
@Serializable
internal class Status(
    val now: String,
    val units: UnitsShown,
    /** 1 for Monday to 7 for Sunday, as on the phone. */
    val weekStartsOn: Int,
    /** The phone that talked to the server last; none before one was connected. */
    val phone: PhoneSeen?,
    /** Something on the server's own page needs the user. */
    val needsYou: Boolean,
    /** Another one than before, once what the pages show may have changed. */
    val state: String,
)

@Serializable
@SerialName("Units")
internal class UnitsShown(
    val weight: UnitOfWeight,
    val length: UnitOfBodyLength,
    /** Of runs and rides; carries are in metres or yards to match. */
    val distance: UnitOfDistance,
)

@Serializable
internal class PhoneSeen(
    val name: String,
    val seen: String,
)

@Serializable
internal class SetDone(
    val type: SetKind,
    /** The load, what was added to bodyweight, or the assistance. */
    val weight: Amount?,
    val reps: Int?,
    val seconds: Long?,
    val meters: Amount?,
    val rpe: Amount?,
)

/** A record, and for the heaviest weight done for so many reps, how many. */
@Serializable
internal class RecordBroken(
    val kind: RecordKind,
    val reps: Int?,
)

@Serializable
internal class WorkoutBrief(
    val id: String,
    /** None when the user gave it none. */
    val name: String?,
    val start: String,
    val minutes: Long,
    val volume: Amount,
    val sets: Int,
    val records: Int,
)

@Serializable
internal class Totals(
    val workouts: Int,
    val minutes: Long,
    val volume: Amount,
    val sets: Int,
)

@Serializable
internal class DayValue(
    val day: String,
    val value: Amount,
)

@Serializable
internal class Overview(
    val week: Week,
    /** What the rotation has next; none without one. */
    val next: NextUp?,
    /** For each exercise its latest, newest first. */
    val records: List<RecordSet>,
    /** The latest workouts, newest first; none before the first. */
    val lately: List<WorkoutBrief>,
    /** The longest stuck first. */
    val stalled: List<StalledLift>,
    /** The last three months. */
    val bodyweight: List<DayValue>,
)

@Serializable
internal class Week(
    val from: String,
    /** Training days to aim for; none was chosen without it. */
    val goal: Int?,
    /** The days trained. */
    val days: List<String>,
    /** Weeks in a row that reached the goal. */
    val streak: Int,
    val restWeeks: Int,
    val workouts: List<WorkoutBrief>,
    val totals: Totals,
    /** The whole week before. */
    val before: Totals,
    val muscles: Map<MuscleName, Amount>,
)

@Serializable
internal class NextUp(
    val routineId: String,
    val routine: String,
    val lastDone: String?,
    val exercises: List<Planned>,
)

/** An exercise as its next start will have it. */
@Serializable
internal class Planned(
    val id: String,
    val name: String,
    /** Where a page gets its photo, a small one; none without. */
    val picture: String?,
    val tracking: Tracking,
    /** Its working sets. */
    val sets: Int,
    val minReps: Int?,
    val maxReps: Int?,
    val seconds: Long?,
    val meters: Amount?,
    /** The heaviest of them. */
    val weight: Amount?,
    /** How much more than last time, when progression earned it. */
    val step: Amount?,
    /** What goes on each side of the bar, heaviest first; none for what takes no plates. */
    val plates: List<Amount>?,
    /** What the plates are counted in at the gym in use. */
    val plateUnit: UnitOfWeight?,
)

@Serializable
internal class RecordSet(
    val exerciseId: String,
    val exercise: String,
    val tracking: Tracking,
    val kind: RecordKind,
    val reps: Int?,
    val value: Amount,
    /** What it was before. */
    val before: Amount?,
    val day: String,
    val workoutId: String,
)

@Serializable
internal class StalledLift(
    val exerciseId: String,
    val exercise: String,
    val picture: String?,
    val weeks: Int,
    val points: List<DayValue>,
)

@Serializable
internal class Workout(
    val brief: WorkoutBrief,
    val notes: String?,
    val exercises: List<ExerciseLogged>,
    val muscles: Map<MuscleName, Amount>,
    /** The volume of the workout before it from the same routine. */
    val volumeBefore: Amount?,
)

@Serializable
internal class ExerciseLogged(
    val id: String,
    val name: String,
    val picture: String?,
    val tracking: Tracking,
    /** "A" for the exercises of the first superset, and so on. */
    val superset: String?,
    /** What was written about it that day. */
    val note: String?,
    val sets: List<SetLogged>,
)

@Serializable
internal class SetLogged(
    val done: SetDone,
    /** The same set last time. */
    val before: SetDone?,
    val versus: Versus?,
    val records: List<RecordBroken>,
)

@Serializable
internal class Progress(
    val streak: Int,
    val restWeeks: Int,
    /** The weeks of the last year, oldest first, this one last. */
    val weeks: List<WeekSum>,
    /** The days trained in them, oldest first. */
    val days: List<TrainedDay>,
    /** Every trained exercise's best, the newest first. */
    val bests: List<Best>,
)

@Serializable
internal class WeekSum(
    val from: String,
    val workouts: Int,
    val volume: Amount,
    val sets: Int,
    val muscles: Map<MuscleName, Amount>,
    /** How it went against the goal; none before the first week trained, or while it's still open. */
    val result: WeekResult?,
)

@Serializable
internal class TrainedDay(
    val day: String,
    val sets: Int,
    val workouts: List<WorkoutNamed>,
)

@Serializable
internal class WorkoutNamed(
    val id: String,
    val name: String?,
)

@Serializable
internal class Best(
    val exerciseId: String,
    val exercise: String,
    val picture: String?,
    val tracking: Tracking,
    val muscle: MuscleName?,
    val metric: Metric,
    val value: Amount,
    val day: String,
    /** How far it moved in the last three months; none for what's newer than that. */
    val change: Amount?,
    val points: List<DayValue>,
    /** Whole weeks since the best, while stalled. */
    val stalledWeeks: Int?,
)

@Serializable
internal class ExerciseInList(
    val id: String,
    val name: String,
    val picture: String?,
    val primary: List<MuscleName>,
    val tracking: Tracking,
    val equipment: EquipmentKind,
    /** One the user made, not one of the built-in ones. */
    val own: Boolean,
    /** Out of the way: it isn't in the list, nor to pick. */
    val hidden: Boolean,
    val sessions: Int,
    val lastDone: String?,
)

/** What a search found, the best match first. */
@Serializable
internal class Found(
    val ids: List<String>,
)

@Serializable
internal class ExercisePage(
    val id: String,
    val name: String,
    val tracking: Tracking,
    val equipment: EquipmentKind,
    val primary: List<MuscleName>,
    val secondary: List<MuscleName>,
    /** Where a page gets its photos: how it starts, and how it ends. */
    val pictures: List<String>,
    /** How it's done, step by step, in the catalog's English. */
    val howTo: List<String>,
    /** The exercise's own note. */
    val note: String?,
    val own: Boolean,
    val hidden: Boolean,
    /** Its own rests in seconds, 0 for none; the usual ones without. */
    val rest: Int?,
    val warmupRest: Int?,
    val usualRest: Long,
    val usualWarmupRest: Long,
    /** What a step of its stack adds, when that isn't the gym's. */
    val loadStep: Amount?,
    /** The routines it's in. */
    val routines: List<RoutineNamed>,
    val stalledWeeks: Int?,
    /** What can be charted, the one that tells its progress first. */
    val metrics: List<Curve>,
    val records: List<RecordHeld>,
    val repMaxes: List<RepMax>,
    /** Newest first. */
    val sessions: List<Session>,
)

@Serializable
internal class RoutineNamed(
    val id: String,
    val name: String,
)

@Serializable
internal class Curve(
    val metric: Metric,
    /** A session each, oldest first. */
    val points: List<DayValue>,
)

@Serializable
internal class RecordHeld(
    val kind: RecordKind,
    val value: Amount,
    val day: String,
)

/** The heaviest weight done for so many reps. */
@Serializable
internal class RepMax(
    val reps: Int,
    val weight: Amount,
    val day: String,
)

@Serializable
internal class Session(
    val workoutId: String,
    val workout: String?,
    val day: String,
    val sets: List<SetDone>,
    val isRecord: Boolean,
)

@Serializable
internal class Routines(
    val folders: List<FolderInList>,
    val routines: List<RoutineInList>,
)

@Serializable
internal class FolderInList(
    val id: String,
    val name: String,
    /** Its routines take turns, and then whose turn it is: a routine's id. */
    val rotation: Boolean,
    val next: String?,
)

@Serializable
internal class RoutineInList(
    val id: String,
    val name: String,
    /** The id of its folder. */
    val folder: String?,
    val exercises: List<String>,
    /** Its working sets. */
    val sets: Int,
    val lastDone: String?,
)

@Serializable
internal class RoutinePage(
    val routine: RoutineDraft,
    /** What its folder is called. */
    val folder: String?,
    /** Its exercises as the next start will have them, in the routine's order. */
    val planned: List<Planned>,
    val lastDone: String?,
    /** How often it was done. */
    val times: Int,
    val muscles: Map<MuscleName, Amount>,
)

/** Sets to start from: last time's, or a ramp of warm-ups. */
@Serializable
internal class LastSets(
    val sets: List<SetDraft>,
)

@Serializable
internal class Body(
    /** Everything that was ever measured, bodyweight first. */
    val measurements: List<MeasuredDays>,
    /** Newest first. */
    val photos: List<Photo>,
)

@Serializable
internal class MeasuredDays(
    val what: Measured,
    /** Oldest first. */
    val days: List<DayValue>,
)

@Serializable
internal class Photo(
    val id: String,
    val day: String,
    val pose: Pose?,
    /** What the user weighed around then. */
    val weight: Amount?,
)

internal object MetricKey : KeySerializer<ProgressMetric>("Metric", ProgressMetric.entries, { it.key })

internal object RecordKindKey : KeySerializer<RecordType>("RecordKind", RecordType.entries, { it.key })

internal object VersusKey : KeySerializer<VersusLastTime>("Versus", VersusLastTime.entries, { it.name.lowercase() })

internal object WeekResultKey : KeySerializer<Result>("WeekResult", Result.entries, { it.name.lowercase() })

internal object BodyLengthKey :
    KeySerializer<LengthUnit>("BodyLength", app.liora.core.model.Units.BODY_LENGTHS, { it.symbol })

internal object DistanceKey : KeySerializer<DistanceUnit>("Distance", DistanceUnit.entries, { it.long.symbol })

internal typealias Metric =
    @Serializable(with = MetricKey::class)
    ProgressMetric
internal typealias RecordKind =
    @Serializable(with = RecordKindKey::class)
    RecordType
internal typealias Versus =
    @Serializable(with = VersusKey::class)
    VersusLastTime
internal typealias WeekResult =
    @Serializable(with = WeekResultKey::class)
    Result
internal typealias UnitOfBodyLength =
    @Serializable(with = BodyLengthKey::class)
    LengthUnit
internal typealias UnitOfDistance =
    @Serializable(with = DistanceKey::class)
    DistanceUnit

private val ProgressMetric.key: String
    get() =
        when (this) {
            ProgressMetric.EstimatedOneRepMax -> "estimated_1rm"
            ProgressMetric.HeaviestWeight -> "heaviest_weight"
            ProgressMetric.Volume -> "volume"
            ProgressMetric.MostReps -> "most_reps"
            ProgressMetric.TotalReps -> "total_reps"
            ProgressMetric.LongestDuration -> "longest_duration"
            ProgressMetric.TotalDuration -> "total_duration"
            ProgressMetric.LongestDistance -> "longest_distance"
            ProgressMetric.BestPace -> "best_pace"
            ProgressMetric.LeastAssistance -> "least_assistance"
        }

private val RecordType.key: String
    get() =
        when (this) {
            RecordType.HeaviestWeight -> "heaviest_weight"
            RecordType.LeastAssistance -> "least_assistance"
            RecordType.EstimatedOneRepMax -> "estimated_1rm"
            RecordType.BestSetVolume -> "best_set_volume"
            RecordType.RepMax -> "rep_max"
            RecordType.MostReps -> "most_reps"
            RecordType.LongestDuration -> "longest_duration"
            RecordType.LongestDistance -> "longest_distance"
            RecordType.BestPace -> "best_pace"
        }

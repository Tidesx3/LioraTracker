package app.liora.server.operations

import app.liora.core.model.Exercise
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.RepRange
import app.liora.core.model.RoutineSet
import app.liora.core.model.SetType
import app.liora.core.model.TrackingType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Sets as an agent plans or logs them, like in a routine file. */
@Serializable
internal class SetInput(
    @Doc("How many sets alike, 1 to 20; one unless given") val count: Int? = null,
    @Doc("What kind of set; normal unless given. Warm-ups and drop sets don’t count for records or progression")
    val type: SetKind? = null,
    @Doc(
        "A number in the user’s weight unit, or with its own (\"80 kg\"). Added load on weighted bodyweight, help on " +
            "assisted",
    )
    val weight: Written? = null,
    @Doc("Reps: a number, or in a routine also a range (\"8-12\")") val reps: Written? = null,
    @Doc("Seconds, or a time (\"1:30\")") val duration: Written? = null,
    @Doc("Metres, or with a unit (\"5 km\", \"40 m\")") val distance: Written? = null,
    @Doc("RPE, 1 to 10 in half points") val rpe: Double? = null,
)

/** New values for sets that are there. What's left out stays, and null clears it. */
@Serializable
internal class SetChange(
    @Doc("What kind of set") val type: SetKind? = null,
    @Doc("A number in the user’s weight unit, or with its own (\"80 kg\")") val weight: Patch<Written> = Patch.Keep,
    @Doc("Instead of weight: how much more (or less, with a minus) than each set has now, in the user’s unit")
    val addWeight: Double? = null,
    @Doc("Reps: a number, or in a routine also a range (\"8-12\")") val reps: Patch<Written> = Patch.Keep,
    @Doc("Seconds, or a time (\"1:30\")") val duration: Patch<Written> = Patch.Keep,
    @Doc("Metres, or with a unit (\"5 km\")") val distance: Patch<Written> = Patch.Keep,
    @Doc("RPE, 1 to 10 in half points") val rpe: Patch<Double> = Patch.Keep,
)

/** A set of a routine or a workout while it's being changed. */
internal data class EntrySet(
    /** Null for a new one. */
    val id: String? = null,
    val type: SetType = SetType.Normal,
    val weight: Mass? = null,
    val reps: RepRange? = null,
    val duration: Duration? = null,
    val distanceMeters: Double? = null,
    val rpe: Double? = null,
    /** The set as it was logged, for what isn't changed here. */
    val logged: LoggedSet? = null,
) {
    constructor(set: RoutineSet) :
        this(set.id, set.type, set.weight, set.reps, set.duration, set.distanceMeters, set.rpe)

    constructor(set: LoggedSet) :
        this(
            set.id,
            set.type,
            set.weight,
            set.reps?.takeIf { it > 0 }?.let(::RepRange),
            set.duration,
            set.distanceMeters,
            set.rpe,
            logged = set,
        )
}

/** Reads sets for [exercise], refusing values it has no column for: they'd be lost without a word. */
internal class SetReader(
    private val measures: Measures,
) {
    fun read(
        sets: List<SetInput>,
        exercise: Exercise,
        field: String,
    ): List<EntrySet> {
        if (sets.isEmpty()) cantDo("$field: at least one set is needed")
        return sets.flatMapIndexed { index, set ->
            val at = "$field[${index + 1}]"
            val count = set.count ?: 1
            if (count !in ALIKE) cantDo("$at.count: from ${ALIKE.first} to ${ALIKE.last}, not $count")
            val read =
                EntrySet(
                    type = set.type ?: SetType.Normal,
                    weight = set.weight?.let { measures.readWeight(it, "$at.weight") },
                    reps = set.reps?.let { measures.readReps(it, "$at.reps") },
                    duration = set.duration?.let { measures.readSeconds(it, "$at.duration").seconds },
                    distanceMeters = set.distance?.let { measures.readMeters(it, "$at.distance") },
                    rpe = set.rpe?.let { measures.readRpe(it, "$at.rpe") },
                )
            List(count) { read.fitting(exercise, at) }
        }
    }

    fun change(
        set: EntrySet,
        change: SetChange,
        exercise: Exercise,
        field: String,
    ): EntrySet {
        if (change.addWeight != null && change.weight != Patch.Keep) {
            cantDo("$field: either weight or addWeight, not both")
        }
        val weight =
            if (change.addWeight == null) {
                change.weight.or(set.weight) { measures.readWeight(it, "$field.weight") }
            } else {
                val now = set.weight ?: cantDo("$field.addWeight: a set has no weight yet to add to; give weight")
                (now + Mass.of(change.addWeight, measures.units.weight)).also {
                    if (it <= Mass.Zero) cantDo("$field.addWeight: that leaves no weight")
                }
            }
        return set
            .copy(
                type = change.type ?: set.type,
                weight = weight,
                reps = change.reps.or(set.reps) { measures.readReps(it, "$field.reps") },
                duration =
                    change.duration.or(set.duration) { measures.readSeconds(it, "$field.duration").seconds },
                distanceMeters =
                    change.distance.or(set.distanceMeters) { measures.readMeters(it, "$field.distance") },
                rpe = change.rpe.or(set.rpe) { measures.readRpe(it, "$field.rpe") },
            ).fitting(exercise, field)
    }

    private fun EntrySet.fitting(
        exercise: Exercise,
        field: String,
    ): EntrySet {
        val tracking = exercise.trackingType
        val extra =
            listOfNotNull(
                "weight".takeIf { weight != null && !tracking.usesWeight },
                "reps".takeIf { reps != null && !tracking.usesReps },
                "duration".takeIf { duration != null && !tracking.usesDuration },
                "distance".takeIf { distanceMeters != null && !tracking.usesDistance },
            )
        if (extra.isNotEmpty()) {
            cantDo(
                "$field: ${exercise.name} is counted in ${tracking.columns.joinToString(" and ")}, " +
                    "so it has no ${extra.joinToString(" and ")}",
            )
        }
        return this
    }

    private companion object {
        val ALIKE = 1..20
    }
}

/** What a set of an exercise tracked this way holds. */
internal val TrackingType.columns: List<String>
    get() =
        listOfNotNull(
            "weight".takeIf { usesWeight },
            "reps".takeIf { usesReps },
            "duration".takeIf { usesDuration },
            "distance".takeIf { usesDistance },
        )

/** A set in an answer. Its number is its place in the list. */
@Serializable
internal class SetShown(
    val type: SetKind? = null,
    val weight: Amount? = null,
    /** A number, or a planned range as text: "8-12". */
    val reps: JsonPrimitive? = null,
    val duration: Long? = null,
    val distance: String? = null,
    val rpe: Amount? = null,
    val records: List<String>? = null,
)

internal fun Measures.show(
    set: EntrySet,
    records: List<String>? = null,
) = SetShown(
    type = set.type.takeIf { it != SetType.Normal },
    weight = set.weight?.let(::weight),
    reps = set.reps?.let { if (it.isRange) JsonPrimitive(repsText(it)) else JsonPrimitive(it.min) },
    duration = set.duration?.inWholeSeconds,
    distance = set.distanceMeters?.let(::distance),
    rpe = set.rpe,
    records = records,
)

internal fun repsText(reps: RepRange): String = if (reps.isRange) "${reps.min}-${reps.max}" else "${reps.min}"

/** A set in a few characters: "82.5 kg × 8", "1:30", "5 km in 25:00". */
internal fun Measures.inShort(set: LoggedSet): String {
    val time = set.duration?.let { clockText(it.inWholeSeconds) }
    val load = set.weight?.let(::weightText)
    val distance = set.distanceMeters?.let(::distance)
    val reps = set.reps?.toString()
    return when {
        distance != null && time != null -> "$distance in $time"
        load != null && reps != null -> "$load × $reps"
        reps != null -> "$reps reps"
        else -> listOfNotNull(load, distance, time).joinToString(" × ").ifEmpty { "done" }
    }
}

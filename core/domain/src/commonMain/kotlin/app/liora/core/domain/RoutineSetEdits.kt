package app.liora.core.domain

import app.liora.core.model.Mass
import app.liora.core.model.RepRange
import app.liora.core.model.RoutineSet

/** A value of a routine's set that what's typed above can fill in. */
enum class RoutineSetField {
    Weight {
        override fun of(set: RoutineSet) = set.weight

        override fun with(
            set: RoutineSet,
            value: Any?,
        ) = set.copy(weight = value as Mass?)
    },
    Reps {
        override fun of(set: RoutineSet) = set.reps

        override fun with(
            set: RoutineSet,
            value: Any?,
        ) = set.copy(reps = value as RepRange?)
    },
    Time {
        override fun of(set: RoutineSet) = set.duration

        override fun with(
            set: RoutineSet,
            value: Any?,
        ) = set.copy(duration = value as kotlin.time.Duration?)
    },
    Distance {
        override fun of(set: RoutineSet) = set.distanceMeters

        override fun with(
            set: RoutineSet,
            value: Any?,
        ) = set.copy(distanceMeters = value as Double?)
    },
    ;

    internal abstract fun of(set: RoutineSet): Any?

    /** [set] holding [value], which is what [of] gives for another set. */
    internal abstract fun with(
        set: RoutineSet,
        value: Any?,
    ): RoutineSet
}

/** A set's value that came down from the set above while editing, rather than being typed or saved. */
data class CarriedValue(
    val setId: String,
    val field: RoutineSetField,
)

/** How typing into a routine's sets in the editor plays out. */
object RoutineSetEdits {
    /** The sets after an edit, and which of their values came down from above ([CarriedValue]). */
    data class Result(
        val sets: List<RoutineSet>,
        val carried: Set<CarriedValue>,
    )

    /**
     * [sets] with the one at [index] changed by [change]. Each value that changes also fills the sets right
     * below it of the same type that are empty, or that only hold what came down from it ([carried]), so
     * three sets of 60 kg × 8–12 are typed once. A value typed or saved into a set below is never
     * overwritten, and ends the run: changing the first set of a saved 60/60/60 changes that set alone.
     */
    fun change(
        sets: List<RoutineSet>,
        index: Int,
        carried: Set<CarriedValue>,
        change: RoutineSet.() -> RoutineSet,
    ): Result {
        val before = sets.getOrNull(index) ?: return Result(sets, carried)
        val after = before.change()
        val result = sets.toMutableList().also { it[index] = after }
        val nowCarried = carried.toMutableSet()
        for (field in RoutineSetField.entries) {
            val old = field.of(before)
            val new = field.of(after)
            if (old == new) continue
            // Typed here now: what's above no longer reaches it.
            nowCarried -= CarriedValue(before.id, field)
            for (below in index + 1 until result.size) {
                val set = result[below]
                val value = field.of(set)
                val open = value == null || (CarriedValue(set.id, field) in nowCarried && value == old)
                if (set.type != before.type || !open) break
                result[below] = field.with(set, new)
                nowCarried += CarriedValue(set.id, field)
            }
        }
        return Result(result, nowCarried)
    }

    /** What a set [added] as a copy of [last] carries: each value it took over, until typed over. */
    fun carriedInto(
        added: RoutineSet,
        last: RoutineSet?,
    ): Set<CarriedValue> =
        if (last == null) {
            emptySet()
        } else {
            RoutineSetField.entries
                .filter { it.of(last) != null }
                .map { CarriedValue(added.id, it) }
                .toSet()
        }
}

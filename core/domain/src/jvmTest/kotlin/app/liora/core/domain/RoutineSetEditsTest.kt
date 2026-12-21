package app.liora.core.domain

import app.liora.core.model.Mass
import app.liora.core.model.RepRange
import app.liora.core.model.RoutineSet
import app.liora.core.model.SetType
import kotlin.test.Test
import kotlin.test.assertEquals

class RoutineSetEditsTest {
    /** Edits in a row, as the editor makes them, each into the set at its index. */
    private fun edits(
        sets: List<RoutineSet>,
        vararg typed: Pair<Int, RoutineSet.() -> RoutineSet>,
        carried: Set<CarriedValue> = emptySet(),
    ): RoutineSetEdits.Result =
        typed.fold(RoutineSetEdits.Result(sets, carried)) { current, (index, change) ->
            RoutineSetEdits.change(current.sets, index, current.carried, change)
        }

    @Test
    fun whatIsTypedFillsTheEmptySetsBelow() {
        // Typed digit by digit, as the editor hands it over.
        val typed =
            edits(
                List(3) { RoutineSet("s$it") },
                0 to { copy(weight = Mass(6.0)) },
                0 to { copy(weight = Mass(60.0)) },
                0 to { copy(reps = RepRange(8)) },
                0 to { copy(reps = RepRange(8, 12)) },
            ).sets
        assertEquals(List(3) { Mass(60.0) to RepRange(8, 12) }, typed.map { it.weight to it.reps })
        assertEquals(listOf("s0", "s1", "s2"), typed.map { it.id })
    }

    @Test
    fun valuesOfTheirOwnAreNeverOverwritten() {
        // A saved routine: changing its first set changes that set alone.
        val saved = List(3) { RoutineSet("s$it", weight = Mass(60.0), reps = RepRange(8)) }
        val changed = edits(saved, 0 to { copy(weight = Mass(65.0)) }).sets
        assertEquals(listOf(65.0, 60.0, 60.0), changed.map { it.weight?.kilograms })

        // Typed into the second set, it stays when the first changes again, and stops the run there.
        val typed =
            edits(
                List(3) { RoutineSet("s$it") },
                0 to { copy(weight = Mass(60.0)) },
                1 to { copy(weight = Mass(70.0)) },
                0 to { copy(weight = Mass(62.5)) },
            ).sets
        assertEquals(listOf(62.5, 70.0, 70.0), typed.map { it.weight?.kilograms })
    }

    @Test
    fun clearingToRetypeTakesTheCarriedValuesAlong() {
        val retyped =
            edits(
                List(3) { RoutineSet("s$it") },
                0 to { copy(weight = Mass(60.0)) },
                0 to { copy(weight = null) },
                0 to { copy(weight = Mass(80.0)) },
            ).sets
        assertEquals(listOf(80.0, 80.0, 80.0), retyped.map { it.weight?.kilograms })
    }

    @Test
    fun anAddedSetFollowsTheOneItCopies() {
        val first = edits(List(2) { RoutineSet("s$it") }, 0 to { copy(weight = Mass(60.0)) })
        val added = first.sets.last().copy(id = "added")
        val withAdded =
            RoutineSetEdits.Result(
                first.sets + added,
                first.carried + RoutineSetEdits.carriedInto(added, first.sets.last()),
            )
        val changed = edits(withAdded.sets, 0 to { copy(weight = Mass(65.0)) }, carried = withAdded.carried).sets
        assertEquals(listOf(65.0, 65.0, 65.0), changed.map { it.weight?.kilograms })
    }

    @Test
    fun onlySetsBelowOfTheSameTypeFollow() {
        val sets =
            listOf(
                RoutineSet("w1", SetType.Warmup),
                RoutineSet("w2", SetType.Warmup),
                RoutineSet("n1"),
                RoutineSet("n2"),
            )
        val warmup = edits(sets, 0 to { copy(weight = Mass(40.0)) }).sets
        assertEquals(listOf(40.0, 40.0, null, null), warmup.map { it.weight?.kilograms })
        // Above never changes.
        val last = edits(sets, 3 to { copy(weight = Mass(100.0)) }).sets
        assertEquals(listOf(null, null, null, 100.0), last.map { it.weight?.kilograms })
        // Changing only the type moves nothing else.
        assertEquals(sets[1].copy(type = SetType.Normal), edits(sets, 1 to { copy(type = SetType.Normal) }).sets[1])
    }
}

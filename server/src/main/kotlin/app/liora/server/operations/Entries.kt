package app.liora.server.operations

import app.liora.core.domain.Supersets
import app.liora.core.domain.WarmupGenerator
import app.liora.core.model.Exercise
import app.liora.core.model.GymProfile
import app.liora.core.model.ProgressionRule
import app.liora.core.model.RepRange
import app.liora.core.model.SetType
import app.liora.core.model.TrackingType
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a step does to a routine's or a workout's exercises. */
@Serializable
internal enum class StepAction {
    @SerialName("add")
    Add,

    @SerialName("remove")
    Remove,

    @SerialName("replace")
    Replace,

    @SerialName("move")
    Move,

    @SerialName("change")
    Change,

    @SerialName("change_sets")
    ChangeSets,

    @SerialName("add_sets")
    AddSets,

    @SerialName("remove_sets")
    RemoveSets,

    @SerialName("add_warmups")
    AddWarmups,
}

/** One change to the exercises of a routine or a workout. */
@Serializable
internal class StepInput(
    @Doc(
        "add: a new exercise, with its sets. remove. replace: another exercise takes its place and keeps its sets. " +
            "move: to another place. change: its rest, superset, progression, note, or all its sets. change_sets: " +
            "new values for some of its sets. add_sets. remove_sets. add_warmups: a ramp of warm-up sets to its " +
            "first working weight, in place of the warm-ups it has",
    )
    val action: StepAction,
    @Doc("Which exercise, by name or id. When it’s in the list twice, its number in the list instead, as \"#2\"")
    val exercise: String,
    @Doc("replace: the exercise that takes its place") val with: String? = null,
    @Doc("add and move: its place in the list, from 1. Added ones go to the end unless given") val place: Int? = null,
    @Doc("add, add_sets: the sets. change: all its sets from now on, in place of the ones there")
    val sets: List<SetInput>? = null,
    @Doc(
        "change_sets, remove_sets: which sets, by their numbers from 1. change_sets without it changes every working " +
            "set",
    )
    val setNumbers: List<Int>? = null,
    @Doc("change_sets: the new values") val values: SetChange? = null,
    @Doc("add, change: rest after each set, in seconds or as \"2:30\"; 0 is off, null goes back to the usual")
    val rest: Patch<Written> = Patch.Keep,
    @Doc("add, change: a label like \"A\"; exercises next to each other with the same one are a superset. null: none")
    val superset: Patch<String> = Patch.Keep,
    @Doc("add, change, in routines: \"double\" for double progression, null for none")
    val progression: Patch<Rule> = Patch.Keep,
    @Doc(
        "add, change, replace: a note on the exercise. A routine’s shows every time it’s done in that routine, and " +
            "in no other; a workout’s is that day’s. null removes it",
    )
    val note: Patch<String> = Patch.Keep,
)

/** An exercise of a routine or a workout while it's being changed. */
internal data class Entry(
    /** Null for a new one. */
    val id: String? = null,
    val exerciseId: String,
    val superset: String? = null,
    val restSeconds: Int? = null,
    val note: String? = null,
    val progression: ProgressionRule? = null,
    val sets: List<EntrySet>,
)

/** Where the steps are made: what a routine has that a workout hasn't, and the other way round. */
internal enum class ListKind { Routine, Workout }

/** The label agents see for a superset's number: 1 is A. */
internal fun supersetLabel(group: Int?): String? = group?.let { ('A' + (it - 1) % LETTERS).toString() }

/** The supersets that labels make: those next to each other with the same one. */
internal fun supersetGroups(labels: List<String?>): List<Int?> {
    val numbers = labels.filterNotNull().distinct()
    return Supersets.normalize(labels.map { label -> label?.let { numbers.indexOf(it) + 1 } })
}

/** Makes steps on a list of exercises, one after the other, each on what the one before left. */
@Suppress("TooManyFunctions") // one per kind of step
internal class StepMaker(
    private val book: ExerciseBook,
    private val measures: Measures,
    private val gym: GymProfile,
    private val kind: ListKind,
) {
    private val reader = SetReader(measures)

    fun make(
        entries: List<Entry>,
        steps: List<StepInput>,
    ): List<Entry> =
        steps.foldIndexed(entries) { index, list, step ->
            val at = "steps[${index + 1}]"
            val changed = if (step.action == StepAction.Add) add(list, step, at) else step(list, step, at)
            if (changed.isEmpty()) cantDo("$at: that leaves no exercises. Delete the ${what()} instead")
            changed
        }

    private fun what() = kind.name.lowercase()

    private fun step(
        list: List<Entry>,
        step: StepInput,
        at: String,
    ): List<Entry> {
        val index = indexOf(list, step.exercise, at)
        val others = list.toMutableList()
        val entry = others.removeAt(index)
        val changed =
            when (step.action) {
                StepAction.Remove -> return others
                StepAction.Move -> return move(list, index, step.place ?: cantDo("$at.place: missing"), at)
                StepAction.Replace -> replace(entry, step, at)
                StepAction.ChangeSets -> changeSets(entry, step, at)
                StepAction.AddSets -> entry.copy(sets = entry.sets + sets(step, exerciseOf(entry), at))
                StepAction.RemoveSets -> removeSets(entry, step, at)
                StepAction.AddWarmups -> addWarmups(entry, at)
                else -> change(entry, step, at)
            }
        return others.apply { add(index, changed) }
    }

    /** Where [reference] is in [list], by "#2" or the exercise's name or id. */
    private fun indexOf(
        list: List<Entry>,
        reference: String,
        at: String,
    ): Int {
        val number = reference.trim().removePrefix("#").toIntOrNull()
        if (reference.trim().startsWith("#") && number != null) {
            if (number !in 1..list.size) cantDo("$at.exercise: there are ${list.size} exercises, so no $reference")
            return number - 1
        }
        val exercise = book.find(reference, "$at.exercise")
        val places = list.indices.filter { list[it].exerciseId == exercise.id }
        return when (places.size) {
            1 -> {
                places.single()
            }

            0 -> {
                val there = list.joinToString { book.nameOf(it.exerciseId) }
                cantDo("$at.exercise: ${exercise.name} isn’t in this ${what()}. It has $there.")
            }

            else -> {
                val numbers = places.joinToString(" and ") { "#${it + 1}" }
                cantDo("$at.exercise: ${exercise.name} is in there as $numbers. Say which by that.")
            }
        }
    }

    private fun exerciseOf(entry: Entry): Exercise =
        book[entry.exerciseId] ?: cantDo("The exercise ${entry.exerciseId} is gone; replace it first")

    private fun sets(
        step: StepInput,
        exercise: Exercise,
        at: String,
    ) = reader.read(step.sets ?: cantDo("$at.sets: missing"), exercise, "$at.sets")

    private fun add(
        list: List<Entry>,
        step: StepInput,
        at: String,
    ): List<Entry> {
        val exercise = book.find(step.exercise, "$at.exercise")
        val place = step.place ?: (list.size + 1)
        if (place !in 1..list.size + 1) cantDo("$at.place: from 1 to ${list.size + 1}, not $place")
        val entry = change(Entry(exerciseId = exercise.id, sets = emptyList()), step, at, needsSets = true)
        return list.take(place - 1) + entry + list.drop(place - 1)
    }

    private fun move(
        list: List<Entry>,
        index: Int,
        place: Int,
        at: String,
    ): List<Entry> {
        if (place !in 1..list.size) cantDo("$at.place: from 1 to ${list.size}, not $place")
        return list.toMutableList().apply { add(place - 1, removeAt(index)) }
    }

    private fun replace(
        entry: Entry,
        step: StepInput,
        at: String,
    ): Entry {
        val other = book.find(step.with ?: cantDo("$at.with: missing"), "$at.with")
        val old = book[entry.exerciseId]
        if (old != null && step.sets == null && !other.takesSetsOf(old)) {
            cantDo(
                "$at.with: ${other.name} is counted in ${other.trackingType.columns.joinToString(" and ")} and " +
                    "${old.name} in ${old.trackingType.columns.joinToString(" and ")}. Give its sets too.",
            )
        }
        val sets = step.sets?.let { reader.read(it, other, "$at.sets") } ?: entry.sets
        // What a routine says about the old one, its seat height, isn't true of this one.
        val note = entry.note.takeIf { kind == ListKind.Workout || other.id == entry.exerciseId }
        return entry.copy(exerciseId = other.id, sets = sets, note = note).with(step, other, at)
    }

    private fun change(
        entry: Entry,
        step: StepInput,
        at: String,
        needsSets: Boolean = false,
    ): Entry {
        val exercise = exerciseOf(entry)
        val sets = if (step.sets != null || needsSets) sets(step, exercise, at) else entry.sets
        return entry.copy(sets = sets).with(step, exercise, at)
    }

    /** The entry with what a step says about anything but its sets. */
    private fun Entry.with(
        step: StepInput,
        exercise: Exercise,
        at: String,
    ): Entry {
        val rule = step.progression.or(progression)
        if (kind == ListKind.Workout && step.progression != Patch.Keep) {
            cantDo("$at.progression: only a routine has progression")
        }
        if (step.progression != Patch.Keep && rule != null && !rule.fits(exercise.trackingType)) {
            cantDo("$at.progression: only for exercises counted in weight and reps, which ${exercise.name} isn’t")
        }
        return copy(
            superset = step.superset.or(superset) { it.trim().ifEmpty { null } },
            restSeconds = step.rest.or(restSeconds) { measures.readSeconds(it, "$at.rest", Measures.REST_SECONDS) },
            progression = rule?.takeIf { it.fits(exercise.trackingType) },
            note = step.note.or(note),
        )
    }

    private fun changeSets(
        entry: Entry,
        step: StepInput,
        at: String,
    ): Entry {
        val values = step.values ?: cantDo("$at.values: missing")
        val numbers =
            step.setNumbers?.also { check(it, entry, at) }
                ?: entry.sets.indices
                    .filter { entry.sets[it].type != SetType.Warmup }
                    .map { it + 1 }
        val exercise = exerciseOf(entry)
        return entry.copy(
            sets =
                entry.sets.mapIndexed { index, set ->
                    if (index + 1 in numbers) reader.change(set, values, exercise, "$at.values") else set
                },
        )
    }

    private fun removeSets(
        entry: Entry,
        step: StepInput,
        at: String,
    ): Entry {
        val numbers = step.setNumbers ?: cantDo("$at.setNumbers: missing")
        check(numbers, entry, at)
        val left = entry.sets.filterIndexed { index, _ -> index + 1 !in numbers }
        if (left.isEmpty()) cantDo("$at.setNumbers: that leaves no sets. Remove the exercise instead")
        return entry.copy(sets = left)
    }

    /** The ramp the app makes, to what's loaded for the first working set. */
    private fun addWarmups(
        entry: Entry,
        at: String,
    ): Entry {
        val exercise = exerciseOf(entry)
        val working = entry.sets.filter { it.type != SetType.Warmup }
        val weight = working.firstNotNullOfOrNull { it.weight }
        if (weight == null || exercise.trackingType != TrackingType.WeightReps) {
            cantDo("$at: a ramp needs an exercise done with weight and reps, and a weight on its working sets")
        }
        val ramp = WarmupGenerator.generate(weight, exercise.equipment, gym)
        if (ramp.isEmpty()) cantDo("$at: ${measures.weightText(weight)} is too light to need a ramp")
        return entry.copy(
            sets = ramp.map { EntrySet(type = SetType.Warmup, weight = it.weight, reps = RepRange(it.reps)) } + working,
        )
    }

    private fun check(
        numbers: List<Int>,
        entry: Entry,
        at: String,
    ) {
        val wrong = numbers.filter { it !in 1..entry.sets.size }
        if (wrong.isNotEmpty()) {
            cantDo("$at.setNumbers: there are ${entry.sets.size} sets, so no ${wrong.joinToString()}")
        }
    }
}

internal suspend fun Desk.stepMaker(kind: ListKind) =
    StepMaker(exercises(), measures(), liora.gyms.active.first(), kind)

/** Whether every value logged for [other] has a place here. */
internal fun Exercise.takesSetsOf(other: Exercise): Boolean =
    trackingType.columns.containsAll(other.trackingType.columns)

private const val LETTERS = 26

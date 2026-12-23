package app.liora.server.web

import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.RepRange
import app.liora.core.model.Routine
import app.liora.server.operations.Desk
import app.liora.server.operations.Doc
import app.liora.server.operations.Entry
import app.liora.server.operations.EntrySet
import app.liora.server.operations.ExerciseBook
import app.liora.server.operations.LONGEST
import app.liora.server.operations.ListKind
import app.liora.server.operations.Measures
import app.liora.server.operations.Operation
import app.liora.server.operations.Refusal
import app.liora.server.operations.cantDo
import app.liora.server.operations.changes
import app.liora.server.operations.entryOf
import app.liora.server.operations.named
import app.liora.server.operations.with
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

// What only the web app does: save a routine or a workout as its editor has it, whole. Agents change them step by step.

@Serializable
internal class SaveRoutineDraft(
    @Doc("The routine as it should be") val routine: RoutineDraft,
    @Doc("true saves it even when it was changed since, which is lost then") val force: Boolean = false,
)

@Serializable
internal class SaveWorkoutDraft(
    @Doc("The workout as it should be") val workout: WorkoutDraft,
    @Doc("true saves it even when it was changed since, which is lost then") val force: Boolean = false,
)

@Serializable
internal class DraftSaved(
    val id: String,
)

internal val saveRoutineDraft: Operation =
    changes<SaveRoutineDraft, DraftSaved>(
        name = "save_routine",
        title = "Save a routine",
        description = "Saves a routine as the web app’s editor has it.",
    ) { input ->
        val draft = input.routine
        val old = draft.id?.let { id -> routines().firstOrNull { it.id == id } ?: gone("routine") }
        if (old != null && !input.force) unchangedSince(draft.version, old)
        // A folder deleted meanwhile takes nothing with it: the routine is then outside of any.
        val folder = folders().firstOrNull { it.id == draft.folder }?.id
        val entries =
            DraftReader(exercises(), ListKind.Routine, liora.ids::newId)
                .read(draft.exercises, old?.exercises.orEmpty().map(::entryOf))
        val routine =
            (old ?: Routine(id = liora.ids.newId(), name = "", folderId = folder))
                .copy(name = named(draft.name, "name"), notes = draft.notes)
                .with(entries, liora.ids::newId)
        liora.routines.save(routine)
        if (routine.folderId != folder) liora.routines.moveToFolder(routine.id, folder)
        DraftSaved(routine.id)
    }

internal val saveWorkoutDraft: Operation =
    changes<SaveWorkoutDraft, DraftSaved>(
        name = "save_workout",
        title = "Save a workout",
        description = "Saves a finished workout as the web app’s editor has it.",
    ) { input ->
        val draft = input.workout
        val old = draft.id?.let { id -> workouts().firstOrNull { it.id == id } ?: gone("workout") }
        if (old != null && !input.force) unchangedSince(draft.version, old)
        val entries =
            DraftReader(exercises(), ListKind.Workout, liora.ids::newId)
                .read(draft.exercises, old?.exercises.orEmpty().map(::entryOf))
                .filter { it.sets.isNotEmpty() }
        if (entries.isEmpty()) cantDo("exercises: at least one with a set is needed")
        // What the page shows to the minute stays as exact as it was, unless it was changed.
        val start =
            old?.startedAt?.takeIf { clockTime(it) == draft.start } ?: moment(draft.start, "start")
        if (draft.minutes !in 1..LONGEST.inWholeMinutes) cantDo("minutes: from 1 to ${LONGEST.inWholeMinutes}")
        val end = start + (old?.duration?.takeIf { old.minutes == draft.minutes } ?: draft.minutes.minutes)
        if (start > now) cantDo("start: that hasn’t been yet", Refusal.NotYet)
        val base =
            old ?: FinishedWorkout(
                id = liora.ids.newId(),
                name = null,
                startedAt = start,
                endedAt = end,
                routineId = routines().firstOrNull { it.id == draft.routine }?.id,
            )
        val workout =
            base
                .copy(name = draft.name.orNothing(), notes = draft.notes.orNothing())
                .with(entries, liora.ids::newId, spread = old == null)
        liora.history.save(workout)
        // Its sets move along.
        if (start != workout.startedAt || end != workout.endedAt) liora.history.edit(workout.id).setTimes(start, end)
        DraftSaved(workout.id)
    }

private fun gone(what: String): Nothing = cantDo("The $what isn’t there any more", Refusal.Gone)

private fun unchangedSince(
    version: String?,
    now: Any,
) {
    if (version != versionOf(now)) cantDo("It was changed since, which would be lost", Refusal.ChangedSince)
}

private fun String?.orNothing(): String? = this?.trim()?.ifEmpty { null }

/** Reads the exercises of a draft, each beside what it was before, so that what wasn't touched stays to the gram. */
private class DraftReader(
    private val book: ExerciseBook,
    private val kind: ListKind,
    private val newId: () -> String,
) {
    fun read(
        drafts: List<EntryDraft>,
        before: List<Entry>,
    ): List<Entry> =
        drafts.mapIndexed { index, draft ->
            // An id from somewhere else would take the row away from there.
            entry(draft, before.firstOrNull { it.id == draft.id }, "exercises[${index + 1}]")
        }

    private fun entry(
        draft: EntryDraft,
        old: Entry?,
        at: String,
    ): Entry {
        val exercise = book[draft.exerciseId]
        if (exercise == null && draft.exerciseId != old?.exerciseId) {
            cantDo("$at: the exercise isn’t there any more", Refusal.Gone)
        }
        if (draft.rest != null && draft.rest !in 0..Measures.REST_SECONDS) cantDo("$at.rest: at most an hour")
        val isRoutine = kind == ListKind.Routine
        return Entry(
            id = old?.id,
            exerciseId = draft.exerciseId,
            superset = draft.superset.orNothing(),
            restSeconds = draft.rest,
            note = if (isRoutine) old?.note else draft.note.orNothing(),
            progression = draft.progression?.takeIf { isRoutine && exercise?.trackingType?.let(it::fits) != false },
            sets =
                draft.sets.mapIndexed { index, set ->
                    set(set, old?.sets.orEmpty().firstOrNull { it.id == set.id }, "$at.sets[${index + 1}]")
                },
        )
    }

    private fun set(
        draft: SetDraft,
        old: EntrySet?,
        at: String,
    ): EntrySet {
        check(draft, old, at)
        return EntrySet(
            id = old?.id,
            type = draft.type,
            weight = old?.weight?.takeIf { it.exact() == draft.weight } ?: draft.weight?.takeIf { it > 0 }?.let(::Mass),
            reps = RepRange.of(draft.minReps, draft.maxReps),
            duration =
                old?.duration?.takeIf { it.inWholeSeconds == draft.seconds }
                    ?: draft.seconds?.takeIf { it > 0 }?.seconds,
            distanceMeters =
                old?.distanceMeters?.takeIf { it.exact() == draft.meters } ?: draft.meters?.takeIf { it > 0 },
            rpe = draft.rpe,
            logged = if (kind == ListKind.Workout) logged(draft, old) else null,
        )
    }

    /** A try that failed has no reps at all, which isn't something to plan, but can be what was done. */
    private fun logged(
        draft: SetDraft,
        old: EntrySet?,
    ): LoggedSet? {
        if (draft.minReps != 0 && old == null) return null
        val set = old?.logged ?: LoggedSet(newId())
        return set.copy(reps = draft.minReps)
    }

    private fun check(
        draft: SetDraft,
        old: EntrySet?,
        at: String,
    ) {
        val reps = listOfNotNull(draft.minReps, draft.maxReps)
        val problem =
            when {
                draft.weight.isOutside(0.0..Measures.MAX_KILOGRAMS) -> "weight"
                reps.any { it !in 0..MOST_REPS } || reps != reps.sorted() -> "reps"
                kind == ListKind.Workout && reps.distinct().size > 1 -> "reps"
                draft.seconds.isOutside(0L..Measures.DAY_SECONDS) -> "seconds"
                draft.meters.isOutside(0.0..Measures.MAX_METERS) -> "meters"
                draft.rpe != old?.rpe && !isEffort(draft.rpe) -> "rpe"
                else -> null
            }
        if (problem != null) cantDo("$at.$problem: that can’t be right")
    }

    /** Whether it's an RPE as Liora has them, in halves; none is fine too. */
    private fun isEffort(rpe: Double?): Boolean = rpe == null || (rpe in RPE && rpe * 2 % 1 == 0.0)

    private fun <T : Comparable<T>> T?.isOutside(range: ClosedRange<T>): Boolean = this != null && this !in range

    private companion object {
        const val MOST_REPS = 10_000
        val RPE = 1.0..10.0
    }
}

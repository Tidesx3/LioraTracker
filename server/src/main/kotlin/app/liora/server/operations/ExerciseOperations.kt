package app.liora.server.operations

import app.liora.core.data.exercise.ExerciseInUseException
import app.liora.core.data.exercise.TrackingTypeLockedException
import app.liora.core.model.Equipment
import app.liora.core.model.Exercise
import app.liora.core.model.ExerciseDraft
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal class SearchInput(
    @Doc("Words of its name, in English or German; typos are fine. Left out, everything that fits the rest")
    val text: String? = null,
    @Doc("Only exercises that train this muscle first") val muscle: MuscleName? = null,
    @Doc("Only exercises done with this") val equipment: EquipmentKind? = null,
    @Doc("Only exercises measured this way") val tracking: Tracking? = null,
    @Doc("Only the user’s own exercises") val ownOnly: Boolean = false,
    @Doc("Only exercises the user has trained") val trainedOnly: Boolean = false,
    @Doc("Hidden ones too") val withArchived: Boolean = false,
    @Doc("At most this many, 1 to 100; 15 unless given") val limit: Int = 15,
)

@Serializable
internal class SearchShown(
    val found: Int,
    val exercises: List<ExerciseFound>,
)

@Serializable
internal class ExerciseFound(
    val id: String,
    val name: String,
    val tracking: Tracking,
    val equipment: EquipmentKind,
    val muscles: List<MuscleName>,
    val own: Boolean? = null,
    val archived: Boolean? = null,
    /** In how many workouts it is. */
    val workouts: Int? = null,
)

@Serializable
internal class ExerciseRef(
    @Doc("The exercise, by name (any common one, English or German) or id") val exercise: String,
)

@Serializable
internal class ExerciseShown(
    val id: String,
    val name: String,
    val alsoCalled: List<String>?,
    val own: Boolean,
    val variationOf: String?,
    val tracking: Tracking,
    /** What a set of it holds. */
    val setsHold: List<String>,
    val equipment: EquipmentKind,
    val category: Category,
    val primaryMuscles: List<MuscleName>,
    val secondaryMuscles: List<MuscleName>,
    val instructions: List<String>?,
    /** Its own note, for workouts without a routine; each routine has its own on it. */
    val note: String?,
    /** Its own rests in seconds; without, Settings’ apply. */
    val rest: Int?,
    val warmupRest: Int?,
    val loadStep: Amount?,
    val archived: Boolean?,
    val inRoutines: List<String>?,
    val workouts: Int,
    val units: UnitsUsed,
)

@Serializable
internal class CreateExerciseInput(
    @Doc("Its name") val name: String,
    @Doc("The exercise it’s a variation of, by name or id: tracking, equipment and muscles come from that unless given")
    val variationOf: String? = null,
    @Doc("How a set is measured; needed without variationOf") val tracking: Tracking? = null,
    @Doc("What it’s done with") val equipment: EquipmentKind? = null,
    @Doc("Muscles it trains, which count full sets") val primaryMuscles: List<MuscleName>? = null,
    @Doc("Muscles that help, which count half") val secondaryMuscles: List<MuscleName>? = null,
    @Doc("Its own note, for workouts without a routine: cues, seat height") val note: String? = null,
    @Doc("For a stack that doesn’t move in the gym’s usual step: what one adds") val loadStep: Written? = null,
    @Doc("Its own rest after a working set, in seconds or as \"2:30\"") val rest: Written? = null,
    @Doc("Its own rest after a warm-up") val warmupRest: Written? = null,
)

@Serializable
internal class EditExerciseInput(
    @Doc("The exercise, by name or id") val exercise: String,
    @Doc("A new name; only for the user’s own exercises") val name: String? = null,
    @Doc("How a set is measured; only for own exercises without logged sets") val tracking: Tracking? = null,
    @Doc("What it’s done with; only for own exercises") val equipment: EquipmentKind? = null,
    @Doc("Muscles it trains; only for own exercises") val primaryMuscles: List<MuscleName>? = null,
    @Doc("Muscles that help; only for own exercises") val secondaryMuscles: List<MuscleName>? = null,
    @Doc("Its own note, for workouts without a routine (a routine’s is edit_routine’s); null removes it")
    val note: Patch<String> = Patch.Keep,
    @Doc("What one step of its stack adds; null goes back to the gym’s") val loadStep: Patch<Written> = Patch.Keep,
    @Doc("Its own rest after a working set; 0 is off, null goes back to Settings’")
    val rest: Patch<Written> = Patch.Keep,
    @Doc("Its own rest after a warm-up; 0 is off, null goes back to Settings’")
    val warmupRest: Patch<Written> = Patch.Keep,
    @Doc("true hides it from the library and pickers, false brings it back. Its history stays either way")
    val archived: Boolean? = null,
)

@Serializable
internal enum class OldExercise {
    @SerialName("keep")
    Keep,

    @SerialName("archive")
    Archive,

    @SerialName("delete")
    Delete,
}

@Serializable
internal class ReplaceExerciseInput(
    @Doc("The exercise to replace, by name or id") val exercise: String,
    @Doc("The one that takes its place, by name or id") val with: String,
    @Doc("Replace it in routines; true unless given") val inRoutines: Boolean = true,
    @Doc("Only in these routines, by name or id; in all of them unless given") val routines: List<String>? = null,
    @Doc(
        "Also in finished workouts, which moves its history to the other one: for two that are really the same " +
            "exercise",
    )
    val inWorkouts: Boolean = false,
    @Doc("What happens to the old one afterwards; keep unless given. Only own exercises can be deleted")
    val afterwards: OldExercise = OldExercise.Keep,
)

@Serializable
internal class Replaced(
    val routines: List<String>,
    val workouts: Int,
)

internal val searchExercises =
    reads<SearchInput, SearchShown>(
        name = "search_exercises",
        title = "Find exercises",
        description =
            "Searches the 800 built-in exercises and the user’s own, common ones first. Use the names or ids it " +
                "gives in every other tool.",
    ) { input ->
        if (input.limit !in 1..MOST_FOUND) cantDo("limit: from 1 to $MOST_FOUND")
        val trained =
            workouts()
                .flatMap { workout -> workout.exercises.map { it.exerciseId }.distinct() }
                .groupingBy { it }
                .eachCount()
        val found =
            exercises().search.search(input.text.orEmpty(), input.withArchived).filter { exercise ->
                (input.muscle == null || input.muscle in exercise.primaryMuscles) &&
                    (input.equipment == null || input.equipment == exercise.equipment) &&
                    (input.tracking == null || input.tracking == exercise.trackingType) &&
                    (!input.ownOnly || exercise.isCustom) &&
                    (!input.trainedOnly || exercise.id in trained)
            }
        SearchShown(
            found = found.size,
            exercises =
                found.take(input.limit).map {
                    ExerciseFound(
                        id = it.id,
                        name = it.name,
                        tracking = it.trackingType,
                        equipment = it.equipment,
                        muscles = it.primaryMuscles.toList(),
                        own = true.takeIf { _ -> it.isCustom },
                        archived = true.takeIf { _ -> it.settings.archived },
                        workouts = trained[it.id],
                    )
                },
        )
    }

internal val getExercise =
    reads<ExerciseRef, ExerciseShown>(
        name = "get_exercise",
        title = "One exercise",
        description =
            "An exercise in full: how it’s measured, its muscles, how it’s done, the user’s note, its own rests and " +
                "step, and where it’s used.",
    ) { input -> shown(exercises().find(input.exercise).id, isInFull = true) }

/** [isInFull] with how it's done, which there's no need to hear again after a change. */
private suspend fun Desk.shown(
    id: String,
    isInFull: Boolean = false,
): ExerciseShown {
    val book = exercises()
    val exercise = checkNotNull(book[id])
    val measures = measures()
    return ExerciseShown(
        id = id,
        name = exercise.name,
        alsoCalled = (exercise.searchTerms - exercise.name).distinct().take(MOST_NAMES).ifEmpty { null },
        own = exercise.isCustom,
        variationOf = exercise.variationOf?.let(book::nameOf),
        tracking = exercise.trackingType,
        setsHold = exercise.trackingType.columns,
        equipment = exercise.equipment,
        category = exercise.category,
        primaryMuscles = exercise.primaryMuscles.toList(),
        secondaryMuscles = exercise.secondaryMuscles.toList(),
        instructions = exercise.instructions.takeIf { isInFull && it.isNotEmpty() },
        note = exercise.settings.stickyNote,
        rest = exercise.settings.restWorkingSeconds,
        warmupRest = exercise.settings.restWarmupSeconds,
        loadStep = exercise.settings.loadStep?.let(measures::weight),
        archived = true.takeIf { exercise.settings.archived },
        inRoutines =
            routines()
                .filter { routine -> routine.exercises.any { it.exerciseId == id } }
                .map { it.name }
                .ifEmpty { null },
        workouts = workouts().count { workout -> workout.exercises.any { it.exerciseId == id } },
        units = measures.used,
    )
}

internal val createExercise =
    changes<CreateExerciseInput, ExerciseShown>(
        name = "create_exercise",
        title = "Make an exercise",
        description =
            "A new exercise of the user’s own, for what Liora doesn’t have. Look with search_exercises first: two " +
                "exercises for the same movement split its history in two.",
    ) { input ->
        val book = exercises()
        val name = named(input.name, "name")
        book.all.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
            cantDo("name: there’s an exercise called that already (${it.id})", Refusal.NameTaken)
        }
        val base = input.variationOf?.let { book.find(it, "variationOf") }
        val draft = base?.let { ExerciseDraft.variationOf(it, name) } ?: ExerciseDraft(name)
        val id =
            liora.exercises.createCustom(
                draft.copy(
                    trackingType =
                        input.tracking ?: base?.trackingType ?: cantDo("tracking: needed without variationOf"),
                    equipment = input.equipment ?: base?.equipment ?: Equipment.Other,
                    primaryMuscles = input.primaryMuscles?.toSet() ?: draft.primaryMuscles,
                    secondaryMuscles = input.secondaryMuscles?.toSet() ?: draft.secondaryMuscles,
                    notes = input.note.orEmpty(),
                ),
            )
        setOwnValues(
            id,
            EditExerciseInput(
                exercise = id,
                loadStep = input.loadStep.toPatch(),
                rest = input.rest.toPatch(),
                warmupRest = input.warmupRest.toPatch(),
            ),
        )
        shown(id)
    }

private fun <T : Any> T?.toPatch(): Patch<T> = if (this == null) Patch.Keep else Patch.To(this)

internal val editExercise =
    changes<EditExerciseInput, ExerciseShown>(
        name = "edit_exercise",
        title = "Change an exercise",
        description =
            "Changes an exercise. Any exercise, built-in too, can have its own note, rests and load step, and be " +
                "hidden; names, muscles and equipment are for the user’s own ones.",
    ) { input ->
        val exercise = exercises().find(input.exercise)
        if (input.changesDefinition) {
            if (!exercise.isCustom) {
                cantDo("${exercise.name} is built in: only its note, rests, load step and archived can change")
            }
            define(exercise, input)
        }
        setOwnValues(exercise.id, input)
        shown(exercise.id)
    }

private val EditExerciseInput.changesDefinition: Boolean
    get() = listOf(name, tracking, equipment, primaryMuscles, secondaryMuscles).any { it != null }

private suspend fun Desk.define(
    exercise: Exercise,
    input: EditExerciseInput,
) {
    val now = ExerciseDraft.from(exercise)
    try {
        liora.exercises.updateCustom(
            exercise.id,
            now.copy(
                name = input.name?.let { named(it, "name") } ?: now.name,
                trackingType = input.tracking ?: now.trackingType,
                equipment = input.equipment ?: now.equipment,
                primaryMuscles = input.primaryMuscles?.toSet() ?: now.primaryMuscles,
                secondaryMuscles = input.secondaryMuscles?.toSet() ?: now.secondaryMuscles,
            ),
        )
    } catch (_: TrackingTypeLockedException) {
        cantDo(
            "tracking: sets of ${exercise.name} are logged already, so it can’t be measured differently now. Make " +
                "another exercise with create_exercise.",
            Refusal.SetsLogged,
        )
    }
}

/** What any exercise can have of its own: its note, step and rests, and whether it's hidden. */
private suspend fun Desk.setOwnValues(
    id: String,
    input: EditExerciseInput,
) {
    val measures = measures()
    val now = checkNotNull(exercises()[id]).settings
    if (input.note != Patch.Keep) liora.exercises.setNote(id, input.note.or(now.stickyNote))
    if (input.loadStep != Patch.Keep) {
        liora.exercises.setLoadStep(id, input.loadStep.or(now.loadStep) { measures.readWeight(it, "loadStep") })
    }
    if (input.rest != Patch.Keep || input.warmupRest != Patch.Keep) {
        val read = { field: String -> { rest: Written -> measures.readSeconds(rest, field, Measures.REST_SECONDS) } }
        liora.exercises.setRests(
            id,
            workingSeconds = input.rest.or(now.restWorkingSeconds, read("rest")),
            warmupSeconds = input.warmupRest.or(now.restWarmupSeconds, read("warmupRest")),
        )
    }
    if (input.archived != null && input.archived != now.archived) liora.exercises.setArchived(id, input.archived)
}

internal val deleteExercise =
    deletes<ExerciseRef, Unit>(
        name = "delete_exercise",
        title = "Delete an exercise",
        description =
            "Deletes one of the user’s own exercises that no workout or routine uses. Used ones can be replaced " +
                "first (replace_exercise) or hidden (edit_exercise).",
    ) { input -> remove(exercises().find(input.exercise)) }

private suspend fun Desk.remove(exercise: Exercise) {
    if (!exercise.isCustom) cantDo("${exercise.name} is built in. It can be hidden: edit_exercise with archived")
    try {
        liora.exercises.deleteCustom(exercise.id)
    } catch (_: ExerciseInUseException) {
        cantDo(
            "${exercise.name} is in a workout or a routine. Replace it there first, or hide it with edit_exercise.",
            Refusal.InUse,
        )
    }
}

internal val replaceExercise =
    changes<ReplaceExerciseInput, Replaced>(
        name = "replace_exercise",
        title = "Swap an exercise everywhere",
        description =
            "Puts one exercise in place of another in every routine or in some, keeping the sets. With inWorkouts it " +
                "does so in the history too, which merges two that are really the same.",
    ) { input ->
        val book = exercises()
        val old = book.find(input.exercise)
        val new = book.find(input.with, "with")
        if (old.id == new.id) cantDo("with: that’s the same exercise")
        if (!new.takesSetsOf(old)) {
            cantDo(
                "${old.name} is counted in ${old.trackingType.columns.joinToString(" and ")} and ${new.name} in " +
                    "${new.trackingType.columns.joinToString(" and ")}, so its sets don’t fit",
            )
        }
        val routines = if (input.inRoutines) replaceInRoutines(old, new, input.routines) else emptyList()
        val workouts = if (input.inWorkouts) replaceInWorkouts(old, new) else 0
        when (input.afterwards) {
            OldExercise.Keep -> Unit
            OldExercise.Archive -> liora.exercises.setArchived(old.id, archived = true)
            OldExercise.Delete -> remove(old)
        }
        Replaced(routines, workouts)
    }

private suspend fun Desk.replaceInRoutines(
    old: Exercise,
    new: Exercise,
    only: List<String>?,
): List<String> {
    val ids = only?.map { routine(it).id }
    val wanted =
        routines().filter { routine ->
            (ids == null || routine.id in ids) && routine.exercises.any { it.exerciseId == old.id }
        }
    for (routine in wanted) {
        liora.routines.save(
            routine.copy(
                exercises =
                    routine.exercises.map { planned ->
                        if (planned.exerciseId != old.id) return@map planned
                        planned.copy(
                            exerciseId = new.id,
                            progression = planned.progression?.takeIf { it.fits(new.trackingType) },
                        )
                    },
            ),
        )
    }
    return wanted.map { it.name }
}

private suspend fun Desk.replaceInWorkouts(
    old: Exercise,
    new: Exercise,
): Int {
    val wanted = workouts().filter { workout -> workout.exercises.any { it.exerciseId == old.id } }
    for (workout in wanted) {
        liora.history.save(
            workout.copy(
                exercises = workout.exercises.map { if (it.exerciseId == old.id) it.copy(exerciseId = new.id) else it },
            ),
        )
    }
    return wanted.size
}

private const val MOST_FOUND = 100
private const val MOST_NAMES = 8

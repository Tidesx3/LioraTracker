package app.liora.server.operations

import app.liora.core.data.importing.RoutineFileProblem
import app.liora.core.data.importing.RoutineFileProblem.Kind
import app.liora.core.data.importing.RoutineFileReader
import app.liora.core.data.importing.RoutineImportPreview
import app.liora.core.data.importing.RoutineImportReading
import app.liora.core.data.importing.RoutinePlaces
import app.liora.core.domain.importing.ExerciseChoice
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@Serializable
internal class SaveRoutinesInput(
    @Doc("The routines, in the order to list (and take turns) them") val routines: List<RoutineInput> = emptyList(),
    @Doc("Exercises the routines need that Liora doesn’t have; search_exercises first")
    val customExercises: List<CustomExerciseInput> = emptyList(),
    @Doc("Puts them all in a new folder") val newFolder: NewFolder? = null,
    @Doc("Puts them all in this folder that’s there, by name or id") val intoFolder: String? = null,
    @Doc(
        "To write routines anew rather than add more: which one each takes the place of, as " +
            "{\"<name in routines>\": \"<name or id of the one that’s there>\"}. It keeps its id, folder and history",
    )
    val inPlaceOf: Map<String, String> = emptyMap(),
    @Doc("true makes a new exercise of every name Liora doesn’t know. Otherwise those are refused, with what’s close")
    val makeUnknownExercises: Boolean = false,
)

@Serializable
internal class NewFolder(
    @Doc("The folder’s name, such as \"Push Pull Legs\"") val name: String,
    @Doc("true: its routines take turns in their order, and the app says which is next") val rotation: Boolean = false,
)

@Serializable
internal class RoutineInput(
    @Doc("What it is: \"Push A\", \"Full Body\"") val name: String,
    @Doc("What the day is for and how to run it, briefly; shows on the phone") val notes: String? = null,
    @Doc("In the order they’re done") val exercises: List<PlannedExerciseInput>,
)

@Serializable
internal class PlannedExerciseInput(
    @Doc("The exercise’s name (any common one, English or German), its id, or a name from customExercises")
    val exercise: String,
    @Doc("The planned sets, warm-ups first. Leave weight out when it’s not known: the app fills in last time’s")
    val sets: List<SetInput>,
    @Doc("Rest after each set, in seconds or as \"2:30\"; 0 is off. The user’s own rests apply unless given")
    val rest: Written? = null,
    @Doc(
        "A label like \"A\"; exercises next to each other with the same one are a superset. Rest goes on its last " +
            "one, 0 on the others",
    )
    val superset: String? = null,
    @Doc(
        "\"double\": double progression. Every working set needs a rep range like \"8-12\"; at the top, the weight " +
            "goes up",
    )
    val progression: Rule? = null,
    @Doc("A note on it, there every time it’s done in this routine: cues, seat height") val note: String? = null,
)

@Serializable
internal class CustomExerciseInput(
    @Doc("Its name, by which the routines call it") val name: String,
    @Doc("The exercise it’s a variation of, by name or id: tracking, equipment and muscles come from that unless given")
    val variationOf: String? = null,
    @Doc("How a set is measured; needed without variationOf") val tracking: Tracking? = null,
    @Doc("What it’s done with") val equipment: EquipmentKind? = null,
    @Doc("Muscles it trains, which count full sets") val primaryMuscles: List<MuscleName>? = null,
    @Doc("Muscles that help, which count half") val secondaryMuscles: List<MuscleName>? = null,
    @Doc("Its own note; the routines here show it too, unless they say something else") val note: String? = null,
    @Doc("For a stack that doesn’t move in the gym’s usual step: what one adds") val loadStep: Written? = null,
)

/** The routine file those make, in the format of docs/routine-format.md: the same reader checks both. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
private class RoutineFileMade(
    val weightUnit: String,
    val folder: NewFolder?,
    val customExercises: List<CustomExerciseInput>,
    val routines: List<RoutineInput>,
    @EncodeDefault val format: String = RoutineFileReader.FORMAT,
    @EncodeDefault val version: Int = RoutineFileReader.VERSION,
)

@Serializable
internal class RoutinesSaved(
    val routines: List<RoutineShown>,
    /** The exercises made for them. */
    val newExercises: List<String>?,
    /** Names that mean an exercise called something else here. */
    val understoodAs: Map<String, String>?,
    val warnings: List<String>?,
)

internal val saveRoutines =
    changes<SaveRoutinesInput, RoutinesSaved>(
        name = "save_routines",
        title = "Save routines",
        description =
            "Saves whole routines or a program: new ones, or in place of ones that are there. For a change to part " +
                "of a routine, edit_routine is safer. Look at the user’s recent numbers (get_exercise_progress) " +
                "before giving weights, and leave out those you don’t know.",
    ) { input -> RoutineSaver(this, input).save() }

private class RoutineSaver(
    private val desk: Desk,
    private val input: SaveRoutinesInput,
) {
    suspend fun save(): RoutinesSaved {
        if (input.newFolder != null && input.intoFolder != null) cantDo("Either newFolder or intoFolder, not both")
        val preview = read()
        val made = refuseUnknown(preview)
        val result =
            desk.liora.routineImports.import(
                preview,
                choices = emptyMap(),
                into = RoutinePlaces(replacing(preview), input.intoFolder?.let { desk.folder(it).id }),
            )
        val book = desk.exercises()
        val routines = result.routineIds.map { desk.routine(it) }
        return RoutinesSaved(
            routines = routines.map { desk.shown(it) },
            newExercises = made.ifEmpty { null },
            understoodAs = understood(preview, book),
            warnings =
                (
                    preview.warnings.map(::words) +
                        routines
                            .flatMap { it.exercises }
                            .map { planned ->
                                Entry(exerciseId = planned.exerciseId, sets = planned.sets.map(::EntrySet))
                            }.let { desk.weightWarnings(it) }
                            .orEmpty()
                ).ifEmpty { null },
        )
    }

    private suspend fun read(): RoutineImportPreview {
        val file =
            RoutineFileMade(
                desk
                    .measures()
                    .units.weight.symbol,
                input.newFolder,
                input.customExercises,
                input.routines,
            )
        return when (val reading = desk.liora.routineImports.read(jsonOf(file).toString())) {
            is RoutineImportReading.Ready -> reading.preview
            is RoutineImportReading.Invalid -> cantDo(reading.problems.joinToString("\n", transform = ::words))
        }
    }

    /** The exercises that will be made, unless there are some nobody asked to make. */
    private suspend fun refuseUnknown(preview: RoutineImportPreview): List<String> {
        val new = preview.exercises.filter { it.suggestion.choice is ExerciseChoice.New }
        val unknown = new.filter { it.custom == null }
        if (unknown.isNotEmpty() && !input.makeUnknownExercises) {
            val book = desk.exercises()
            val each =
                unknown.joinToString("\n") { row ->
                    val close = row.suggestion.closest?.let { " Closest is “${book.nameOf(it)}” ($it)." }
                    "Liora has no exercise “${row.name}”.${close.orEmpty()}"
                }
            cantDo(
                "$each\nUse one that’s there (search_exercises), describe it in customExercises, or set " +
                    "makeUnknownExercises.",
            )
        }
        return new.map { it.name }
    }

    private suspend fun replacing(preview: RoutineImportPreview): Map<Int, String> {
        val places =
            input.inPlaceOf.entries.associate { (name, reference) ->
                val index = preview.routines.indexOfFirst { it.name.equals(name.trim(), ignoreCase = true) }
                if (index < 0) cantDo("inPlaceOf: there’s no “$name” in routines")
                index to desk.routine(reference).id
            }
        if (places.values.distinct().size < places.size) cantDo("inPlaceOf: two routines can’t take the place of one")
        return places
    }

    private fun understood(
        preview: RoutineImportPreview,
        book: ExerciseBook,
    ): Map<String, String>? =
        preview.exercises
            .mapNotNull { row ->
                val id = (row.suggestion.choice as? ExerciseChoice.Existing)?.exerciseId ?: return@mapNotNull null
                val name = book.nameOf(id)
                (row.name to name).takeIf { !row.fixed && !row.name.equals(name, ignoreCase = true) }
            }.toMap()
            .ifEmpty { null }
}

/** A problem with a routine file, where it is and what it is. */
private fun words(problem: RoutineFileProblem): String {
    val place = problem.place
    val where =
        listOfNotNull(
            place.routine?.let { "routine “$it”" },
            place.exercise?.let { "exercise “$it”" },
            place.set?.let { "set $it" },
            place.field,
        ).joinToString(", ")
    val what = problem.kind.about("“${problem.value.orEmpty()}”")
    return if (where.isEmpty()) what else "$where: $what"
}

private fun Kind.about(value: String): String =
    when (this) {
        Kind.NotJson, Kind.NotARoutineFile, Kind.NewerVersion -> "this isn’t a list of routines"
        Kind.Missing -> "missing"
        Kind.Invalid -> "$value can’t be read here"
        Kind.NoWeightUnit -> "$value needs its unit, kg or lb"
        Kind.DuplicateExercise -> "two custom exercises are called $value"
        Kind.UnknownField -> "$value isn’t a field and was left out"
        Kind.SupersetApart -> "the exercises of superset $value aren’t next to each other"
        Kind.ProgressionNeedsRanges -> "progression needs a rep range like \"8-12\" on every working set"
        Kind.BaseNotFound -> "there’s no exercise $value to be a variation of"
    }

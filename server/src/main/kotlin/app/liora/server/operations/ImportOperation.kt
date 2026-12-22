package app.liora.server.operations

import app.liora.core.data.importing.ImportPreview
import app.liora.core.data.importing.UnknownImportException
import app.liora.core.domain.importing.ExerciseChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlin.io.path.absolutePathString
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeText

@Serializable
internal class ImportInput(
    @Doc("The file’s text: a CSV exported from Hevy (workouts or measurements) or Strong") val csv: String,
    @Doc("For a file that doesn’t say what its weights are in: kg or lb; the user’s unit unless given")
    val weightUnit: UnitOfWeight? = null,
    @Doc(
        "Where an exercise’s sets go when the match isn’t right, by its name in the file: another exercise’s name or " +
            "id, or \"new\" for one of its own",
    )
    val exercises: Map<String, String> = emptyMap(),
)

@Serializable
internal class Imported(
    val from: String,
    val workouts: Int,
    val sets: Int,
    val measurements: Int,
    val newExercises: Int,
    /** What was in the file and here already, and was skipped. */
    val alreadyHere: Int,
    /** What each exercise in the file became. */
    val exercises: Map<String, String>?,
    val weightsReadIn: UnitOfWeight?,
)

internal val importCsv =
    changes<ImportInput, Imported>(
        name = "import_csv",
        title = "Import from another app",
        description =
            "Brings in workouts or body measurements exported from Hevy or Strong. What’s here already is skipped. " +
                "Try it with trial first: the answer says which exercise each name becomes.",
    ) { input ->
        val preview = preview(input)
        val choices = choices(input, preview)
        val result = liora.imports.import(preview, choices)
        val book = exercises()
        Imported(
            from = preview.source.name,
            workouts = result.workouts,
            sets = result.sets,
            measurements = result.measurements,
            newExercises = result.newExercises,
            alreadyHere = preview.workoutsHere + preview.measurementsHere,
            exercises =
                preview.exercises
                    .associate { it.name to words(choices[it.name] ?: it.suggestion.choice, book) }
                    .ifEmpty { null },
            weightsReadIn = input.weightUnit ?: preview.assumedWeightUnit,
        )
    }

private suspend fun Desk.preview(input: ImportInput): ImportPreview {
    val file = withContext(Dispatchers.IO) { createTempFile("liora-import").also { it.writeText(input.csv) } }
    try {
        val preview = liora.imports.read(file.absolutePathString(), zone)
        val unit = input.weightUnit ?: return preview
        if (preview.assumedWeightUnit == null) cantDo("weightUnit: the file says itself what its weights are in")
        return if (unit == preview.assumedWeightUnit) preview else liora.imports.withWeightUnit(preview, unit)
    } catch (_: UnknownImportException) {
        cantDo("csv: that’s not an export from Hevy or Strong. Other workouts go in with log_workout.")
    } finally {
        withContext(Dispatchers.IO) { file.deleteIfExists() }
    }
}

private suspend fun Desk.choices(
    input: ImportInput,
    preview: ImportPreview,
): Map<String, ExerciseChoice> {
    val book = exercises()
    return input.exercises.mapValues { (name, wanted) ->
        val row =
            preview.exercises.firstOrNull { it.name == name }
                ?: cantDo("exercises: the file has no “$name”. It has ${preview.exercises.joinToString { it.name }}.")
        if (wanted.trim().equals(NEW, ignoreCase = true)) {
            // Like the app does it: what it's most like lends its muscles and equipment.
            ExerciseChoice.New(basedOn = (row.suggestion.choice as? ExerciseChoice.New)?.basedOn)
        } else {
            ExerciseChoice.Existing(book.find(wanted, "exercises.$name").id)
        }
    }
}

private fun words(
    choice: ExerciseChoice,
    book: ExerciseBook,
): String =
    when (choice) {
        is ExerciseChoice.Existing -> {
            book.nameOf(choice.exerciseId)
        }

        is ExerciseChoice.New -> {
            choice.basedOn?.let { "a new exercise, a variation of ${book.nameOf(it)}" } ?: "a new exercise"
        }
    }

private const val NEW = "new"

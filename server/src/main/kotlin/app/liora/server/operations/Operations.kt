package app.liora.server.operations

/** Everything agents can do, in the order they see it: reading first, whole tasks before single changes. */
internal object Operations {
    private val reading =
        listOf(
            getOverview,
            getTrainingSummary,
            listWorkouts,
            getWorkout,
            getExerciseProgress,
            listRoutines,
            getRoutine,
            searchExercises,
            getExercise,
            getBody,
            getPhoto,
            getSettings,
            listChanges,
            listCopies,
        )

    private val changing =
        listOf(
            saveRoutines,
            editRoutine,
            arrangeRoutines,
            saveFolder,
            deleteFolder,
            copyRoutine,
            deleteRoutine,
            logWorkout,
            editWorkout,
            deleteWorkout,
            saveWorkoutAsRoutine,
            createExercise,
            editExercise,
            replaceExercise,
            deleteExercise,
            saveBodyMeasurements,
            savePhoto,
            deletePhoto,
            saveGym,
            deleteGym,
            updateSettings,
            importCsv,
            goBackToCopy,
        )

    val all: List<Operation> = reading + changing + MakeChanges(changing) + UndoChange

    private val byName = all.associateBy { it.name }

    operator fun get(name: String): Operation? = byName[name]

    /** What an agent may do: one that may only read doesn't get to see the rest. */
    fun allowed(mayWrite: Boolean): List<Operation> = if (mayWrite) all else reading
}
